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

/** Owner-only server view of pages and Codex entries. */
public record GrimoireSyncS2C(
		List<PageView> pages,
		List<CodexView> codex,
		long syncGameTick
) implements CustomPacketPayload {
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
			int weight,
			int castAetherCost,
			int channelTicks,
			int cooldownTicks,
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
			long completedCasts,
			long totalChannelTicks
	) {
		public PageView {
			displayName = displayName == null ? "" : displayName;
			trials = trials == null ? List.of() : List.copyOf(trials);
			completedTrials = completedTrials == null ? List.of() : List.copyOf(completedTrials);
			mutation = mutation == null ? "" : mutation;
			forgeBiome = forgeBiome == null ? "" : forgeBiome;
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
			completedCasts = Math.max(0L, completedCasts);
			totalChannelTicks = Math.max(0L, totalChannelTicks);
		}

		/** Backwards-compatible constructor for fixtures predating CR-001 cast statistics. */
		public PageView(UUID id, String displayName, Blueprint blueprint, Blueprint effectiveBlueprint,
				int rank, List<String> trials, List<String> completedTrials, String mutation,
				String forgeBiome, long createdAt, boolean attuned, boolean activeAttuned, int weight,
				int castAetherCost, int channelTicks, int cooldownTicks, int voiceChannelTicks,
				int voiceCooldownTicks, boolean shoutAvailable, String shoutReason, int shoutAetherCost,
				int shoutCooldownTicks, int shoutChannelTicks, double shoutAreaBlocks,
				double shoutExpectedDamage, boolean graph, String documentJson,
				String effectiveDocumentJson, int rulesVersion, int complexityUsed,
				int complexityLimit, int powerUsed, int powerLimit, boolean budgetWithin,
				String requiredTier, String shareCode, boolean codexAvailable) {
			this(id, displayName, blueprint, effectiveBlueprint, rank, trials, completedTrials,
					mutation, forgeBiome, createdAt, attuned, activeAttuned, weight, castAetherCost,
					channelTicks, cooldownTicks, voiceChannelTicks, voiceCooldownTicks,
					shoutAvailable, shoutReason, shoutAetherCost, shoutCooldownTicks,
					shoutChannelTicks, shoutAreaBlocks, shoutExpectedDamage,
					graph, documentJson, effectiveDocumentJson, rulesVersion, complexityUsed,
					complexityLimit, powerUsed, powerLimit, budgetWithin, requiredTier, shareCode,
					codexAvailable, 0L, 0L);
		}

		public PageView(UUID id, String displayName, Blueprint blueprint, Blueprint effectiveBlueprint,
				int rank, List<String> trials, List<String> completedTrials, String mutation,
				String forgeBiome, long createdAt, boolean attuned, boolean activeAttuned, int weight,
				int castAetherCost, int channelTicks, int cooldownTicks, int voiceChannelTicks,
				int voiceCooldownTicks) {
			this(id, displayName, blueprint, effectiveBlueprint, rank, trials, completedTrials, mutation,
					forgeBiome, createdAt, attuned, activeAttuned, weight, castAetherCost, channelTicks,
					cooldownTicks, voiceChannelTicks, voiceCooldownTicks,
					false, "", 0, 0, 0, 0.0, 0.0,
					false, "", "", 0, 0, 0, 0, 0, true, "", "", true);
		}

		public PageView(UUID id, String displayName, Blueprint blueprint, Blueprint effectiveBlueprint,
				int rank, List<String> trials, List<String> completedTrials, String mutation,
				String forgeBiome, long createdAt, boolean attuned, boolean activeAttuned, int weight,
				int castAetherCost, int channelTicks, int cooldownTicks, int voiceChannelTicks,
				int voiceCooldownTicks, boolean shoutAvailable, String shoutReason, int shoutAetherCost,
				int shoutCooldownTicks, int shoutChannelTicks, double shoutAreaBlocks,
				double shoutExpectedDamage) {
			this(id, displayName, blueprint, effectiveBlueprint, rank, trials, completedTrials, mutation,
					forgeBiome, createdAt, attuned, activeAttuned, weight, castAetherCost, channelTicks,
					cooldownTicks, voiceChannelTicks, voiceCooldownTicks,
					shoutAvailable, shoutReason, shoutAetherCost, shoutCooldownTicks, shoutChannelTicks,
					shoutAreaBlocks, shoutExpectedDamage,
					false, "", "", 0, 0, 0, 0, 0, true, "", "", true);
		}
	}

	public record CodexView(
			String signature,
			Blueprint blueprint,
			long firstForgedAt,
			int inscriptionCount,
			boolean graph,
			String documentJson,
			int rulesVersion,
			String shareCode
	) {
		public CodexView {
			documentJson = documentJson == null ? "" : documentJson;
			rulesVersion = Math.max(0, rulesVersion);
			shareCode = shareCode == null ? "" : shareCode;
		}

		public CodexView(String signature, Blueprint blueprint, long firstForgedAt, int inscriptionCount) {
			this(signature, blueprint, firstForgedAt, inscriptionCount, false, "", 1, "");
		}
	}

	public static final Type<GrimoireSyncS2C> TYPE = new Type<>(VoiceSorcery.id("grimoire_sync"));
	public static final StreamCodec<RegistryFriendlyByteBuf, GrimoireSyncS2C> STREAM_CODEC = CustomPacketPayload.codec(
			GrimoireSyncS2C::write,
			GrimoireSyncS2C::read
	);

	public GrimoireSyncS2C {
		pages = pages == null ? List.of() : List.copyOf(pages);
		codex = codex == null ? List.of() : List.copyOf(codex);
	}

	private void write(RegistryFriendlyByteBuf buffer) {
		buffer.writeVarInt(pages.size());
		for (PageView page : pages) {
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
			buffer.writeVarInt(page.weight());
			buffer.writeVarInt(page.castAetherCost());
			buffer.writeVarInt(page.channelTicks());
			buffer.writeVarInt(page.cooldownTicks());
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
			buffer.writeVarLong(page.completedCasts());
			buffer.writeVarLong(page.totalChannelTicks());
		}
		buffer.writeVarInt(codex.size());
		for (CodexView entry : codex) {
			buffer.writeUtf(entry.signature(), 128);
			buffer.writeUtf(entry.blueprint() == null ? "" : BlueprintCodec.encode(entry.blueprint()), 2048);
			buffer.writeLong(entry.firstForgedAt());
			buffer.writeVarInt(entry.inscriptionCount());
			buffer.writeBoolean(entry.graph());
			buffer.writeUtf(entry.documentJson(), 32768);
			buffer.writeVarInt(entry.rulesVersion());
			buffer.writeUtf(entry.shareCode(), 44000);
		}
		buffer.writeLong(syncGameTick);
	}

	private static GrimoireSyncS2C read(RegistryFriendlyByteBuf buffer) {
		int pageCount = readBoundedCount(buffer, 512, "pages");
		List<PageView> pages = new ArrayList<>(pageCount);
		for (int i = 0; i < pageCount; i++) {
			pages.add(new PageView(
					buffer.readUUID(),
					buffer.readUtf(64),
					decodeBlueprintOrNull(buffer.readUtf(2048)),
					decodeBlueprintOrNull(buffer.readUtf(2048)),
					buffer.readVarInt(),
					readStrings(buffer, 16),
					readStrings(buffer, 16),
					buffer.readUtf(128),
					buffer.readUtf(128),
					buffer.readLong(),
					buffer.readBoolean(),
					buffer.readBoolean(),
					buffer.readVarInt(),
					buffer.readVarInt(),
					buffer.readVarInt(),
					buffer.readVarInt(),
					buffer.readVarInt(),
					buffer.readVarInt(),
					buffer.readBoolean(),
					buffer.readUtf(64),
					buffer.readVarInt(),
					buffer.readVarInt(),
					buffer.readVarInt(),
					buffer.readDouble(),
					buffer.readDouble(),
					buffer.readBoolean(),
					buffer.readUtf(32768),
					buffer.readUtf(32768),
					buffer.readVarInt(),
					buffer.readVarInt(),
					buffer.readVarInt(),
					buffer.readVarInt(),
					buffer.readVarInt(),
					buffer.readBoolean(),
					buffer.readUtf(64),
					buffer.readUtf(44000),
					buffer.readBoolean(),
					buffer.readVarLong(),
					buffer.readVarLong()
			));
		}
		int codexCount = readBoundedCount(buffer, 1024, "codex");
		List<CodexView> codex = new ArrayList<>(codexCount);
		for (int i = 0; i < codexCount; i++) {
			codex.add(new CodexView(
					buffer.readUtf(128),
					decodeBlueprintOrNull(buffer.readUtf(2048)),
					buffer.readLong(),
					buffer.readVarInt(),
					buffer.readBoolean(),
					buffer.readUtf(32768),
					buffer.readVarInt(),
					buffer.readUtf(44000)
			));
		}
		return new GrimoireSyncS2C(pages, codex, buffer.readLong());
	}

	private static Blueprint decodeBlueprintOrNull(String json) {
		if (json == null || json.isBlank()) {
			return null;
		}
		try {
			return BlueprintCodec.decode(json);
		} catch (RuntimeException exception) {
			return null;
		}
	}

	private static void writeStrings(RegistryFriendlyByteBuf buffer, List<String> values) {
		buffer.writeVarInt(values.size());
		for (String value : values) {
			buffer.writeUtf(value, 128);
		}
	}

	private static List<String> readStrings(RegistryFriendlyByteBuf buffer, int max) {
		int count = readBoundedCount(buffer, max, "strings");
		List<String> values = new ArrayList<>(count);
		for (int i = 0; i < count; i++) {
			values.add(buffer.readUtf(128));
		}
		return values;
	}

	private static int readBoundedCount(RegistryFriendlyByteBuf buffer, int max, String label) {
		int count = buffer.readVarInt();
		if (count < 0 || count > max) {
			throw new IllegalArgumentException("Invalid grimoire " + label + " count: " + count);
		}
		return count;
	}

	@Override
	public Type<GrimoireSyncS2C> type() {
		return TYPE;
	}
}
