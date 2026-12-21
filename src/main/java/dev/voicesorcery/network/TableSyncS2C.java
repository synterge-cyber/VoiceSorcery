package dev.voicesorcery.network;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.blueprint.BlueprintCodec;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Complete owner-only snapshot of the Arcane Table UI: header/account caps,
 * known Words, pages with stats/trials/mutation options, Codex entries,
 * research recipes and Adept upgrade requirements, plus the result of the
 * action that triggered this sync.
 */
public record TableSyncS2C(
		ActionResult result,
		boolean blocked,
		boolean firstAttunementComplete,
		boolean cantripEnrolled,
		int aether,
		int maxAether,
		String wandTier,
		int weightCap,
		int attunedCap,
		int rankCap,
		int minRangeLevel,
		int maxRangeLevel,
		int minSizeLevel,
		int maxSizeLevel,
		List<String> knownWords,
		List<PageView> pages,
		List<CodexView> codex,
		List<ResearchView> research,
		UpgradeView upgrade
) implements CustomPacketPayload {
	public record ActionResult(
			String action,
			boolean success,
			String reason,
			String detail,
			String pageId,
			String pageName,
			boolean adeptRequired
	) {
		public ActionResult {
			action = action == null ? "" : action;
			reason = reason == null ? "" : reason;
			detail = detail == null ? "" : detail;
			pageId = pageId == null ? "" : pageId;
			pageName = pageName == null ? "" : pageName;
		}

		public static ActionResult none() {
			return new ActionResult("", true, "", "", "", "", false);
		}
	}

	public record MutationOptionView(
			String id,
			int weightDelta,
			int totalWeight,
			boolean fitsCurrentWand,
			boolean fitsAdeptWand
	) {
		public MutationOptionView {
			id = id == null ? "" : id;
		}
	}

	public record PageView(
			UUID id,
			String displayName,
			Blueprint blueprint,
			Blueprint effectiveBlueprint,
			int rank,
			List<String> trials,
			List<String> completedTrials,
			String mutation,
			String forgeBiome,
			long createdAt,
			boolean attuned,
			boolean activeAttuned,
			int attunedIndex,
			int weight,
			int castAetherCost,
			int channelTicks,
			int cooldownTicks,
			String effectSummary,
			boolean trialsComplete,
			List<MutationOptionView> mutationOptions,
			int voiceChannelTicks,
			int voiceCooldownTicks,
			boolean shoutAvailable,
			String shoutReason,
			int shoutAetherCost,
			int shoutCooldownTicks,
			int shoutChannelTicks,
			double shoutAreaBlocks,
			double shoutExpectedDamage,
			boolean graph,
			String documentJson,
			String effectiveDocumentJson,
			int rulesVersion,
			int complexityUsed,
			int complexityLimit,
			int powerUsed,
			int powerLimit,
			boolean budgetWithin,
			String requiredTier,
			String shareCode,
			boolean codexAvailable,
			List<String> formTags,
			List<String> effectTags,
			long completedCasts,
			long totalChannelTicks
	) {
		public PageView {
			displayName = displayName == null ? "" : displayName;
			trials = trials == null ? List.of() : List.copyOf(trials);
			completedTrials = completedTrials == null ? List.of() : List.copyOf(completedTrials);
			mutation = mutation == null ? "" : mutation;
			forgeBiome = forgeBiome == null ? "" : forgeBiome;
			effectSummary = effectSummary == null ? "" : effectSummary;
			mutationOptions = mutationOptions == null ? List.of() : List.copyOf(mutationOptions);
			voiceChannelTicks = Math.max(0, voiceChannelTicks);
			voiceCooldownTicks = Math.max(0, voiceCooldownTicks);
			shoutReason = shoutReason == null ? "" : shoutReason;
			shoutAetherCost = Math.max(0, shoutAetherCost);
			shoutCooldownTicks = Math.max(0, shoutCooldownTicks);
			shoutChannelTicks = Math.max(0, shoutChannelTicks);
			shoutAreaBlocks = Double.isFinite(shoutAreaBlocks) && shoutAreaBlocks >= 0.0 ? shoutAreaBlocks : 0.0;
			shoutExpectedDamage = Double.isFinite(shoutExpectedDamage) && shoutExpectedDamage >= 0.0
					? shoutExpectedDamage : 0.0;
			documentJson = documentJson == null ? "" : documentJson;
			effectiveDocumentJson = effectiveDocumentJson == null ? "" : effectiveDocumentJson;
			rulesVersion = Math.max(0, rulesVersion);
			complexityUsed = Math.max(0, complexityUsed);
			complexityLimit = Math.max(0, complexityLimit);
			powerUsed = Math.max(0, powerUsed);
			powerLimit = Math.max(0, powerLimit);
			requiredTier = requiredTier == null ? "" : requiredTier;
			shareCode = shareCode == null ? "" : shareCode;
			formTags = normalizeTags(formTags);
			effectTags = normalizeTags(effectTags);
			completedCasts = Math.max(0L, completedCasts);
			totalChannelTicks = Math.max(0L, totalChannelTicks);
		}

		/** Backwards-compatible constructor for fixtures predating CR-001 cast statistics. */
		public PageView(UUID id, String displayName, Blueprint blueprint, Blueprint effectiveBlueprint,
				int rank, List<String> trials, List<String> completedTrials, String mutation,
				String forgeBiome, long createdAt, boolean attuned, boolean activeAttuned,
				int attunedIndex, int weight, int castAetherCost, int channelTicks, int cooldownTicks,
				String effectSummary, boolean trialsComplete, List<MutationOptionView> mutationOptions,
				int voiceChannelTicks, int voiceCooldownTicks, boolean shoutAvailable, String shoutReason,
				int shoutAetherCost, int shoutCooldownTicks, int shoutChannelTicks, double shoutAreaBlocks,
				double shoutExpectedDamage, boolean graph, String documentJson, String effectiveDocumentJson,
				int rulesVersion, int complexityUsed, int complexityLimit, int powerUsed, int powerLimit,
				boolean budgetWithin, String requiredTier, String shareCode, boolean codexAvailable,
				List<String> formTags, List<String> effectTags) {
			this(id, displayName, blueprint, effectiveBlueprint, rank, trials, completedTrials,
					mutation, forgeBiome, createdAt, attuned, activeAttuned, attunedIndex, weight,
					castAetherCost, channelTicks, cooldownTicks, effectSummary, trialsComplete,
					mutationOptions, voiceChannelTicks, voiceCooldownTicks, shoutAvailable, shoutReason,
					shoutAetherCost, shoutCooldownTicks, shoutChannelTicks, shoutAreaBlocks,
					shoutExpectedDamage, graph, documentJson, effectiveDocumentJson, rulesVersion,
					complexityUsed, complexityLimit, powerUsed, powerLimit, budgetWithin, requiredTier,
					shareCode, codexAvailable, formTags, effectTags, 0L, 0L);
		}

		/** Backwards-compatible constructor for fixtures predating structured tags. */
		public PageView(UUID id, String displayName, Blueprint blueprint, Blueprint effectiveBlueprint,
				int rank, List<String> trials, List<String> completedTrials, String mutation,
				String forgeBiome, long createdAt, boolean attuned, boolean activeAttuned,
				int attunedIndex, int weight, int castAetherCost, int channelTicks, int cooldownTicks,
				String effectSummary, boolean trialsComplete, List<MutationOptionView> mutationOptions,
				int voiceChannelTicks, int voiceCooldownTicks, boolean shoutAvailable, String shoutReason,
				int shoutAetherCost, int shoutCooldownTicks, int shoutChannelTicks, double shoutAreaBlocks,
				double shoutExpectedDamage, boolean graph, String documentJson, String effectiveDocumentJson,
				int rulesVersion, int complexityUsed, int complexityLimit, int powerUsed, int powerLimit,
				boolean budgetWithin, String requiredTier, String shareCode, boolean codexAvailable) {
			this(id, displayName, blueprint, effectiveBlueprint, rank, trials, completedTrials, mutation,
					forgeBiome, createdAt, attuned, activeAttuned, attunedIndex, weight, castAetherCost,
					channelTicks, cooldownTicks, effectSummary, trialsComplete, mutationOptions,
					voiceChannelTicks, voiceCooldownTicks, shoutAvailable, shoutReason, shoutAetherCost,
					shoutCooldownTicks, shoutChannelTicks, shoutAreaBlocks, shoutExpectedDamage,
					graph, documentJson, effectiveDocumentJson, rulesVersion, complexityUsed, complexityLimit,
					powerUsed, powerLimit, budgetWithin, requiredTier, shareCode, codexAvailable,
					List.of(), List.of());
		}

		public PageView(UUID id, String displayName, Blueprint blueprint, Blueprint effectiveBlueprint,
				int rank, List<String> trials, List<String> completedTrials, String mutation,
				String forgeBiome, long createdAt, boolean attuned, boolean activeAttuned,
				int attunedIndex, int weight, int castAetherCost, int channelTicks, int cooldownTicks,
				String effectSummary, boolean trialsComplete, List<MutationOptionView> mutationOptions,
				int voiceChannelTicks, int voiceCooldownTicks) {
			this(id, displayName, blueprint, effectiveBlueprint, rank, trials, completedTrials, mutation,
					forgeBiome, createdAt, attuned, activeAttuned, attunedIndex, weight, castAetherCost,
					channelTicks, cooldownTicks, effectSummary, trialsComplete, mutationOptions,
					voiceChannelTicks, voiceCooldownTicks, false, "", 0, 0, 0, 0.0, 0.0,
					false, "", "", 0, 0, 0, 0, 0, true, "", "", true, List.of(), List.of());
		}

		public PageView(UUID id, String displayName, Blueprint blueprint, Blueprint effectiveBlueprint,
				int rank, List<String> trials, List<String> completedTrials, String mutation,
				String forgeBiome, long createdAt, boolean attuned, boolean activeAttuned,
				int attunedIndex, int weight, int castAetherCost, int channelTicks, int cooldownTicks,
				String effectSummary, boolean trialsComplete, List<MutationOptionView> mutationOptions,
				int voiceChannelTicks, int voiceCooldownTicks, boolean shoutAvailable, String shoutReason,
				int shoutAetherCost, int shoutCooldownTicks, int shoutChannelTicks, double shoutAreaBlocks,
				double shoutExpectedDamage) {
			this(id, displayName, blueprint, effectiveBlueprint, rank, trials, completedTrials, mutation,
					forgeBiome, createdAt, attuned, activeAttuned, attunedIndex, weight, castAetherCost,
					channelTicks, cooldownTicks, effectSummary, trialsComplete, mutationOptions,
					voiceChannelTicks, voiceCooldownTicks, shoutAvailable, shoutReason, shoutAetherCost,
					shoutCooldownTicks, shoutChannelTicks, shoutAreaBlocks, shoutExpectedDamage,
					false, "", "", 0, 0, 0, 0, 0, true, "", "", true, List.of(), List.of());
		}
	}

	public record CodexView(
			String signature,
			Blueprint blueprint,
			long firstForgedAt,
			int inscriptionCount,
			int pageCount,
			boolean canReinscribe,
			String reinscribeError,
			boolean forgetAllowed,
			int weight,
			int castAetherCost,
			int channelTicks,
			int cooldownTicks,
			String effectSummary,
			boolean graph,
			String documentJson,
			int rulesVersion,
			String shareCode,
			List<String> formTags,
			List<String> effectTags
	) {
		public CodexView {
			signature = signature == null ? "" : signature;
			reinscribeError = reinscribeError == null ? "" : reinscribeError;
			effectSummary = effectSummary == null ? "" : effectSummary;
			documentJson = documentJson == null ? "" : documentJson;
			rulesVersion = Math.max(0, rulesVersion);
			shareCode = shareCode == null ? "" : shareCode;
			formTags = normalizeTags(formTags);
			effectTags = normalizeTags(effectTags);
		}

		/** Backwards-compatible constructor for fixtures predating structured tags. */
		public CodexView(String signature, Blueprint blueprint, long firstForgedAt, int inscriptionCount,
				int pageCount, boolean canReinscribe, String reinscribeError, boolean forgetAllowed,
				int weight, int castAetherCost, int channelTicks, int cooldownTicks, String effectSummary,
				boolean graph, String documentJson, int rulesVersion, String shareCode) {
			this(signature, blueprint, firstForgedAt, inscriptionCount, pageCount, canReinscribe,
					reinscribeError, forgetAllowed, weight, castAetherCost, channelTicks, cooldownTicks,
					effectSummary, graph, documentJson, rulesVersion, shareCode, List.of(), List.of());
		}

		public CodexView(String signature, Blueprint blueprint, long firstForgedAt, int inscriptionCount,
				int pageCount, boolean canReinscribe, String reinscribeError, boolean forgetAllowed,
				int weight, int castAetherCost, int channelTicks, int cooldownTicks, String effectSummary) {
			this(signature, blueprint, firstForgedAt, inscriptionCount, pageCount, canReinscribe,
					reinscribeError, forgetAllowed, weight, castAetherCost, channelTicks, cooldownTicks,
					effectSummary, false, "", 1, "", List.of(), List.of());
		}
	}

	public record MaterialView(String itemId, int need, int have) {
		public MaterialView {
			itemId = itemId == null ? "" : itemId;
		}
	}

	public record ResearchView(
			String wordId,
			String parentWordId,
			boolean known,
			boolean parentKnown,
			List<MaterialView> materials,
			int aetherCost,
			int aetherHave,
			boolean canResearch
	) {
		public ResearchView {
			wordId = wordId == null ? "" : wordId;
			parentWordId = parentWordId == null ? "" : parentWordId;
			materials = materials == null ? List.of() : List.copyOf(materials);
		}
	}

	public record UpgradeView(
			boolean alreadyAdept,
			boolean hasRankOne,
			List<MaterialView> materials,
			boolean canUpgrade,
			boolean alreadyMasters,
			boolean hasDeed,
			List<MaterialView> mastersMaterials,
			boolean canUpgradeMasters
	) {
		public UpgradeView {
			materials = materials == null ? List.of() : List.copyOf(materials);
			mastersMaterials = mastersMaterials == null ? List.of() : List.copyOf(mastersMaterials);
		}

		public UpgradeView(boolean alreadyAdept, boolean hasRankOne, List<MaterialView> materials,
				boolean canUpgrade) {
			this(alreadyAdept, hasRankOne, materials, canUpgrade, false, false, List.of(), false);
		}
	}

	/** Upper bound for structured form/effect tag lists on a synced view. */
	public static final int MAX_TAGS = 32;

	public static final Type<TableSyncS2C> TYPE = new Type<>(VoiceSorcery.id("table_sync"));
	public static final StreamCodec<RegistryFriendlyByteBuf, TableSyncS2C> STREAM_CODEC = CustomPacketPayload.codec(
			TableSyncS2C::write,
			TableSyncS2C::read
	);

	public TableSyncS2C {
		result = result == null ? ActionResult.none() : result;
		wandTier = wandTier == null ? "" : wandTier;
		knownWords = knownWords == null ? List.of() : List.copyOf(knownWords);
		pages = pages == null ? List.of() : List.copyOf(pages);
		codex = codex == null ? List.of() : List.copyOf(codex);
		research = research == null ? List.of() : List.copyOf(research);
		upgrade = upgrade == null ? new UpgradeView(false, false, List.of(), false) : upgrade;
	}

	private void write(RegistryFriendlyByteBuf buffer) {
		writeResult(buffer, result);
		buffer.writeBoolean(blocked);
		buffer.writeBoolean(firstAttunementComplete);
		buffer.writeBoolean(cantripEnrolled);
		buffer.writeVarInt(aether);
		buffer.writeVarInt(maxAether);
		buffer.writeUtf(wandTier, 64);
		buffer.writeVarInt(weightCap);
		buffer.writeVarInt(attunedCap);
		buffer.writeVarInt(rankCap);
		buffer.writeVarInt(minRangeLevel);
		buffer.writeVarInt(maxRangeLevel);
		buffer.writeVarInt(minSizeLevel);
		buffer.writeVarInt(maxSizeLevel);
		writeStrings(buffer, knownWords);
		buffer.writeVarInt(pages.size());
		for (PageView page : pages) {
			writePage(buffer, page);
		}
		buffer.writeVarInt(codex.size());
		for (CodexView entry : codex) {
			buffer.writeUtf(entry.signature(), 128);
			buffer.writeUtf(entry.blueprint() == null ? "" : BlueprintCodec.encode(entry.blueprint()), 2048);
			buffer.writeLong(entry.firstForgedAt());
			buffer.writeVarInt(entry.inscriptionCount());
			buffer.writeVarInt(entry.pageCount());
			buffer.writeBoolean(entry.canReinscribe());
			buffer.writeUtf(entry.reinscribeError(), 64);
			buffer.writeBoolean(entry.forgetAllowed());
			buffer.writeVarInt(entry.weight());
			buffer.writeVarInt(entry.castAetherCost());
			buffer.writeVarInt(entry.channelTicks());
			buffer.writeVarInt(entry.cooldownTicks());
			buffer.writeUtf(entry.effectSummary(), 512);
			buffer.writeBoolean(entry.graph());
			buffer.writeUtf(entry.documentJson(), 32768);
			buffer.writeVarInt(entry.rulesVersion());
			buffer.writeUtf(entry.shareCode(), 44000);
			writeStrings(buffer, entry.formTags());
			writeStrings(buffer, entry.effectTags());
		}
		buffer.writeVarInt(research.size());
		for (ResearchView recipe : research) {
			buffer.writeUtf(recipe.wordId(), 128);
			buffer.writeUtf(recipe.parentWordId(), 128);
			buffer.writeBoolean(recipe.known());
			buffer.writeBoolean(recipe.parentKnown());
			writeMaterials(buffer, recipe.materials());
			buffer.writeVarInt(recipe.aetherCost());
			buffer.writeVarInt(recipe.aetherHave());
			buffer.writeBoolean(recipe.canResearch());
		}
		buffer.writeBoolean(upgrade.alreadyAdept());
		buffer.writeBoolean(upgrade.hasRankOne());
		writeMaterials(buffer, upgrade.materials());
		buffer.writeBoolean(upgrade.canUpgrade());
		buffer.writeBoolean(upgrade.alreadyMasters());
		buffer.writeBoolean(upgrade.hasDeed());
		writeMaterials(buffer, upgrade.mastersMaterials());
		buffer.writeBoolean(upgrade.canUpgradeMasters());
	}

	private static TableSyncS2C read(RegistryFriendlyByteBuf buffer) {
		ActionResult result = readResult(buffer);
		boolean blocked = buffer.readBoolean();
		boolean firstAttune = buffer.readBoolean();
		boolean cantrip = buffer.readBoolean();
		int aether = buffer.readVarInt();
		int maxAether = buffer.readVarInt();
		String wandTier = buffer.readUtf(64);
		int weightCap = buffer.readVarInt();
		int attunedCap = buffer.readVarInt();
		int rankCap = buffer.readVarInt();
		int minRangeLevel = buffer.readVarInt();
		int maxRangeLevel = buffer.readVarInt();
		int minSizeLevel = buffer.readVarInt();
		int maxSizeLevel = buffer.readVarInt();
		List<String> knownWords = readStrings(buffer);
		int pageCount = buffer.readVarInt();
		List<PageView> pages = new ArrayList<>(Math.min(Math.max(pageCount, 0), 512));
		for (int i = 0; i < pageCount; i++) {
			pages.add(readPage(buffer));
		}
		int codexCount = buffer.readVarInt();
		List<CodexView> codex = new ArrayList<>(Math.min(Math.max(codexCount, 0), 1024));
		for (int i = 0; i < codexCount; i++) {
			String codexSig = buffer.readUtf(128);
			String codexBlueprint = buffer.readUtf(2048);
			codex.add(new CodexView(
					codexSig,
					codexBlueprint.isBlank() ? null : ForgeDraftC2S.decodeDraft(codexBlueprint),
					buffer.readLong(),
					buffer.readVarInt(),
					buffer.readVarInt(),
					buffer.readBoolean(),
					buffer.readUtf(64),
					buffer.readBoolean(),
					buffer.readVarInt(),
					buffer.readVarInt(),
					buffer.readVarInt(),
					buffer.readVarInt(),
					buffer.readUtf(512),
					buffer.readBoolean(),
					buffer.readUtf(32768),
					buffer.readVarInt(),
					buffer.readUtf(44000),
					readTags(buffer),
					readTags(buffer)
			));
		}
		int researchCount = buffer.readVarInt();
		List<ResearchView> research = new ArrayList<>(Math.min(Math.max(researchCount, 0), 128));
		for (int i = 0; i < researchCount; i++) {
			research.add(new ResearchView(
					buffer.readUtf(128),
					buffer.readUtf(128),
					buffer.readBoolean(),
					buffer.readBoolean(),
					readMaterials(buffer),
					buffer.readVarInt(),
					buffer.readVarInt(),
					buffer.readBoolean()
			));
		}
		UpgradeView upgrade = new UpgradeView(
				buffer.readBoolean(),
				buffer.readBoolean(),
				readMaterials(buffer),
				buffer.readBoolean(),
				buffer.readBoolean(),
				buffer.readBoolean(),
				readMaterials(buffer),
				buffer.readBoolean()
		);
		return new TableSyncS2C(
				result,
				blocked,
				firstAttune,
				cantrip,
				aether,
				maxAether,
				wandTier,
				weightCap,
				attunedCap,
				rankCap,
				minRangeLevel,
				maxRangeLevel,
				minSizeLevel,
				maxSizeLevel,
				knownWords,
				pages,
				codex,
				research,
				upgrade
		);
	}

	private static void writeResult(RegistryFriendlyByteBuf buffer, ActionResult result) {
		buffer.writeUtf(result.action(), 64);
		buffer.writeBoolean(result.success());
		buffer.writeUtf(result.reason(), 128);
		buffer.writeUtf(result.detail(), 512);
		buffer.writeUtf(result.pageId(), 64);
		buffer.writeUtf(result.pageName(), 64);
		buffer.writeBoolean(result.adeptRequired());
	}

	private static ActionResult readResult(RegistryFriendlyByteBuf buffer) {
		return new ActionResult(
				buffer.readUtf(64),
				buffer.readBoolean(),
				buffer.readUtf(128),
				buffer.readUtf(512),
				buffer.readUtf(64),
				buffer.readUtf(64),
				buffer.readBoolean()
		);
	}

	private static void writePage(RegistryFriendlyByteBuf buffer, PageView page) {
		buffer.writeUUID(page.id());
		buffer.writeUtf(page.displayName(), 64);
		buffer.writeUtf(page.blueprint() == null ? "" : BlueprintCodec.encode(page.blueprint()), 2048);
		buffer.writeUtf(page.effectiveBlueprint() == null ? "" : BlueprintCodec.encode(page.effectiveBlueprint()), 2048);
		buffer.writeVarInt(page.rank());
		writeStrings(buffer, page.trials());
		writeStrings(buffer, page.completedTrials());
		buffer.writeUtf(page.mutation(), 128);
		buffer.writeUtf(page.forgeBiome(), 128);
		buffer.writeLong(page.createdAt());
		buffer.writeBoolean(page.attuned());
		buffer.writeBoolean(page.activeAttuned());
		buffer.writeVarInt(page.attunedIndex());
		buffer.writeVarInt(page.weight());
		buffer.writeVarInt(page.castAetherCost());
		buffer.writeVarInt(page.channelTicks());
		buffer.writeVarInt(page.cooldownTicks());
		buffer.writeUtf(page.effectSummary(), 512);
		buffer.writeBoolean(page.trialsComplete());
		buffer.writeVarInt(page.mutationOptions().size());
		for (MutationOptionView option : page.mutationOptions()) {
			buffer.writeUtf(option.id(), 128);
			buffer.writeVarInt(option.weightDelta());
			buffer.writeVarInt(option.totalWeight());
			buffer.writeBoolean(option.fitsCurrentWand());
			buffer.writeBoolean(option.fitsAdeptWand());
		}
		buffer.writeVarInt(page.voiceChannelTicks());
		buffer.writeVarInt(page.voiceCooldownTicks());
		buffer.writeBoolean(page.shoutAvailable());
		buffer.writeUtf(page.shoutReason(), 64);
		buffer.writeVarInt(page.shoutAetherCost());
		buffer.writeVarInt(page.shoutCooldownTicks());
		buffer.writeVarInt(page.shoutChannelTicks());
		buffer.writeDouble(page.shoutAreaBlocks());
		buffer.writeDouble(page.shoutExpectedDamage());
		buffer.writeBoolean(page.graph());
		buffer.writeUtf(page.documentJson(), 32768);
		buffer.writeUtf(page.effectiveDocumentJson(), 32768);
		buffer.writeVarInt(page.rulesVersion());
		buffer.writeVarInt(page.complexityUsed());
		buffer.writeVarInt(page.complexityLimit());
		buffer.writeVarInt(page.powerUsed());
		buffer.writeVarInt(page.powerLimit());
		buffer.writeBoolean(page.budgetWithin());
		buffer.writeUtf(page.requiredTier(), 64);
		buffer.writeUtf(page.shareCode(), 44000);
		buffer.writeBoolean(page.codexAvailable());
		writeStrings(buffer, page.formTags());
		writeStrings(buffer, page.effectTags());
		buffer.writeVarLong(page.completedCasts());
		buffer.writeVarLong(page.totalChannelTicks());
	}

	private static PageView readPage(RegistryFriendlyByteBuf buffer) {
		UUID id = buffer.readUUID();
		String displayName = buffer.readUtf(64);
		String blueprintJson = buffer.readUtf(2048);
		String effectiveJson = buffer.readUtf(2048);
		Blueprint blueprint = blueprintJson.isBlank() ? null : ForgeDraftC2S.decodeDraft(blueprintJson);
		Blueprint effective = effectiveJson.isBlank() ? null : ForgeDraftC2S.decodeDraft(effectiveJson);
		int rank = buffer.readVarInt();
		List<String> trials = readStrings(buffer);
		List<String> completed = readStrings(buffer);
		String mutation = buffer.readUtf(128);
		String biome = buffer.readUtf(128);
		long createdAt = buffer.readLong();
		boolean attuned = buffer.readBoolean();
		boolean active = buffer.readBoolean();
		int attunedIndex = buffer.readVarInt();
		int weight = buffer.readVarInt();
		int aetherCost = buffer.readVarInt();
		int channel = buffer.readVarInt();
		int cooldown = buffer.readVarInt();
		String summary = buffer.readUtf(512);
		boolean trialsComplete = buffer.readBoolean();
		int optionCount = buffer.readVarInt();
		List<MutationOptionView> options = new ArrayList<>(Math.min(Math.max(optionCount, 0), 8));
		for (int i = 0; i < optionCount; i++) {
			options.add(new MutationOptionView(
					buffer.readUtf(128),
					buffer.readVarInt(),
					buffer.readVarInt(),
					buffer.readBoolean(),
					buffer.readBoolean()
			));
		}
		int voiceChannel = buffer.readVarInt();
		int voiceCooldown = buffer.readVarInt();
		boolean shoutAvailable = buffer.readBoolean();
		String shoutReason = buffer.readUtf(64);
		int shoutAether = buffer.readVarInt();
		int shoutCooldown = buffer.readVarInt();
		int shoutChannel = buffer.readVarInt();
		double shoutArea = buffer.readDouble();
		double shoutDamage = buffer.readDouble();
		boolean graph = buffer.readBoolean();
		String documentJson = buffer.readUtf(32768);
		String effectiveDocumentJson = buffer.readUtf(32768);
		int rulesVersion = buffer.readVarInt();
		int complexityUsed = buffer.readVarInt();
		int complexityLimit = buffer.readVarInt();
		int powerUsed = buffer.readVarInt();
		int powerLimit = buffer.readVarInt();
		boolean budgetWithin = buffer.readBoolean();
		String requiredTier = buffer.readUtf(64);
		String shareCode = buffer.readUtf(44000);
		boolean codexAvailable = buffer.readBoolean();
		List<String> formTags = readTags(buffer);
		List<String> effectTags = readTags(buffer);
		long completedCasts = buffer.readVarLong();
		long totalChannelTicks = buffer.readVarLong();
		return new PageView(id, displayName, blueprint, effective, rank, trials, completed, mutation, biome,
				createdAt, attuned, active, attunedIndex, weight, aetherCost, channel, cooldown, summary,
				trialsComplete, options, voiceChannel, voiceCooldown,
				shoutAvailable, shoutReason, shoutAether, shoutCooldown, shoutChannel, shoutArea, shoutDamage,
				graph, documentJson, effectiveDocumentJson, rulesVersion, complexityUsed, complexityLimit,
				powerUsed, powerLimit, budgetWithin, requiredTier, shareCode, codexAvailable,
				formTags, effectTags, completedCasts, totalChannelTicks);
	}

	private static void writeMaterials(RegistryFriendlyByteBuf buffer, List<MaterialView> materials) {
		buffer.writeVarInt(materials.size());
		for (MaterialView material : materials) {
			buffer.writeUtf(material.itemId(), 128);
			buffer.writeVarInt(material.need());
			buffer.writeVarInt(material.have());
		}
	}

	private static List<MaterialView> readMaterials(RegistryFriendlyByteBuf buffer) {
		int count = buffer.readVarInt();
		List<MaterialView> materials = new ArrayList<>(Math.min(Math.max(count, 0), 32));
		for (int i = 0; i < count; i++) {
			materials.add(new MaterialView(buffer.readUtf(128), buffer.readVarInt(), buffer.readVarInt()));
		}
		return materials;
	}

	private static List<String> normalizeTags(List<String> values) {
		if (values == null || values.isEmpty()) {
			return List.of();
		}
		return values.stream()
				.filter(value -> value != null && !value.isBlank())
				.map(String::trim)
				.map(value -> value.length() > 128 ? value.substring(0, 128) : value)
				.distinct()
				.sorted()
				.limit(MAX_TAGS)
				.toList();
	}

	private static List<String> readTags(RegistryFriendlyByteBuf buffer) {
		int count = buffer.readVarInt();
		if (count < 0 || count > MAX_TAGS) {
			throw new IllegalArgumentException("Invalid table tag count: " + count);
		}
		List<String> values = new ArrayList<>(count);
		for (int i = 0; i < count; i++) {
			values.add(buffer.readUtf(128));
		}
		return values;
	}

	private static void writeStrings(RegistryFriendlyByteBuf buffer, List<String> values) {
		buffer.writeVarInt(values.size());
		for (String value : values) {
			buffer.writeUtf(value == null ? "" : value, 128);
		}
	}

	private static List<String> readStrings(RegistryFriendlyByteBuf buffer) {
		int count = buffer.readVarInt();
		List<String> values = new ArrayList<>(Math.min(Math.max(count, 0), 64));
		for (int i = 0; i < count; i++) {
			values.add(buffer.readUtf(128));
		}
		return values;
	}

	@Override
	public Type<TableSyncS2C> type() {
		return TYPE;
	}
}
