package dev.voicesorcery.client.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import dev.voicesorcery.client.ui.layout.TableLayout;
import dev.voicesorcery.client.ui.layout.TableStyle;

class TableTabPurposeTest {
	private static final int[][] SIZES = { { 320, 240 }, { 427, 240 }, { 640, 360 }, { 1280, 720 } };

	@Test
	void everyTabHasTitleAndPurposeInEnglishLocalization() throws Exception {
		JsonObject lang = JsonParser.parseString(
				Files.readString(Path.of("src/main/resources/assets/voicesorcery/lang/en_us.json"))).getAsJsonObject();
		for (TableTabInfo info : TableTabInfo.values()) {
			assertTrue(lang.has(info.titleKey()), info.titleKey());
			assertTrue(lang.has(info.descriptionKey()), info.descriptionKey());
			assertFalse(lang.get(info.titleKey()).getAsString().isBlank());
			assertFalse(lang.get(info.descriptionKey()).getAsString().isBlank());
		}
		assertEquals("Build and cast a spell from words.", lang.get("voicesorcery.table.tab.forge.purpose").getAsString());
		assertEquals("Build a custom spell as a node graph.",
				lang.get("voicesorcery.table.tab.advanced.purpose").getAsString());
		assertEquals(7, TableTabInfo.values().length);
	}

	@Test
	void purposeStripLivesDirectlyBelowTabsAndNeverOverlapsChromeOrContent() {
		for (int[] size : SIZES) {
			for (boolean notice : new boolean[] { false, true }) {
				TableLayout.Shell shell = TableLayout.shell(size[0], size[1], notice, false);
				TableLayout.Rect purpose = shell.purpose();
				assertTrue(purpose.height() > 0, "purpose strip visible at " + size[0] + "x" + size[1]);
				assertEquals(shell.tabBar().bottom(), purpose.y());
				assertEquals(size[0], purpose.width());
				assertTrue(purpose.inside(new TableLayout.Rect(0, 0, size[0], size[1])));
				for (TableLayout.Rect other : List.of(shell.tabBar(), shell.header(), shell.notice(),
						shell.content(), shell.footer())) {
					assertFalse(purpose.intersects(other), "purpose strip overlaps " + other);
				}
				assertTrue(purpose.height() >= 2 * TableStyle.LINE_HEIGHT, "two wrapped lines fit");
			}
		}
		TableLayout.Shell tiny = TableLayout.shell(0, 0, false, false);
		assertTrue(tiny.purpose().x() >= 0 && tiny.purpose().y() >= 0);
		assertTrue(tiny.purpose().width() >= 0 && tiny.purpose().height() >= 0);
	}
}
