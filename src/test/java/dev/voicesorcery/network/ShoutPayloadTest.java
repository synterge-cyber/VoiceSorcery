package dev.voicesorcery.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;

import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.spell.CastMode;
import dev.voicesorcery.spell.CastSource;
import dev.voicesorcery.spell.CastState;
import dev.voicesorcery.word.WordRegistry;

import io.netty.buffer.Unpooled;

import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;

import org.junit.jupiter.api.Test;

class ShoutPayloadTest {
	private static RegistryFriendlyByteBuf newBuffer() {
		return new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
	}

	@Test
	void castBeginAndModeChangeRoundTripCastMode() {
		UUID page = UUID.randomUUID();
		CastBeginC2S begin = new CastBeginC2S(page, CastSource.VOICE, CastMode.SHOUT);
		RegistryFriendlyByteBuf buffer = newBuffer();
		CastBeginC2S.STREAM_CODEC.encode(buffer, begin);
		assertEquals(begin, CastBeginC2S.STREAM_CODEC.decode(buffer));
		assertEquals(CastMode.NORMAL, new CastBeginC2S(page, null).mode());
		assertEquals(CastMode.NORMAL, new CastBeginC2S(page, CastSource.KEYBOARD, null).mode());

		UUID session = UUID.randomUUID();
		CastModeChangeC2S change = new CastModeChangeC2S(session, CastMode.SHOUT);
		RegistryFriendlyByteBuf changeBuffer = newBuffer();
		CastModeChangeC2S.STREAM_CODEC.encode(changeBuffer, change);
		assertEquals(change, CastModeChangeC2S.STREAM_CODEC.decode(changeBuffer));
		assertEquals(CastMode.NORMAL, new CastModeChangeC2S(session, null).mode());
	}

	@Test
	void castSyncRoundTripsModeCostsAndAvailability() {
		CastSyncS2C sync = new CastSyncS2C(UUID.randomUUID(), UUID.randomUUID(), CastState.CHANNELING,
				10L, 29L, 19, 0, "", CastMode.SHOUT, 23, 44, true, "");
		RegistryFriendlyByteBuf buffer = newBuffer();
		CastSyncS2C.STREAM_CODEC.encode(buffer, sync);
		assertEquals(sync, CastSyncS2C.STREAM_CODEC.decode(buffer));
		assertEquals(CastMode.SHOUT, sync.mode());
		assertEquals(23, sync.aetherCost());
		assertEquals(44, sync.cooldownTicks());
		assertTrue(sync.shoutAvailable());
	}

	@Test
	void forgePreviewRoundTripsBudgetChargeAndShoutComparison() {
		ForgePreviewS2C preview = new ForgePreviewS2C(
				7, true, List.of(), "", "sig", false, 3, 15, 19, 35, "summary",
				2, 10, 5, 100, true, true, 10, 24, "apprentice", 1.0, 1.0, 0, 1, 12.5, 5.0,
				20, 40, 9, 10, 6, 8, true, true, "", 23, 44, 19, 19.5, 5.0);
		RegistryFriendlyByteBuf buffer = newBuffer();
		ForgePreviewS2C.STREAM_CODEC.encode(buffer, preview);
		ForgePreviewS2C decoded = ForgePreviewS2C.STREAM_CODEC.decode(buffer);
		assertEquals(preview, decoded);
		assertEquals(20, decoded.chargeTicks());
		assertEquals(40, decoded.durationTicks());
		assertEquals(9, decoded.complexityUsed());
		assertTrue(decoded.budgetWithin());
		assertTrue(decoded.shoutAvailable());
		assertEquals(23, decoded.shoutAetherCost());
		assertEquals(19.5, decoded.shoutAreaBlocks(), 1.0E-9);
		assertEquals(5.0, decoded.shoutExpectedDamage(), 1.0E-9);
	}

	@Test
	void pageViewsRoundTripShoutMetadata() {
		Blueprint blueprint = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER);
		GrimoireSyncS2C.PageView page = new GrimoireSyncS2C.PageView(
				UUID.randomUUID(), "Fire Dart", blueprint, blueprint, 0, List.of(), List.of(), "", "", 1L,
				true, true, 3, 15, 19, 35, 10, 24,
				true, "", 23, 44, 19, 12.5, 5.0);
		GrimoireSyncS2C sync = new GrimoireSyncS2C(List.of(page), List.of(), 1L);
		RegistryFriendlyByteBuf buffer = newBuffer();
		GrimoireSyncS2C.STREAM_CODEC.encode(buffer, sync);
		assertEquals(sync, GrimoireSyncS2C.STREAM_CODEC.decode(buffer));

		TableSyncS2C.PageView tablePage = new TableSyncS2C.PageView(
				UUID.randomUUID(), "Fire Dart", blueprint, blueprint, 0, List.of(), List.of(), "", "", 1L,
				true, true, 0, 3, 15, 19, 35, "summary", true, List.of(), 10, 24,
				true, "", 23, 44, 19, 12.5, 5.0);
		TableSyncS2C tableSync = new TableSyncS2C(
				TableSyncS2C.ActionResult.none(), false, true, true, 100, 100,
				"apprentice", 6, 3, 1, 0, 2, 0, 2, List.of("voicesorcery:flick"), List.of(tablePage),
				List.of(), List.of(), new TableSyncS2C.UpgradeView(false, true, List.of(), false));
		RegistryFriendlyByteBuf tableBuffer = newBuffer();
		TableSyncS2C.STREAM_CODEC.encode(tableBuffer, tableSync);
		assertEquals(tableSync, TableSyncS2C.STREAM_CODEC.decode(tableBuffer));
	}

	@Test
	void unsupportedShoutPayloadDefaultsFailClosed() {
		ForgePreviewS2C unavailable = new ForgePreviewS2C(
				1, false, List.of(), "", "", false, 0, 0, 0, 0, "", 0, 0, 0, 0, false, false,
				0, 0, "", 0.0, 0.0, 0, 0, 0.0, 0.0);
		assertFalse(unavailable.shoutAvailable());
		assertFalse(unavailable.budgetWithin());
		assertEquals(0, unavailable.shoutAetherCost());
		assertEquals("", unavailable.shoutReason());
	}
}
