package dev.voicesorcery.network;

import dev.voicesorcery.VoiceSorcery;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Client cancels its queued or running spell architect request. */
public record SpellArchitectCancelC2S(int requestId) implements CustomPacketPayload {
	public static final Type<SpellArchitectCancelC2S> TYPE = new Type<>(
			VoiceSorcery.id("spell_architect_cancel"));
	public static final StreamCodec<RegistryFriendlyByteBuf, SpellArchitectCancelC2S> STREAM_CODEC =
			CustomPacketPayload.codec(SpellArchitectCancelC2S::write, SpellArchitectCancelC2S::read);

	private void write(RegistryFriendlyByteBuf buffer) {
		buffer.writeVarInt(requestId);
	}

	private static SpellArchitectCancelC2S read(RegistryFriendlyByteBuf buffer) {
		return new SpellArchitectCancelC2S(buffer.readVarInt());
	}

	@Override
	public Type<SpellArchitectCancelC2S> type() {
		return TYPE;
	}
}
