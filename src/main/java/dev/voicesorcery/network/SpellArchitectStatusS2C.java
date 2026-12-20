package dev.voicesorcery.network;

import dev.voicesorcery.VoiceSorcery;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Server answer to the spell architect status handshake, driven by config and cached health only. */
public record SpellArchitectStatusS2C(boolean enabled, boolean reachable, boolean experimental, String detailKey)
		implements CustomPacketPayload {
	public static final int MAX_DETAIL = 200;

	public static final Type<SpellArchitectStatusS2C> TYPE = new Type<>(
			VoiceSorcery.id("spell_architect_status_view"));
	public static final StreamCodec<RegistryFriendlyByteBuf, SpellArchitectStatusS2C> STREAM_CODEC =
			CustomPacketPayload.codec(SpellArchitectStatusS2C::write, SpellArchitectStatusS2C::read);

	public SpellArchitectStatusS2C {
		detailKey = bound(detailKey, MAX_DETAIL);
	}

	private static String bound(String raw, int max) {
		String value = raw == null ? "" : raw;
		return value.length() > max ? value.substring(0, max) : value;
	}

	private void write(RegistryFriendlyByteBuf buffer) {
		buffer.writeBoolean(enabled);
		buffer.writeBoolean(reachable);
		buffer.writeBoolean(experimental);
		buffer.writeUtf(detailKey, MAX_DETAIL);
	}

	private static SpellArchitectStatusS2C read(RegistryFriendlyByteBuf buffer) {
		return new SpellArchitectStatusS2C(buffer.readBoolean(), buffer.readBoolean(), buffer.readBoolean(),
				buffer.readUtf(MAX_DETAIL));
	}

	@Override
	public Type<SpellArchitectStatusS2C> type() {
		return TYPE;
	}
}
