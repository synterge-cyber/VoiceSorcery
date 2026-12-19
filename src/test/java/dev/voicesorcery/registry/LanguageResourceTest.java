package dev.voicesorcery.registry;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import dev.voicesorcery.program.SpellcraftTemplates;
import dev.voicesorcery.program.validate.ProgramError;

class LanguageResourceTest {
	private static JsonObject lang() throws Exception {
		return JsonParser.parseString(
				Files.readString(Path.of("src/main/resources/assets/voicesorcery/lang/en_us.json"))).getAsJsonObject();
	}

	@Test
	void localizationCoversAllProgramErrorsTemplatesWordsAndAdvancedUi() throws Exception {
		JsonObject lang = lang();
		for (ProgramError error : ProgramError.values()) {
			assertKey(lang, error.translationKey());
		}
		for (String wordPath : List.of("flick", "ward", "blink", "beam", "cone", "ember", "gale",
				"rime", "shock", "rend", "quake", "split", "chain", "pierce", "detonate",
				"aura", "zone", "sigil", "skyfall", "vortex")) {
			assertKey(lang, "voicesorcery.word." + wordPath);
			assertKey(lang, "voicesorcery.word." + wordPath + ".description");
		}
		for (String mutation : List.of("cinder", "flare", "gust", "updraft", "deep_chill", "frostbite",
				"shock_chain", "overload", "deep_cut", "sunder", "aftershock", "concussion", "collapse", "crush")) {
			assertKey(lang, "voicesorcery.mutation." + mutation);
			assertKey(lang, "voicesorcery.mutation." + mutation + ".description");
		}
		for (SpellcraftTemplates.Template template : SpellcraftTemplates.all()) {
			assertKey(lang, "voicesorcery.advanced.template." + template.id());
			assertKey(lang, "voicesorcery.advanced.template." + template.id() + ".description");
		}
		for (String key : Set.of(
				"voicesorcery.table.tab.advanced",
				"voicesorcery.advanced.locked",
				"voicesorcery.advanced.templates_title",
				"voicesorcery.advanced.share_title",
				"voicesorcery.advanced.nodes_title",
				"voicesorcery.advanced.edges_title",
				"voicesorcery.advanced.preview",
				"voicesorcery.advanced.preview.stats",
				"voicesorcery.advanced.preview.budget",
				"voicesorcery.advanced.preview.shout",
				"voicesorcery.advanced.preview.share_code",
				"voicesorcery.table.footer.hint",
				"voicesorcery.table.preview.charge_duration",
				"voicesorcery.table.preview.shout_compare",
				"voicesorcery.table.preview.budget",
				"voicesorcery.table.guide.step5.title",
				"voicesorcery.table.guide.step5.ready",
				"voicesorcery.table.guide.step5.pending",
				"voicesorcery.table.research.proficiency_note",
				"voicesorcery.table.grimoire.graph_line",
				"voicesorcery.table.grimoire.graph_budget",
				"voicesorcery.table.grimoire.copy_code",
				"voicesorcery.table.codex.graph",
				"voicesorcery.table.codex.graph_version",
				"voicesorcery.table.codex.copy_code",
				"voicesorcery.table.reason.adept_required",
				"voicesorcery.table.reason.masters_required",
				"voicesorcery.table.reason.invalid_program",
				"voicesorcery.table.reason.budget_exceeded",
				"voicesorcery.table.reason.word_not_owned",
				"voicesorcery.table.upgrade.masters_intro",
				"voicesorcery.table.upgrade.deed",
				"voicesorcery.table.upgrade.masters_action",
				"voicesorcery.cast.mode.normal",
				"voicesorcery.cast.mode.shout",
				"key.voicesorcery.shout",
				"item.voicesorcery.masters_wand",
				"voicesorcery.wand.masters")) {
			assertKey(lang, key);
		}
	}

	private static void assertKey(JsonObject lang, String key) {
		assertTrue(lang.has(key), "missing localization key " + key);
		assertFalse(lang.get(key).getAsString().isBlank(), "blank localization key " + key);
	}
}
