package dev.voicesorcery.network;

import java.util.UUID;

import dev.voicesorcery.VoiceSorcery;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Sets or clears (empty text) the spoken name of one owned page or the cantrip. */
public record VoiceAliasC2S(UUID pageId, String alias) implements CustomPacketPayload {
	public static final Type<VoiceAliasC2S> TYPE = new Type<>(VoiceSorcery.id("voice_alias"));
	public static final StreamCodec<RegistryFriendlyByteBuf, VoiceAliasC2S> STREAM_CODEC = CustomPacketPayload.codec(
			VoiceAliasC2S::write,
			VoiceAliasC2S::read
	);

	public VoiceAliasC2S {
		alias = alias == null ? "" : alias;
	}

	private void write(RegistryFriendlyByteBuf buffer) {
		buffer.writeBoolean(pageId != null);
		if (pageId != null) {
			buffer.writeUUID(pageId);
		}
		buffer.writeUtf(alias, 64);
	}

	private static VoiceAliasC2S read(RegistryFriendlyByteBuf buffer) {
		UUID pageId = buffer.readBoolean() ? buffer.readUUID() : null;
		return new VoiceAliasC2S(pageId, buffer.readUtf(64));
	}

	@Override
	public Type<VoiceAliasC2S> type() {
		return TYPE;
	}
}
