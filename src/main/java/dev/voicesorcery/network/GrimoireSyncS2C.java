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
			double shoutExpectedDamage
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
		}

		public PageView(UUID id, String displayName, Blueprint blueprint, Blueprint effectiveBlueprint,
				int rank, List<String> trials, List<String> completedTrials, String mutation,
				String forgeBiome, long createdAt, boolean attuned, boolean activeAttuned, int weight,
				int castAetherCost, int channelTicks, int cooldownTicks, int voiceChannelTicks,
				int voiceCooldownTicks) {
			this(id, displayName, blueprint, effectiveBlueprint, rank, trials, completedTrials, mutation,
					forgeBiome, createdAt, attuned, activeAttuned, weight, castAetherCost, channelTicks,
					cooldownTicks, voiceChannelTicks, voiceCooldownTicks,
					false, "", 0, 0, 0, 0.0, 0.0);
		}
	}

	public record CodexView(
			String signature,
			Blueprint blueprint,
			long firstForgedAt,
			int inscriptionCount
	) {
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
		}
		buffer.writeVarInt(codex.size());
		for (CodexView entry : codex) {
			buffer.writeUtf(entry.signature(), 128);
			buffer.writeUtf(BlueprintCodec.encode(entry.blueprint()), 2048);
			buffer.writeLong(entry.firstForgedAt());
			buffer.writeVarInt(entry.inscriptionCount());
		}
		buffer.writeLong(syncGameTick);
	}

	private static GrimoireSyncS2C read(RegistryFriendlyByteBuf buffer) {
		int pageCount = buffer.readVarInt();
		List<PageView> pages = new ArrayList<>(Math.min(pageCount, 512));
		for (int i = 0; i < pageCount; i++) {
			pages.add(new PageView(
					buffer.readUUID(),
					buffer.readUtf(64),
					BlueprintCodec.decode(buffer.readUtf(2048)),
					BlueprintCodec.decode(buffer.readUtf(2048)),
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
					buffer.readDouble()
			));
		}
		int codexCount = buffer.readVarInt();
		List<CodexView> codex = new ArrayList<>(Math.min(codexCount, 1024));
		for (int i = 0; i < codexCount; i++) {
			codex.add(new CodexView(
					buffer.readUtf(128),
					BlueprintCodec.decode(buffer.readUtf(2048)),
					buffer.readLong(),
					buffer.readVarInt()
			));
		}
		return new GrimoireSyncS2C(pages, codex, buffer.readLong());
	}

	private static void writeStrings(RegistryFriendlyByteBuf buffer, List<String> values) {
		buffer.writeVarInt(values.size());
		for (String value : values) {
			buffer.writeUtf(value, 128);
		}
	}

	private static List<String> readStrings(RegistryFriendlyByteBuf buffer, int max) {
		int count = buffer.readVarInt();
		List<String> values = new ArrayList<>(Math.min(count, max));
		for (int i = 0; i < count; i++) {
			values.add(buffer.readUtf(128));
		}
		return values;
	}

	@Override
	public Type<GrimoireSyncS2C> type() {
		return TYPE;
	}
}
