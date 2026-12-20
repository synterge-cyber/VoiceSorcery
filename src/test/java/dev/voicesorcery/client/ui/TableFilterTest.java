package dev.voicesorcery.client.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.client.ui.filter.TableFilter;
import dev.voicesorcery.client.ui.filter.TableFilterState;

class TableFilterTest {
	@Test
	void normalizationUsesNfkcRootCaseAndStripsPunctuationSpacing() {
		assertEquals("fire dart", TableFilter.normalize("  ＦＩＲＥ—Dart!!  "));
		assertEquals("voicesorcery deep chill", TableFilter.normalize("voicesorcery:deep_chill"));
		assertEquals("master s ward", TableFilter.normalize("Master's   Ward"));
		assertEquals("", TableFilter.normalize(null));
		assertEquals("", TableFilter.normalize("  !!!  "));
		assertEquals(List.of("rime", "gale"), TableFilter.tokens("  Rime,   Gale "));
	}

	@Test
	void queryRequiresEveryTokenAsSubstring() {
		assertTrue(TableFilter.matchesQuery("Frost Rime Blast", "rime"));
		assertTrue(TableFilter.matchesQuery("Frost Rime Blast", "frost blast"));
		assertTrue(TableFilter.matchesQuery("Frost Rime Blast", "rime blast"));
		assertFalse(TableFilter.matchesQuery("Frost Rime Blast", "rime gale"));
		assertTrue(TableFilter.matchesQuery("voicesorcery:deep_chill", "deep chill"));
		assertTrue(TableFilter.matchesQuery("anything", "  "));
		assertFalse(TableFilter.matchesQuery("", "rime"));
	}

	@Test
	void codexAndGrimoireMatchingCombineStructuredTagsQueryAndMode() {
		TableFilter.Item graph = new TableFilter.Item(true, true,
				List.of("voicesorcery:sigil"), List.of("voicesorcery:rime", "voicesorcery:deep_chill"));
		TableFilter.Item classic = new TableFilter.Item(false, false,
				List.of("voicesorcery:flick"), List.of("voicesorcery:ember"));
		assertTrue(TableFilter.matches(TableFilter.Kind.CODEX, "Frost Trap rime",
				graph, "rime", "voicesorcery:sigil", "voicesorcery:rime", "graph"));
		assertFalse(TableFilter.matches(TableFilter.Kind.CODEX, "Frost Trap rime",
				graph, "rime", "voicesorcery:flick", "", ""));
		assertFalse(TableFilter.matches(TableFilter.Kind.CODEX, "Fire Dart ember",
				classic, "ember", "voicesorcery:flick", "voicesorcery:ember", "graph"));
		assertTrue(TableFilter.matches(TableFilter.Kind.CODEX, "Fire Dart ember",
				classic, "fire em", "voicesorcery:flick", "voicesorcery:ember", "classic"));

		assertTrue(TableFilter.matches(TableFilter.Kind.GRIMOIRE, "Frost Trap",
				graph, "", "", "voicesorcery:rime", "attuned"));
		assertFalse(TableFilter.matches(TableFilter.Kind.GRIMOIRE, "Frost Trap",
				graph, "", "", "voicesorcery:rime", "unattuned"));
		assertTrue(TableFilter.matches(TableFilter.Kind.GRIMOIRE, "Fire Dart",
				classic, "", "voicesorcery:flick", "", "unattuned"));
	}

	@Test
	void unionTagsSortedDeduplicatedAndStateSurvivesSnapshots() {
		assertEquals(List.of("voicesorcery:ember", "voicesorcery:flick", "voicesorcery:rime"),
				TableFilter.unionTags(List.of(
						List.of("voicesorcery:rime", "voicesorcery:flick"),
						List.of("voicesorcery:ember", "voicesorcery:flick", " "))));

		TableFilterState state = new TableFilterState();
		assertFalse(state.isActive());
		assertTrue(state.setQuery("rime"));
		assertTrue(state.setFormTag("voicesorcery:sigil"));
		assertTrue(state.setEffectTag("voicesorcery:rime"));
		assertTrue(state.setModeFilter("attuned"));
		assertTrue(state.isActive());
		TableFilterState.Snapshot snapshot = state.snapshot();
		assertEquals(snapshot, new TableFilterState.Snapshot("rime", "voicesorcery:sigil",
				"voicesorcery:rime", "attuned"));
		assertTrue(state.sameCriteria(state));
		assertEquals(state, state);

		assertTrue(state.sanitize(TableFilter.Kind.GRIMOIRE,
				List.of("voicesorcery:flick"), List.of("voicesorcery:ember")));
		assertEquals("", state.formTag());
		assertEquals("", state.effectTag());
		assertEquals("attuned", state.modeFilter());
		assertTrue(state.sanitize(TableFilter.Kind.CODEX,
				List.of("voicesorcery:flick"), List.of("voicesorcery:ember")));
		assertEquals("", state.modeFilter());

		assertTrue(state.clear());
		assertFalse(state.isActive());
		assertTrue(state.query().isEmpty());
	}
}
