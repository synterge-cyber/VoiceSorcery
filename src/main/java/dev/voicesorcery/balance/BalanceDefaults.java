package dev.voicesorcery.balance;

import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.word.Word;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.resources.Identifier;

/**
 * Immutable balance data used by validation and the cost model. Weights and
 * form cooldown bases match the original plan tables; cost/time formulas use
 * the original plan values (Aether 5/Weight, channel 10 + 3/Weight, cooldown
 * base + 5/Weight). Default direct-damage scaling is flat 1.0x for both wand
 * tiers; focus points scale control only. The server config can build an
 * overridden copy instead of changing the defaults.
 */
public record BalanceDefaults(
		Map<Identifier, Integer> wordWeights,
		Map<Identifier, Integer> mutationWeights,
		Map<Identifier, Integer> formCooldownBaseTicks,
		Map<Identifier, Integer> effectAreaFactors,
		Map<WandTier, WandTier.Caps> wandCaps,
		Map<WandTier, WandTier.Power> wandPower,
		double focusDamageBonusPerPoint,
		double focusControlBonusPerPoint,
		int rangeSurchargePerLevel,
		int sizeSurchargePerLevel,
		int aetherPerWeight,
		int channelBaseTicks,
		int channelTicksPerWeight,
		int cooldownTicksPerWeight,
		int cantripAetherCost,
		int minRangeLevel,
		int maxRangeLevel,
		int minSizeLevel,
		int maxSizeLevel
) {
	public static final int BLUEPRINT_SCHEMA_VERSION = 1;

	public BalanceDefaults {
		wordWeights = copyMap(wordWeights, "wordWeights");
		mutationWeights = copyMap(mutationWeights, "mutationWeights");
		formCooldownBaseTicks = copyMap(formCooldownBaseTicks, "formCooldownBaseTicks");
		effectAreaFactors = copyMap(effectAreaFactors, "effectAreaFactors");
		Objects.requireNonNull(wandCaps, "wandCaps");
		Map<WandTier, WandTier.Caps> capsCopy = new EnumMap<>(WandTier.class);
		for (WandTier tier : WandTier.values()) {
			WandTier.Caps caps = wandCaps.get(tier);
			if (caps == null) {
				throw new IllegalArgumentException("Missing wand caps for tier: " + tier);
			}
			capsCopy.put(tier, caps);
		}
		wandCaps = Collections.unmodifiableMap(capsCopy);
		Objects.requireNonNull(wandPower, "wandPower");
		Map<WandTier, WandTier.Power> powerCopy = new EnumMap<>(WandTier.class);
		for (WandTier tier : WandTier.values()) {
			WandTier.Power power = wandPower.get(tier);
			if (power == null) {
				throw new IllegalArgumentException("Missing wand power for tier: " + tier);
			}
			powerCopy.put(tier, power);
		}
		wandPower = Collections.unmodifiableMap(powerCopy);
		requireNonNegativeFinite(focusDamageBonusPerPoint, "focusDamageBonusPerPoint");
		requireNonNegativeFinite(focusControlBonusPerPoint, "focusControlBonusPerPoint");
		requireNonNegative(rangeSurchargePerLevel, "rangeSurchargePerLevel");
		requireNonNegative(sizeSurchargePerLevel, "sizeSurchargePerLevel");
		requireNonNegative(aetherPerWeight, "aetherPerWeight");
		requireNonNegative(channelBaseTicks, "channelBaseTicks");
		requireNonNegative(channelTicksPerWeight, "channelTicksPerWeight");
		requireNonNegative(cooldownTicksPerWeight, "cooldownTicksPerWeight");
		requireNonNegative(cantripAetherCost, "cantripAetherCost");
		if (minRangeLevel < 0 || minSizeLevel < 0) {
			throw new IllegalArgumentException("Minimum dial levels must be non-negative");
		}
		if (maxRangeLevel < minRangeLevel || maxSizeLevel < minSizeLevel) {
			throw new IllegalArgumentException("Maximum dial levels must be at least the minimum");
		}
	}

	private static Map<Identifier, Integer> copyMap(Map<Identifier, Integer> source, String name) {
		Objects.requireNonNull(source, name);
		Map<Identifier, Integer> copy = new LinkedHashMap<>();
		source.forEach((id, value) -> {
			Objects.requireNonNull(id, name + " key");
			Objects.requireNonNull(value, name + " value for " + id);
			copy.put(id, value);
		});
		return Collections.unmodifiableMap(copy);
	}

	private static void requireNonNegative(int value, String name) {
		if (value < 0) {
			throw new IllegalArgumentException(name + " must be non-negative");
		}
	}

	private static void requireNonNegativeFinite(double value, String name) {
		if (!Double.isFinite(value) || value < 0.0) {
			throw new IllegalArgumentException(name + " must be finite and non-negative");
		}
	}

	/** Default balance values (original plan costs/time formulas, flat 1.0x damage scaling). */
	public static BalanceDefaults defaults() {
		Map<Identifier, Integer> wordWeights = new LinkedHashMap<>();
		for (Word word : WordRegistry.all()) {
			wordWeights.put(word.id(), word.defaultWeight());
		}

		Map<Identifier, Integer> mutationWeights = new LinkedHashMap<>();
		for (MutationRegistry.Definition definition : MutationRegistry.all()) {
			mutationWeights.put(definition.id(), definition.defaultWeightDelta());
		}

		Map<Identifier, Integer> cooldownBases = new LinkedHashMap<>();
		cooldownBases.put(WordRegistry.FLICK, 20);
		cooldownBases.put(WordRegistry.WARD, 60);
		cooldownBases.put(WordRegistry.BLINK, 50);
		cooldownBases.put(WordRegistry.BEAM, 30);
		cooldownBases.put(WordRegistry.CONE, 35);
		cooldownBases.put(WordRegistry.AURA, 40);
		cooldownBases.put(WordRegistry.ZONE, 45);
		cooldownBases.put(WordRegistry.SIGIL, 40);
		cooldownBases.put(WordRegistry.SKYFALL, 50);

		Map<Identifier, Integer> areaFactors = new LinkedHashMap<>();
		areaFactors.put(WordRegistry.EMBER, 1);
		areaFactors.put(WordRegistry.GALE, 1);
		areaFactors.put(WordRegistry.RIME, 1);
		areaFactors.put(WordRegistry.SHOCK, 1);
		areaFactors.put(WordRegistry.REND, 1);
		areaFactors.put(WordRegistry.QUAKE, 2);
		areaFactors.put(WordRegistry.VORTEX, 1);

		Map<WandTier, WandTier.Caps> caps = new EnumMap<>(WandTier.class);
		caps.put(WandTier.APPRENTICE, new WandTier.Caps(6, 100, 3, 1));
		caps.put(WandTier.ADEPT, new WandTier.Caps(10, 160, 4, 1));
		caps.put(WandTier.MASTERS, new WandTier.Caps(14, 240, 6, 1));

		Map<WandTier, WandTier.Power> power = new EnumMap<>(WandTier.class);
		power.put(WandTier.APPRENTICE, new WandTier.Power(1.00, 1.00));
		power.put(WandTier.ADEPT, new WandTier.Power(1.00, 1.50));
		power.put(WandTier.MASTERS, new WandTier.Power(1.00, 1.50));

		return new BalanceDefaults(
				wordWeights,
				mutationWeights,
				cooldownBases,
				areaFactors,
				caps,
				power,
				0.0, // focus damage bonus per point (control-only progression by default)
				0.10, // focus control bonus per point
				1, // range surcharge per level
				1, // size surcharge per level (multiplied by the effect area factor)
				5, // Aether per Weight
				10, // channel base ticks
				3, // channel ticks per Weight
				5, // cooldown ticks per Weight
				0, // seed cantrip Aether cost
				0, 2, // range levels
				0, 2 // size levels
		);
	}

	public int wordWeight(Identifier id) {
		return requireEntry(wordWeights, id, "word weight");
	}

	public int mutationWeight(Identifier id) {
		return requireEntry(mutationWeights, id, "mutation weight");
	}

	public int formCooldownBaseTicks(Identifier formId) {
		return requireEntry(formCooldownBaseTicks, formId, "form cooldown base");
	}

	public int effectAreaFactor(Identifier effectId) {
		return requireEntry(effectAreaFactors, effectId, "effect area factor");
	}

	public WandTier.Caps caps(WandTier tier) {
		Objects.requireNonNull(tier, "tier");
		WandTier.Caps caps = wandCaps.get(tier);
		if (caps == null) {
			throw new IllegalArgumentException("No caps configured for tier: " + tier);
		}
		return caps;
	}

	public WandTier.Power power(WandTier tier) {
		Objects.requireNonNull(tier, "tier");
		WandTier.Power power = wandPower.get(tier);
		if (power == null) {
			throw new IllegalArgumentException("No wand power configured for tier: " + tier);
		}
		return power;
	}

	private static int requireEntry(Map<Identifier, Integer> map, Identifier id, String label) {
		Integer value = id == null ? null : map.get(id);
		if (value == null) {
			throw new IllegalArgumentException("No " + label + " configured for " + id);
		}
		return value;
	}

	public Builder toBuilder() {
		return new Builder(this);
	}

	public static Builder builder() {
		return new Builder(defaults());
	}

	/** Mutable builder for server-config overrides and tests. */
	public static final class Builder {
		private final Map<Identifier, Integer> wordWeights;
		private final Map<Identifier, Integer> mutationWeights;
		private final Map<Identifier, Integer> formCooldownBaseTicks;
		private final Map<Identifier, Integer> effectAreaFactors;
		private final Map<WandTier, WandTier.Caps> wandCaps;
		private final Map<WandTier, WandTier.Power> wandPower;
		private double focusDamageBonusPerPoint;
		private double focusControlBonusPerPoint;
		private int rangeSurchargePerLevel;
		private int sizeSurchargePerLevel;
		private int aetherPerWeight;
		private int channelBaseTicks;
		private int channelTicksPerWeight;
		private int cooldownTicksPerWeight;
		private int cantripAetherCost;
		private int minRangeLevel;
		private int maxRangeLevel;
		private int minSizeLevel;
		private int maxSizeLevel;

		private Builder(BalanceDefaults base) {
			wordWeights = new LinkedHashMap<>(base.wordWeights);
			mutationWeights = new LinkedHashMap<>(base.mutationWeights);
			formCooldownBaseTicks = new LinkedHashMap<>(base.formCooldownBaseTicks);
			effectAreaFactors = new LinkedHashMap<>(base.effectAreaFactors);
			wandCaps = new EnumMap<>(base.wandCaps);
			wandPower = new EnumMap<>(base.wandPower);
			focusDamageBonusPerPoint = base.focusDamageBonusPerPoint;
			focusControlBonusPerPoint = base.focusControlBonusPerPoint;
			rangeSurchargePerLevel = base.rangeSurchargePerLevel;
			sizeSurchargePerLevel = base.sizeSurchargePerLevel;
			aetherPerWeight = base.aetherPerWeight;
			channelBaseTicks = base.channelBaseTicks;
			channelTicksPerWeight = base.channelTicksPerWeight;
			cooldownTicksPerWeight = base.cooldownTicksPerWeight;
			cantripAetherCost = base.cantripAetherCost;
			minRangeLevel = base.minRangeLevel;
			maxRangeLevel = base.maxRangeLevel;
			minSizeLevel = base.minSizeLevel;
			maxSizeLevel = base.maxSizeLevel;
		}

		public Builder wordWeight(Identifier id, int weight) {
			wordWeights.put(Objects.requireNonNull(id, "id"), weight);
			return this;
		}

		public Builder mutationWeight(Identifier id, int weight) {
			mutationWeights.put(Objects.requireNonNull(id, "id"), weight);
			return this;
		}

		public Builder formCooldownBaseTicks(Identifier formId, int ticks) {
			formCooldownBaseTicks.put(Objects.requireNonNull(formId, "formId"), ticks);
			return this;
		}

		public Builder effectAreaFactor(Identifier effectId, int factor) {
			effectAreaFactors.put(Objects.requireNonNull(effectId, "effectId"), factor);
			return this;
		}

		public Builder wandCaps(WandTier tier, WandTier.Caps caps) {
			wandCaps.put(Objects.requireNonNull(tier, "tier"), Objects.requireNonNull(caps, "caps"));
			return this;
		}

		public Builder wandPower(WandTier tier, WandTier.Power power) {
			wandPower.put(Objects.requireNonNull(tier, "tier"), Objects.requireNonNull(power, "power"));
			return this;
		}

		public Builder focusDamageBonusPerPoint(double value) {
			focusDamageBonusPerPoint = value;
			return this;
		}

		public Builder focusControlBonusPerPoint(double value) {
			focusControlBonusPerPoint = value;
			return this;
		}

		public Builder rangeSurchargePerLevel(int value) {
			rangeSurchargePerLevel = value;
			return this;
		}

		public Builder sizeSurchargePerLevel(int value) {
			sizeSurchargePerLevel = value;
			return this;
		}

		public Builder aetherPerWeight(int value) {
			aetherPerWeight = value;
			return this;
		}

		public Builder channelBaseTicks(int value) {
			channelBaseTicks = value;
			return this;
		}

		public Builder channelTicksPerWeight(int value) {
			channelTicksPerWeight = value;
			return this;
		}

		public Builder cooldownTicksPerWeight(int value) {
			cooldownTicksPerWeight = value;
			return this;
		}

		public Builder cantripAetherCost(int value) {
			cantripAetherCost = value;
			return this;
		}

		public Builder rangeLevels(int min, int max) {
			minRangeLevel = min;
			maxRangeLevel = max;
			return this;
		}

		public Builder sizeLevels(int min, int max) {
			minSizeLevel = min;
			maxSizeLevel = max;
			return this;
		}

		public BalanceDefaults build() {
			return new BalanceDefaults(
					wordWeights,
					mutationWeights,
					formCooldownBaseTicks,
					effectAreaFactors,
					wandCaps,
					wandPower,
					focusDamageBonusPerPoint,
					focusControlBonusPerPoint,
					rangeSurchargePerLevel,
					sizeSurchargePerLevel,
					aetherPerWeight,
					channelBaseTicks,
					channelTicksPerWeight,
					cooldownTicksPerWeight,
					cantripAetherCost,
					minRangeLevel,
					maxRangeLevel,
					minSizeLevel,
					maxSizeLevel
			);
		}
	}
}
