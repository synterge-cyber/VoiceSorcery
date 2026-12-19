package dev.voicesorcery.network;

import java.util.UUID;

import dev.voicesorcery.VoiceSorcery;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Table page/Codex/attunement/mutation action request. All fields are validated server-side. */
public record PageActionC2S(
		Action action,
		UUID pageId,
		String signature,
		String name,
		String mutationId,
		boolean confirmed
) implements CustomPacketPayload {
	public enum Action {
		FIRST_ATTUNE,
		ATTUNE,
		DETACH,
		DELETE,
		RENAME,
		FORGET_CODEX,
		CHOOSE_MUTATION;

		public static Action fromOrdinal(int ordinal) {
			Action[] values = values();
			return ordinal >= 0 && ordinal < values.length ? values[ordinal] : null;
		}
	}

	public static final Type<PageActionC2S> TYPE = new Type<>(VoiceSorcery.id("page_action"));
	public static final StreamCodec<RegistryFriendlyByteBuf, PageActionC2S> STREAM_CODEC = CustomPacketPayload.codec(
			PageActionC2S::write,
			PageActionC2S::read
	);

	public PageActionC2S {
		signature = signature == null ? "" : signature;
		name = name == null ? "" : name;
		mutationId = mutationId == null ? "" : mutationId;
	}

	private void write(RegistryFriendlyByteBuf buffer) {
		buffer.writeVarInt(action == null ? -1 : action.ordinal());
		buffer.writeBoolean(pageId != null);
		if (pageId != null) {
			buffer.writeUUID(pageId);
		}
		buffer.writeUtf(signature, 128);
		buffer.writeUtf(name, 128);
		buffer.writeUtf(mutationId, 128);
		buffer.writeBoolean(confirmed);
	}

	private static PageActionC2S read(RegistryFriendlyByteBuf buffer) {
		Action action = Action.fromOrdinal(buffer.readVarInt());
		UUID pageId = buffer.readBoolean() ? buffer.readUUID() : null;
		String signature = buffer.readUtf(128);
		String name = buffer.readUtf(128);
		String mutationId = buffer.readUtf(128);
		boolean confirmed = buffer.readBoolean();
		return new PageActionC2S(action, pageId, signature, name, mutationId, confirmed);
	}

	@Override
	public Type<PageActionC2S> type() {
		return TYPE;
	}
}
