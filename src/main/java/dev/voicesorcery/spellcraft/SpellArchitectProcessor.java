package dev.voicesorcery.spellcraft;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

import dev.voicesorcery.network.SpellArchitectResultS2C;
import dev.voicesorcery.network.SpellArchitectResultS2C.CandidateView;
import dev.voicesorcery.network.SpellArchitectResultS2C.Status;

/**
 * Bounded response-parse, recipe-expand, preview-validation and repair loop.
 * All model output passes through the strict parser and shared preview
 * evaluator; at most maxRevisionPasses repair calls are made.
 */
public final class SpellArchitectProcessor {
	public static final String DETAIL_READY = "voicesorcery.spellcraft.detail.ready";
	public static final String DETAIL_CANCELLED = "voicesorcery.spellcraft.detail.cancelled";
	public static final String DETAIL_TIMEOUT = "voicesorcery.spellcraft.detail.timeout";
	public static final String DETAIL_BUSY = "voicesorcery.spellcraft.detail.busy";
	public static final String DETAIL_UNAVAILABLE = "voicesorcery.spellcraft.detail.unavailable";
	public static final String DETAIL_BAD_RESPONSE = "voicesorcery.spellcraft.detail.bad_response";
	public static final String DETAIL_NO_MODEL = "voicesorcery.spellcraft.detail.no_model";
	public static final String DETAIL_INVALID = "voicesorcery.spellcraft.detail.invalid";

	@FunctionalInterface
	public interface ChatInvoker {
		SpellArchitectHttpClient.ChatResult chat(String prompt);
	}

	public record Result(Status status, String messageKey, List<CandidateView> candidates, String detailKey,
			String lastReason) {
		public Result {
			status = status == null ? Status.FAILED : status;
			messageKey = messageKey == null ? status.messageKey() : messageKey;
			candidates = candidates == null ? List.of() : List.copyOf(candidates);
			detailKey = detailKey == null ? "" : detailKey;
			lastReason = lastReason == null ? "" : lastReason;
		}

		public boolean success() {
			return status == Status.SUCCESS;
		}

		public static Result success(List<CandidateView> candidates) {
			return new Result(Status.SUCCESS, Status.SUCCESS.messageKey(), candidates, DETAIL_READY, "");
		}

		public static Result failure(Status status, String detailKey, String lastReason) {
			Status resolved = status == null ? Status.FAILED : status;
			return new Result(resolved, resolved.messageKey(), List.of(), detailKey, lastReason);
		}
	}

	private SpellArchitectProcessor() {
	}

