package dev.voicesorcery.network;

import java.util.UUID;

import dev.voicesorcery.VoiceSorcery;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.jetbrains.annotations.Nullable;

/** Result of one voice request. Only MATCH carries a page id. */
public record VoiceResultS2C(int requestId, Status status, @Nullable UUID pageId, int latencyMs)
		implements CustomPacketPayload {
	public enum Status {
		MATCH,
		NO_MATCH,
		NO_ALIAS,
		BUSY,
		UNAVAILABLE,
		TIMEOUT,
		ERROR;

		public static Status fromOrdinal(int ordinal) {
			Status[] values = values();
			return ordinal >= 0 && ordinal < values.length ? values[ordinal] : ERROR;
		}
	}

	public static final Type<VoiceResultS2C> TYPE = new Type<>(VoiceSorcery.id("voice_result"));
	public static final StreamCodec<RegistryFriendlyByteBuf, VoiceResultS2C> STREAM_CODEC = CustomPacketPayload.codec(
			VoiceResultS2C::write,
			VoiceResultS2C::read
	);

	public VoiceResultS2C {
		status = status == null ? Status.ERROR : status;
	}

	private void write(RegistryFriendlyByteBuf buffer) {
		buffer.writeVarInt(requestId);
		buffer.writeVarInt(status.ordinal());
		buffer.writeBoolean(pageId != null);
		if (pageId != null) {
			buffer.writeUUID(pageId);
		}
		buffer.writeVarInt(Math.max(0, latencyMs));
	}

	private static VoiceResultS2C read(RegistryFriendlyByteBuf buffer) {
		int requestId = buffer.readVarInt();
		Status status = Status.fromOrdinal(buffer.readVarInt());
		UUID pageId = buffer.readBoolean() ? buffer.readUUID() : null;
		int latencyMs = buffer.readVarInt();
		return new VoiceResultS2C(requestId, status, pageId, latencyMs);
	}

	@Override
	public Type<VoiceResultS2C> type() {
		return TYPE;
	}
}
