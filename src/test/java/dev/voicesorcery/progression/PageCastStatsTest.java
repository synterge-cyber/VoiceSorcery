package dev.voicesorcery.progression;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.word.WordRegistry;

class PageCastStatsTest {
	private static final UUID PAGE_A = UUID.fromString("00000000-0000-4000-8000-00000000d001");
	private static final UUID PAGE_B = UUID.fromString("00000000-0000-4000-8000-00000000d002");

	private static GrimoirePage page(UUID id, String name) {
		Blueprint blueprint = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 1, 0);
		return GrimoirePage.create(id, blueprint, name, List.of(), null, 1L);
	}

	@Test
	void completedCastsAccumulatePerOwnedPageOnly() {
		PlayerProgress progress = new PlayerProgress();
		progress.addPage(page(PAGE_A, "Fire Dart"));

		assertFalse(progress.recordCompletedCast(null, 10));
		assertFalse(progress.recordCompletedCast(PAGE_B, 10));
		assertFalse(progress.recordCompletedCast(PlayerProgress.CANTRIP_PAGE_ID, 10));
		assertTrue(progress.castStats().isEmpty());

		assertTrue(progress.recordCompletedCast(PAGE_A, 24));
		assertTrue(progress.recordCompletedCast(PAGE_A, 16));
		assertEquals(new PageCastStats(2L, 40L), progress.castStats(PAGE_A));
		assertEquals(PageCastStats.NONE, progress.castStats(PAGE_B));

		progress.addPage(page(PAGE_B, "Second"));
		assertTrue(progress.recordCompletedCast(PAGE_B, -5));
		assertEquals(new PageCastStats(1L, 0L), progress.castStats(PAGE_B));
	}

	@Test
	void removingPageOrClearingProgressDropsCastStats() {
		PlayerProgress progress = new PlayerProgress();
		progress.addPage(page(PAGE_A, "Fire Dart"));
		progress.addPage(page(PAGE_B, "Second"));
		progress.recordCompletedCast(PAGE_A, 20);
		progress.recordCompletedCast(PAGE_B, 30);

		progress.removePage(PAGE_A);
		assertEquals(PageCastStats.NONE, progress.castStats(PAGE_A));
		assertFalse(progress.castStats().containsKey(PAGE_A));
		assertEquals(new PageCastStats(1L, 30L), progress.castStats(PAGE_B));

		progress.clearAll();
		assertTrue(progress.castStats().isEmpty());
		assertEquals(PageCastStats.NONE, progress.castStats(PAGE_B));
	}
}