	public static Result process(SpellArchitectContext context, SpellArchitectPlayerSnapshot snapshot,
			ChatInvoker chat, BooleanSupplier cancelled) {
		if (context == null || snapshot == null || chat == null) {
			return Result.failure(Status.FAILED, DETAIL_INVALID, "missing_context");
		}
		BooleanSupplier cancelCheck = cancelled == null ? () -> false : cancelled;
		if (cancelCheck.getAsBoolean()) {
			return cancelledResult();
		}
		int maxCandidates = context.maxCandidates();
		int revisionsLeft = context.maxRevisionPasses();

		SpellArchitectHttpClient.ChatResult first = chat.chat(SpellArchitectPromptBuilder.initialPrompt(context));
		if (cancelCheck.getAsBoolean()) {
			return cancelledResult();
		}
		if (first == null) {
			return Result.failure(Status.FAILED, DETAIL_BAD_RESPONSE, "no_response");
		}
		if (!first.success()) {
			return failureForHttp(first.errorCode(), first.latencyMs());
		}
		String previousContent = first.content();
		SpellArchitectIntent.ParseResult parsed = SpellArchitectIntent.parseResponse(previousContent, maxCandidates);
		String lastReason = parsed.success() ? "" : parsed.errorSummary();

		while (!parsed.success() && revisionsLeft > 0) {
			if (cancelCheck.getAsBoolean()) {
				return cancelledResult();
			}
			revisionsLeft--;
			List<String> errors = parsed.errors().stream().map(SpellArchitectIntent.ParseError::format).toList();
			SpellArchitectHttpClient.ChatResult repair = chat.chat(
					SpellArchitectPromptBuilder.schemaRepairPrompt(context, previousContent, errors));
			if (cancelCheck.getAsBoolean()) {
				return cancelledResult();
			}
			if (repair == null) {
				return Result.failure(Status.FAILED, DETAIL_BAD_RESPONSE, "no_response");
			}
			if (!repair.success()) {
				return failureForHttp(repair.errorCode(), repair.latencyMs());
			}
			previousContent = repair.content();
			parsed = SpellArchitectIntent.parseResponse(previousContent, maxCandidates);
			lastReason = parsed.success() ? "" : parsed.errorSummary();
		}
		if (!parsed.success()) {
			return Result.failure(Status.INVALID, boundReason(lastReason), lastReason);
		}

		List<CandidateView> accepted = new ArrayList<>();
		Status lastFailureStatus = Status.INVALID;
		String lastFailureDetail = DETAIL_INVALID;
		String lastFailureReason = lastReason;
		for (SpellArchitectIntent initialIntent : parsed.candidates()) {
			if (cancelCheck.getAsBoolean()) {
				return cancelledResult();
			}
			SpellArchitectIntent currentIntent = initialIntent;
			SpellArchitectExpander.ExpansionResult expansion = expandFor(currentIntent, snapshot);
			boolean stopRepair = false;
			while (!expansion.success() && !stopRepair) {
				lastFailureStatus = Status.INVALID;
				lastFailureDetail = boundReason(String.join("; ", expansion.errorStrings()));
				lastFailureReason = lastFailureDetail;
				if (revisionsLeft <= 0) {
					break;
				}
				if (cancelCheck.getAsBoolean()) {
					return cancelledResult();
				}
				revisionsLeft--;
				SpellArchitectHttpClient.ChatResult repair = chat.chat(
						SpellArchitectPromptBuilder.candidateRepairPrompt(context, currentIntent,
								expansion.errorStrings(), expansion.limitSummary()));
				if (cancelCheck.getAsBoolean()) {
					return cancelledResult();
				}
				if (repair == null) {
					lastFailureStatus = Status.FAILED;
					lastFailureDetail = DETAIL_BAD_RESPONSE;
					lastFailureReason = "no_response";
					stopRepair = true;
					break;
				}
				if (!repair.success()) {
					SpellArchitectProcessor.Result httpFailure = failureForHttp(repair.errorCode(), repair.latencyMs());
					lastFailureStatus = httpFailure.status();
					lastFailureDetail = httpFailure.detailKey();
					lastFailureReason = httpFailure.lastReason();
					stopRepair = true;
					break;
				}
				SpellArchitectIntent.ParseResult repaired = SpellArchitectIntent.parseResponse(repair.content(), 1);
				String schemaReason = repaired.success() ? "" : repaired.errorSummary();
				while (!repaired.success() && revisionsLeft > 0) {
					if (cancelCheck.getAsBoolean()) {
						return cancelledResult();
					}
					revisionsLeft--;
					List<String> schemaErrors = repaired.errors().stream()
							.map(SpellArchitectIntent.ParseError::format).toList();
					SpellArchitectHttpClient.ChatResult schemaRepair = chat.chat(
							SpellArchitectPromptBuilder.schemaRepairPrompt(context, repair.content(), schemaErrors));
					if (cancelCheck.getAsBoolean()) {
						return cancelledResult();
					}
					if (schemaRepair == null) {
						lastFailureStatus = Status.FAILED;
						lastFailureDetail = DETAIL_BAD_RESPONSE;
						lastFailureReason = "no_response";
						stopRepair = true;
						repaired = SpellArchitectIntent.ParseResult.failure(List.of());
						break;
					}
					if (!schemaRepair.success()) {
						SpellArchitectProcessor.Result httpFailure = failureForHttp(schemaRepair.errorCode(),
								schemaRepair.latencyMs());
						lastFailureStatus = httpFailure.status();
						lastFailureDetail = httpFailure.detailKey();
						lastFailureReason = httpFailure.lastReason();
						stopRepair = true;
						repaired = SpellArchitectIntent.ParseResult.failure(List.of());
						break;
					}
					repaired = SpellArchitectIntent.parseResponse(schemaRepair.content(), 1);
					schemaReason = repaired.success() ? "" : repaired.errorSummary();
				}
				if (!repaired.success()) {
					if (!schemaReason.isBlank()) {
						lastFailureStatus = Status.INVALID;
						lastFailureDetail = boundReason(schemaReason);
						lastFailureReason = schemaReason;
					}
					stopRepair = true;
					break;
				}
				currentIntent = repaired.candidates().get(0);
				expansion = expandFor(currentIntent, snapshot);
			}
			if (expansion.success()) {
				String document = currentIntent.documentJson() == null || currentIntent.documentJson().isBlank()
						? "" : expansion.preview().canonicalDocumentJson();
				accepted.add(new CandidateView(
						expansion.selection().recipeId(),
						expansion.selection().knobs(),
						expansion.name(),
						currentIntent.assumptions(),
						currentIntent.unsupportedRequests(),
						document));
			}
		}
		if (!accepted.isEmpty()) {
			return Result.success(accepted);
		}
		String detail = lastFailureDetail == null || lastFailureDetail.isBlank()
				? DETAIL_INVALID : lastFailureDetail;
		return new Result(lastFailureStatus, lastFailureStatus.messageKey(), List.of(), detail, lastFailureReason);
	}


	private static SpellArchitectExpander.ExpansionResult expandFor(SpellArchitectIntent intent,
			SpellArchitectPlayerSnapshot snapshot) {
		if (intent.documentJson() != null && !intent.documentJson().isBlank()) {
			return SpellArchitectExpander.expandDocument(intent, snapshot);
		}
		return SpellArchitectExpander.expand(intent, snapshot);
	}

	private static Result cancelledResult() {
		return Result.failure(Status.CANCELLED, DETAIL_CANCELLED, "cancelled");
	}

	private static Result failureForHttp(String errorCode, long latencyMs) {
		String code = errorCode == null ? "" : errorCode;
		return switch (code) {
			case "timeout" -> Result.failure(Status.TIMEOUT, DETAIL_TIMEOUT, "http_timeout");
			case "busy" -> Result.failure(Status.BUSY, DETAIL_BUSY, "http_busy");
			case "unavailable" -> Result.failure(Status.UNAVAILABLE, DETAIL_UNAVAILABLE, "http_unavailable");
			case "bad_response" -> Result.failure(Status.INVALID, DETAIL_BAD_RESPONSE, "http_bad_response");
			case "cancelled" -> Result.failure(Status.CANCELLED, DETAIL_CANCELLED, "cancelled");
			default -> Result.failure(Status.FAILED, DETAIL_BAD_RESPONSE, "http_failure:" + code);
		};
	}

	private static String boundReason(String raw) {
		if (raw == null) {
			return "";
		}
		String cleaned = raw.replaceAll("[\\p{Cntrl}]", " ").replaceAll("\\s+", " ").trim();
		return cleaned.length() > 200 ? cleaned.substring(0, 200) : cleaned;
	}
}
