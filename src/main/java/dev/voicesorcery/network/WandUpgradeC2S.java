package dev.voicesorcery.network;

import dev.voicesorcery.VoiceSorcery;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Request to attempt a wand tier upgrade at the bound Arcane Table. */
public record WandUpgradeC2S(Target target) implements CustomPacketPayload {
	public enum Target {
		ADEPT,
		MASTERS;

		public static Target fromOrdinal(int ordinal) {
			Target[] values = values();
			return ordinal >= 0 && ordinal < values.length ? values[ordinal] : ADEPT;
		}
	}

	public static final Type<WandUpgradeC2S> TYPE = new Type<>(VoiceSorcery.id("wand_upgrade"));
	public static final StreamCodec<RegistryFriendlyByteBuf, WandUpgradeC2S> STREAM_CODEC = CustomPacketPayload.codec(
			WandUpgradeC2S::write,
			WandUpgradeC2S::read
	);

	public WandUpgradeC2S {
		target = target == null ? Target.ADEPT : target;
	}

	private void write(RegistryFriendlyByteBuf buffer) {
		buffer.writeVarInt(target.ordinal());
	}

	private static WandUpgradeC2S read(RegistryFriendlyByteBuf buffer) {
		return new WandUpgradeC2S(Target.fromOrdinal(buffer.readVarInt()));
	}

	@Override
	public Type<WandUpgradeC2S> type() {
		return TYPE;
	}
}
