package dev.voicesorcery.table;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import dev.voicesorcery.balance.BalanceDefaults;
import dev.voicesorcery.balance.CostModel;
import dev.voicesorcery.balance.PreviewMetrics;
import dev.voicesorcery.balance.SpellPower;
import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.blueprint.SpellSignature;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.network.AdvancedForgePreviewS2C;
import dev.voicesorcery.program.ProgramCanonicalizer;
import dev.voicesorcery.program.SpellDocument;
import dev.voicesorcery.program.SpellProgram;
import dev.voicesorcery.program.SpellProgramCodec;
import dev.voicesorcery.program.SpellShareCode;
import dev.voicesorcery.program.SpellWordUsage;
import dev.voicesorcery.program.compile.BudgetUsage;
import dev.voicesorcery.program.compile.CompileContext;
import dev.voicesorcery.program.compile.CompileResult;
import dev.voicesorcery.program.compile.CompiledSpell;
import dev.voicesorcery.program.compile.CostPlan;
import dev.voicesorcery.program.compile.ProficiencyRules;
import dev.voicesorcery.program.compile.ProgramCostRules;
import dev.voicesorcery.program.compile.ProgramPreview;
import dev.voicesorcery.program.compile.ShoutProfile;
import dev.voicesorcery.program.compile.ShoutRules;
import dev.voicesorcery.program.compile.SpellCompiler;
import dev.voicesorcery.program.validate.ProgramError;
import dev.voicesorcery.program.validate.ProgramValidator;
import dev.voicesorcery.progression.ProficiencyProfile;
import dev.voicesorcery.progression.ProficiencyService;
import dev.voicesorcery.progression.ProgressionService;
import dev.voicesorcery.progression.TrialService;
import dev.voicesorcery.spell.CastSource;
import dev.voicesorcery.spell.CastTuning;

import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

/**
 * Pure Advanced Forge preview evaluator. Accepts an already-resolved snapshot
 * of the draft document, player knowledge/proficiency, held tier and costs, and
 * produces the exact structured preview payload used by the server handler and
 * later authoring flows.
 */
public final class AdvancedPreviewEvaluator {
	private AdvancedPreviewEvaluator() {
	}

	public record Input(
			int requestId,
			String rawDocument,
			WandTier heldTier,
			Set<Identifier> knownWords,
			Set<String> knownSignatures,
			@Nullable ProficiencyProfile profile,
			@Nullable ServerConfig serverConfig,
			boolean sessionValid,
			boolean progressBlocked,
			boolean firstAttunementComplete,
			String nameError,
			int paperHave,
			int aetherHave,
			@Nullable Double casterMaxHealth,
			@Nullable Double availableHealth
	) {
		public Input {
			rawDocument = rawDocument == null ? "" : rawDocument.trim();
			heldTier = heldTier == null ? WandTier.APPRENTICE : heldTier;
			knownWords = knownWords == null ? Set.of() : Set.copyOf(knownWords);
			knownSignatures = knownSignatures == null ? Set.of() : Set.copyOf(knownSignatures);
			serverConfig = serverConfig == null ? new ServerConfig() : serverConfig;
			if (profile == null) {
				profile = ProficiencyService.profile(heldTier, 0, 0, serverConfig);
			}
			nameError = nameError == null ? "" : nameError;
			paperHave = Math.max(0, paperHave);
			aetherHave = Math.max(0, aetherHave);
		}
	}

