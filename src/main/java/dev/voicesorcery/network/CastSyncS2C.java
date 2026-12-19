package dev.voicesorcery.network;

import java.util.UUID;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.spell.CastMode;
import dev.voicesorcery.spell.CastState;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Authoritative cast snapshot sent to the caster. End ticks are absolute server
 * game-time ticks; delayTicks is the total accumulated channel extension.
 */
public record CastSyncS2C(
		UUID sessionId,
		UUID pageId,
		CastState state,
		long startGameTick,
		long endGameTick,
		int channelTicks,
		int delayTicks,
		String reason,
		CastMode mode,
		int aetherCost,
		int cooldownTicks,
		boolean shoutAvailable,
		String shoutReason
) implements CustomPacketPayload {
	public static final Type<CastSyncS2C> TYPE = new Type<>(VoiceSorcery.id("cast_sync"));
	public static final StreamCodec<RegistryFriendlyByteBuf, CastSyncS2C> STREAM_CODEC = CustomPacketPayload.codec(
			CastSyncS2C::write,
			CastSyncS2C::read
	);

	public CastSyncS2C {
		if (sessionId == null) {
			sessionId = new UUID(0L, 0L);
		}
		if (pageId == null) {
			pageId = new UUID(0L, 0L);
		}
		if (state == null) {
			state = CastState.REJECTED;
		}
		if (reason == null) {
			reason = "";
		}
		mode = CastMode.fromNullable(mode);
		aetherCost = Math.max(0, aetherCost);
		cooldownTicks = Math.max(0, cooldownTicks);
		shoutReason = shoutReason == null ? "" : shoutReason;
	}

	public CastSyncS2C(UUID sessionId, UUID pageId, CastState state, long startGameTick, long endGameTick,
			int channelTicks, int delayTicks, String reason) {
		this(sessionId, pageId, state, startGameTick, endGameTick, channelTicks, delayTicks, reason,
				CastMode.NORMAL, 0, 0, false, "");
	}

	private void write(RegistryFriendlyByteBuf buffer) {
		buffer.writeUUID(sessionId);
		buffer.writeUUID(pageId);
		buffer.writeVarInt(state.ordinal());
		buffer.writeLong(startGameTick);
		buffer.writeLong(endGameTick);
		buffer.writeVarInt(channelTicks);
		buffer.writeVarInt(delayTicks);
		buffer.writeUtf(reason, 64);
		buffer.writeVarInt(mode.ordinal());
		buffer.writeVarInt(aetherCost);
		buffer.writeVarInt(cooldownTicks);
		buffer.writeBoolean(shoutAvailable);
		buffer.writeUtf(shoutReason, 64);
	}

	private static CastSyncS2C read(RegistryFriendlyByteBuf buffer) {
		UUID sessionId = buffer.readUUID();
		UUID pageId = buffer.readUUID();
		CastState state = CastState.fromOrdinal(buffer.readVarInt());
		long start = buffer.readLong();
		long end = buffer.readLong();
		int channel = buffer.readVarInt();
		int delay = buffer.readVarInt();
		String reason = buffer.readUtf(64);
		CastMode mode = CastMode.fromOrdinal(buffer.readVarInt());
		int aether = buffer.readVarInt();
		int cooldown = buffer.readVarInt();
		boolean shoutAvailable = buffer.readBoolean();
		String shoutReason = buffer.readUtf(64);
		return new CastSyncS2C(sessionId, pageId, state, start, end, channel, delay, reason,
				mode, aether, cooldown, shoutAvailable, shoutReason);
	}

	@Override
	public Type<CastSyncS2C> type() {
		return TYPE;
	}
}
