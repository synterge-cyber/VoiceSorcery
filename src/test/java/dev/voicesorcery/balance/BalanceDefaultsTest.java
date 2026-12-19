package dev.voicesorcery.balance;

import java.util.EnumMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.resources.Identifier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BalanceDefaultsTest {
	@Test
	void defaultsMatchTheInitialPlanValues() {
		BalanceDefaults balance = BalanceDefaults.defaults();
		assertEquals(Map.ofEntries(
				Map.entry(WordRegistry.FLICK, 1),
				Map.entry(WordRegistry.WARD, 2),
				Map.entry(WordRegistry.BLINK, 3),
				Map.entry(WordRegistry.BEAM, 3),
				Map.entry(WordRegistry.CONE, 2),
				Map.entry(WordRegistry.EMBER, 2),
				Map.entry(WordRegistry.GALE, 2),
				Map.entry(WordRegistry.RIME, 2),
				Map.entry(WordRegistry.SHOCK, 3),
				Map.entry(WordRegistry.REND, 2),
				Map.entry(WordRegistry.QUAKE, 3),
				Map.entry(WordRegistry.SPLIT, 2),
				Map.entry(WordRegistry.CHAIN, 3),
				Map.entry(WordRegistry.PIERCE, 2),
				Map.entry(WordRegistry.DETONATE, 2),
				Map.entry(WordRegistry.AURA, 3),
				Map.entry(WordRegistry.ZONE, 3),
				Map.entry(WordRegistry.SIGIL, 3),
				Map.entry(WordRegistry.SKYFALL, 3),
				Map.entry(WordRegistry.VORTEX, 3)
		), balance.wordWeights());

		assertEquals(1, balance.mutationWeight(MutationRegistry.CINDER));
		assertEquals(2, balance.mutationWeight(MutationRegistry.FLARE));
		assertEquals(1, balance.mutationWeight(MutationRegistry.GUST));
		assertEquals(1, balance.mutationWeight(MutationRegistry.UPDRAFT));
		assertEquals(1, balance.mutationWeight(MutationRegistry.DEEP_CHILL));
		assertEquals(2, balance.mutationWeight(MutationRegistry.FROSTBITE));
		assertEquals(1, balance.mutationWeight(MutationRegistry.SHOCK_CHAIN));
		assertEquals(2, balance.mutationWeight(MutationRegistry.OVERLOAD));
		assertEquals(2, balance.mutationWeight(MutationRegistry.DEEP_CUT));
		assertEquals(1, balance.mutationWeight(MutationRegistry.SUNDER));
		assertEquals(2, balance.mutationWeight(MutationRegistry.AFTERSHOCK));
		assertEquals(1, balance.mutationWeight(MutationRegistry.CONCUSSION));
		assertEquals(1, balance.mutationWeight(MutationRegistry.COLLAPSE));
		assertEquals(2, balance.mutationWeight(MutationRegistry.CRUSH));

		assertEquals(20, balance.formCooldownBaseTicks(WordRegistry.FLICK));
		assertEquals(60, balance.formCooldownBaseTicks(WordRegistry.WARD));
		assertEquals(50, balance.formCooldownBaseTicks(WordRegistry.BLINK));
		assertEquals(30, balance.formCooldownBaseTicks(WordRegistry.BEAM));
		assertEquals(35, balance.formCooldownBaseTicks(WordRegistry.CONE));
		assertEquals(40, balance.formCooldownBaseTicks(WordRegistry.AURA));
		assertEquals(45, balance.formCooldownBaseTicks(WordRegistry.ZONE));
		assertEquals(40, balance.formCooldownBaseTicks(WordRegistry.SIGIL));
		assertEquals(50, balance.formCooldownBaseTicks(WordRegistry.SKYFALL));

		assertEquals(1, balance.effectAreaFactor(WordRegistry.EMBER));
		assertEquals(1, balance.effectAreaFactor(WordRegistry.GALE));
		assertEquals(1, balance.effectAreaFactor(WordRegistry.RIME));
		assertEquals(1, balance.effectAreaFactor(WordRegistry.SHOCK));
		assertEquals(1, balance.effectAreaFactor(WordRegistry.REND));
		assertEquals(2, balance.effectAreaFactor(WordRegistry.QUAKE));
		assertEquals(1, balance.effectAreaFactor(WordRegistry.VORTEX));

		assertEquals(1, balance.rangeSurchargePerLevel());
		assertEquals(1, balance.sizeSurchargePerLevel());
		assertEquals(5, balance.aetherPerWeight());
		assertEquals(10, balance.channelBaseTicks());
		assertEquals(3, balance.channelTicksPerWeight());
		assertEquals(5, balance.cooldownTicksPerWeight());
		assertEquals(0, balance.cantripAetherCost());
		assertEquals(0, balance.minRangeLevel());
		assertEquals(2, balance.maxRangeLevel());
		assertEquals(0, balance.minSizeLevel());
		assertEquals(2, balance.maxSizeLevel());
	}

	@Test
	void wandTierCapsMatchSection64() {
		BalanceDefaults balance = BalanceDefaults.defaults();
		assertEquals(new WandTier.Caps(6, 100, 3, 1), balance.caps(WandTier.APPRENTICE));
		assertEquals(new WandTier.Caps(10, 160, 4, 1), balance.caps(WandTier.ADEPT));
		assertEquals(new WandTier.Caps(14, 240, 6, 1), balance.caps(WandTier.MASTERS));
		assertEquals(new WandTier.Power(1.00, 1.00), balance.power(WandTier.APPRENTICE));
		assertEquals(new WandTier.Power(1.00, 1.50), balance.power(WandTier.ADEPT));
		assertEquals(new WandTier.Power(1.00, 1.50), balance.power(WandTier.MASTERS));
		assertEquals(0.0, balance.focusDamageBonusPerPoint(), 1.0E-9);
		assertEquals(0.10, balance.focusControlBonusPerPoint(), 1.0E-9);
		assertEquals("apprentice", WandTier.APPRENTICE.id());
		assertEquals("adept", WandTier.ADEPT.id());
		assertEquals("voicesorcery:apprentice", WandTier.APPRENTICE.resourceId().toString());
		assertEquals("voicesorcery:adept", WandTier.ADEPT.resourceId().toString());
	}

	@Test
	void builderCreatesIndependentOverriddenCopies() {
		BalanceDefaults defaults = BalanceDefaults.defaults();
		BalanceDefaults overridden = defaults.toBuilder()
				.wordWeight(WordRegistry.FLICK, 4)
				.aetherPerWeight(7)
				.wandCaps(WandTier.APPRENTICE, new WandTier.Caps(8, 120, 2, 1))
				.wandPower(WandTier.ADEPT, new WandTier.Power(5.0, 2.0))
				.focusDamageBonusPerPoint(0.5)
				.focusControlBonusPerPoint(0.2)
				.build();

		assertEquals(4, overridden.wordWeight(WordRegistry.FLICK));
		assertEquals(1, defaults.wordWeight(WordRegistry.FLICK));
		assertEquals(7, overridden.aetherPerWeight());
		assertEquals(5, defaults.aetherPerWeight());
		assertEquals(8, overridden.caps(WandTier.APPRENTICE).weightCap());
		assertEquals(6, defaults.caps(WandTier.APPRENTICE).weightCap());
		assertEquals(10, overridden.caps(WandTier.ADEPT).weightCap());
		assertEquals(new WandTier.Power(5.0, 2.0), overridden.power(WandTier.ADEPT));
		assertEquals(new WandTier.Power(1.0, 1.5), defaults.power(WandTier.ADEPT));
		assertEquals(0.5, overridden.focusDamageBonusPerPoint(), 1.0E-9);
		assertEquals(0.2, overridden.focusControlBonusPerPoint(), 1.0E-9);
		assertEquals(0.0, defaults.focusDamageBonusPerPoint(), 1.0E-9);
	}

	@Test
	void rejectsInvalidConfigurationValues() {
		assertThrows(IllegalArgumentException.class, () -> BalanceDefaults.builder().aetherPerWeight(-1).build());
		assertThrows(IllegalArgumentException.class,
				() -> BalanceDefaults.builder().rangeLevels(2, 1).build());
		assertThrows(IllegalArgumentException.class,
				() -> new WandTier.Caps(0, 100, 3, 1));
		assertThrows(IllegalArgumentException.class, () -> new WandTier.Power(0.0, 1.0));
		assertThrows(IllegalArgumentException.class, () -> new WandTier.Power(1.0, Double.NaN));
		assertThrows(IllegalArgumentException.class, () -> BalanceDefaults.builder().focusDamageBonusPerPoint(-0.1).build());
		assertThrows(IllegalArgumentException.class,
				() -> BalanceDefaults.builder().focusControlBonusPerPoint(Double.POSITIVE_INFINITY).build());
		BalanceDefaults balance = BalanceDefaults.defaults();
		assertThrows(IllegalArgumentException.class, () -> balance.wordWeight(Identifier.parse("voicesorcery:missing")));
		assertThrows(NullPointerException.class, () -> balance.caps(null));
		assertThrows(NullPointerException.class, () -> balance.power(null));

		Map<WandTier, WandTier.Power> missingAdept = new EnumMap<>(WandTier.class);
		missingAdept.put(WandTier.APPRENTICE, new WandTier.Power(0.875, 1.0));
		assertThrows(IllegalArgumentException.class, () -> new BalanceDefaults(
				balance.wordWeights(),
				balance.mutationWeights(),
				balance.formCooldownBaseTicks(),
				balance.effectAreaFactors(),
				balance.wandCaps(),
				missingAdept,
				balance.focusDamageBonusPerPoint(),
				balance.focusControlBonusPerPoint(),
				balance.rangeSurchargePerLevel(),
				balance.sizeSurchargePerLevel(),
				balance.aetherPerWeight(),
				balance.channelBaseTicks(),
				balance.channelTicksPerWeight(),
				balance.cooldownTicksPerWeight(),
				balance.cantripAetherCost(),
				balance.minRangeLevel(),
				balance.maxRangeLevel(),
				balance.minSizeLevel(),
				balance.maxSizeLevel()));
	}
}
