package dev.voicesorcery.network;

import java.util.UUID;

import dev.voicesorcery.VoiceSorcery;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Server validation result for a spoken-name edit. */
public record VoiceAliasResultS2C(UUID pageId, boolean success, String reason, String alias, String conflictName)
		implements CustomPacketPayload {
	public static final Type<VoiceAliasResultS2C> TYPE = new Type<>(VoiceSorcery.id("voice_alias_result"));
	public static final StreamCodec<RegistryFriendlyByteBuf, VoiceAliasResultS2C> STREAM_CODEC = CustomPacketPayload.codec(
			VoiceAliasResultS2C::write,
			VoiceAliasResultS2C::read
	);

	public VoiceAliasResultS2C {
		reason = reason == null ? "" : reason;
		alias = alias == null ? "" : alias;
		conflictName = conflictName == null ? "" : conflictName;
	}

	private void write(RegistryFriendlyByteBuf buffer) {
		buffer.writeBoolean(pageId != null);
		if (pageId != null) {
			buffer.writeUUID(pageId);
		}
		buffer.writeBoolean(success);
		buffer.writeUtf(reason, 48);
		buffer.writeUtf(alias, 64);
		buffer.writeUtf(conflictName, 64);
	}

	private static VoiceAliasResultS2C read(RegistryFriendlyByteBuf buffer) {
		UUID pageId = buffer.readBoolean() ? buffer.readUUID() : null;
		boolean success = buffer.readBoolean();
		return new VoiceAliasResultS2C(pageId, success, buffer.readUtf(48), buffer.readUtf(64), buffer.readUtf(64));
	}

	@Override
	public Type<VoiceAliasResultS2C> type() {
		return TYPE;
	}
}
