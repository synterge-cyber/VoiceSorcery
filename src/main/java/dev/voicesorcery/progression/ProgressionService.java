package dev.voicesorcery.progression;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.balance.BalanceDefaults;
import dev.voicesorcery.balance.CostModel;
import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.blueprint.BlueprintValidator;
import dev.voicesorcery.blueprint.SpellSignature;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.network.GrimoireSyncS2C;
import dev.voicesorcery.network.ProgressSyncS2C;
import dev.voicesorcery.program.compile.CompileContext;
import dev.voicesorcery.program.compile.ShoutProfile;
import dev.voicesorcery.program.compile.ShoutRules;
import dev.voicesorcery.program.compile.SpellCompiler;
import dev.voicesorcery.registry.ModAttachments;
import dev.voicesorcery.registry.ModItems;
import dev.voicesorcery.research.ItemCost;
import dev.voicesorcery.spell.CastSource;
import dev.voicesorcery.spell.CastTuning;
import dev.voicesorcery.word.Word;
import dev.voicesorcery.word.WordRegistry;

import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

/**
 * Server-side progression operations: First Attunement, forging and
 * inscription, Codex management, attunement, wand upgrade, persistence sync.
 * Every action checks everything before mutating so failures are atomic.
 */
public final class ProgressionService {
	public static final int FIRST_INSCRIPTION_PAPER = 2;
	public static final int FIRST_INSCRIPTION_AETHER = 10;
	public static final int REINSCRIPTION_PAPER = 1;
	public static final int MAX_DISPLAY_NAME_LENGTH = 32;

	public record Result(boolean success, String reason, String detail, @Nullable GrimoirePage page) {
		public boolean success() {
			return success;
		}
	}

	private ProgressionService() {
	}

	public static Result success(String reason, @Nullable String detail) {
		return new Result(true, reason, detail, null);
	}

	public static Result successPage(String reason, @Nullable String detail, GrimoirePage page) {
		return new Result(true, reason, detail, page);
	}

	public static Result failure(String reason) {
		return new Result(false, reason, null, null);
	}

	public static Result failure(String reason, @Nullable String detail) {
		return new Result(false, reason, detail, null);
	}

