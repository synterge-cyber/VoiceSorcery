package dev.voicesorcery.network;

import dev.voicesorcery.VoiceSorcery;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Lightweight status handshake sent when the Advanced Forge tab opens. */
public record SpellArchitectStatusC2S() implements CustomPacketPayload {
	public static final SpellArchitectStatusC2S INSTANCE = new SpellArchitectStatusC2S();

	public static final Type<SpellArchitectStatusC2S> TYPE = new Type<>(
			VoiceSorcery.id("spell_architect_status"));
	public static final StreamCodec<RegistryFriendlyByteBuf, SpellArchitectStatusC2S> STREAM_CODEC =
			CustomPacketPayload.codec(SpellArchitectStatusC2S::write, SpellArchitectStatusC2S::read);

	private void write(RegistryFriendlyByteBuf buffer) {
	}

	private static SpellArchitectStatusC2S read(RegistryFriendlyByteBuf buffer) {
		return INSTANCE;
	}

	@Override
	public Type<SpellArchitectStatusC2S> type() {
		return TYPE;
	}
}
