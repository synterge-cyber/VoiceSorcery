package dev.voicesorcery.network;

import dev.voicesorcery.VoiceSorcery;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Client asks the server-hosted spell architect to turn a short description into validated recipe candidates. */
public record SpellArchitectGenerateC2S(int requestId, String prompt) implements CustomPacketPayload {
	public static final int MAX_PROMPT_CHARS = 2000;

	public static final Type<SpellArchitectGenerateC2S> TYPE = new Type<>(
			VoiceSorcery.id("spell_architect_generate"));
	public static final StreamCodec<RegistryFriendlyByteBuf, SpellArchitectGenerateC2S> STREAM_CODEC =
			CustomPacketPayload.codec(SpellArchitectGenerateC2S::write, SpellArchitectGenerateC2S::read);

	public SpellArchitectGenerateC2S {
		prompt = prompt == null ? "" : (prompt.length() > MAX_PROMPT_CHARS
				? prompt.substring(0, MAX_PROMPT_CHARS) : prompt);
	}

	private void write(RegistryFriendlyByteBuf buffer) {
		buffer.writeVarInt(requestId);
		buffer.writeUtf(prompt, MAX_PROMPT_CHARS);
	}

	private static SpellArchitectGenerateC2S read(RegistryFriendlyByteBuf buffer) {
		return new SpellArchitectGenerateC2S(buffer.readVarInt(), buffer.readUtf(MAX_PROMPT_CHARS));
	}

	@Override
	public Type<SpellArchitectGenerateC2S> type() {
		return TYPE;
	}
}
