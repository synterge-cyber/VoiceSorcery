package dev.voicesorcery.network;

import java.util.UUID;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.spell.CastMode;
import dev.voicesorcery.spell.CastSource;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Client asks the server to begin channeling one attuned page. */
public record CastBeginC2S(UUID pageId, CastSource source, CastMode mode) implements CustomPacketPayload {
	public static final Type<CastBeginC2S> TYPE = new Type<>(VoiceSorcery.id("cast_begin"));
	public static final StreamCodec<RegistryFriendlyByteBuf, CastBeginC2S> STREAM_CODEC = CustomPacketPayload.codec(
			CastBeginC2S::write,
			CastBeginC2S::read
	);

	public CastBeginC2S(UUID pageId) {
		this(pageId, CastSource.KEYBOARD, CastMode.NORMAL);
	}

	public CastBeginC2S(UUID pageId, CastSource source) {
		this(pageId, source, CastMode.NORMAL);
	}

	public CastBeginC2S {
		if (pageId == null) {
			pageId = new UUID(0L, 0L);
		}
		source = CastSource.fromNullable(source);
		mode = CastMode.fromNullable(mode);
	}

	private void write(RegistryFriendlyByteBuf buffer) {
		buffer.writeUUID(pageId);
		buffer.writeBoolean(source == CastSource.VOICE);
		buffer.writeVarInt(mode.ordinal());
	}

	private static CastBeginC2S read(RegistryFriendlyByteBuf buffer) {
		UUID pageId = buffer.readUUID();
		CastSource source = CastSource.fromBoolean(buffer.readBoolean());
		CastMode mode = CastMode.fromOrdinal(buffer.readVarInt());
		return new CastBeginC2S(pageId, source, mode);
	}

	@Override
	public Type<CastBeginC2S> type() {
		return TYPE;
	}
}
