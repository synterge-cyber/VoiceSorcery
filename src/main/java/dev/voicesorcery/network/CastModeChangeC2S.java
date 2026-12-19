package dev.voicesorcery.network;

import java.util.UUID;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.spell.CastMode;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Client intent to change the active channel's cast mode; server remains authoritative. */
public record CastModeChangeC2S(UUID sessionId, CastMode mode) implements CustomPacketPayload {
	public static final Type<CastModeChangeC2S> TYPE = new Type<>(VoiceSorcery.id("cast_mode_change"));
	public static final StreamCodec<RegistryFriendlyByteBuf, CastModeChangeC2S> STREAM_CODEC = CustomPacketPayload.codec(
			CastModeChangeC2S::write,
			CastModeChangeC2S::read
	);

	public CastModeChangeC2S {
		sessionId = sessionId == null ? new UUID(0L, 0L) : sessionId;
		mode = CastMode.fromNullable(mode);
	}

	private void write(RegistryFriendlyByteBuf buffer) {
		buffer.writeUUID(sessionId);
		buffer.writeVarInt(mode.ordinal());
	}

	private static CastModeChangeC2S read(RegistryFriendlyByteBuf buffer) {
		return new CastModeChangeC2S(buffer.readUUID(), CastMode.fromOrdinal(buffer.readVarInt()));
	}

	@Override
	public Type<CastModeChangeC2S> type() {
		return TYPE;
	}
}
