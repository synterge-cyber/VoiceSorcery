package dev.voicesorcery.network;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.program.SpellShareCode;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Client confirms an Advanced Forge inscription with a canonical document and signature. */
public record AdvancedForgeConfirmC2S(int requestId, String name, String canonicalJson, String signature)
		implements CustomPacketPayload {
	public static final int MAX_NAME = 64;
	public static final int MAX_SIGNATURE = 128;
	public static final Type<AdvancedForgeConfirmC2S> TYPE = new Type<>(VoiceSorcery.id("advanced_forge_confirm"));
	public static final StreamCodec<RegistryFriendlyByteBuf, AdvancedForgeConfirmC2S> STREAM_CODEC =
			CustomPacketPayload.codec(AdvancedForgeConfirmC2S::write, AdvancedForgeConfirmC2S::read);

	public AdvancedForgeConfirmC2S {
		name = name == null ? "" : name;
		canonicalJson = canonicalJson == null ? "" : canonicalJson;
		signature = signature == null ? "" : signature;
	}

	private void write(RegistryFriendlyByteBuf buffer) {
		buffer.writeVarInt(requestId);
		buffer.writeUtf(name, MAX_NAME);
		buffer.writeUtf(canonicalJson, SpellShareCode.MAX_CODE_CHARS);
		buffer.writeUtf(signature, MAX_SIGNATURE);
	}

	private static AdvancedForgeConfirmC2S read(RegistryFriendlyByteBuf buffer) {
		return new AdvancedForgeConfirmC2S(buffer.readVarInt(), buffer.readUtf(MAX_NAME),
				buffer.readUtf(SpellShareCode.MAX_CODE_CHARS), buffer.readUtf(MAX_SIGNATURE));
	}

	@Override
	public Type<AdvancedForgeConfirmC2S> type() {
		return TYPE;
	}
}
