package dev.voicesorcery.table;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.balance.BalanceDefaults;
import dev.voicesorcery.balance.CostModel;
import dev.voicesorcery.balance.PreviewMetrics;
import dev.voicesorcery.balance.SpellPower;
import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.blueprint.BlueprintValidator;
import dev.voicesorcery.blueprint.SpellDocumentCodec;
import dev.voicesorcery.blueprint.SpellSignature;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.program.compile.CompileContext;
import dev.voicesorcery.program.ProgramCanonicalizer;
import dev.voicesorcery.program.SpellDocument;
import dev.voicesorcery.program.SpellProgram;
import dev.voicesorcery.program.SpellProgramCodec;
import dev.voicesorcery.program.SpellShareCode;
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
import dev.voicesorcery.network.AdvancedForgeConfirmC2S;
import dev.voicesorcery.network.AdvancedForgeDraftC2S;
import dev.voicesorcery.network.AdvancedForgePreviewS2C;
import dev.voicesorcery.network.ForgeConfirmC2S;
import dev.voicesorcery.network.ForgeDraftC2S;
import dev.voicesorcery.network.ForgePreviewS2C;
import dev.voicesorcery.network.PageActionC2S;
import dev.voicesorcery.network.ResearchC2S;
import dev.voicesorcery.network.TableSyncS2C;
import dev.voicesorcery.progression.CodexEntry;
import dev.voicesorcery.progression.GrimoirePage;
import dev.voicesorcery.progression.MutationService;
import dev.voicesorcery.progression.PlayerProgress;
import dev.voicesorcery.progression.ProgressionService;
import dev.voicesorcery.progression.TrialService;
import dev.voicesorcery.registry.ModBlocks;
import dev.voicesorcery.registry.ModItems;
import dev.voicesorcery.research.ItemCost;
import dev.voicesorcery.research.ResearchRecipe;
import dev.voicesorcery.research.ResearchService;
import dev.voicesorcery.spell.CastSource;
import dev.voicesorcery.spell.CastTuning;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

/**
 * Server-side Arcane Table request validation and payload building. Every
 * request re-checks the bound table session and then delegates to the Phase 4
 * services, which re-validate ownership, costs, caps and materials before any
 * mutation. Intermediate previews/syncs are convenience; the server never
 * trusts a client value.
 */
public final class TableRequestHandler {
	private TableRequestHandler() {
	}

	public static void register() {
		TableSessionManager.registerEvents();
	}

	/** Called by the Arcane Table block on use. Binds the session and opens the UI. */
	public static @Nullable TableSyncS2C open(ServerPlayer player, BlockPos pos) {
		if (player == null || pos == null || player.level() == null) {
			return null;
		}
		if (!player.level().getBlockState(pos).is(ModBlocks.ARCANE_TABLE)) {
			return null;
		}
		TableSessionManager.bind(player, pos);
		PlayerProgress progress = ProgressionService.progress(player);
		TableSyncS2C.ActionResult result;
		if (progress.isBlocked()) {
			result = new TableSyncS2C.ActionResult("open", false, "progress_unavailable", "", "", "", false);
		} else if (!progress.firstAttunementComplete()) {
			ProgressionService.Result attune = ProgressionService.firstAttune(player);
			result = new TableSyncS2C.ActionResult(
					"first_attune",
					attune.success(),
					attune.reason(),
					attune.detail() == null ? "" : attune.detail(),
					"",
					"",
					false
			);
		} else {
			result = new TableSyncS2C.ActionResult("open", true, "opened", "", "", "", false);
		}
		TableSyncS2C sync = buildSync(player, progress, result);
		send(player, sync);
		return sync;
	}

	public static ForgePreviewS2C handleForgeDraft(ServerPlayer player, ForgeDraftC2S payload) {
		ForgePreviewS2C preview;
		try {
			preview = buildPreview(player, payload);
		} catch (RuntimeException exception) {
			VoiceSorcery.LOGGER.debug("Forge preview failed for {}: {}", player == null ? "null" : player.getUUID(),
					exception.getMessage());
			preview = new ForgePreviewS2C(
					payload == null ? 0 : payload.requestId(),
					false,
					List.of(new ForgePreviewS2C.PreviewError("invalid_blueprint", "preview error")),
					"",
					"",
					false,
					0,
					0,
					0,
					0,
					"",
					0,
					0,
					0,
					0,
					false,
					false,
					0,
					0,
					"",
					0.0,
					0.0,
					0,
					0,
					0.0,
					0.0
			);
		}
		if (player != null) {
			send(player, preview);
		}
		return preview;
	}

