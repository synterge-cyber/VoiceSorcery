package dev.voicesorcery.registry;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import dev.voicesorcery.program.SpellcraftTemplates;
import dev.voicesorcery.recipe.RecipeKnobSpec;
import dev.voicesorcery.recipe.SpellRecipe;
import dev.voicesorcery.recipe.SpellRecipeCatalog;
import dev.voicesorcery.program.validate.ProgramError;
import dev.voicesorcery.research.ResearchRecipe;
import dev.voicesorcery.research.ResearchService;
import dev.voicesorcery.word.WordRegistry;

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
		for (var word : WordRegistry.all()) {
			String path = word.id().getPath();
			assertKey(lang, "voicesorcery.word." + path);
			assertKey(lang, "voicesorcery.word." + path + ".description");
		}
		for (List<String> legacyWordList : List.of(List.of("flick", "ward", "blink", "beam", "cone", "ember",
				"gale", "rime", "shock", "rend", "quake", "split", "chain", "pierce", "detonate",
				"aura", "zone", "sigil", "skyfall", "vortex"))) {
			for (String wordPath : legacyWordList) {
				assertKey(lang, "voicesorcery.word." + wordPath);
				assertKey(lang, "voicesorcery.word." + wordPath + ".description");
			}
		}
		for (ResearchRecipe recipe : ResearchService.recipes()) {
			assertKey(lang, "voicesorcery.word." + recipe.wordId().getPath() + ".description");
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
		for (SpellRecipe recipe : SpellRecipeCatalog.all()) {
			assertKey(lang, recipe.titleKey());
			assertKey(lang, recipe.descriptionKey());
			assertKey(lang, recipe.roleKey());
			for (RecipeKnobSpec knob : recipe.knobs()) {
				assertKey(lang, knob.labelKey());
				assertKey(lang, knob.descriptionKey());
				if (!knob.groupKey().isBlank()) {
					assertKey(lang, knob.groupKey());
				}
				if (!knob.unitKey().isBlank()) {
					assertKey(lang, knob.unitKey());
				}
				for (RecipeKnobSpec.Choice choice : knob.choices()) {
					assertKey(lang, choice.labelKey());
					if (!choice.descriptionKey().isBlank()) {
						assertKey(lang, choice.descriptionKey());
					}
				}
				for (RecipeKnobSpec.Choice choice : recipe.choicesFor(knob.id(), recipe.defaultSelection())) {
					assertKey(lang, choice.labelKey());
					if (!choice.descriptionKey().isBlank()) {
						assertKey(lang, choice.descriptionKey());
					}
				}
			}
		}
		for (String errorKey : List.of(
				SpellRecipeCatalog.ERROR_UNKNOWN_RECIPE,
				SpellRecipeCatalog.ERROR_UNKNOWN_KNOB,
				SpellRecipeCatalog.ERROR_INVALID_TYPE,
				SpellRecipeCatalog.ERROR_OUT_OF_RANGE,
				SpellRecipeCatalog.ERROR_INVALID_CHOICE,
				SpellRecipeCatalog.ERROR_INVALID_WORD,
				SpellRecipeCatalog.ERROR_UNKNOWN_MUTATION,
				SpellRecipeCatalog.ERROR_INCOMPATIBLE_MUTATION,
				SpellRecipeCatalog.ERROR_KNOB_NOT_APPLICABLE,
				SpellRecipeCatalog.ERROR_BUILD_FAILED)) {
			assertKey(lang, errorKey);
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
				"voicesorcery.advanced.template_requires",
				"voicesorcery.advanced.template_requires_missing",
				"voicesorcery.advanced.mode_title",
				"voicesorcery.advanced.mode",
				"voicesorcery.advanced.mode_hint",
				"voicesorcery.advanced.mode.guided",
				"voicesorcery.advanced.mode.expert",
				"voicesorcery.advanced.guided.recipes_title",
				"voicesorcery.advanced.guided.recipes_hint",
				"voicesorcery.advanced.guided.presets_title",
				"voicesorcery.advanced.guided.families_title",
				"voicesorcery.advanced.guided.recipe_meta",
				"voicesorcery.advanced.guided.current_recipe",
				"voicesorcery.advanced.guided.builder_title",
				"voicesorcery.advanced.guided.knob_help",
				"voicesorcery.advanced.guided.conditional_note",
				"voicesorcery.advanced.guided.summary_title",
				"voicesorcery.advanced.guided.summary_heading",
				"voicesorcery.advanced.guided.summary_carries",
				"voicesorcery.advanced.guided.summary_choices",
				"voicesorcery.advanced.recipe_loaded",
				"voicesorcery.advanced.recipe_missing",
				"voicesorcery.advanced.recipe_invalid",
				"voicesorcery.advanced.custom_graph.title",
				"voicesorcery.advanced.custom_graph.notice",
				"voicesorcery.advanced.custom_graph.start_over",
				"voicesorcery.advanced.custom_graph.started_over",
				"voicesorcery.advanced.custom_graph.confirm_title",
				"voicesorcery.advanced.custom_graph.confirm_message",
				"voicesorcery.advanced.custom_graph.confirm_action",
				"voicesorcery.table.footer.hint",
				"voicesorcery.table.preview.charge_duration",
				"voicesorcery.table.preview.shout_compare",
				"voicesorcery.table.preview.budget",
				"voicesorcery.table.preview.tier_requirement",
				"voicesorcery.table.preview.missing_words",
				"voicesorcery.table.preview.missing_words_hint",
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
				"voicesorcery.table.filter.bar",
				"voicesorcery.table.filter.search",
				"voicesorcery.table.filter.search_hint",
				"voicesorcery.table.filter.clear_search",
				"voicesorcery.table.filter.all",
				"voicesorcery.table.filter.form",
				"voicesorcery.table.filter.effect",
				"voicesorcery.table.filter.type",
				"voicesorcery.table.filter.type.classic",
				"voicesorcery.table.filter.type.graph",
				"voicesorcery.table.filter.attunement",
				"voicesorcery.table.filter.attuned",
				"voicesorcery.table.filter.unattuned",
				"voicesorcery.table.filter.count",
				"voicesorcery.table.filter.clear_filters",
				"voicesorcery.table.filter.empty_match",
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
		for (String key : Set.of(
				"voicesorcery.spellcraft.badge.experimental",
				"voicesorcery.spellcraft.title",
				"voicesorcery.spellcraft.hint",
				"voicesorcery.spellcraft.placeholder",
				"voicesorcery.spellcraft.counter",
				"voicesorcery.spellcraft.action.generate",
				"voicesorcery.spellcraft.action.cancel",
				"voicesorcery.spellcraft.status.checking",
				"voicesorcery.spellcraft.status.disabled",
				"voicesorcery.spellcraft.status.offline",
				"voicesorcery.spellcraft.status.waiting",
				"voicesorcery.spellcraft.status.ready",
				"voicesorcery.spellcraft.example.trap",
				"voicesorcery.spellcraft.example.trap_prompt",
				"voicesorcery.spellcraft.example.chain",
				"voicesorcery.spellcraft.example.chain_prompt",
				"voicesorcery.spellcraft.example.beam",
				"voicesorcery.spellcraft.example.beam_prompt",
				"voicesorcery.spellcraft.candidates.title",
				"voicesorcery.spellcraft.candidate.summary",
				"voicesorcery.spellcraft.candidate.assumption",
				"voicesorcery.spellcraft.candidate.unsupported",
				"voicesorcery.spellcraft.candidate.select",
				"voicesorcery.spellcraft.candidate.selected",
				"voicesorcery.spellcraft.result.success",
				"voicesorcery.spellcraft.result.unavailable",
				"voicesorcery.spellcraft.result.busy",
				"voicesorcery.spellcraft.result.rate_limited",
				"voicesorcery.spellcraft.result.timeout",
				"voicesorcery.spellcraft.result.invalid",
				"voicesorcery.spellcraft.result.failed",
				"voicesorcery.spellcraft.result.cancelled",
				"voicesorcery.spellcraft.result.not_eligible",
				"voicesorcery.spellcraft.detail.ready",
				"voicesorcery.spellcraft.detail.offline",
				"voicesorcery.spellcraft.detail.disabled",
				"voicesorcery.spellcraft.detail.no_model",
				"voicesorcery.spellcraft.detail.prompt_too_long",
				"voicesorcery.spellcraft.detail.empty_prompt",
				"voicesorcery.spellcraft.detail.not_eligible",
				"voicesorcery.spellcraft.detail.cancelled",
				"voicesorcery.spellcraft.detail.busy",
				"voicesorcery.spellcraft.detail.rate_limited",
				"voicesorcery.spellcraft.detail.timeout",
				"voicesorcery.spellcraft.detail.unavailable",
				"voicesorcery.spellcraft.detail.invalid",
				"voicesorcery.spellcraft.detail.bad_response")) {
			assertKey(lang, key);
		}
		String masters = lang.get("voicesorcery.table.reason.masters_required").getAsString();
		String adept = lang.get("voicesorcery.table.reason.adept_required").getAsString();
		String notAdept = lang.get("voicesorcery.table.reason.not_adept").getAsString();
		assertTrue(masters.toLowerCase(Locale.ROOT).contains("master"), masters);
		assertFalse(masters.equals(adept), "Master's message must not reuse Adept text");
		assertFalse(masters.equals(notAdept), "Master's message must not reuse not_adept text");
	}

	private static void assertKey(JsonObject lang, String key) {
		assertTrue(lang.has(key), "missing localization key " + key);
		assertFalse(lang.get(key).getAsString().isBlank(), "blank localization key " + key);
	}
}
