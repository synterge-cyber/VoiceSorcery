package dev.voicesorcery.network;

import dev.voicesorcery.VoiceSorcery;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** A short 16 kHz mono PCM16 utterance captured while the player holds the wand gesture. */
public record VoiceAudioC2S(int requestId, byte[] pcm16) implements CustomPacketPayload {
	public static final int MAX_AUDIO_BYTES = 5_000 * 32;

	public static final Type<VoiceAudioC2S> TYPE = new Type<>(VoiceSorcery.id("voice_audio"));
	public static final StreamCodec<RegistryFriendlyByteBuf, VoiceAudioC2S> STREAM_CODEC = CustomPacketPayload.codec(
			VoiceAudioC2S::write,
			VoiceAudioC2S::read
	);

	public VoiceAudioC2S {
		pcm16 = pcm16 == null ? new byte[0] : pcm16;
	}

	private void write(RegistryFriendlyByteBuf buffer) {
		buffer.writeVarInt(requestId);
		buffer.writeByteArray(pcm16);
	}

	private static VoiceAudioC2S read(RegistryFriendlyByteBuf buffer) {
		int requestId = buffer.readVarInt();
		byte[] pcm = buffer.readByteArray(MAX_AUDIO_BYTES);
		return new VoiceAudioC2S(requestId, pcm);
	}

	@Override
	public Type<VoiceAudioC2S> type() {
		return TYPE;
	}
}
