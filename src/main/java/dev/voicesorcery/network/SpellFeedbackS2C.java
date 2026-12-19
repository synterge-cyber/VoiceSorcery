package dev.voicesorcery.network;

import dev.voicesorcery.VoiceSorcery;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Visual/audio-only spell cue broadcast to nearby clients (Flick launch and
 * impact, Ward shimmer/block, Blink arrival). Never carries gameplay authority:
 * costs, damage, and state remain in the existing server-authoritative paths.
 */
public record SpellFeedbackS2C(String kind, String effect, double x, double y, double z)
		implements CustomPacketPayload {
	public static final Type<SpellFeedbackS2C> TYPE = new Type<>(VoiceSorcery.id("spell_feedback"));
	public static final StreamCodec<RegistryFriendlyByteBuf, SpellFeedbackS2C> STREAM_CODEC = CustomPacketPayload.codec(
			SpellFeedbackS2C::write,
			SpellFeedbackS2C::read
	);

	public SpellFeedbackS2C {
		kind = kind == null ? "" : kind;
		effect = effect == null ? "" : effect;
	}

	private void write(RegistryFriendlyByteBuf buffer) {
		buffer.writeUtf(kind, 32);
		buffer.writeUtf(effect, 32);
		buffer.writeDouble(x);
		buffer.writeDouble(y);
		buffer.writeDouble(z);
	}

	private static SpellFeedbackS2C read(RegistryFriendlyByteBuf buffer) {
		return new SpellFeedbackS2C(
				buffer.readUtf(32),
				buffer.readUtf(32),
				buffer.readDouble(),
				buffer.readDouble(),
				buffer.readDouble()
		);
	}

	@Override
	public Type<SpellFeedbackS2C> type() {
		return TYPE;
	}
}