	public static void registerEvents() {
		ServerPlayerEvents.JOIN.register(ProgressionService::sync);
		ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> sync(newPlayer));
	}

	public static PlayerProgress progress(ServerPlayer player) {
		return player.getAttachedOrCreate(ModAttachments.PLAYER_PROGRESS);
	}

	public static @Nullable PlayerProgress progressIfPresent(ServerPlayer player) {
		return player == null ? null : player.getAttached(ModAttachments.PLAYER_PROGRESS);
	}

	public static void sync(ServerPlayer player) {
		if (player == null) {
			return;
		}
		PlayerProgress progress = progressIfPresent(player);
		if (progress == null) {
			return;
		}
		try {
			ServerPlayNetworking.send(player, buildProgressSync(player, progress));
			ServerPlayNetworking.send(player, buildGrimoireSync(player, progress));
		} catch (RuntimeException exception) {
			VoiceSorcery.LOGGER.debug("Could not send progression sync to {}: {}", player.getUUID(), exception.getMessage());
		}
	}

	public static ProgressSyncS2C buildProgressSync(ServerPlayer player, PlayerProgress progress) {
		ServerConfig config = VoiceSorcery.serverConfig();
		BalanceDefaults balance = config.toBalanceDefaults();
		WandTier tier = ModItems.tierOf(player.getMainHandItem()).orElse(WandTier.APPRENTICE);
		int maxAether = balance.caps(tier).maxAether();
		List<String> known = progress.knownWords().stream().map(Identifier::toString).toList();
		List<UUID> attuned = new ArrayList<>();
		for (UUID pageId : progress.attunedOrder()) {
			GrimoirePage page = progress.page(pageId);
			if (page == null || page.isLegacyBlueprint()) {
				attuned.add(pageId);
			}
		}
		List<ProgressSyncS2C.CooldownEntry> cooldowns = new ArrayList<>();
		progress.cooldownEndTicks().forEach((id, endTick) -> {
			GrimoirePage page = progress.page(id);
			if (id != null && id.equals(PlayerProgress.CANTRIP_PAGE_ID)
					|| page != null && page.isLegacyBlueprint()) {
				cooldowns.add(new ProgressSyncS2C.CooldownEntry(id, endTick == null ? 0L : endTick));
			}
		});
		long now = player.level() == null ? 0L : player.level().getGameTime();
		CostModel.Preview cantripPreview = safePreview(new CostModel(balance));
		CostModel.Preview cantripVoice = CastTuning.effective(
				cantripPreview,
				CastSource.VOICE,
				config.voice.bonusEnabled,
				config.voice.channelMultiplier,
				config.voice.cooldownMultiplier
		);
		ShoutProfile cantripShout = shoutProfileFor(Blueprint.cantrip(), config, tier);
		return new ProgressSyncS2C(
				progress.aether(),
				maxAether,
				progress.firstAttunementComplete(),
				progress.cantripEnrolled(),
				known,
				attuned,
				cooldowns,
				progress.lastCastActivityTick(),
				now,
				cantripPreview.weight(),
				cantripPreview.aetherCost(),
				cantripPreview.channelTicks(),
				cantripPreview.cooldownTicks(),
				cantripVoice.channelTicks(),
				cantripVoice.cooldownTicks(),
				cantripShout.supported(),
				cantripShout.shoutAetherCost(),
				cantripShout.shoutCooldownTicks(),
				cantripShout.shoutChannelTicks()
		);
	}

	private static ShoutProfile shoutProfileFor(Blueprint blueprint, ServerConfig config, WandTier tier) {
		try {
			var compiled = SpellCompiler.compile(blueprint,
					new CompileContext(config.toBalanceDefaults(), config, null)).orThrow();
			return ShoutRules.profile(compiled, config, tier);
		} catch (RuntimeException exception) {
			return new ShoutProfile(false, "shout_unsupported", 0, 0, 0, 0, 0, 0,
					config.spells.shoutRadiusMultiplier, config.spells.shoutRangeMultiplier,
					config.spells.shoutConeAngleMultiplier, config.spells.shoutKnockbackMultiplier,
					0, 0.0, 0.0, 0, 0.0, 0.0);
		}
	}

	private static CostModel.Preview safePreview(CostModel model) {
		return safePreview(model, Blueprint.cantrip());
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

	public static GrimoireSyncS2C buildGrimoireSync(ServerPlayer player, PlayerProgress progress) {
		ServerConfig config = VoiceSorcery.serverConfig();
		BalanceDefaults balance = config.toBalanceDefaults();
		WandTier tier = ModItems.tierOf(player.getMainHandItem()).orElse(WandTier.APPRENTICE);
		int activeCap = balance.caps(tier).attunedPages();
		List<GrimoireSyncS2C.PageView> pages = new ArrayList<>();
		CostModel model = new CostModel(balance);
		for (GrimoirePage page : progress.pages().values()) {
			if (!page.isLegacyBlueprint()) {
				continue;
			}
			List<String> trials = page.trials().stream().map(Identifier::toString).toList();
			List<String> completed = page.completedTrials().stream().map(Identifier::toString).toList();
			CostModel.Preview stats = safePreview(model, page.effectiveBlueprint());
			CostModel.Preview voiceStats = safeVoicePreview(stats, config.voice);
			ShoutProfile shout = shoutProfileFor(page.effectiveBlueprint(), config, tier);
			pages.add(new GrimoireSyncS2C.PageView(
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
					progress.isAttunedActive(page.id(), activeCap),
					stats.weight(),
					stats.aetherCost(),
					stats.channelTicks(),
					stats.cooldownTicks(),
					voiceStats.channelTicks(),
					voiceStats.cooldownTicks(),
					shout.supported(),
					shout.reason(),
					shout.shoutAetherCost(),
					shout.shoutCooldownTicks(),
					shout.shoutChannelTicks(),
					shout.shoutAreaBlocks(),
					shout.shoutExpectedDamage()
			));
		}
		List<GrimoireSyncS2C.CodexView> codex = new ArrayList<>();
		for (CodexEntry entry : progress.codex().values()) {
			codex.add(new GrimoireSyncS2C.CodexView(
					entry.signature(),
					entry.blueprint(),
					entry.firstForgedAt(),
					entry.inscriptionCount()
			));
		}
		long now = player.level() == null ? 0L : player.level().getGameTime();
		return new GrimoireSyncS2C(pages, codex, now);
	}

	public static Result firstAttune(ServerPlayer player) {
		if (player == null) {
			return failure("player_required");
		}
		PlayerProgress progress = progress(player);
		if (progress.isBlocked()) {
			return failure("progress_unavailable");
		}
		if (progress.firstAttunementComplete()) {
			return failure("already_attuned");
		}
		if (!hasItem(player, ModItems.APPRENTICE_WAND)) {
			return failure("wand_required");
		}
		WandTier held = ModItems.tierOf(player.getMainHandItem()).orElse(WandTier.APPRENTICE);
		BalanceDefaults balance = VoiceSorcery.serverConfig().toBalanceDefaults();
		List<Identifier> starters = new ArrayList<>();
		for (Word word : WordRegistry.all()) {
			if (word.source() == Word.Source.STARTER) {
				starters.add(word.id());
			}
		}
		progress.addKnownWords(starters);
		progress.setCantripEnrolled(true);
		progress.setFirstAttunementComplete(true);
		progress.setAether(balance.caps(held).maxAether());
		sync(player);
		return success("attuned", starters.size() + " starter words, cantrip enrolled");
	}

	public static Result forge(ServerPlayer player, Blueprint draft, String rawName) {
		if (player == null) {
			return failure("player_required");
		}
		PlayerProgress progress = progress(player);
		if (progress.isBlocked()) {
			return failure("progress_unavailable");
		}
		if (!progress.firstAttunementComplete()) {
			return failure("not_attuned");
		}
		if (draft == null) {
			return failure("invalid_blueprint", "missing blueprint");
		}
		if (draft.mutation() != null) {
			return failure("mutation_not_allowed");
		}
		String name = sanitizeName(rawName);
		String nameError = validateName(progress, name, null);
		if (nameError != null) {
			return failure(nameError);
		}
		ServerConfig config = VoiceSorcery.serverConfig();
		BalanceDefaults balance = config.toBalanceDefaults();
		WandTier tier = heldTierOrApprentice(player);
		BlueprintValidator.Result validation = new BlueprintValidator(balance, config.caps.maxModifiersPerBlueprint).validate(
				draft,
				BlueprintValidator.ValidationContext.forPlayer(progress.knownWords(), tier)
		);
		if (!validation.valid()) {
			String firstError = validation.errors().isEmpty() ? "invalid_blueprint" : validation.errors().get(0).code();
			return failure(firstError, validation.errors().toString());
		}
		Blueprint canonical = validation.canonical();
		String signature = SpellSignature.of(canonical);
		CodexEntry known = progress.codexEntry(signature);
		int paperCost = known == null ? FIRST_INSCRIPTION_PAPER : REINSCRIPTION_PAPER;
		int aetherCost = known == null ? FIRST_INSCRIPTION_AETHER : 0;
		List<ItemCost> costs = List.of(new ItemCost(Items.PAPER, paperCost));
		if (progress.aether() < aetherCost) {
			return failure("insufficient_aether");
		}
		if (!hasItems(player, costs)) {
			return failure("insufficient_materials");
		}
		if (!progress.spendAether(aetherCost)) {
			return failure("insufficient_aether");
		}
		consumeItems(player, costs);
		long now = System.currentTimeMillis();
		if (known == null) {
			progress.putCodexEntry(CodexEntry.firstForged(canonical, now));
		} else {
			progress.putCodexEntry(known.withInscription());
		}
		GrimoirePage page = createPage(player, progress, canonical, name, now);
		sync(player);
		return successPage("forged", known == null ? "first_inscription" : "reinscription", page);
	}

	public static Result reinscribe(ServerPlayer player, String signature, String rawName) {
		if (player == null) {
			return failure("player_required");
		}
		PlayerProgress progress = progress(player);
		if (progress.isBlocked()) {
			return failure("progress_unavailable");
		}
		if (!progress.firstAttunementComplete()) {
			return failure("not_attuned");
		}
		CodexEntry entry = progress.codexEntry(signature);
		if (entry == null) {
			return failure("codex_not_found");
		}
		String name = sanitizeName(rawName);
		String nameError = validateName(progress, name, null);
		if (nameError != null) {
			return failure(nameError);
		}
		ServerConfig config = VoiceSorcery.serverConfig();
		BalanceDefaults balance = config.toBalanceDefaults();
		WandTier tier = heldTierOrApprentice(player);
		BlueprintValidator.Result validation = new BlueprintValidator(balance, config.caps.maxModifiersPerBlueprint).validate(
				entry.blueprint(),
				BlueprintValidator.ValidationContext.forPlayer(progress.knownWords(), tier)
		);
		if (!validation.valid()) {
			String firstError = validation.errors().isEmpty() ? "invalid_blueprint" : validation.errors().get(0).code();
			return failure(firstError, validation.errors().toString());
		}
		List<ItemCost> costs = List.of(new ItemCost(Items.PAPER, REINSCRIPTION_PAPER));
		if (!hasItems(player, costs)) {
			return failure("insufficient_materials");
		}
		consumeItems(player, costs);
		long now = System.currentTimeMillis();
		progress.putCodexEntry(entry.withInscription());
		GrimoirePage page = createPage(player, progress, validation.canonical(), name, now);
		sync(player);
		return successPage("reinscribed", "codex:" + signature, page);
	}

	private static GrimoirePage createPage(
			ServerPlayer player,
			PlayerProgress progress,
			Blueprint canonical,
			String name,
			long now
	) {
		UUID id = UUID.randomUUID();
		List<Identifier> trials = TrialService.selectTrials(id, canonical);
		Identifier biome = TrialService.currentBiomeId(player);
		GrimoirePage page = GrimoirePage.create(id, canonical, name, trials, biome, now);
		progress.addPage(page);
		return page;
	}

	public static Result deletePage(ServerPlayer player, UUID pageId) {
		PlayerProgress progress = progressForMutation(player);
		if (progress == null) {
			return failure("progress_unavailable");
		}
		if (pageId == null || progress.page(pageId) == null) {
			return failure("page_not_found");
		}
		progress.removePage(pageId);
		sync(player);
		return success("deleted", pageId.toString());
	}

	public static Result forgetCodexEntry(ServerPlayer player, String signature, boolean confirmed) {
		if (!confirmed) {
			return failure("confirmation_required");
		}
		PlayerProgress progress = progressForMutation(player);
		if (progress == null) {
			return failure("progress_unavailable");
		}
		if (signature == null || progress.codexEntry(signature) == null) {
			return failure("codex_not_found");
		}
		for (GrimoirePage page : progress.pages().values()) {
			if (signature.equals(page.signature()) || signature.equals(page.baseSignature())) {
				return failure("page_exists");
			}
		}
		progress.removeCodexEntry(signature);
		sync(player);
		return success("forgotten", signature);
	}

	public static Result attunePage(ServerPlayer player, UUID pageId, boolean attuned) {
		PlayerProgress progress = progressForMutation(player);
		if (progress == null) {
			return failure("progress_unavailable");
		}
		GrimoirePage page = progress.page(pageId);
		if (page == null) {
			return failure("page_not_found");
		}
		if (attuned) {
			if (progress.isAttuned(pageId)) {
				return success("already_attuned", pageId.toString());
			}
			BalanceDefaults balance = VoiceSorcery.serverConfig().toBalanceDefaults();
			WandTier tier = heldTierOrApprentice(player);
			int cap = balance.caps(tier).attunedPages();
			if (progress.attunedOrder().size() >= cap) {
				return failure("attunement_full", "cap=" + cap);
			}
			progress.addAttuned(pageId);
			sync(player);
			return success("attuned_page", pageId.toString());
		}
		if (!progress.removeAttuned(pageId)) {
			return success("already_unattuned", pageId.toString());
		}
		sync(player);
		return success("unattuned_page", pageId.toString());
	}

	public static List<ItemCost> adeptUpgradeCosts() {
		return List.of(
				new ItemCost(ModItems.APPRENTICE_WAND, 1),
				new ItemCost(Items.GOLD_INGOT, 1),
				new ItemCost(Items.LAPIS_BLOCK, 1),
				new ItemCost(Items.AMETHYST_CLUSTER, 1)
		);
	}

	public static List<ItemCost> mastersUpgradeCosts() {
		return List.of(
				new ItemCost(Items.NETHER_STAR, 1),
				new ItemCost(Items.ENDER_EYE, 2)
		);
	}

	public static Result upgradeToAdept(ServerPlayer player) {
		if (player == null) {
			return failure("player_required");
		}
		PlayerProgress progress = progress(player);
		if (progress.isBlocked()) {
			return failure("progress_unavailable");
		}
		if (ModItems.tierOf(player.getMainHandItem()).orElse(null) == WandTier.ADEPT) {
			return failure("already_adept");
		}
		if (ModItems.tierOf(player.getMainHandItem()).orElse(null) == WandTier.MASTERS) {
			return failure("already_masters");
		}
		boolean hasRankOne = progress.pages().values().stream().anyMatch(page -> page.rank() >= 1);
		if (!hasRankOne) {
			return failure("rank1_page_required");
		}
		List<ItemCost> costs = adeptUpgradeCosts();
		if (!hasItems(player, costs)) {
			return failure("insufficient_materials");
		}
		consumeItems(player, costs);
		ItemStack adept = ModItems.adeptWand();
		if (player.getMainHandItem().isEmpty()) {
			player.setItemSlot(EquipmentSlot.MAINHAND, adept);
		} else if (!player.getInventory().add(adept)) {
			player.drop(adept, false);
		}
		sync(player);
		return success("upgraded", WandTier.ADEPT.id());
	}

	/**
	 * Deterministic Master's Wand upgrade: requires the Adept's Wand in the main
	 * hand, an owned page with the completed-trial deed, and fixed materials.
	 * All checks happen before any mutation; failure leaves state untouched.
	 */
	public static Result upgradeToMasters(ServerPlayer player) {
		if (player == null) {
			return failure("player_required");
		}
		PlayerProgress progress = progress(player);
		if (progress.isBlocked()) {
			return failure("progress_unavailable");
		}
		WandTier held = ModItems.tierOf(player.getMainHandItem()).orElse(null);
		if (held == WandTier.MASTERS) {
			return failure("already_masters");
		}
		if (held != WandTier.ADEPT) {
			return failure("not_adept");
		}
		boolean hasDeed = progress.pages().values().stream()
				.anyMatch(GrimoirePage::hasCompletedTrialRequirement);
		if (!hasDeed) {
			return failure("deed_required");
		}
		List<ItemCost> costs = mastersUpgradeCosts();
		if (!hasItems(player, costs)) {
			return failure("insufficient_materials");
		}
		// Atomic: all checks passed; consume materials and replace the main-hand wand.
		consumeItems(player, costs);
		player.setItemSlot(EquipmentSlot.MAINHAND, ModItems.mastersWand());
		sync(player);
		return success("upgraded_masters", WandTier.MASTERS.id());
	}

	public static Result renamePage(ServerPlayer player, UUID pageId, String rawName) {
		PlayerProgress progress = progressForMutation(player);
		if (progress == null) {
			return failure("progress_unavailable");
		}
		GrimoirePage page = progress.page(pageId);
		if (page == null) {
			return failure("page_not_found");
		}
		String name = sanitizeName(rawName);
		String error = validateName(progress, name, pageId);
		if (error != null) {
			return failure(error);
		}
		page.setDisplayName(name);
		sync(player);
		return success("renamed", name);
	}

	public static List<String> starterWordIds() {
		List<String> result = new ArrayList<>();
		for (Word word : WordRegistry.all()) {
			if (word.source() == Word.Source.STARTER) {
				result.add(word.id().toString());
			}
		}
		return result;
	}

	/** Debug/combat-sandbox helper that bypasses costs and Word ownership checks. */
	public static @Nullable GrimoirePage debugCreatePage(
			ServerPlayer player,
			Blueprint blueprint,
			boolean attuned,
			boolean cantrip,
			@Nullable String rawName
	) {
		if (player == null || blueprint == null) {
			return null;
		}
		PlayerProgress progress = progress(player);
		if (progress.isBlocked()) {
			return null;
		}
		ServerConfig serverConfig = VoiceSorcery.serverConfig();
		BalanceDefaults balance = serverConfig.toBalanceDefaults();
		BlueprintValidator validator = new BlueprintValidator(balance, serverConfig.caps.maxModifiersPerBlueprint);
		BlueprintValidator.Result result = cantrip
				? validator.validateCantrip(blueprint)
				: validator.validate(blueprint, BlueprintValidator.ValidationContext.allWords(null));
		if (!result.valid()) {
			return null;
		}
		if (cantrip) {
			progress.setCantripEnrolled(true);
			progress.setFirstAttunementComplete(true);
			if (progress.aether() <= 0) {
				progress.setAether(balance.caps(WandTier.APPRENTICE).maxAether());
			}
			sync(player);
			return GrimoirePage.cantripTemplate();
		}
		Blueprint canonical = result.canonical();
		String name = rawName == null || rawName.isBlank()
				? "Debug " + (canonical.effect() == null ? canonical.form().getPath() : canonical.effect().getPath())
				: sanitizeName(rawName);
		long now = System.currentTimeMillis();
		GrimoirePage page = createPage(player, progress, canonical, name, now);
		String signature = page.baseSignature();
		if (progress.codexEntry(signature) == null) {
			progress.putCodexEntry(CodexEntry.firstForged(canonical, now));
		}
		if (attuned) {
			progress.addAttuned(page.id());
		}
		sync(player);
		return page;
	}

	public static void resetPlayer(ServerPlayer player) {
		if (player == null) {
			return;
		}
		player.setAttached(ModAttachments.PLAYER_PROGRESS, new PlayerProgress());
		if (VoiceSorcery.castService() != null) {
			VoiceSorcery.castService().cancel(player);
		}
		sync(player);
	}

	/** Restores progress from a decoded snapshot; used by persistence tests/relog simulation. */
	public static void restore(ServerPlayer player, PlayerProgress restored) {
		if (player == null || restored == null) {
			return;
		}
		player.setAttached(ModAttachments.PLAYER_PROGRESS, restored);
		sync(player);
	}

	private static @Nullable PlayerProgress progressForMutation(@Nullable ServerPlayer player) {
		if (player == null) {
			return null;
		}
		PlayerProgress progress = progress(player);
		return progress.isBlocked() ? null : progress;
	}

	private static WandTier heldTierOrApprentice(@Nullable ServerPlayer player) {
		if (player == null) {
			return WandTier.APPRENTICE;
		}
		return ModItems.tierOf(player.getMainHandItem()).orElse(WandTier.APPRENTICE);
	}

	public static String sanitizeName(@Nullable String raw) {
		if (raw == null) {
			return "";
		}
		String stripped = ChatFormatting.stripFormatting(raw);
		return stripped == null ? "" : stripped.trim();
	}

	public static @Nullable String validateName(PlayerProgress progress, String name, @Nullable UUID excludePageId) {
		if (name == null || name.isEmpty()) {
			return "invalid_name";
		}
		if (name.length() > MAX_DISPLAY_NAME_LENGTH) {
			return "invalid_name";
		}
		for (char c : name.toCharArray()) {
			if (c < 0x20 || c == 0x7f) {
				return "invalid_name";
			}
		}
		for (GrimoirePage page : progress.pages().values()) {
			if (excludePageId != null && page.id().equals(excludePageId)) {
				continue;
			}
			if (page.displayName().equalsIgnoreCase(name)) {
				return "name_taken";
			}
		}
		return null;
	}

	public static List<ItemStack> inventoryStacks(ServerPlayer player) {
		List<ItemStack> stacks = new ArrayList<>();
		for (ItemStack stack : player.getInventory().getNonEquipmentItems()) {
			if (stack != null && !stack.isEmpty()) {
				stacks.add(stack);
			}
		}
		ItemStack offhand = player.getOffhandItem();
		if (offhand != null && !offhand.isEmpty()) {
			stacks.add(offhand);
		}
		return stacks;
	}

	public static int countItem(ServerPlayer player, Item item) {
		int total = 0;
		for (ItemStack stack : inventoryStacks(player)) {
			if (stack.is(item)) {
				total += stack.getCount();
			}
		}
		return total;
	}

	public static boolean hasItem(ServerPlayer player, Item item) {
		return countItem(player, item) >= 1;
	}

	public static Map<Item, Integer> aggregateCosts(List<ItemCost> costs) {
		Map<Item, Integer> totals = new LinkedHashMap<>();
		if (costs != null) {
			for (ItemCost cost : costs) {
				totals.merge(cost.item(), cost.count(), Integer::sum);
			}
		}
		return totals;
	}

	public static boolean hasItems(ServerPlayer player, List<ItemCost> costs) {
		for (Map.Entry<Item, Integer> entry : aggregateCosts(costs).entrySet()) {
			if (countItem(player, entry.getKey()) < entry.getValue()) {
				return false;
			}
		}
		return true;
	}

	public static void consumeItems(ServerPlayer player, List<ItemCost> costs) {
		Map<Item, Integer> remaining = new LinkedHashMap<>(aggregateCosts(costs));
		for (ItemStack stack : inventoryStacks(player)) {
			Integer need = remaining.get(stack.getItem());
			if (need == null || need <= 0) {
				continue;
			}
			int take = Math.min(need, stack.getCount());
			stack.shrink(take);
			remaining.put(stack.getItem(), need - take);
		}
		player.getInventory().setChanged();
	}

	public static void sendChat(ServerPlayer player, String text) {
		if (player != null) {
			player.sendSystemMessage(Component.literal(text));
		}
	}
}
