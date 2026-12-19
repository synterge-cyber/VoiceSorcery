package dev.voicesorcery.table;

import java.util.ArrayList;
import java.util.List;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.balance.BalanceDefaults;
import dev.voicesorcery.balance.CostModel;
import dev.voicesorcery.balance.PreviewMetrics;
import dev.voicesorcery.balance.SpellPower;
import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.blueprint.BlueprintValidator;
import dev.voicesorcery.blueprint.SpellSignature;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.program.compile.CompileContext;
import dev.voicesorcery.program.compile.BudgetUsage;
import dev.voicesorcery.program.compile.CompiledSpell;
import dev.voicesorcery.program.compile.ProgramPreview;
import dev.voicesorcery.program.compile.ShoutProfile;
import dev.voicesorcery.program.compile.ShoutRules;
import dev.voicesorcery.program.compile.SpellCompiler;
import dev.voicesorcery.progression.ProficiencyProfile;
import dev.voicesorcery.progression.ProficiencyService;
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
		for (GrimoirePage page : progress.pages().values()) {
			if (!page.isLegacyBlueprint()) {
				continue;
			}
			CostModel.Preview stats = safePreview(model, page.effectiveBlueprint());
			CostModel.Preview voiceStats = safeVoicePreview(stats, voice);
			List<TableSyncS2C.MutationOptionView> options = new ArrayList<>();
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
			List<String> trials = page.trials().stream().map(Identifier::toString).toList();
			List<String> completed = page.completedTrials().stream().map(Identifier::toString).toList();
			ShoutProfile pageShout = shoutProfileFor(page.effectiveBlueprint(), serverConfig, capsTier);
			pages.add(new TableSyncS2C.PageView(
					page.id(),
					page.displayName(),
					page.blueprint(),
					page.effectiveBlueprint(),
					page.rank(),
					trials,
					completed,
					page.mutation() == null ? "" : page.mutation().toString(),
					page.forgeBiome() == null ? "" : page.forgeBiome().toString(),
					page.createdAt(),
					progress.isAttuned(page.id()),
					progress.isAttunedActive(page.id(), caps.attunedPages()),
					progress.attunedIndex(page.id()),
					stats.weight(),
					stats.aetherCost(),
					stats.channelTicks(),
					stats.cooldownTicks(),
					stats.effectSummary(),
					page.hasCompletedTrialRequirement(),
					options,
					voiceStats.channelTicks(),
					voiceStats.cooldownTicks(),
					pageShout.supported(),
					pageShout.reason(),
					pageShout.shoutAetherCost(),
					pageShout.shoutCooldownTicks(),
					pageShout.shoutChannelTicks(),
					pageShout.shoutAreaBlocks(),
					pageShout.shoutExpectedDamage()
			));
		}

		int paperHave = 0;
		if (player != null) {
			paperHave = ProgressionService.countItem(player, Items.PAPER);
		}
		List<TableSyncS2C.CodexView> codex = new ArrayList<>();
		for (CodexEntry entry : progress.codex().values()) {
			CostModel.Preview stats = safePreview(model, entry.blueprint());
			int pageCount = 0;
			boolean forgetBlocked = false;
			for (GrimoirePage page : progress.pages().values()) {
				if (!page.isLegacyBlueprint()) {
					continue;
				}
				boolean source = page.baseSignature().equals(entry.signature());
				if (source) {
					pageCount++;
				}
				if (source || page.signature().equals(entry.signature())) {
					forgetBlocked = true;
				}
			}
			BlueprintValidator.Result validation = new BlueprintValidator(balance, serverConfig.caps.maxModifiersPerBlueprint).validate(
					entry.blueprint(),
					BlueprintValidator.ValidationContext.forPlayer(progress.knownWords(), activeTier)
			);
			String reinscribeError = "";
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
					entry.blueprint(),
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
					stats.effectSummary()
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
