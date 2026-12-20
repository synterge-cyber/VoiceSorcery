package dev.voicesorcery.program;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.program.model.EffectNode;
import dev.voicesorcery.program.model.EmitterKind;
import dev.voicesorcery.program.model.EmitterNode;
import dev.voicesorcery.program.model.ProgramNode;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

/**
 * Pure extraction of structured Word usage for spell blueprints and schema-2
 * programs. Shared by Arcane Table sync tags, Advanced Forge preview missing
 * words, template badges, and later authoring flows. No localization or world
 * state is consulted here.
 */
public final class SpellWordUsage {
	private SpellWordUsage() {
	}

	public record Tags(List<String> formTags, List<String> effectTags) {
		public static final Tags EMPTY = new Tags(List.of(), List.of());

		public Tags {
			formTags = formTags == null ? List.of() : List.copyOf(formTags);
			effectTags = effectTags == null ? List.of() : List.copyOf(effectTags);
		}
	}

	public static Tags tags(@Nullable Blueprint blueprint) {
		if (blueprint == null) {
			return Tags.EMPTY;
		}
		LinkedHashSet<Identifier> forms = new LinkedHashSet<>();
		LinkedHashSet<Identifier> effects = new LinkedHashSet<>();
		if (blueprint.form() != null) {
			forms.add(blueprint.form());
		}
		if (blueprint.effect() != null) {
			effects.add(blueprint.effect());
		}
		effects.addAll(blueprint.modifiers());
		addMutationTags(effects, blueprint.mutation());
		return new Tags(sortedIds(forms), sortedIds(effects));
	}

	public static Tags tags(@Nullable SpellProgram program) {
		if (program == null) {
			return Tags.EMPTY;
		}
		LinkedHashSet<Identifier> forms = new LinkedHashSet<>();
		LinkedHashSet<Identifier> effects = new LinkedHashSet<>();
		for (ProgramNode node : program.nodes()) {
			if (node instanceof EmitterNode emitter) {
				Identifier form = emitterWord(emitter.kind());
				if (form != null) {
					forms.add(form);
				}
				effects.addAll(emitterModifiers(emitter));
			} else if (node instanceof EffectNode effect) {
				if (effect.effect() != null) {
					effects.add(effect.effect());
				}
				addMutationTags(effects, effect.mutation());
			}
		}
		return new Tags(sortedIds(forms), sortedIds(effects));
	}

	/** Sorted, deduplicated Word ids required by a classic blueprint. */
	public static List<Identifier> requiredWords(@Nullable Blueprint blueprint) {
		if (blueprint == null) {
			return List.of();
		}
		LinkedHashSet<Identifier> words = new LinkedHashSet<>();
		if (blueprint.form() != null) {
			words.add(blueprint.form());
		}
		if (blueprint.effect() != null) {
			words.add(blueprint.effect());
		}
		words.addAll(blueprint.modifiers());
		if (blueprint.mutation() != null) {
			MutationRegistry.get(blueprint.mutation())
					.ifPresent(definition -> words.add(definition.primaryEffect()));
			if (blueprint.effect() != null) {
				words.add(blueprint.effect());
			}
		}
		return sortedWords(words);
	}

	/** Sorted, deduplicated Word ids required by a schema-2 program graph. */
	public static List<Identifier> requiredWords(@Nullable SpellProgram program) {
		if (program == null) {
			return List.of();
		}
		LinkedHashSet<Identifier> words = new LinkedHashSet<>();
		for (ProgramNode node : program.nodes()) {
			if (node instanceof EmitterNode emitter) {
				Identifier form = emitterWord(emitter.kind());
				if (form != null) {
					words.add(form);
				}
				words.addAll(emitterModifiers(emitter));
			} else if (node instanceof EffectNode effect) {
				if (effect.effect() != null) {
					words.add(effect.effect());
				}
				if (effect.mutation() != null) {
					MutationRegistry.get(effect.mutation())
							.ifPresent(definition -> words.add(definition.primaryEffect()));
				}
			}
		}
		return sortedWords(words);
	}

	/** Sorted, deduplicated string ids required by a program. */
	public static List<String> requiredWordIds(@Nullable SpellProgram program) {
		return sortedIds(requiredWords(program));
	}

	/**
	 * Researchable catalogue Words used by the program that are missing from
	 * {@code knownWords}. Sorted and deduplicated; unknown/non-Word ids are not
	 * listed because they cannot be researched.
	 */
	public static List<String> missingWordIds(@Nullable SpellProgram program, @Nullable Set<Identifier> knownWords) {
		if (program == null) {
			return List.of();
		}
		Set<Identifier> known = knownWords == null ? Set.of() : knownWords;
		return requiredWords(program).stream()
				.filter(WordRegistry::isKnown)
				.filter(word -> !known.contains(word))
				.map(Identifier::toString)
				.distinct()
				.sorted()
				.toList();
	}

	public static List<Identifier> missingWords(@Nullable SpellProgram program, @Nullable Set<Identifier> knownWords) {
		if (program == null) {
			return List.of();
		}
		Set<Identifier> known = knownWords == null ? Set.of() : knownWords;
		return requiredWords(program).stream()
				.filter(WordRegistry::isKnown)
				.filter(word -> !known.contains(word))
				.distinct()
				.sorted(Comparator.comparing(Identifier::toString))
				.toList();
	}

	public static @Nullable Identifier emitterWord(@Nullable EmitterKind kind) {
		if (kind == null) {
			return null;
		}
		return switch (kind) {
			case PROJECTILE -> WordRegistry.FLICK;
			case BEAM -> WordRegistry.BEAM;
			case CONE -> WordRegistry.CONE;
			case SKYFALL -> WordRegistry.SKYFALL;
			case ZONE -> WordRegistry.ZONE;
			case AURA -> WordRegistry.AURA;
			case TELEPORT -> WordRegistry.BLINK;
			case SIGIL -> WordRegistry.SIGIL;
		};
	}

	private static List<Identifier> emitterModifiers(EmitterNode emitter) {
		List<Identifier> modifiers = new ArrayList<>();
		if (emitter.splitChildren() > 0) {
			modifiers.add(WordRegistry.SPLIT);
		}
		if (emitter.chainJumps() > 0) {
			modifiers.add(WordRegistry.CHAIN);
		}
		if (emitter.detonateRadius() > 0.0) {
			modifiers.add(WordRegistry.DETONATE);
		}
		if ((emitter.kind() == EmitterKind.PROJECTILE || emitter.kind() == EmitterKind.BEAM)
				&& emitter.maxTargets() > 1) {
			modifiers.add(WordRegistry.PIERCE);
		}
		return modifiers;
	}

	private static void addMutationTags(Collection<Identifier> effectTags, @Nullable Identifier mutation) {
		if (mutation == null) {
			return;
		}
		effectTags.add(mutation);
		MutationRegistry.get(mutation).ifPresent(definition -> effectTags.add(definition.primaryEffect()));
	}

	private static List<Identifier> sortedWords(Collection<Identifier> words) {
		return words.stream()
				.filter(java.util.Objects::nonNull)
				.distinct()
				.sorted(Comparator.comparing(Identifier::toString))
				.toList();
	}

	private static List<String> sortedIds(Collection<Identifier> ids) {
		return ids.stream()
				.filter(java.util.Objects::nonNull)
				.map(Identifier::toString)
				.distinct()
				.sorted()
				.toList();
	}
}
