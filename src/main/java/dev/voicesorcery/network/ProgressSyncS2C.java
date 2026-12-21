package dev.voicesorcery.network;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import dev.voicesorcery.VoiceSorcery;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Owner-only server view of Words, Aether, attunement and cooldowns. */
public record ProgressSyncS2C(
		int aether,
		int maxAether,
		boolean firstAttunementComplete,
		boolean cantripEnrolled,
		List<String> knownWords,
		List<UUID> attunedOrder,
		List<CooldownEntry> cooldowns,
		long lastCastGameTick,
		long syncGameTick,
		int cantripWeight,
		int cantripAetherCost,
		int cantripChannelTicks,
		int cantripCooldownTicks,
		int cantripVoiceChannelTicks,
		int cantripVoiceCooldownTicks,
		boolean cantripShoutAvailable,
		int cantripShoutAetherCost,
		int cantripShoutCooldownTicks,
		int cantripShoutChannelTicks
) implements CustomPacketPayload {
	public record CooldownEntry(UUID pageId, long endGameTick) {
	}

	public static final Type<ProgressSyncS2C> TYPE = new Type<>(VoiceSorcery.id("progress_sync"));
	public static final StreamCodec<RegistryFriendlyByteBuf, ProgressSyncS2C> STREAM_CODEC = CustomPacketPayload.codec(
			ProgressSyncS2C::write,
			ProgressSyncS2C::read
	);

	public ProgressSyncS2C {
		knownWords = knownWords == null ? List.of() : List.copyOf(knownWords);
		attunedOrder = attunedOrder == null ? List.of() : List.copyOf(attunedOrder);
		cooldowns = cooldowns == null ? List.of() : List.copyOf(cooldowns);
		cantripVoiceChannelTicks = Math.max(0, cantripVoiceChannelTicks);
		cantripVoiceCooldownTicks = Math.max(0, cantripVoiceCooldownTicks);
		cantripShoutAetherCost = Math.max(0, cantripShoutAetherCost);
		cantripShoutCooldownTicks = Math.max(0, cantripShoutCooldownTicks);
		cantripShoutChannelTicks = Math.max(0, cantripShoutChannelTicks);
	}

	public ProgressSyncS2C(int aether, int maxAether, boolean firstAttunementComplete, boolean cantripEnrolled,
			List<String> knownWords, List<UUID> attunedOrder, List<CooldownEntry> cooldowns,
			long lastCastGameTick, long syncGameTick, int cantripWeight, int cantripAetherCost,
			int cantripChannelTicks, int cantripCooldownTicks, int cantripVoiceChannelTicks,
			int cantripVoiceCooldownTicks) {
		this(aether, maxAether, firstAttunementComplete, cantripEnrolled, knownWords, attunedOrder,
				cooldowns, lastCastGameTick, syncGameTick, cantripWeight, cantripAetherCost,
				cantripChannelTicks, cantripCooldownTicks, cantripVoiceChannelTicks,
				cantripVoiceCooldownTicks, false, 0, 0, 0);
	}

	private void write(RegistryFriendlyByteBuf buffer) {
		buffer.writeVarInt(aether);
		buffer.writeVarInt(maxAether);
		buffer.writeBoolean(firstAttunementComplete);
		buffer.writeBoolean(cantripEnrolled);
		buffer.writeVarInt(knownWords.size());
		for (String word : knownWords) {
			buffer.writeUtf(word, 128);
		}
		buffer.writeVarInt(attunedOrder.size());
		for (UUID id : attunedOrder) {
			buffer.writeUUID(id);
		}
		buffer.writeVarInt(cooldowns.size());
		for (CooldownEntry entry : cooldowns) {
			buffer.writeUUID(entry.pageId());
			buffer.writeLong(entry.endGameTick());
		}
		buffer.writeLong(lastCastGameTick);
		buffer.writeLong(syncGameTick);
		buffer.writeVarInt(cantripWeight);
		buffer.writeVarInt(cantripAetherCost);
		buffer.writeVarInt(cantripChannelTicks);
		buffer.writeVarInt(cantripCooldownTicks);
		buffer.writeVarInt(cantripVoiceChannelTicks);
		buffer.writeVarInt(cantripVoiceCooldownTicks);
		buffer.writeBoolean(cantripShoutAvailable);
		buffer.writeVarInt(cantripShoutAetherCost);
		buffer.writeVarInt(cantripShoutCooldownTicks);
		buffer.writeVarInt(cantripShoutChannelTicks);
	}

	private static ProgressSyncS2C read(RegistryFriendlyByteBuf buffer) {
		int aether = buffer.readVarInt();
		int maxAether = buffer.readVarInt();
		boolean firstAttune = buffer.readBoolean();
		boolean cantrip = buffer.readBoolean();
		int knownCount = readBoundedCount(buffer, 64, "known words");
		List<String> known = new ArrayList<>(knownCount);
		for (int i = 0; i < knownCount; i++) {
			known.add(buffer.readUtf(128));
		}
		int attunedCount = readBoundedCount(buffer, 256, "attuned pages");
		List<UUID> attuned = new ArrayList<>(attunedCount);
		for (int i = 0; i < attunedCount; i++) {
			attuned.add(buffer.readUUID());
		}
		int cooldownCount = readBoundedCount(buffer, 512, "cooldowns");
		List<CooldownEntry> cooldowns = new ArrayList<>(cooldownCount);
		for (int i = 0; i < cooldownCount; i++) {
			cooldowns.add(new CooldownEntry(buffer.readUUID(), buffer.readLong()));
		}
		return new ProgressSyncS2C(
				aether,
				maxAether,
				firstAttune,
				cantrip,
				known,
				attuned,
				cooldowns,
				buffer.readLong(),
				buffer.readLong(),
				buffer.readVarInt(),
				buffer.readVarInt(),
				buffer.readVarInt(),
				buffer.readVarInt(),
				buffer.readVarInt(),
				buffer.readVarInt(),
				buffer.readBoolean(),
				buffer.readVarInt(),
				buffer.readVarInt(),
				buffer.readVarInt()
		);
	}

	private static int readBoundedCount(RegistryFriendlyByteBuf buffer, int max, String label) {
		int count = buffer.readVarInt();
		if (count < 0 || count > max) {
			throw new IllegalArgumentException("Invalid progress " + label + " count: " + count);
		}
		return count;
	}

	@Override
	public Type<ProgressSyncS2C> type() {
		return TYPE;
	}
}
