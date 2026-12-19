package dev.voicesorcery.network;

import dev.voicesorcery.VoiceSorcery;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Request to research one Word at the Arcane Table. */
public record ResearchC2S(String wordId) implements CustomPacketPayload {
	public static final Type<ResearchC2S> TYPE = new Type<>(VoiceSorcery.id("research"));
	public static final StreamCodec<RegistryFriendlyByteBuf, ResearchC2S> STREAM_CODEC = CustomPacketPayload.codec(
			ResearchC2S::write,
			ResearchC2S::read
	);

	public ResearchC2S {
		wordId = wordId == null ? "" : wordId;
	}

	private void write(RegistryFriendlyByteBuf buffer) {
		buffer.writeUtf(wordId, 128);
	}

	private static ResearchC2S read(RegistryFriendlyByteBuf buffer) {
		return new ResearchC2S(buffer.readUtf(128));
	}

	@Override
	public Type<ResearchC2S> type() {
		return TYPE;
	}
}
