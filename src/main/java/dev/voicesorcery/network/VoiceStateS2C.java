package dev.voicesorcery.network;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import dev.voicesorcery.VoiceSorcery;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Owner-only view of host voice availability and this player's spoken names. */
public record VoiceStateS2C(boolean available, List<AliasEntry> aliases) implements CustomPacketPayload {
	public record AliasEntry(UUID pageId, String alias) {
		public AliasEntry {
			alias = alias == null ? "" : alias;
		}
	}

	public static final Type<VoiceStateS2C> TYPE = new Type<>(VoiceSorcery.id("voice_state"));
	public static final StreamCodec<RegistryFriendlyByteBuf, VoiceStateS2C> STREAM_CODEC = CustomPacketPayload.codec(
			VoiceStateS2C::write,
			VoiceStateS2C::read
	);

	public VoiceStateS2C {
		aliases = aliases == null ? List.of() : List.copyOf(aliases);
	}

	private void write(RegistryFriendlyByteBuf buffer) {
		buffer.writeBoolean(available);
		buffer.writeVarInt(aliases.size());
		for (AliasEntry entry : aliases) {
			buffer.writeUUID(entry.pageId());
			buffer.writeUtf(entry.alias(), 64);
		}
	}

	private static VoiceStateS2C read(RegistryFriendlyByteBuf buffer) {
		boolean available = buffer.readBoolean();
		int count = buffer.readVarInt();
		if (count < 0 || count > 512) {
			throw new IllegalArgumentException("Invalid voice alias count: " + count);
		}
		List<AliasEntry> entries = new ArrayList<>(count);
		for (int i = 0; i < count; i++) {
			entries.add(new AliasEntry(buffer.readUUID(), buffer.readUtf(64)));
		}
		return new VoiceStateS2C(available, entries);
	}

	@Override
	public Type<VoiceStateS2C> type() {
		return TYPE;
	}
}
