package dev.voicesorcery.network;

import java.util.UUID;

import dev.voicesorcery.VoiceSorcery;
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
		String reason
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
	}

	private static CastSyncS2C read(RegistryFriendlyByteBuf buffer) {
		return new CastSyncS2C(
				buffer.readUUID(),
				buffer.readUUID(),
				CastState.fromOrdinal(buffer.readVarInt()),
				buffer.readLong(),
				buffer.readLong(),
				buffer.readVarInt(),
				buffer.readVarInt(),
				buffer.readUtf(64)
		);
	}

	@Override
	public Type<CastSyncS2C> type() {
		return TYPE;
	}
}