	private static ForgePreviewS2C buildPreview(ServerPlayer player, ForgeDraftC2S payload) {
		int requestId = payload == null ? 0 : payload.requestId();
		Blueprint draft = payload == null ? null : payload.draft();
		String rawName = payload == null ? "" : payload.name();
		if (player == null || draft == null) {
			return new ForgePreviewS2C(requestId, false,
					List.of(new ForgePreviewS2C.PreviewError("invalid_blueprint", "missing draft")),
					"", "", false, 0, 0, 0, 0, "", 0, 0, 0, 0, false, false, 0, 0,
					"", 0.0, 0.0, 0, 0, 0.0, 0.0);
		}
		PlayerProgress progress = ProgressionService.progress(player);
		ServerConfigView config = configFor(player, progress);
		List<ForgePreviewS2C.PreviewError> errors = new ArrayList<>();

		boolean sessionValid = TableSessionManager.isBound(player);
		if (!sessionValid) {
			errors.add(new ForgePreviewS2C.PreviewError("table_unbound", "table session invalid"));
		}
		if (progress.isBlocked()) {
			errors.add(new ForgePreviewS2C.PreviewError("progress_unavailable", ""));
		} else if (!progress.firstAttunementComplete()) {
			errors.add(new ForgePreviewS2C.PreviewError("not_attuned", ""));
		}
		if (draft.mutation() != null) {
			errors.add(new ForgePreviewS2C.PreviewError("mutation_not_allowed", ""));
		}
		BlueprintValidator.Result validation = new BlueprintValidator(config.balance(), config.maxModifiers()).validate(
				draft,
				BlueprintValidator.ValidationContext.forPlayer(progress.knownWords(), config.capsTier())
		);
		for (BlueprintValidator.Error error : validation.errors()) {
			errors.add(new ForgePreviewS2C.PreviewError(error.code(), error.detail() == null ? "" : error.detail()));
		}

		String name = ProgressionService.sanitizeName(rawName);
		String nameError = ProgressionService.validateName(progress, name, null);
		if (nameError == null) {
			nameError = "";
		}

		boolean blueprintOk = validation.valid() && draft.mutation() == null;
		boolean previewAvailable = blueprintOk;
		if (!previewAvailable) {
			return new ForgePreviewS2C(requestId, false, errors, nameError, "", false,
					0, 0, 0, 0, "", 0, 0,
					ProgressionService.countItem(player, Items.PAPER), progress.aether(), false, false, 0, 0,
					"", 0.0, 0.0, 0, 0, 0.0, 0.0);
		}

		Blueprint canonical = validation.canonical();
		CompiledSpell compiled = SpellCompiler.compile(canonical,
				new CompileContext(config.balance(), VoiceSorcery.serverConfig(), null)).orThrow();
		String signature = compiled.sourceSignature();
		boolean knownSignature = progress.codexEntry(signature) != null;
		CostModel.Preview stats = new CostModel(config.balance()).preview(compiled);
		CostModel.Preview voiceStats = CastTuning.effective(
				stats,
				CastSource.VOICE,
				config.voice().bonusEnabled,
				config.voice().channelMultiplier,
				config.voice().cooldownMultiplier
		);
		int paperHave = ProgressionService.countItem(player, Items.PAPER);
		int aetherHave = progress.aether();
		int paperCost = knownSignature ? ProgressionService.REINSCRIPTION_PAPER : ProgressionService.FIRST_INSCRIPTION_PAPER;
		int inscriptionAether = knownSignature ? 0 : ProgressionService.FIRST_INSCRIPTION_AETHER;
		boolean affordable = paperHave >= paperCost && aetherHave >= inscriptionAether;
		if (!affordable) {
			if (paperHave < paperCost) {
				errors.add(new ForgePreviewS2C.PreviewError("insufficient_materials", "paper"));
			} else if (aetherHave < inscriptionAether) {
				errors.add(new ForgePreviewS2C.PreviewError("insufficient_aether", ""));
			}
		}
		boolean canInscribe = blueprintOk
				&& nameError.isEmpty()
				&& affordable
				&& sessionValid
				&& !progress.isBlocked()
				&& progress.firstAttunementComplete();
		SpellPower power = SpellPower.of(compiled, config.capsTier(), config.balance());
		ServerConfig serverConfig = VoiceSorcery.serverConfig();
		PreviewMetrics metrics = PreviewMetrics.compute(compiled, serverConfig, config.capsTier());
		ProficiencyProfile profile = ProficiencyService.profile(player, config.capsTier(), progress, serverConfig);
		ProgramPreview programPreview = ProgramPreview.compute(compiled, serverConfig, config.capsTier(), profile);
		BudgetUsage budget = programPreview.proficiencyBudget();
		ShoutProfile shout = ShoutRules.profile(compiled, serverConfig, config.capsTier());
		return new ForgePreviewS2C(
				requestId,
				previewAvailable,
				errors,
				nameError,
				signature,
				knownSignature,
				stats.weight(),
				stats.aetherCost(),
				stats.channelTicks(),
				stats.cooldownTicks(),
				stats.effectSummary(),
				paperCost,
				inscriptionAether,
				paperHave,
				aetherHave,
				affordable,
				canInscribe,
				voiceStats.channelTicks(),
				voiceStats.cooldownTicks(),
				power.tier().id(),
				power.damage(),
				power.control(),
				power.focusPoints(),
				metrics.maxTargets(),
				metrics.areaBlocks(),
				metrics.expectedTotalDamage(),
				programPreview.chargeTicks(),
				programPreview.totalDurationTicks(),
				budget == null ? 0 : budget.complexityUsed(),
				budget == null ? 0 : budget.complexityLimit(),
				budget == null ? 0 : budget.powerUsed(),
				budget == null ? 0 : budget.powerLimit(),
				budget == null || budget.withinBudget(),
				shout.supported(),
				shout.reason(),
				shout.shoutAetherCost(),
				shout.shoutCooldownTicks(),
				shout.shoutChannelTicks(),
				shout.shoutAreaBlocks(),
				shout.shoutExpectedDamage()
		);
	}