	public static AdvancedForgePreviewS2C evaluate(Input input) {
		if (input == null) {
			return AdvancedForgePreviewS2C.invalid(0, "invalid_request", "missing request");
		}
		int requestId = input.requestId();
		ServerConfig serverConfig = input.serverConfig();
		BalanceDefaults balance = serverConfig.toBalanceDefaults();
		WandTier heldTier = input.heldTier();
		Set<Identifier> knownWords = input.knownWords();
		ProficiencyProfile profile = input.profile();
		boolean tierOk = heldTier == WandTier.ADEPT || heldTier == WandTier.MASTERS;
		boolean sessionValid = input.sessionValid();
		List<AdvancedForgePreviewS2C.PreviewError> errors = new ArrayList<>();
		if (!sessionValid) {
			errors.add(new AdvancedForgePreviewS2C.PreviewError("table_unbound", "table session invalid",
					"voicesorcery.cast.reject.rejected"));
		}
		if (input.progressBlocked()) {
			errors.add(new AdvancedForgePreviewS2C.PreviewError("progress_unavailable", "",
					"voicesorcery.cast.reject.progress_unavailable"));
		} else if (!input.firstAttunementComplete()) {
			errors.add(new AdvancedForgePreviewS2C.PreviewError("not_attuned", "", "voicesorcery.table.not_attuned"));
		}
		if (!tierOk) {
			errors.add(new AdvancedForgePreviewS2C.PreviewError("adept_required", "held tier=" + heldTier.id(),
					"voicesorcery.table.reason.adept_required"));
		}
		String raw = input.rawDocument();
		SpellProgram program;
		String canonicalJson;
		String signature;
		boolean documentOk = true;
		try {
			if (SpellShareCode.looksLikeShareCode(raw)) {
				program = SpellShareCode.decode(raw, serverConfig.caps.maxGraphDocumentChars);
				canonicalJson = SpellProgramCodec.encodeCanonical(program);
				signature = SpellSignature.of((SpellDocument) program);
			} else {
				if (raw.length() > serverConfig.caps.maxGraphDocumentChars) {
					throw new IllegalArgumentException("document exceeds maxGraphDocumentChars");
				}
				SpellProgram decoded = SpellProgramCodec.decode(raw);
				program = decoded;
				try {
					program = ProgramCanonicalizer.canonicalize(decoded);
					canonicalJson = SpellProgramCodec.encodeCanonical(program);
					signature = SpellSignature.of((SpellDocument) program);
				} catch (RuntimeException canonicalFailure) {
					// Leave the decoded draft for ProgramValidator so invalid topology
					// (orphans, cycles, multiple parents) reports structured errors.
					canonicalJson = "";
					signature = "";
				}
			}
		} catch (RuntimeException exception) {
			documentOk = false;
			program = null;
			canonicalJson = "";
			signature = "";
			errors.add(new AdvancedForgePreviewS2C.PreviewError("invalid_program", exception.getMessage(),
					ProgramError.MALFORMED_PARAMETER.translationKey()));
		}
		List<String> missingWords = SpellWordUsage.missingWordIds(program, knownWords);
		String nameError = input.nameError();
		int paperHave = input.paperHave();
		int aetherHave = input.aetherHave();
		int paperCost = 0;
		int inscriptionAether = 0;
		boolean knownSignature = false;
		if (documentOk) {
			knownSignature = input.knownSignatures().contains(signature);
			paperCost = knownSignature ? ProgressionService.REINSCRIPTION_PAPER
					: ProgressionService.FIRST_INSCRIPTION_PAPER;
			inscriptionAether = knownSignature ? 0 : ProgressionService.FIRST_INSCRIPTION_AETHER;
			CostPlan costPlan = null;
			BudgetUsage usage = null;
			String requiredTier = "";
			try {
				costPlan = ProgramCostRules.plan(program.nodes(), balance, serverConfig);
				usage = ProficiencyRules.compute(program, costPlan, serverConfig, profile);
				requiredTier = ProgressionService.requiredTier(program, costPlan, serverConfig);
			} catch (RuntimeException invalidGraph) {
				// Invalid/unknown words fail during pricing; validator below reports the
				// structured error codes while preview fields stay safely zeroed.
			}
			if (usage == null) {
				usage = new BudgetUsage(0, profile.complexityBudget(), 0, profile.powerBudget(),
						profile.powerBudget(), 0, 0, true, true, Map.of());
			}
			ProgramValidator.ValidationContext validationContext = new ProgramValidator.ValidationContext(
					balance, serverConfig, input.casterMaxHealth(), input.availableHealth())
					.withBudget(profile, knownWords);
			CompileResult compiledResult = SpellCompiler.compile(program,
					new CompileContext(balance, serverConfig, validationContext));
			boolean ownershipOk = true;
			boolean complexityOk = usage.withinComplexity();
			boolean powerOk = usage.withinPower();
			boolean budgetWithin = usage.withinBudget();
			if (!compiledResult.success()) {
				for (var error : compiledResult.errors()) {
					errors.add(new AdvancedForgePreviewS2C.PreviewError(error.code().code(), error.detail(),
							error.code().translationKey()));
					if (error.code() == ProgramError.WORD_NOT_KNOWN) {
						ownershipOk = false;
					}
					if (error.code() == ProgramError.COMPLEXITY_BUDGET_EXCEEDED) {
						complexityOk = false;
						budgetWithin = false;
					}
					if (error.code() == ProgramError.POWER_BUDGET_EXCEEDED) {
						powerOk = false;
						budgetWithin = false;
					}
				}
			}
			boolean tierRankOk = !WandTier.MASTERS.id().equals(requiredTier) || heldTier == WandTier.MASTERS;
			if (!tierRankOk) {
				errors.add(new AdvancedForgePreviewS2C.PreviewError("masters_required",
						"requiredTier=" + requiredTier, "voicesorcery.table.reason.masters_required"));
			}
			CompiledSpell compiled = compiledResult.compiled();
			boolean weightOk = true;
			int weight = costPlan == null ? 0 : costPlan.weight();
			if (compiled != null) {
				weight = compiled.costPlan().weight();
				weightOk = weight <= balance.caps(heldTier).weightCap();
				if (!weightOk) {
					errors.add(new AdvancedForgePreviewS2C.PreviewError("weight_cap",
							"weight=" + weight + ",cap=" + balance.caps(heldTier).weightCap(),
							"voicesorcery.cast.reject.weight_cap"));
				}
			}
			boolean affordable = paperHave >= paperCost && aetherHave >= inscriptionAether;
			if (!affordable) {
				if (paperHave < paperCost) {
					errors.add(new AdvancedForgePreviewS2C.PreviewError("insufficient_materials", "paper",
							"voicesorcery.table.reason.insufficient_materials"));
				} else if (aetherHave < inscriptionAether) {
					errors.add(new AdvancedForgePreviewS2C.PreviewError("insufficient_aether", "",
							"voicesorcery.cast.reject.insufficient_aether"));
				}
			}
			boolean canInscribe = compiledResult.success() && weightOk && ownershipOk && complexityOk
					&& powerOk && tierRankOk && tierOk && sessionValid && nameError.isEmpty() && affordable
					&& !input.progressBlocked() && input.firstAttunementComplete();
			if (compiled != null && compiledResult.success() && tierOk) {
				CostModel.Preview stats = new CostModel(balance).preview(compiled, serverConfig);
				CostModel.Preview voiceStats = CastTuning.effective(stats, CastSource.VOICE,
						serverConfig.voice.bonusEnabled, serverConfig.voice.channelMultiplier,
						serverConfig.voice.cooldownMultiplier);
				ProgramPreview preview = ProgramPreview.compute(compiled, serverConfig, heldTier, profile);
				PreviewMetrics metrics = PreviewMetrics.compute(compiled, serverConfig, heldTier);
				SpellPower power = SpellPower.of(compiled, heldTier, balance);
				ShoutProfile shout = ShoutRules.profile(compiled, serverConfig, heldTier);
				List<String> trials = TrialService.selectTrials(new java.util.UUID(0L, 0L), program).stream()
						.map(Identifier::toString).toList();
				String effectSummary = stats.effectSummary();
				String controlNote = metrics.maxTargets() > 1
						? "targets=" + metrics.maxTargets() + ", area="
								+ String.format(java.util.Locale.ROOT, "%.1f", metrics.areaBlocks())
						: "area=" + String.format(java.util.Locale.ROOT, "%.1f", metrics.areaBlocks());
				return new AdvancedForgePreviewS2C(requestId, true, errors, nameError,
						canonicalJson, ProgressionService.safeShareCode(program), signature, weight,
						stats.aetherCost(), stats.channelTicks(), stats.cooldownTicks(), preview.chargeTicks(),
						preview.totalDurationTicks(), compiled.costPlan().healthToll(), metrics.maxTargets(),
						metrics.areaBlocks(), metrics.expectedTotalDamage(), effectSummary, controlNote,
						usage.complexityUsed(), usage.complexityLimit(), usage.powerUsed(), usage.powerLimit(),
						usage.basePowerLimit(), usage.chargeAllowance(), usage.tollAllowance(), budgetWithin,
						knownSignature, paperCost, inscriptionAether, paperHave, aetherHave, affordable,
						canInscribe, sessionValid, ownershipOk, tierOk, complexityOk, powerOk, requiredTier,
						power.tier().id(), power.damage(), power.control(), power.focusPoints(),
						shout.supported(), shout.reason(), shout.shoutAetherCost(), shout.shoutCooldownTicks(),
						shout.shoutChannelTicks(), shout.shoutAreaBlocks(), shout.shoutExpectedDamage(),
						trials, voiceStats.channelTicks(), voiceStats.cooldownTicks(), raw,
						heldTier.id(), missingWords);
			}
			return new AdvancedForgePreviewS2C(requestId, false, errors, nameError,
					canonicalJson, "", signature, weight, 0, 0, 0, 0, 0, 0.0, 0, 0.0, 0.0,
					"", "", usage.complexityUsed(), usage.complexityLimit(), usage.powerUsed(),
					usage.powerLimit(), usage.basePowerLimit(), usage.chargeAllowance(), usage.tollAllowance(),
					budgetWithin, false, paperCost, inscriptionAether, paperHave, aetherHave, affordable,
					false, sessionValid, ownershipOk, tierOk, complexityOk, powerOk, requiredTier,
					"", 0.0, 0.0, 0, false, "", 0, 0, 0, 0.0, 0.0, List.of(), 0, 0, raw,
					heldTier.id(), missingWords);
		}
		return new AdvancedForgePreviewS2C(requestId, false, errors, nameError, "", "", "", 0, 0, 0, 0,
				0, 0, 0.0, 0, 0.0, 0.0, "", "", 0, 0, 0, 0, 0, 0, 0, false, false, 0, 0, paperHave,
				aetherHave, false, false, sessionValid, true, tierOk, true, true, "", "", 0.0, 0.0, 0,
				false, "", 0, 0, 0, 0.0, 0.0, List.of(), 0, 0, raw, heldTier.id(), missingWords);
	}
}
