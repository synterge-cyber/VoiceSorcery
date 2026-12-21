package dev.voicesorcery.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.word.WordRegistry;

import io.netty.buffer.Unpooled;

import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;

class TableSyncPayloadTest {
	private static RegistryFriendlyByteBuf newBuffer() {
		return new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
	}

	@Test
	void pageAndCodexViewsRoundTripStructuredTagsSortedAndDeduplicated() {
		Blueprint blueprint = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER);
		TableSyncS2C.PageView page = new TableSyncS2C.PageView(
				UUID.randomUUID(), "Fire Dart", blueprint, blueprint, 0,
				List.of(), List.of(), "", "", 1L,
				true, true, 0, 3, 6, 16, 32, "summary", false, List.of(),
				10, 24, true, "", 23, 44, 19, 12.5, 5.0,
				false, "", "", 1, 0, 0, 0, 0, true, "", "VS1-page", true,
				List.of("voicesorcery:rime", "voicesorcery:flick", "voicesorcery:flick", " "),
				List.of("voicesorcery:ember", "voicesorcery:cinder"), 3L, 72L);
		TableSyncS2C.CodexView codex = new TableSyncS2C.CodexView(
				"sig", blueprint, 1L, 1, 1, true, "", true, 3, 6, 16, 32, "summary",
				false, "", 1, "VS1-codex",
				List.of("voicesorcery:rime", "voicesorcery:flick"),
				List.of("voicesorcery:ember", "voicesorcery:ember"));
		TableSyncS2C sync = new TableSyncS2C(
				TableSyncS2C.ActionResult.none(), false, true, true, 100, 100,
				"apprentice", 6, 3, 1, 0, 2, 0, 2,
				List.of("voicesorcery:flick"), List.of(page), List.of(codex), List.of(),
				new TableSyncS2C.UpgradeView(false, true, List.of(), false));

		RegistryFriendlyByteBuf buffer = newBuffer();
		TableSyncS2C.STREAM_CODEC.encode(buffer, sync);
		TableSyncS2C decoded = TableSyncS2C.STREAM_CODEC.decode(buffer);
		assertEquals(sync, decoded);
		TableSyncS2C.PageView decodedPage = decoded.pages().get(0);
		assertEquals(List.of("voicesorcery:flick", "voicesorcery:rime"), decodedPage.formTags());
		assertEquals(List.of("voicesorcery:cinder", "voicesorcery:ember"), decodedPage.effectTags());
		assertEquals(3L, decodedPage.completedCasts());
		assertEquals(72L, decodedPage.totalChannelTicks());
		TableSyncS2C.CodexView decodedCodex = decoded.codex().get(0);
		assertEquals(List.of("voicesorcery:flick", "voicesorcery:rime"), decodedCodex.formTags());
		assertEquals(List.of("voicesorcery:ember"), decodedCodex.effectTags());
	}

	@Test
	void legacyConstructorsDefaultEmptyTagsAndTagListsAreBounded() {
		Blueprint blueprint = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER);
		TableSyncS2C.PageView legacyPage = new TableSyncS2C.PageView(
				UUID.randomUUID(), "Fire Dart", blueprint, blueprint, 0, List.of(), List.of(), "", "", 1L,
				true, true, 0, 3, 6, 16, 32, "summary", false, List.of(), 10, 24);
		assertTrue(legacyPage.formTags().isEmpty());
		assertTrue(legacyPage.effectTags().isEmpty());
		assertEquals(0L, legacyPage.completedCasts());
		assertEquals(0L, legacyPage.totalChannelTicks());
		TableSyncS2C.CodexView legacyCodex = new TableSyncS2C.CodexView(
				"sig", blueprint, 1L, 1, 1, true, "", true, 3, 6, 16, 32, "summary");
		assertTrue(legacyCodex.formTags().isEmpty());
		assertTrue(legacyCodex.effectTags().isEmpty());

		List<String> overflow = IntStream.range(0, 40)
				.mapToObj(i -> String.format("voicesorcery:tag%02d", 39 - i))
				.toList();
		TableSyncS2C.CodexView bounded = new TableSyncS2C.CodexView(
				"sig", blueprint, 1L, 1, 1, true, "", true, 3, 6, 16, 32, "summary",
				false, "", 1, "", overflow, overflow);
		assertEquals(TableSyncS2C.MAX_TAGS, bounded.formTags().size());
		assertEquals(TableSyncS2C.MAX_TAGS, bounded.effectTags().size());
		assertEquals("voicesorcery:tag00", bounded.formTags().get(0));
		assertEquals("voicesorcery:tag31", bounded.formTags().get(31));
	}
}