	public static TableSyncS2C handleForgeConfirm(ServerPlayer player, ForgeConfirmC2S payload) {
		String action = payload != null && payload.mode() == ForgeConfirmC2S.Mode.REINSCRIBE ? "reinscribe" : "forge";
		if (player == null) {
			return null;
		}
		PlayerProgress progress = ProgressionService.progress(player);
		TableSyncS2C.ActionResult result;
		if (!TableSessionManager.isBound(player)) {
			result = new TableSyncS2C.ActionResult(action, false, "table_unbound", "", "", "", false);
		} else if (payload == null || payload.mode() == null) {
			result = new TableSyncS2C.ActionResult(action, false, "invalid_request", "", "", "", false);
		} else if (payload.mode() == ForgeConfirmC2S.Mode.REINSCRIBE) {
			ProgressionService.Result serviceResult = ProgressionService.reinscribe(player, payload.signature(), payload.name());
			result = toActionResult(action, serviceResult);
		} else {
			ProgressionService.Result serviceResult = ProgressionService.forge(player, payload.draft(), payload.name());
			result = toActionResult(action, serviceResult);
		}
		TableSyncS2C sync = buildSync(player, progress, result);
		send(player, sync);
		return sync;
	}

	public static AdvancedForgePreviewS2C handleAdvancedForgeDraft(ServerPlayer player,
			AdvancedForgeDraftC2S payload) {
		AdvancedForgePreviewS2C preview;
		try {
			preview = buildAdvancedPreview(player, payload);
		} catch (RuntimeException exception) {
			VoiceSorcery.LOGGER.debug("Advanced forge preview failed for {}: {}",
					player == null ? "null" : player.getUUID(), exception.getMessage());
			preview = AdvancedForgePreviewS2C.invalid(payload == null ? 0 : payload.requestId(),
					"invalid_program", exception.getMessage());
		}
		if (player != null) {
			send(player, preview);
		}
		return preview;
	}

