package dev.voicesorcery.network;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.blueprint.Blueprint;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Confirm forging a draft as a new page, or re-inscribing a known Codex blueprint. */
public record ForgeConfirmC2S(Mode mode, Blueprint draft, String signature, String name) implements CustomPacketPayload {
	public enum Mode {
		FORGE,
		REINSCRIBE;

		public static Mode fromOrdinal(int ordinal) {
			Mode[] values = values();
			return ordinal >= 0 && ordinal < values.length ? values[ordinal] : null;
		}
	}

	public static final Type<ForgeConfirmC2S> TYPE = new Type<>(VoiceSorcery.id("forge_confirm"));
	public static final StreamCodec<RegistryFriendlyByteBuf, ForgeConfirmC2S> STREAM_CODEC = CustomPacketPayload.codec(
			ForgeConfirmC2S::write,
			ForgeConfirmC2S::read
	);

	public ForgeConfirmC2S {
		signature = signature == null ? "" : signature;
		name = name == null ? "" : name;
	}

	private void write(RegistryFriendlyByteBuf buffer) {
		buffer.writeVarInt(mode == null ? -1 : mode.ordinal());
		buffer.writeUtf(ForgeDraftC2S.encodeDraft(draft), 2048);
		buffer.writeUtf(signature, 128);
		buffer.writeUtf(name, 128);
	}

	private static ForgeConfirmC2S read(RegistryFriendlyByteBuf buffer) {
		Mode mode = Mode.fromOrdinal(buffer.readVarInt());
		Blueprint draft = ForgeDraftC2S.decodeDraft(buffer.readUtf(2048));
		String signature = buffer.readUtf(128);
		String name = buffer.readUtf(128);
		return new ForgeConfirmC2S(mode, draft, signature, name);
	}

	@Override
	public Type<ForgeConfirmC2S> type() {
		return TYPE;
	}
}
