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
			double shoutExpectedDamage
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
					voiceChannelTicks, voiceCooldownTicks, false, "", 0, 0, 0, 0.0, 0.0);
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
			String effectSummary
	) {
		public CodexView {
			signature = signature == null ? "" : signature;
			reinscribeError = reinscribeError == null ? "" : reinscribeError;
			effectSummary = effectSummary == null ? "" : effectSummary;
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
			buffer.writeUtf(BlueprintCodec.encode(entry.blueprint()), 2048);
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
			codex.add(new CodexView(
					buffer.readUtf(128),
					ForgeDraftC2S.decodeDraft(buffer.readUtf(2048)),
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
					buffer.readUtf(512)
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
		buffer.writeUtf(BlueprintCodec.encode(page.blueprint()), 2048);
		buffer.writeUtf(BlueprintCodec.encode(page.effectiveBlueprint()), 2048);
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
	}

	private static PageView readPage(RegistryFriendlyByteBuf buffer) {
		UUID id = buffer.readUUID();
		String displayName = buffer.readUtf(64);
		Blueprint blueprint = ForgeDraftC2S.decodeDraft(buffer.readUtf(2048));
		Blueprint effective = ForgeDraftC2S.decodeDraft(buffer.readUtf(2048));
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
		return new PageView(id, displayName, blueprint, effective, rank, trials, completed, mutation, biome,
				createdAt, attuned, active, attunedIndex, weight, aetherCost, channel, cooldown, summary,
				trialsComplete, options, voiceChannel, voiceCooldown,
				shoutAvailable, shoutReason, shoutAether, shoutCooldown, shoutChannel, shoutArea, shoutDamage);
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
