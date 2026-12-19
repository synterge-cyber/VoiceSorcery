package dev.voicesorcery.blueprint;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import dev.voicesorcery.balance.BalanceDefaults;
import dev.voicesorcery.program.SpellDocument;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.resources.Identifier;

/**
 * Pure spell blueprint. Display name, owner and timestamps are deliberately
 * absent so they never affect the canonical form or signature.
 *
 * @param schema      blueprint schema version
 * @param form        one Form Word id (nullable in an incomplete draft)
 * @param effect      one Effect Word id (nullable for the seed cantrip, an effect-less
 *                    Form such as Blink, or an incomplete draft)
 * @param modifiers   zero or more Modifier Word ids
 * @param rangeLevel  discrete range dial level
 * @param sizeLevel   discrete size dial level
 * @param mutation    optional mutation id from {@code MutationRegistry}
 */
public record Blueprint(
		int schema,
		Identifier form,
		Identifier effect,
		List<Identifier> modifiers,
		int rangeLevel,
		int sizeLevel,
		Identifier mutation
) implements SpellDocument {
	@Override
	public String canonicalJson() {
		return BlueprintCodec.encode(this);
	}

	public Blueprint {
		if (modifiers == null) {
			modifiers = List.of();
		} else {
			modifiers = List.copyOf(modifiers);
		}
	}

	public static Blueprint forged(
			Identifier form,
			Identifier effect,
			List<Identifier> modifiers,
			int rangeLevel,
			int sizeLevel
	) {
		return new Blueprint(BalanceDefaults.BLUEPRINT_SCHEMA_VERSION, form, effect, modifiers, rangeLevel, sizeLevel, null);
	}

	public static Blueprint forged(Identifier form, Identifier effect) {
		return forged(form, effect, List.of(), 0, 0);
	}

	/** Fixed Flick-only seed cantrip: no Effect, no modifiers, no dials, no mutation. */
	public static Blueprint cantrip() {
		return new Blueprint(BalanceDefaults.BLUEPRINT_SCHEMA_VERSION, WordRegistry.FLICK, null, List.of(), 0, 0, null);
	}

	public boolean isCantrip() {
		return WordRegistry.FLICK.equals(form)
				&& effect == null
				&& modifiers.isEmpty()
				&& rangeLevel == 0
				&& sizeLevel == 0
				&& mutation == null;
	}

	/**
	 * Canonical copy: modifier ids sorted by namespace/path (Identifier's
	 * natural order), dials kept as explicit integers at their given levels.
	 * Invalid out-of-range or nonzero disabled dials are rejected by the
	 * validator rather than silently clamped here.
	 */
	public Blueprint canonical() {
		if (isModifiersSorted()) {
			return this;
		}
		return new Blueprint(schema, form, effect, modifiers.stream().sorted().toList(), rangeLevel, sizeLevel, mutation);
	}

	private boolean isModifiersSorted() {
		for (int i = 1; i < modifiers.size(); i++) {
			Comparator<Identifier> order = Comparator.nullsFirst(Comparator.naturalOrder());
			if (order.compare(modifiers.get(i - 1), modifiers.get(i)) > 0) {
				return false;
			}
		}
		return true;
	}

	public Blueprint withSchema(int schema) {
		return new Blueprint(schema, form, effect, modifiers, rangeLevel, sizeLevel, mutation);
	}

	public Blueprint withForm(Identifier form) {
		return new Blueprint(schema, form, effect, modifiers, rangeLevel, sizeLevel, mutation);
	}

	public Blueprint withEffect(Identifier effect) {
		return new Blueprint(schema, form, effect, modifiers, rangeLevel, sizeLevel, mutation);
	}

	public Blueprint withModifiers(List<Identifier> modifiers) {
		return new Blueprint(schema, form, effect, modifiers, rangeLevel, sizeLevel, mutation);
	}

	public Blueprint withAddedModifier(Identifier modifier) {
		Objects.requireNonNull(modifier, "modifier");
		List<Identifier> next = new java.util.ArrayList<>(modifiers);
		next.add(modifier);
		return new Blueprint(schema, form, effect, List.copyOf(next), rangeLevel, sizeLevel, mutation);
	}

	public Blueprint withRangeLevel(int rangeLevel) {
		return new Blueprint(schema, form, effect, modifiers, rangeLevel, sizeLevel, mutation);
	}

	public Blueprint withSizeLevel(int sizeLevel) {
		return new Blueprint(schema, form, effect, modifiers, rangeLevel, sizeLevel, mutation);
	}

	public Blueprint withMutation(Identifier mutation) {
		return new Blueprint(schema, form, effect, modifiers, rangeLevel, sizeLevel, mutation);
	}

	public Optional<Identifier> mutationId() {
		return Optional.ofNullable(mutation);
	}
}