	private static AdvancedForgePreviewS2C buildAdvancedPreview(ServerPlayer player, AdvancedForgeDraftC2S payload) {
		int requestId = payload == null ? 0 : payload.requestId();
		if (player == null || payload == null) {
			return AdvancedForgePreviewS2C.invalid(requestId, "invalid_request", "missing request");
		}
		ServerConfig serverConfig = VoiceSorcery.serverConfig();
		BalanceDefaults balance = serverConfig.toBalanceDefaults();
		PlayerProgress progress = ProgressionService.progress(player);
		WandTier heldTier = ModItems.tierOf(player.getMainHandItem()).orElse(WandTier.APPRENTICE);
		boolean tierOk = heldTier == WandTier.ADEPT || heldTier == WandTier.MASTERS;
		boolean sessionValid = TableSessionManager.isBound(player);
		List<AdvancedForgePreviewS2C.PreviewError> errors = new ArrayList<>();
		if (!sessionValid) {
			errors.add(new AdvancedForgePreviewS2C.PreviewError("table_unbound", "table session invalid",
					"voicesorcery.cast.reject.rejected"));
		}
		if (progress.isBlocked()) {
			errors.add(new AdvancedForgePreviewS2C.PreviewError("progress_unavailable", "",
					"voicesorcery.cast.reject.progress_unavailable"));
		} else if (!progress.firstAttunementComplete()) {
			errors.add(new AdvancedForgePreviewS2C.PreviewError("not_attuned", "", "voicesorcery.table.not_attuned"));
		}
		if (!tierOk) {
			errors.add(new AdvancedForgePreviewS2C.PreviewError("adept_required", "held tier=" + heldTier.id(),
					"voicesorcery.table.reason.not_adept"));
		}
		String raw = payload.documentJson() == null ? "" : payload.documentJson().trim();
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
		String name = ProgressionService.sanitizeName(payload.name());
		String nameError = progress.isBlocked() ? "" : ProgressionService.validateName(progress, name, null);
		if (nameError == null) {
			nameError = "";
		}
		int paperHave = ProgressionService.countItem(player, Items.PAPER);
		int aetherHave = progress.aether();
		int paperCost = 0;
		int inscriptionAether = 0;
		boolean knownSignature = false;
		if (documentOk) {
			knownSignature = progress.codexEntry(signature) != null;
			paperCost = knownSignature ? ProgressionService.REINSCRIPTION_PAPER
					: ProgressionService.FIRST_INSCRIPTION_PAPER;
			inscriptionAether = knownSignature ? 0 : ProgressionService.FIRST_INSCRIPTION_AETHER;
			ProficiencyProfile profile = ProficiencyService.profile(player, heldTier, progress, serverConfig);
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
					balance, serverConfig, (double) player.getMaxHealth(), (double) player.getHealth())
					.withBudget(profile, progress.knownWords());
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
						"requiredTier=" + requiredTier, "voicesorcery.table.reason.not_adept"));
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
				} else {
					errors.add(new AdvancedForgePreviewS2C.PreviewError("insufficient_aether", "",
							"voicesorcery.cast.reject.insufficient_aether"));
				}
			}
			boolean canInscribe = compiledResult.success() && weightOk && ownershipOk && complexityOk
					&& powerOk && tierRankOk && tierOk && sessionValid && nameError.isEmpty() && affordable
					&& !progress.isBlocked() && progress.firstAttunementComplete();
			if (compiled != null && compiledResult.success() && tierOk) {
				CostModel.Preview stats = new CostModel(balance).preview(compiled);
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
						? "targets=" + metrics.maxTargets() + ", area=" + String.format(java.util.Locale.ROOT, "%.1f", metrics.areaBlocks())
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
						trials, voiceStats.channelTicks(), voiceStats.cooldownTicks(), raw);
			}
			return new AdvancedForgePreviewS2C(requestId, false, errors, nameError,
					canonicalJson, "", signature, weight, 0, 0, 0, 0, 0, 0.0, 0, 0.0, 0.0,
					"", "", usage.complexityUsed(), usage.complexityLimit(), usage.powerUsed(),
					usage.powerLimit(), usage.basePowerLimit(), usage.chargeAllowance(), usage.tollAllowance(),
					budgetWithin, false, paperCost, inscriptionAether, paperHave, aetherHave, affordable,
					false, sessionValid, ownershipOk, tierOk, complexityOk, powerOk, requiredTier,
					"", 0.0, 0.0, 0, false, "", 0, 0, 0, 0.0, 0.0, List.of(), 0, 0, raw);
		}
		return new AdvancedForgePreviewS2C(requestId, false, errors, nameError, "", "", "", 0, 0, 0, 0,
				0, 0, 0.0, 0, 0.0, 0.0, "", "", 0, 0, 0, 0, 0, 0, 0, false, false, 0, 0, paperHave,
				aetherHave, false, false, sessionValid, true, tierOk, true, true, "", "", 0.0, 0.0, 0,
				false, "", 0, 0, 0, 0.0, 0.0, List.of(), 0, 0, raw);
	}

	public static TableSyncS2C handleAdvancedForgeConfirm(ServerPlayer player, AdvancedForgeConfirmC2S payload) {
		if (player == null) {
			return null;
		}
		PlayerProgress progress = ProgressionService.progress(player);
		TableSyncS2C.ActionResult result;
		if (!TableSessionManager.isBound(player)) {
			result = new TableSyncS2C.ActionResult("advanced_forge", false, "table_unbound", "", "", "", false);
		} else if (payload == null) {
			result = new TableSyncS2C.ActionResult("advanced_forge", false, "invalid_request", "", "", "", false);
		} else {
			ProgressionService.Result serviceResult = ProgressionService.inscribeProgram(
					player, payload.name(), payload.canonicalJson(), payload.signature());
			String action = serviceResult.success()
					? ("reinscribed".equals(serviceResult.reason()) ? "reinscribe" : "forge")
					: "advanced_forge";
			result = toActionResult(action, serviceResult);
		}
		TableSyncS2C sync = buildSync(player, progress, result);
		send(player, sync);
		return sync;
	}

	public static TableSyncS2C handlePageAction(ServerPlayer player, PageActionC2S payload) {
		String action = actionName(payload == null ? null : payload.action());
		if (player == null) {
			return null;
		}
		PlayerProgress progress = ProgressionService.progress(player);
		TableSyncS2C.ActionResult result;
		if (payload == null || payload.action() == null) {
			result = new TableSyncS2C.ActionResult(action, false, "unknown_action", "", "", "", false);
		} else if (!TableSessionManager.isBound(player)) {
			result = new TableSyncS2C.ActionResult(action, false, "table_unbound", "", "", "", false);
		} else {
			result = switch (payload.action()) {
				case FIRST_ATTUNE -> toActionResult(action, ProgressionService.firstAttune(player));
				case ATTUNE -> toActionResult(action,
						ProgressionService.attunePage(player, payload.pageId(), true));
				case DETACH -> toActionResult(action,
						ProgressionService.attunePage(player, payload.pageId(), false));
				case DELETE -> toActionResult(action, ProgressionService.deletePage(player, payload.pageId()));
				case RENAME -> toActionResult(action,
						ProgressionService.renamePage(player, payload.pageId(), payload.name()));
				case FORGET_CODEX -> toActionResult(action,
						ProgressionService.forgetCodexEntry(player, payload.signature(), payload.confirmed()));
				case CHOOSE_MUTATION -> mutationResult(player, payload, action);
			};
		}
		TableSyncS2C sync = buildSync(player, progress, result);
		send(player, sync);
		return sync;
	}

	private static TableSyncS2C.ActionResult mutationResult(ServerPlayer player, PageActionC2S payload, String action) {
		Identifier mutationId = parseIdentifier(payload.mutationId());
		MutationService.Result result = MutationService.choose(player, payload.pageId(), mutationId);
		String pageId = payload.pageId() == null ? "" : payload.pageId().toString();
		String pageName = "";
		if (result.page() != null) {
			pageId = result.page().id().toString();
			pageName = result.page().displayName();
		}
		return new TableSyncS2C.ActionResult(
				action,
				result.success(),
				result.reason() == null ? "" : result.reason(),
				"",
				pageId,
				pageName,
				result.adeptRequired()
		);
	}

	public static TableSyncS2C handleResearch(ServerPlayer player, ResearchC2S payload) {
		if (player == null) {
			return null;
		}
		PlayerProgress progress = ProgressionService.progress(player);
		TableSyncS2C.ActionResult result;
		if (!TableSessionManager.isBound(player)) {
			result = new TableSyncS2C.ActionResult("research", false, "table_unbound", "", "", "", false);
		} else if (payload == null) {
			result = new TableSyncS2C.ActionResult("research", false, "invalid_request", "", "", "", false);
		} else {
			Identifier wordId = parseIdentifier(payload.wordId());
			ProgressionService.Result serviceResult = ResearchService.research(player, wordId);
			result = toActionResult("research", serviceResult);
		}
		TableSyncS2C sync = buildSync(player, progress, result);
		send(player, sync);
		return sync;
	}

	public static TableSyncS2C handleUpgrade(ServerPlayer player) {
		return handleUpgrade(player, dev.voicesorcery.network.WandUpgradeC2S.Target.ADEPT);
	}

	public static TableSyncS2C handleUpgrade(ServerPlayer player,
			dev.voicesorcery.network.WandUpgradeC2S.Target target) {
		if (player == null) {
			return null;
		}
		dev.voicesorcery.network.WandUpgradeC2S.Target resolved = target == null
				? dev.voicesorcery.network.WandUpgradeC2S.Target.ADEPT : target;
		String action = resolved == dev.voicesorcery.network.WandUpgradeC2S.Target.MASTERS
				? "upgrade_masters" : "upgrade";
		PlayerProgress progress = ProgressionService.progress(player);
		TableSyncS2C.ActionResult result;
		if (!TableSessionManager.isBound(player)) {
			result = new TableSyncS2C.ActionResult(action, false, "table_unbound", "", "", "", false);
		} else {
			ProgressionService.Result serviceResult = resolved == dev.voicesorcery.network.WandUpgradeC2S.Target.MASTERS
					? ProgressionService.upgradeToMasters(player)
					: ProgressionService.upgradeToAdept(player);
			result = toActionResult(action, serviceResult);
		}
		TableSyncS2C sync = buildSync(player, progress, result);
		send(player, sync);
		return sync;
	}

	public static TableSyncS2C buildSync(ServerPlayer player, PlayerProgress progress, TableSyncS2C.ActionResult result) {
		ServerConfig serverConfig = VoiceSorcery.serverConfig();
		BalanceDefaults balance = serverConfig.toBalanceDefaults();
		ServerConfig.Voice voice = serverConfig.voice;
		WandTier heldTier = player == null ? null : ModItems.tierOf(player.getMainHandItem()).orElse(null);
		WandTier capsTier = heldTier == null ? WandTier.APPRENTICE : heldTier;
		WandTier.Caps caps = balance.caps(capsTier);
		CostModel model = new CostModel(balance);

		List<String> knownWords = new ArrayList<>();
		for (Identifier word : progress.knownWords()) {
			knownWords.add(word.toString());
		}

		List<TableSyncS2C.PageView> pages = new ArrayList<>();
		WandTier activeTier = capsTier;
		ProficiencyProfile profile = player == null ? ProficiencyService.profile(capsTier, 0, 0, serverConfig)
				: ProficiencyService.profile(player, capsTier, progress, serverConfig);
		for (GrimoirePage page : progress.pages().values()) {
			CostModel.Preview stats;
			CostModel.Preview voiceStats;
			List<TableSyncS2C.MutationOptionView> options = new ArrayList<>();
			List<String> trials = page.trials().stream().map(Identifier::toString).toList();
			List<String> completed = page.completedTrials().stream().map(Identifier::toString).toList();
			if (page.isLegacyBlueprint() && page.effectiveBlueprint() != null) {
				stats = safePreview(model, page.effectiveBlueprint());
				voiceStats = safeVoicePreview(stats, voice);
				if (page.blueprint().effect() != null && page.rank() == 0 && !page.isMutated()) {
					for (MutationService.Option option : MutationService.options(player, page)) {
						int delta = balance.mutationWeight(option.definition().id());
						options.add(new TableSyncS2C.MutationOptionView(
								option.definition().id().toString(),
								delta,
								option.weight(),
								option.fitsCurrentWand(),
								option.fitsAdeptWand()
						));
					}
				}
				ShoutProfile pageShout = shoutProfileFor(page.effectiveBlueprint(), serverConfig, capsTier);
				pages.add(new TableSyncS2C.PageView(
						page.id(), page.displayName(), page.blueprint(), page.effectiveBlueprint(),
						page.rank(), trials, completed,
						page.mutation() == null ? "" : page.mutation().toString(),
						page.forgeBiome() == null ? "" : page.forgeBiome().toString(),
						page.createdAt(), progress.isAttuned(page.id()),
						progress.isAttunedActive(page.id(), caps.attunedPages()),
						progress.attunedIndex(page.id()),
						stats.weight(), stats.aetherCost(), stats.channelTicks(), stats.cooldownTicks(),
						stats.effectSummary(), page.hasCompletedTrialRequirement(), options,
						voiceStats.channelTicks(), voiceStats.cooldownTicks(),
						pageShout.supported(), pageShout.reason(), pageShout.shoutAetherCost(),
						pageShout.shoutCooldownTicks(), pageShout.shoutChannelTicks(),
						pageShout.shoutAreaBlocks(), pageShout.shoutExpectedDamage(),
						false, "", "", 0, 0, 0, 0, 0, true, "", "", true));
			} else {
				GraphPageStats graph = graphPageStats(page, serverConfig, capsTier, profile);
				pages.add(new TableSyncS2C.PageView(
						page.id(), page.displayName(), null, null,
						page.rank(), trials, completed,
						page.mutation() == null ? "" : page.mutation().toString(),
						page.forgeBiome() == null ? "" : page.forgeBiome().toString(),
						page.createdAt(), progress.isAttuned(page.id()),
						progress.isAttunedActive(page.id(), caps.attunedPages()),
						progress.attunedIndex(page.id()),
						graph.weight(), graph.aetherCost(), graph.channelTicks(), graph.cooldownTicks(),
						graph.effectSummary(), page.hasCompletedTrialRequirement(), List.of(),
						graph.voiceChannelTicks(), graph.voiceCooldownTicks(),
						graph.shout().supported(), graph.shout().reason(), graph.shout().shoutAetherCost(),
						graph.shout().shoutCooldownTicks(), graph.shout().shoutChannelTicks(),
						graph.shout().shoutAreaBlocks(), graph.shout().shoutExpectedDamage(),
						true, SpellDocumentCodec.encode(page.source()),
						SpellDocumentCodec.encode(page.effectiveSource()), page.rulesVersion(),
						graph.complexityUsed(), graph.complexityLimit(), graph.powerUsed(), graph.powerLimit(),
						graph.budgetWithin(), graph.requiredTier(), graph.shareCode(), true));
			}
		}

		int paperHave = 0;
		if (player != null) {
			paperHave = ProgressionService.countItem(player, Items.PAPER);
		}
		List<TableSyncS2C.CodexView> codex = new ArrayList<>();
		for (CodexEntry entry : progress.codex().values()) {
			int pageCount = 0;
			boolean forgetBlocked = false;
			for (GrimoirePage page : progress.pages().values()) {
				boolean source = page.baseSignature().equals(entry.signature());
				if (source) {
					pageCount++;
				}
				if (source || page.signature().equals(entry.signature())) {
					forgetBlocked = true;
				}
			}
			String reinscribeError = "";
			if (entry.document() instanceof SpellProgram program) {
				GraphPageStats graph = graphEntryStats(program, serverConfig, activeTier, profile);
				if (progress.isBlocked()) {
					reinscribeError = "progress_unavailable";
				} else if (!progress.firstAttunementComplete()) {
					reinscribeError = "not_attuned";
				} else if (activeTier != WandTier.ADEPT && activeTier != WandTier.MASTERS) {
					reinscribeError = "adept_required";
				} else if (!graph.budgetWithin()) {
					reinscribeError = "budget_exceeded";
				} else if (paperHave < ProgressionService.REINSCRIPTION_PAPER) {
					reinscribeError = "insufficient_materials";
				}
				codex.add(new TableSyncS2C.CodexView(
						entry.signature(), null, entry.firstForgedAt(), entry.inscriptionCount(), pageCount,
						reinscribeError.isEmpty(), reinscribeError, !forgetBlocked && !progress.isBlocked(),
						graph.weight(), graph.aetherCost(), graph.channelTicks(), graph.cooldownTicks(),
						graph.effectSummary(), true, SpellDocumentCodec.encode(program), program.schema(),
						ProgressionService.safeShareCode(program)));
				continue;
			}
			Blueprint entryBlueprint = entry.blueprint();
			if (entryBlueprint == null) {
				continue;
			}
			CostModel.Preview stats = safePreview(model, entryBlueprint);
			BlueprintValidator.Result validation = new BlueprintValidator(balance, serverConfig.caps.maxModifiersPerBlueprint).validate(
					entryBlueprint,
					BlueprintValidator.ValidationContext.forPlayer(progress.knownWords(), activeTier)
			);
			if (progress.isBlocked()) {
				reinscribeError = "progress_unavailable";
			} else if (!progress.firstAttunementComplete()) {
				reinscribeError = "not_attuned";
			} else if (!validation.valid()) {
				reinscribeError = validation.errors().isEmpty()
						? "invalid_blueprint"
						: validation.errors().get(0).code();
			} else if (paperHave < ProgressionService.REINSCRIPTION_PAPER) {
				reinscribeError = "insufficient_materials";
			}
			boolean canReinscribe = reinscribeError.isEmpty();
			codex.add(new TableSyncS2C.CodexView(
					entry.signature(),
					entryBlueprint,
					entry.firstForgedAt(),
					entry.inscriptionCount(),
					pageCount,
					canReinscribe,
					reinscribeError,
					!forgetBlocked && !progress.isBlocked(),
					stats.weight(),
					stats.aetherCost(),
					stats.channelTicks(),
					stats.cooldownTicks(),
					stats.effectSummary(),
					false,
					SpellDocumentCodec.encode(entry.document()),
					1,
					""
			));
		}

		List<TableSyncS2C.ResearchView> research = new ArrayList<>();
		for (ResearchRecipe recipe : ResearchService.recipes()) {
			boolean known = progress.knowsWord(recipe.wordId());
			boolean parentKnown = progress.knowsWord(recipe.parentWordId());
			List<TableSyncS2C.MaterialView> materials = new ArrayList<>();
			boolean hasAllMaterials = true;
			for (ItemCost cost : recipe.materials()) {
				int have = player == null ? 0 : ProgressionService.countItem(player, cost.item());
				if (have < cost.count()) {
					hasAllMaterials = false;
				}
				materials.add(new TableSyncS2C.MaterialView(itemId(cost.item()), cost.count(), have));
			}
			boolean canResearch = !progress.isBlocked()
					&& progress.firstAttunementComplete()
					&& !known
					&& parentKnown
					&& progress.aether() >= recipe.aetherCost()
					&& hasAllMaterials;
			research.add(new TableSyncS2C.ResearchView(
					recipe.wordId().toString(),
					recipe.parentWordId().toString(),
					known,
					parentKnown,
					materials,
					recipe.aetherCost(),
					progress.aether(),
					canResearch
			));
		}

		boolean alreadyMasters = heldTier == WandTier.MASTERS;
		boolean alreadyAdept = heldTier == WandTier.ADEPT || alreadyMasters;
		boolean hasRankOne = progress.pages().values().stream().anyMatch(page -> page.rank() >= 1);
		boolean hasDeed = progress.pages().values().stream().anyMatch(GrimoirePage::hasCompletedTrialRequirement);
		List<TableSyncS2C.MaterialView> upgradeMaterials = new ArrayList<>();
		boolean upgradeMaterialsPresent = true;
		for (ItemCost cost : ProgressionService.adeptUpgradeCosts()) {
			int have = player == null ? 0 : ProgressionService.countItem(player, cost.item());
			if (have < cost.count()) {
				upgradeMaterialsPresent = false;
			}
			upgradeMaterials.add(new TableSyncS2C.MaterialView(itemId(cost.item()), cost.count(), have));
		}
		List<TableSyncS2C.MaterialView> mastersMaterials = new ArrayList<>();
		boolean mastersMaterialsPresent = true;
		for (ItemCost cost : ProgressionService.mastersUpgradeCosts()) {
			int have = player == null ? 0 : ProgressionService.countItem(player, cost.item());
			if (have < cost.count()) {
				mastersMaterialsPresent = false;
			}
			mastersMaterials.add(new TableSyncS2C.MaterialView(itemId(cost.item()), cost.count(), have));
		}
		boolean canUpgrade = !progress.isBlocked()
				&& heldTier != WandTier.ADEPT
				&& heldTier != WandTier.MASTERS
				&& hasRankOne
				&& upgradeMaterialsPresent;
		boolean canUpgradeMasters = !progress.isBlocked()
				&& heldTier == WandTier.ADEPT
				&& hasDeed
				&& mastersMaterialsPresent;
		TableSyncS2C.UpgradeView upgrade = new TableSyncS2C.UpgradeView(
				alreadyAdept,
				hasRankOne,
				upgradeMaterials,
				canUpgrade,
				alreadyMasters,
				hasDeed,
				mastersMaterials,
				canUpgradeMasters
		);

		return new TableSyncS2C(
				result,
				progress.isBlocked(),
				progress.firstAttunementComplete(),
				progress.cantripEnrolled(),
				progress.aether(),
				caps.maxAether(),
				heldTier == null ? "" : heldTier.id(),
				caps.weightCap(),
				caps.attunedPages(),
				caps.rankCap(),
				balance.minRangeLevel(),
				balance.maxRangeLevel(),
				balance.minSizeLevel(),
				balance.maxSizeLevel(),
				knownWords,
				pages,
				codex,
				research,
				upgrade
		);
	}

	private record ServerConfigView(BalanceDefaults balance, WandTier capsTier, ServerConfig.Voice voice, int maxModifiers) {
	}

	private record GraphPageStats(int weight, int aetherCost, int channelTicks, int cooldownTicks,
			int voiceChannelTicks, int voiceCooldownTicks, String effectSummary, ShoutProfile shout,
			int complexityUsed, int complexityLimit, int powerUsed, int powerLimit,
			boolean budgetWithin, String requiredTier, String shareCode) {
	}

	private static GraphPageStats graphPageStats(GrimoirePage page, ServerConfig serverConfig, WandTier tier,
			ProficiencyProfile profile) {
		if (page.effectiveSource() instanceof SpellProgram program) {
			return graphEntryStats(program, serverConfig, tier, profile);
		}
		return emptyGraphStats(serverConfig);
	}

	private static GraphPageStats graphEntryStats(SpellProgram program, ServerConfig serverConfig, WandTier tier,
			ProficiencyProfile profile) {
		try {
			CompileResultHolder holder = compileForDisplay(program, serverConfig);
			if (holder.compiled() == null) {
				return emptyGraphStats(serverConfig);
			}
			CompiledSpell compiled = holder.compiled();
			CostModel model = new CostModel(serverConfig.toBalanceDefaults());
			CostModel.Preview base = model.preview(compiled);
			CostModel.Preview voice = CastTuning.effective(base, CastSource.VOICE,
					serverConfig.voice.bonusEnabled, serverConfig.voice.channelMultiplier,
					serverConfig.voice.cooldownMultiplier);
			ProgramPreview preview = ProgramPreview.compute(compiled, serverConfig, tier, profile);
			BudgetUsage budget = preview.proficiencyBudget();
			ShoutProfile shout = ShoutRules.profile(compiled, serverConfig, tier);
			boolean within = budget == null || budget.withinBudget();
			String required = ProgressionService.requiredTier(program, compiled.costPlan(), serverConfig);
			if (compiled.costPlan().weight() > serverConfig.toBalanceDefaults().caps(WandTier.ADEPT).weightCap()) {
				required = WandTier.MASTERS.id();
			}
			String summary = "Graph spell: weight " + base.weight() + ", " + compiled.opCount()
					+ " compiled ops" + (compiled.costPlan().hasHealthToll()
							? ", health toll " + compiled.costPlan().healthToll() : "") + ".";
			return new GraphPageStats(base.weight(), base.aetherCost(), base.channelTicks(), base.cooldownTicks(),
					voice.channelTicks(), voice.cooldownTicks(), summary, shout,
					budget == null ? 0 : budget.complexityUsed(),
					budget == null ? profile.complexityBudget() : budget.complexityLimit(),
					budget == null ? 0 : budget.powerUsed(),
					budget == null ? profile.powerBudget() : budget.powerLimit(),
					within, required, ProgressionService.safeShareCode(program));
		} catch (RuntimeException exception) {
			return emptyGraphStats(serverConfig);
		}
	}

	private record CompileResultHolder(@Nullable CompiledSpell compiled, String errors) {
	}

	private static CompileResultHolder compileForDisplay(SpellProgram program, ServerConfig serverConfig) {
		var result = SpellCompiler.compile(program, new CompileContext(
				serverConfig.toBalanceDefaults(), serverConfig, null));
		return new CompileResultHolder(result.compiled(), result.errors().toString());
	}

	private static GraphPageStats emptyGraphStats(ServerConfig serverConfig) {
		ShoutProfile emptyShout = new ShoutProfile(false, "shout_unsupported", 0, 0, 0, 0, 0, 0,
				serverConfig.spells.shoutRadiusMultiplier, serverConfig.spells.shoutRangeMultiplier,
				serverConfig.spells.shoutConeAngleMultiplier, serverConfig.spells.shoutKnockbackMultiplier,
				0, 0.0, 0.0, 0, 0.0, 0.0);
		return new GraphPageStats(0, 0, 0, 0, 0, 0, "", emptyShout, 0, 0, 0, 0, false,
				WandTier.ADEPT.id(), "");
	}

	private static ShoutProfile shoutProfileFor(Blueprint blueprint, ServerConfig serverConfig, WandTier tier) {
		try {
			var compiled = SpellCompiler.compile(blueprint,
					new CompileContext(serverConfig.toBalanceDefaults(), serverConfig, null)).orThrow();
			return ShoutRules.profile(compiled, serverConfig, tier);
		} catch (RuntimeException exception) {
			return new ShoutProfile(false, "shout_unsupported", 0, 0, 0, 0, 0, 0,
					serverConfig.spells.shoutRadiusMultiplier, serverConfig.spells.shoutRangeMultiplier,
					serverConfig.spells.shoutConeAngleMultiplier, serverConfig.spells.shoutKnockbackMultiplier,
					0, 0.0, 0.0, 0, 0.0, 0.0);
		}
	}

	private static ServerConfigView configFor(ServerPlayer player, PlayerProgress progress) {
		ServerConfig serverConfig = VoiceSorcery.serverConfig();
		BalanceDefaults balance = serverConfig.toBalanceDefaults();
		WandTier tier = ModItems.tierOf(player.getMainHandItem()).orElse(WandTier.APPRENTICE);
		return new ServerConfigView(balance, tier, serverConfig.voice, serverConfig.caps.maxModifiersPerBlueprint);
	}

	private static TableSyncS2C.ActionResult toActionResult(String action, ProgressionService.Result result) {
		String pageId = "";
		String pageName = "";
		if (result != null && result.page() != null) {
			pageId = result.page().id().toString();
			pageName = result.page().displayName();
		}
		return new TableSyncS2C.ActionResult(
				action,
				result != null && result.success(),
				result == null || result.reason() == null ? "" : result.reason(),
				result == null || result.detail() == null ? "" : result.detail(),
				pageId,
				pageName,
				false
		);
	}

	private static String actionName(@Nullable PageActionC2S.Action action) {
		if (action == null) {
			return "unknown";
		}
		return switch (action) {
			case FIRST_ATTUNE -> "first_attune";
			case ATTUNE -> "attune";
			case DETACH -> "detach";
			case DELETE -> "delete";
			case RENAME -> "rename";
			case FORGET_CODEX -> "forget_codex";
			case CHOOSE_MUTATION -> "choose_mutation";
		};
	}

	private static @Nullable Identifier parseIdentifier(String raw) {
		if (raw == null || raw.isBlank()) {
			return null;
		}
		String value = raw.trim();
		try {
			if (value.contains(":")) {
				return Identifier.parse(value);
			}
			return Identifier.fromNamespaceAndPath(VoiceSorcery.MOD_ID, value);
		} catch (RuntimeException exception) {
			return null;
		}
	}

	private static String itemId(Item item) {
		Identifier id = BuiltInRegistries.ITEM.getKey(item);
		return id == null ? "" : id.toString();
	}

	private static CostModel.Preview safePreview(CostModel model, Blueprint blueprint) {
		try {
			return model.preview(blueprint);
		} catch (RuntimeException exception) {
			return new CostModel.Preview(0, 0, 0, 0, "");
		}
	}

	private static CostModel.Preview safeVoicePreview(CostModel.Preview base, ServerConfig.Voice voice) {
		if (base == null || base.channelTicks() <= 0 || base.cooldownTicks() <= 0) {
			return base == null ? new CostModel.Preview(0, 0, 0, 0, "") : base;
		}
		return CastTuning.effective(
				base,
				CastSource.VOICE,
				voice.bonusEnabled,
				voice.channelMultiplier,
				voice.cooldownMultiplier
		);
	}

	private static void send(ServerPlayer player, net.minecraft.network.protocol.common.custom.CustomPacketPayload payload) {
		try {
			ServerPlayNetworking.send(player, payload);
		} catch (RuntimeException exception) {
			VoiceSorcery.LOGGER.debug("Could not send table payload {} to {}: {}",
					payload.type().id(), player.getUUID(), exception.getMessage());
		}
	}

	/** Exposed for selftests that need the same session validation used by handlers. */
	public static boolean sessionValid(ServerPlayer player) {
		return TableSessionManager.isBound(player);
	}
}
