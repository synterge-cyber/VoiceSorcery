package dev.voicesorcery.network;

import dev.voicesorcery.VoiceSorcery;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Request to attempt the Adept's Wand upgrade at the bound Arcane Table. */
public record TableUpgradeC2S() implements CustomPacketPayload {
	public static final TableUpgradeC2S INSTANCE = new TableUpgradeC2S();
	public static final Type<TableUpgradeC2S> TYPE = new Type<>(VoiceSorcery.id("table_upgrade"));
	public static final StreamCodec<RegistryFriendlyByteBuf, TableUpgradeC2S> STREAM_CODEC = CustomPacketPayload.codec(
			(payload, buffer) -> {
			},
			buffer -> INSTANCE
	);

	@Override
	public Type<TableUpgradeC2S> type() {
		return TYPE;
	}
}
