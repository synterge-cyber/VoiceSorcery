package dev.voicesorcery.network;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import io.netty.buffer.Unpooled;

import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;

class SyncPayloadCountGuardTest {
	private static RegistryFriendlyByteBuf newBuffer() {
		return new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
	}

	@Test
	void progressSyncRejectsNegativeAndOversizedListCounts() {
		RegistryFriendlyByteBuf known = newBuffer();
		known.writeVarInt(10);
		known.writeVarInt(100);
		known.writeBoolean(true);
		known.writeBoolean(true);
		known.writeVarInt(-1);
		IllegalArgumentException knownError = assertThrows(IllegalArgumentException.class,
				() -> ProgressSyncS2C.STREAM_CODEC.decode(known));
		assertTrue(knownError.getMessage().contains("known words count"));

		RegistryFriendlyByteBuf attuned = newBuffer();
		attuned.writeVarInt(10);
		attuned.writeVarInt(100);
		attuned.writeBoolean(true);
		attuned.writeBoolean(true);
		attuned.writeVarInt(0);
		attuned.writeVarInt(-5);
		assertThrows(IllegalArgumentException.class, () -> ProgressSyncS2C.STREAM_CODEC.decode(attuned));

		RegistryFriendlyByteBuf cooldowns = newBuffer();
		cooldowns.writeVarInt(10);
		cooldowns.writeVarInt(100);
		cooldowns.writeBoolean(true);
		cooldowns.writeBoolean(true);
		cooldowns.writeVarInt(0);
		cooldowns.writeVarInt(0);
		cooldowns.writeVarInt(513);
		assertThrows(IllegalArgumentException.class, () -> ProgressSyncS2C.STREAM_CODEC.decode(cooldowns));
	}

	@Test
	void grimoireSyncRejectsNegativePageAndCodexCounts() {
		RegistryFriendlyByteBuf pages = newBuffer();
		pages.writeVarInt(-1);
		assertThrows(IllegalArgumentException.class, () -> GrimoireSyncS2C.STREAM_CODEC.decode(pages));

		RegistryFriendlyByteBuf codex = newBuffer();
		codex.writeVarInt(0);
		codex.writeVarInt(-1);
		assertThrows(IllegalArgumentException.class, () -> GrimoireSyncS2C.STREAM_CODEC.decode(codex));

		RegistryFriendlyByteBuf oversizedPages = newBuffer();
		oversizedPages.writeVarInt(513);
		assertThrows(IllegalArgumentException.class, () -> GrimoireSyncS2C.STREAM_CODEC.decode(oversizedPages));

		RegistryFriendlyByteBuf oversizedCodex = newBuffer();
		oversizedCodex.writeVarInt(0);
		oversizedCodex.writeVarInt(1025);
		assertThrows(IllegalArgumentException.class, () -> GrimoireSyncS2C.STREAM_CODEC.decode(oversizedCodex));
	}

	@Test
	void voiceStateRejectsNegativeAndOversizedAliasCounts() {
		RegistryFriendlyByteBuf negative = newBuffer();
		negative.writeBoolean(true);
		negative.writeVarInt(-1);
		assertThrows(IllegalArgumentException.class, () -> VoiceStateS2C.STREAM_CODEC.decode(negative));

		RegistryFriendlyByteBuf oversized = newBuffer();
		oversized.writeBoolean(true);
		oversized.writeVarInt(513);
		assertThrows(IllegalArgumentException.class, () -> VoiceStateS2C.STREAM_CODEC.decode(oversized));
	}
}
