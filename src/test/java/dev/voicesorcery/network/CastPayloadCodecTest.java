package dev.voicesorcery.network;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.UUID;

import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.spell.CastSource;
import dev.voicesorcery.word.WordRegistry;

import io.netty.buffer.Unpooled;

import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;

import org.junit.jupiter.api.Test;

class CastPayloadCodecTest {
	private static RegistryFriendlyByteBuf newBuffer() {
		return new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
	}

	@Test
	void castBeginRoundTripsSourceAndDefaultsNullToKeyboard() {
		UUID pageId = UUID.randomUUID();
		RegistryFriendlyByteBuf voiceBuffer = newBuffer();
		CastBeginC2S.STREAM_CODEC.encode(voiceBuffer, new CastBeginC2S(pageId, CastSource.VOICE));
		assertEquals(new CastBeginC2S(pageId, CastSource.VOICE),
				CastBeginC2S.STREAM_CODEC.decode(voiceBuffer));

		RegistryFriendlyByteBuf keyboardBuffer = newBuffer();
		CastBeginC2S.STREAM_CODEC.encode(keyboardBuffer, new CastBeginC2S(pageId));
		assertEquals(new CastBeginC2S(pageId, CastSource.KEYBOARD),
				CastBeginC2S.STREAM_CODEC.decode(keyboardBuffer));

		assertEquals(CastSource.KEYBOARD, new CastBeginC2S(pageId, null).source());
	}

	@Test
	void forgePreviewRoundTripsVoiceFields() {
		ForgePreviewS2C preview = new ForgePreviewS2C(
				7, true, List.of(new ForgePreviewS2C.PreviewError("code", "detail")),
				"", "sig", false, 3, 6, 16, 32, "summary",
				2, 10, 5, 100, true, true, 10, 24,
				"adept", 8.20, 1.95, 3, 5, 12.5, 42.0
		);
		assertEquals(5, preview.maxTargets());
		assertEquals(12.5, preview.areaBlocks());
		assertEquals(42.0, preview.expectedTotalDamage());
		RegistryFriendlyByteBuf buffer = newBuffer();
		ForgePreviewS2C.STREAM_CODEC.encode(buffer, preview);
		assertEquals(preview, ForgePreviewS2C.STREAM_CODEC.decode(buffer));
	}

	@Test
	void forgePreviewDefaultsUnavailablePowerFieldsSafely() {
		ForgePreviewS2C preview = new ForgePreviewS2C(
				9, false, List.of(), "", "", false, 0, 0, 0, 0, "",
				0, 0, 0, 0, false, false, 0, 0,
				null, Double.NaN, -2.0, -1, -3, Double.NaN, -2.0
		);
		assertEquals("", preview.powerTier());
		assertEquals(0.0, preview.damageMultiplier());
		assertEquals(0.0, preview.controlMultiplier());
		assertEquals(0, preview.focusPoints());
		assertEquals(0, preview.maxTargets());
		assertEquals(0.0, preview.areaBlocks());
		assertEquals(0.0, preview.expectedTotalDamage());
		RegistryFriendlyByteBuf buffer = newBuffer();
		ForgePreviewS2C.STREAM_CODEC.encode(buffer, preview);
		assertEquals(preview, ForgePreviewS2C.STREAM_CODEC.decode(buffer));
	}

	@Test
	void forgePreviewRoundTripsZeroMetrics() {
		ForgePreviewS2C preview = new ForgePreviewS2C(
				11, true, List.of(), "", "sig", false, 3, 6, 16, 32, "summary",
				2, 10, 5, 100, true, true, 10, 24,
				"apprentice", 1.0, 1.0, 0, 0, 0.0, 0.0
		);
		RegistryFriendlyByteBuf buffer = newBuffer();
		ForgePreviewS2C.STREAM_CODEC.encode(buffer, preview);
		assertEquals(preview, ForgePreviewS2C.STREAM_CODEC.decode(buffer));
	}

	@Test
	void grimoirePageViewRoundTripsVoiceFields() {
		Blueprint blueprint = Blueprint.forged(WordRegistry.BLINK, null, List.of(), 1, 0);
		GrimoireSyncS2C.PageView page = new GrimoireSyncS2C.PageView(
				UUID.randomUUID(), "Quiet Blink", blueprint, blueprint, 0,
				List.of(), List.of(), "", "", 123L, true, true,
				4, 8, 12, 54, 7, 41
		);
		GrimoireSyncS2C.PageView tracked = new GrimoireSyncS2C.PageView(
				page.id(), "Quiet Blink", blueprint, blueprint, 0,
				List.of(), List.of(), "", "", 123L, true, true,
				4, 8, 12, 54, 7, 41, false, "", 0, 0, 0, 0.0, 0.0,
				false, "", "", 0, 0, 0, 0, 0, true, "", "", true, 5L, 96L
		);
		assertEquals(0L, page.completedCasts());
		assertEquals(0L, page.totalChannelTicks());
		GrimoireSyncS2C sync = new GrimoireSyncS2C(List.of(tracked),
				List.of(new GrimoireSyncS2C.CodexView("sig", blueprint, 123L, 1)), 999L);
		RegistryFriendlyByteBuf buffer = newBuffer();
		GrimoireSyncS2C.STREAM_CODEC.encode(buffer, sync);
		GrimoireSyncS2C decoded = GrimoireSyncS2C.STREAM_CODEC.decode(buffer);
		assertEquals(sync, decoded);
		assertEquals(5L, decoded.pages().get(0).completedCasts());
		assertEquals(96L, decoded.pages().get(0).totalChannelTicks());
	}

	@Test
	void tablePageViewRoundTripsVoiceFields() {
		Blueprint blueprint = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 1, 0);
		TableSyncS2C.PageView page = new TableSyncS2C.PageView(
				UUID.randomUUID(), "Fire Dart", blueprint, blueprint, 0,
				List.of("voicesorcery:affect_hostile"), List.of(), "", "", 123L,
				true, true, 0, 3, 6, 16, 32, "summary", false,
				List.of(new TableSyncS2C.MutationOptionView("voicesorcery:cinder", 2, 5, true, true)),
				10, 24
		);
		TableSyncS2C sync = new TableSyncS2C(
				TableSyncS2C.ActionResult.none(), false, true, true, 100, 100,
				"apprentice", 6, 3, 1, 0, 2, 0, 2,
				List.of("voicesorcery:flick"), List.of(page), List.of(), List.of(),
				new TableSyncS2C.UpgradeView(false, true, List.of(), false)
		);
		RegistryFriendlyByteBuf buffer = newBuffer();
		TableSyncS2C.STREAM_CODEC.encode(buffer, sync);
		assertEquals(sync, TableSyncS2C.STREAM_CODEC.decode(buffer));
	}

	@Test
	void progressSyncRoundTripsCantripVoiceFields() {
		UUID page = UUID.randomUUID();
		ProgressSyncS2C sync = new ProgressSyncS2C(
				80, 100, true, true, List.of("voicesorcery:flick"), List.of(page),
				List.of(new ProgressSyncS2C.CooldownEntry(page, 1060L)), 1000L, 1000L,
				1, 0, 13, 25, 8, 19
		);
		RegistryFriendlyByteBuf buffer = newBuffer();
		ProgressSyncS2C.STREAM_CODEC.encode(buffer, sync);
		assertEquals(sync, ProgressSyncS2C.STREAM_CODEC.decode(buffer));
	}
}
