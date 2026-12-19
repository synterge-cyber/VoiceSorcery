package dev.voicesorcery.client.ui;

import java.util.List;

import dev.voicesorcery.word.EffectWord;
import dev.voicesorcery.word.FormWord;
import dev.voicesorcery.word.ModifierWord;
import dev.voicesorcery.word.Word;
import dev.voicesorcery.word.WordCategory;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.resources.Identifier;

/**
 * Development-only layout fixture seam for the Arcane Table Forge picker.
 * Synthetic Words are injected only in a development environment with the
 * explicit {@code voicesorcery.tableDebugFixture=true} system property. They
 * never touch WordRegistry, server sync data, or shipped client behavior.
 */
public final class TableDebugFixtures {
	public static final String PROPERTY = "voicesorcery.tableDebugFixture";

	private static final List<Word> FORM_WORDS = buildForms();
	private static final List<Word> EFFECT_WORDS = buildEffects();
	private static final List<Word> MODIFIER_WORDS = buildModifiers();

	private TableDebugFixtures() {
	}

	/** Pure gate used by tests; runtime also requires a development environment. */
	public static boolean isEnabled(boolean developmentEnvironment, boolean propertyEnabled) {
		return developmentEnvironment && propertyEnabled;
	}

	public static boolean enabled() {
		if (!Boolean.getBoolean(PROPERTY)) {
			return false;
		}
		try {
			return isEnabled(FabricLoader.getInstance().isDevelopmentEnvironment(), true);
		} catch (Throwable ignored) {
			return false;
		}
	}

	public static List<Word> extraWords(WordCategory category) {
		if (!enabled()) {
			return List.of();
		}
		return syntheticWords(category);
	}

	/** Exposed for pure grid/fixture tests; callers must still honor {@link #enabled()}. */
	public static List<Word> syntheticWords(WordCategory category) {
		return switch (category) {
			case FORM -> FORM_WORDS;
			case EFFECT -> EFFECT_WORDS;
			case MODIFIER -> MODIFIER_WORDS;
		};
	}

	/** Debug-only Advanced Forge template/page fixtures for layout tests. */
	public static List<dev.voicesorcery.program.SpellcraftTemplates.Template> advancedTemplates() {
		return dev.voicesorcery.program.SpellcraftTemplates.all();
	}

	public static List<dev.voicesorcery.program.SpellProgram> advancedPrograms() {
		return dev.voicesorcery.program.SpellcraftTemplates.all().stream()
				.map(dev.voicesorcery.program.SpellcraftTemplates.Template::build)
				.toList();
	}

	private static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath("voicesorcery", path);
	}

	private static Identifier debugFormId(int index) {
		return id("debug_extended_flux_weaving_form_" + String.format("%02d", index));
	}

	private static List<Word> buildForms() {
		Identifier debugModifier = id("debug_extended_resonant_split_modifier_01");
		return java.util.stream.IntStream.rangeClosed(1, 12)
				.mapToObj(index -> (Word) new FormWord(
						debugFormId(index),
						1 + (index % 3),
						Word.Source.RESEARCH,
						true,
						true,
						false,
						false,
						java.util.Set.of(debugModifier)))
				.toList();
	}

	private static List<Word> buildEffects() {
		return java.util.stream.IntStream.rangeClosed(1, 12)
				.mapToObj(index -> (Word) new EffectWord(
						id("debug_extended_radiant_tidal_effect_" + String.format("%02d", index)),
						1 + (index % 3),
						Word.Source.RESEARCH))
				.toList();
	}

	private static List<Word> buildModifiers() {
		return java.util.stream.IntStream.rangeClosed(1, 12)
				.mapToObj(index -> (Word) new ModifierWord(
						id("debug_extended_resonant_split_modifier_" + String.format("%02d", index)),
						1 + (index % 3),
						Word.Source.RESEARCH))
				.toList();
	}
}
