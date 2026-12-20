package dev.voicesorcery.network;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.recipe.SpellRecipeSelection;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.Nullable;

/**
 * Result of one spell architect request. Candidates carry only a bounded recipe
 * selection plus informational notes; the client rebuilds ordinary drafts from
 * its trusted local recipe catalog.
 */
public record SpellArchitectResultS2C(
		int requestId,
		Status status,
		String messageKey,
		List<CandidateView> candidates,
		String detailKey
) implements CustomPacketPayload {
	public enum Status {
		SUCCESS,
		UNAVAILABLE,
		BUSY,
		RATE_LIMITED,
		TIMEOUT,
		INVALID,
		FAILED,
		CANCELLED,
		NOT_ELIGIBLE;

		public static Status fromOrdinal(int ordinal) {
			Status[] values = values();
			return ordinal >= 0 && ordinal < values.length ? values[ordinal] : FAILED;
		}

		public String messageKey() {
			return switch (this) {
				case SUCCESS -> "voicesorcery.spellcraft.result.success";
				case UNAVAILABLE -> "voicesorcery.spellcraft.result.unavailable";
				case BUSY -> "voicesorcery.spellcraft.result.busy";
				case RATE_LIMITED -> "voicesorcery.spellcraft.result.rate_limited";
				case TIMEOUT -> "voicesorcery.spellcraft.result.timeout";
				case INVALID -> "voicesorcery.spellcraft.result.invalid";
				case FAILED -> "voicesorcery.spellcraft.result.failed";
				case CANCELLED -> "voicesorcery.spellcraft.result.cancelled";
				case NOT_ELIGIBLE -> "voicesorcery.spellcraft.result.not_eligible";
			};
		}
	}

	public record CandidateView(
			String recipeId,
			Map<String, Object> knobs,
			String name,
			List<String> assumptions,
			List<String> unsupportedRequests,
			String documentJson
	) {
		public static final int MAX_DOCUMENT_CHARS = 16384;

		public CandidateView(String recipeId, Map<String, Object> knobs, String name,
				List<String> assumptions, List<String> unsupportedRequests) {
			this(recipeId, knobs, name, assumptions, unsupportedRequests, "");
		}
		public static final int MAX_RECIPE_ID = 64;
		public static final int MAX_NAME = 64;
		public static final int MAX_KNOBS = 24;
		public static final int MAX_KNOB_KEY = 64;
		public static final int MAX_STRING_VALUE = 128;
		public static final int MAX_NOTES = 4;
		public static final int MAX_NOTE_CHARS = 200;

		public CandidateView {
			recipeId = bound(recipeId, MAX_RECIPE_ID).trim();
			LinkedHashMap<String, Object> normalized = new LinkedHashMap<>();
			if (knobs != null) {
				int count = 0;
				for (Map.Entry<String, Object> entry : knobs.entrySet()) {
					if (count >= MAX_KNOBS) {
						break;
					}
					String key = entry.getKey() == null ? "" : bound(entry.getKey().trim(), MAX_KNOB_KEY);
					if (key.isEmpty()) {
						continue;
					}
					Object value = normalizeValue(entry.getValue());
					if (value == null) {
						continue;
					}
					normalized.put(key, value);
					count++;
				}
			}
			knobs = java.util.Collections.unmodifiableMap(normalized);
			name = bound(name, MAX_NAME).trim();
			assumptions = normalizeNotes(assumptions);
			unsupportedRequests = normalizeNotes(unsupportedRequests);
			documentJson = documentJson == null ? "" : bound(documentJson.trim(), MAX_DOCUMENT_CHARS);
		}

		public @Nullable SpellRecipeSelection selection() {
			return new SpellRecipeSelection(recipeId, knobs);
		}

		private static @Nullable Object normalizeValue(@Nullable Object raw) {
			if (raw == null) {
				return null;
			}
			if (raw instanceof String text) {
				return bound(text, MAX_STRING_VALUE);
			}
			if (raw instanceof Boolean bool) {
				return bool;
			}
			if (raw instanceof Byte || raw instanceof Short || raw instanceof Integer) {
				return ((Number) raw).intValue();
			}
			if (raw instanceof Long value) {
				if (value >= Integer.MIN_VALUE && value <= Integer.MAX_VALUE) {
					return value.intValue();
				}
				return null;
			}
			if (raw instanceof Float || raw instanceof Double) {
				double value = ((Number) raw).doubleValue();
				return Double.isFinite(value) ? value : null;
			}
			if (raw instanceof Number number) {
				double value = number.doubleValue();
				return Double.isFinite(value) ? value : null;
			}
			return null;
		}

		private static List<String> normalizeNotes(@Nullable List<String> notes) {
			if (notes == null) {
				return List.of();
			}
			List<String> result = new ArrayList<>();
			for (String note : notes) {
				if (result.size() >= MAX_NOTES) {
					break;
				}
				String bounded = bound(note, MAX_NOTE_CHARS).replaceAll("[\\p{Cntrl}]", " ").trim();
				if (!bounded.isEmpty()) {
					result.add(bounded);
				}
			}
			return List.copyOf(result);
		}

		private static String bound(@Nullable String raw, int max) {
			String value = raw == null ? "" : raw;
			return value.length() > max ? value.substring(0, max) : value;
		}
	}

	public static final int MAX_CANDIDATES = 3;
	public static final int MAX_MESSAGE_KEY = 160;
	public static final int MAX_DETAIL_KEY = 200;

	public static final Type<SpellArchitectResultS2C> TYPE = new Type<>(
			VoiceSorcery.id("spell_architect_result"));
	public static final StreamCodec<RegistryFriendlyByteBuf, SpellArchitectResultS2C> STREAM_CODEC =
			CustomPacketPayload.codec(SpellArchitectResultS2C::write, SpellArchitectResultS2C::read);

	public SpellArchitectResultS2C {
		status = status == null ? Status.FAILED : status;
		messageKey = bound(messageKey, MAX_MESSAGE_KEY);
		List<CandidateView> copy = new ArrayList<>();
		if (candidates != null) {
			for (CandidateView candidate : candidates) {
				if (copy.size() >= MAX_CANDIDATES) {
					break;
				}
				if (candidate != null) {
					copy.add(candidate);
				}
			}
		}
		candidates = List.copyOf(copy);
		detailKey = bound(detailKey, MAX_DETAIL_KEY);
	}

	private static String bound(@Nullable String raw, int max) {
		String value = raw == null ? "" : raw;
		return value.length() > max ? value.substring(0, max) : value;
	}

	private void write(RegistryFriendlyByteBuf buffer) {
		buffer.writeVarInt(requestId);
		buffer.writeVarInt(status.ordinal());
		buffer.writeUtf(messageKey, MAX_MESSAGE_KEY);
		buffer.writeVarInt(candidates.size());
		for (CandidateView candidate : candidates) {
			writeCandidate(buffer, candidate);
		}
		buffer.writeUtf(detailKey, MAX_DETAIL_KEY);
	}

	private static SpellArchitectResultS2C read(RegistryFriendlyByteBuf buffer) {
		int requestId = buffer.readVarInt();
		Status status = Status.fromOrdinal(buffer.readVarInt());
		String messageKey = buffer.readUtf(MAX_MESSAGE_KEY);
		int count = buffer.readVarInt();
		if (count < 0 || count > MAX_CANDIDATES) {
			count = 0;
		}
		List<CandidateView> candidates = new ArrayList<>(count);
		for (int i = 0; i < count; i++) {
			candidates.add(readCandidate(buffer));
		}
		String detailKey = buffer.readUtf(MAX_DETAIL_KEY);
		return new SpellArchitectResultS2C(requestId, status, messageKey, candidates, detailKey);
	}

	private static void writeCandidate(RegistryFriendlyByteBuf buffer, CandidateView candidate) {
		buffer.writeUtf(candidate.recipeId(), CandidateView.MAX_RECIPE_ID);
		buffer.writeUtf(candidate.name(), CandidateView.MAX_NAME);
		buffer.writeUtf(candidate.documentJson(), CandidateView.MAX_DOCUMENT_CHARS);
		buffer.writeVarInt(candidate.knobs().size());
		for (Map.Entry<String, Object> entry : candidate.knobs().entrySet()) {
			buffer.writeUtf(entry.getKey(), CandidateView.MAX_KNOB_KEY);
			Object value = entry.getValue();
			if (value instanceof String text) {
				buffer.writeByte(0);
				buffer.writeUtf(text, CandidateView.MAX_STRING_VALUE);
			} else if (value instanceof Integer integer) {
				buffer.writeByte(1);
				buffer.writeVarInt(integer);
			} else if (value instanceof Double number) {
				buffer.writeByte(2);
				buffer.writeDouble(number);
			} else if (value instanceof Boolean bool) {
				buffer.writeByte(3);
				buffer.writeBoolean(bool);
			} else {
				buffer.writeByte(0);
				buffer.writeUtf(String.valueOf(value), CandidateView.MAX_STRING_VALUE);
			}
		}
		writeNotes(buffer, candidate.assumptions());
		writeNotes(buffer, candidate.unsupportedRequests());
	}

	private static CandidateView readCandidate(RegistryFriendlyByteBuf buffer) {
		String recipeId = buffer.readUtf(CandidateView.MAX_RECIPE_ID);
		String name = buffer.readUtf(CandidateView.MAX_NAME);
		String documentJson = buffer.readUtf(CandidateView.MAX_DOCUMENT_CHARS);
		int knobCount = buffer.readVarInt();
		if (knobCount < 0 || knobCount > CandidateView.MAX_KNOBS) {
			knobCount = 0;
		}
		LinkedHashMap<String, Object> knobs = new LinkedHashMap<>();
		for (int i = 0; i < knobCount; i++) {
			String key = buffer.readUtf(CandidateView.MAX_KNOB_KEY);
			int type = buffer.readUnsignedByte();
			Object value;
			switch (type) {
				case 1 -> value = buffer.readVarInt();
				case 2 -> value = buffer.readDouble();
				case 3 -> value = buffer.readBoolean();
				default -> value = buffer.readUtf(CandidateView.MAX_STRING_VALUE);
			}
			knobs.put(key, value);
		}
		List<String> assumptions = readNotes(buffer);
		List<String> unsupported = readNotes(buffer);
		return new CandidateView(recipeId, knobs, name, assumptions, unsupported, documentJson);
	}

	private static void writeNotes(RegistryFriendlyByteBuf buffer, List<String> notes) {
		buffer.writeVarInt(notes.size());
		for (String note : notes) {
			buffer.writeUtf(note, CandidateView.MAX_NOTE_CHARS);
		}
	}

	private static List<String> readNotes(RegistryFriendlyByteBuf buffer) {
		int count = buffer.readVarInt();
		if (count < 0 || count > CandidateView.MAX_NOTES) {
			count = 0;
		}
		List<String> notes = new ArrayList<>(count);
		for (int i = 0; i < count; i++) {
			notes.add(buffer.readUtf(CandidateView.MAX_NOTE_CHARS));
		}
		return notes;
	}

	@Override
	public Type<SpellArchitectResultS2C> type() {
		return TYPE;
	}
}
