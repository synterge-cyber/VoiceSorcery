package dev.voicesorcery.network;

import java.util.List;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.blueprint.BlueprintCodec;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Client request for a server-computed Forge tab preview of a draft blueprint and display name. */
public record ForgeDraftC2S(int requestId, Blueprint draft, String name) implements CustomPacketPayload {
	public static final Type<ForgeDraftC2S> TYPE = new Type<>(VoiceSorcery.id("forge_draft"));
	public static final StreamCodec<RegistryFriendlyByteBuf, ForgeDraftC2S> STREAM_CODEC = CustomPacketPayload.codec(
			ForgeDraftC2S::write,
			ForgeDraftC2S::read
	);

	public ForgeDraftC2S {
		if (name == null) {
			name = "";
		}
		if (draft == null) {
			draft = invalidDraft();
		}
	}

	private void write(RegistryFriendlyByteBuf buffer) {
		buffer.writeVarInt(requestId);
		buffer.writeUtf(encodeDraft(draft), 2048);
		buffer.writeUtf(name, 128);
	}

	private static ForgeDraftC2S read(RegistryFriendlyByteBuf buffer) {
		int requestId = buffer.readVarInt();
		Blueprint draft = decodeDraft(buffer.readUtf(2048));
		String name = buffer.readUtf(128);
		return new ForgeDraftC2S(requestId, draft, name);
	}

	static String encodeDraft(Blueprint draft) {
		return draft == null ? "" : BlueprintCodec.encode(draft);
	}

	static Blueprint decodeDraft(String encoded) {
		if (encoded == null || encoded.isEmpty()) {
			return invalidDraft();
		}
		try {
			return BlueprintCodec.decode(encoded);
		} catch (RuntimeException exception) {
			return invalidDraft();
		}
	}

	static Blueprint invalidDraft() {
		return new Blueprint(-1, null, null, List.of(), 0, 0, null);
	}

	@Override
	public Type<ForgeDraftC2S> type() {
		return TYPE;
	}
}
