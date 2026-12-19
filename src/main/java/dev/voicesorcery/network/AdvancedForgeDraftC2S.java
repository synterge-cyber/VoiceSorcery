package dev.voicesorcery.network;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.program.SpellShareCode;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Client submits a schema-2 draft (canonical JSON or VS2 share code) for server preview. */
public record AdvancedForgeDraftC2S(int requestId, String name, String documentJson) implements CustomPacketPayload {
	public static final int MAX_NAME = 64;
	public static final int MAX_DOCUMENT = SpellShareCode.MAX_DOCUMENT_CHARS;
	public static final int MAX_SHARE_CODE = SpellShareCode.MAX_CODE_CHARS;
	public static final Type<AdvancedForgeDraftC2S> TYPE = new Type<>(VoiceSorcery.id("advanced_forge_draft"));
	public static final StreamCodec<RegistryFriendlyByteBuf, AdvancedForgeDraftC2S> STREAM_CODEC =
			CustomPacketPayload.codec(AdvancedForgeDraftC2S::write, AdvancedForgeDraftC2S::read);

	public AdvancedForgeDraftC2S {
		name = name == null ? "" : name;
		documentJson = documentJson == null ? "" : documentJson;
	}

	private void write(RegistryFriendlyByteBuf buffer) {
		buffer.writeVarInt(requestId);
		buffer.writeUtf(name, MAX_NAME);
		buffer.writeUtf(documentJson, MAX_SHARE_CODE);
	}

	private static AdvancedForgeDraftC2S read(RegistryFriendlyByteBuf buffer) {
		return new AdvancedForgeDraftC2S(buffer.readVarInt(), buffer.readUtf(MAX_NAME),
				buffer.readUtf(MAX_SHARE_CODE));
	}

	@Override
	public Type<AdvancedForgeDraftC2S> type() {
		return TYPE;
	}
}
