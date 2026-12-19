package dev.voicesorcery.network;

import java.util.UUID;

import dev.voicesorcery.VoiceSorcery;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Client asks to cancel its active channel before completion (free). */
public record CastCancelC2S(UUID sessionId) implements CustomPacketPayload {
	public static final Type<CastCancelC2S> TYPE = new Type<>(VoiceSorcery.id("cast_cancel"));
	public static final StreamCodec<RegistryFriendlyByteBuf, CastCancelC2S> STREAM_CODEC = CustomPacketPayload.codec(
			CastCancelC2S::write,
			CastCancelC2S::read
	);

	public CastCancelC2S {
		if (sessionId == null) {
			sessionId = new UUID(0L, 0L);
		}
	}

	private void write(RegistryFriendlyByteBuf buffer) {
		buffer.writeUUID(sessionId);
	}

	private static CastCancelC2S read(RegistryFriendlyByteBuf buffer) {
		return new CastCancelC2S(buffer.readUUID());
	}

	@Override
	public Type<CastCancelC2S> type() {
		return TYPE;
	}
}
