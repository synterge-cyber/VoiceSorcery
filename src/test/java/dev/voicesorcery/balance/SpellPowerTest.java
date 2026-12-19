package dev.voicesorcery.balance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.word.WordRegistry;

class SpellPowerTest {
	private static final double EPSILON = 1.0E-9;

	@Test
	void tierPowerMatchesDocumentedDefaults() {
		BalanceDefaults balance = BalanceDefaults.defaults();
		Blueprint basic = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER);

		SpellPower apprentice = SpellPower.of(basic, WandTier.APPRENTICE, balance);
		assertEquals(WandTier.APPRENTICE, apprentice.tier());
		assertEquals(0, apprentice.focusPoints());
		assertEquals(1.00, apprentice.damage(), EPSILON);
		assertEquals(1.00, apprentice.control(), EPSILON);

		SpellPower adept = SpellPower.of(basic, WandTier.ADEPT, balance);
		assertEquals(WandTier.ADEPT, adept.tier());
		assertEquals(0, adept.focusPoints());
		assertEquals(1.00, adept.damage(), EPSILON);
		assertEquals(1.50, adept.control(), EPSILON);
	}

	@Test
	void focusPointsComeFromSizeMutationAndSplitOnly() {
		BalanceDefaults balance = BalanceDefaults.defaults();
		Blueprint basic = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER);
		assertEquals(0, SpellPower.focusPoints(basic, balance));

		Blueprint sizeTwo = basic.withSizeLevel(2);
		assertEquals(2, SpellPower.focusPoints(sizeTwo, balance));

		Blueprint mutated = basic.withMutation(MutationRegistry.CINDER);
		assertEquals(1, SpellPower.focusPoints(mutated, balance));

		Blueprint split = basic.withAddedModifier(WordRegistry.SPLIT);
		assertEquals(1, SpellPower.focusPoints(split, balance));

		Blueprint focused = sizeTwo.withMutation(MutationRegistry.FLARE).withAddedModifier(WordRegistry.SPLIT);
		assertEquals(4, SpellPower.focusPoints(focused, balance));

		// Cinder + size 2 is the documented 3-focus Apprentice build. Focus
		// scales control only under the default flat 1.0x damage multiplier.
		SpellPower cinderSizeTwo = SpellPower.of(
				sizeTwo.withMutation(MutationRegistry.CINDER), WandTier.APPRENTICE, balance);
		assertEquals(3, cinderSizeTwo.focusPoints());
		assertEquals(1.00, cinderSizeTwo.damage(), EPSILON);
		assertEquals(1.30, cinderSizeTwo.control(), EPSILON);
	}

	@Test
	void focusPointsCapAtFourAndIgnoreRangeFormAndEffect() {
		BalanceDefaults balance = BalanceDefaults.defaults();
		Blueprint huge = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER)
				.withSizeLevel(9)
				.withMutation(MutationRegistry.CINDER)
				.withAddedModifier(WordRegistry.SPLIT);
		assertEquals(4, SpellPower.focusPoints(huge, balance));
		assertEquals(4, SpellPower.of(huge, WandTier.ADEPT, balance).focusPoints());

		Blueprint rangeZero = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER)
				.withSizeLevel(1)
				.withMutation(MutationRegistry.CINDER);
		Blueprint rangeTwo = rangeZero.withRangeLevel(2);
		assertEquals(SpellPower.focusPoints(rangeZero, balance),
				SpellPower.focusPoints(rangeTwo, balance));
		assertEquals(SpellPower.of(rangeZero, WandTier.ADEPT, balance).damage(),
				SpellPower.of(rangeTwo, WandTier.ADEPT, balance).damage(), EPSILON);

		Blueprint ward = Blueprint.forged(WordRegistry.WARD, WordRegistry.GALE)
				.withSizeLevel(1)
				.withMutation(MutationRegistry.GUST);
		Blueprint blink = Blueprint.forged(WordRegistry.BLINK, WordRegistry.RIME)
				.withSizeLevel(1)
				.withMutation(MutationRegistry.DEEP_CHILL);
		assertEquals(2, SpellPower.focusPoints(ward, balance));
		assertEquals(SpellPower.focusPoints(ward, balance), SpellPower.focusPoints(blink, balance));
		// Format and Effect never add focus: size 1 + one mutation is only 2.
		assertEquals(2, SpellPower.focusPoints(Blueprint.forged(WordRegistry.FLICK, WordRegistry.RIME)
				.withSizeLevel(1).withMutation(MutationRegistry.FROSTBITE), balance));
	}

	@Test
	void splitScalesBothChannelsOnceAndPreservesFocus() {
		BalanceDefaults balance = BalanceDefaults.defaults();
		Blueprint focused = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER)
				.withSizeLevel(2)
				.withMutation(MutationRegistry.FLARE)
				.withAddedModifier(WordRegistry.SPLIT);
		SpellPower parent = SpellPower.of(focused, WandTier.ADEPT, balance);
		assertEquals(4, parent.focusPoints());
		assertEquals(1.00, parent.damage(), EPSILON);
		assertEquals(2.10, parent.control(), EPSILON);

		SpellPower child = parent.scale(0.6); // matches the default spells.splitChildPotency
		assertEquals(WandTier.ADEPT, child.tier());
		assertEquals(4, child.focusPoints());
		assertEquals(0.60, child.damage(), EPSILON);
		assertEquals(1.26, child.control(), EPSILON);
		assertNotEquals(parent.damage() * 0.36, child.damage(), EPSILON);
		assertEquals(0.0, parent.scale(0.0).damage(), EPSILON);
		assertEquals(0.0, parent.scale(0.0).control(), EPSILON);
	}

	@Test
	void defaultDamageStaysFlatWhileControlScalesWithTierAndFocus() {
		BalanceDefaults balance = BalanceDefaults.defaults();
		List<Blueprint> pages = List.of(
				Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER),
				Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER)
						.withSizeLevel(2).withMutation(MutationRegistry.FLARE),
				Blueprint.forged(WordRegistry.WARD, WordRegistry.RIME)
						.withSizeLevel(1).withMutation(MutationRegistry.DEEP_CHILL),
				Blueprint.forged(WordRegistry.BLINK, WordRegistry.GALE).withAddedModifier(WordRegistry.SPLIT)
		);
		for (Blueprint page : pages) {
			SpellPower apprentice = SpellPower.of(page, WandTier.APPRENTICE, balance);
			SpellPower adept = SpellPower.of(page, WandTier.ADEPT, balance);
			assertEquals(1.00, apprentice.damage(), EPSILON, "Apprentice damage should stay flat for " + page);
			assertEquals(1.00, adept.damage(), EPSILON, "Adept damage should stay flat for " + page);
			assertTrue(adept.control() > apprentice.control(), "Adept control should exceed Apprentice for " + page);
		}
	}

	@Test
	void cantripCarriesHarmlessPowerWithoutScaling() {
		BalanceDefaults balance = BalanceDefaults.defaults();
		SpellPower apprentice = SpellPower.of(Blueprint.cantrip(), WandTier.APPRENTICE, balance);
		SpellPower adept = SpellPower.of(Blueprint.cantrip(), WandTier.ADEPT, balance);
		assertEquals(0, apprentice.focusPoints());
		assertEquals(0, adept.focusPoints());
		assertEquals(1.0, apprentice.damage(), EPSILON);
		assertEquals(1.0, apprentice.control(), EPSILON);
		assertEquals(1.0, adept.damage(), EPSILON);
		assertEquals(1.0, adept.control(), EPSILON);
		assertEquals(WandTier.ADEPT, adept.tier());
	}

	@Test
	void rejectsInvalidPowerValues() {
		assertThrows(IllegalArgumentException.class, () -> new WandTier.Power(0.0, 1.0));
		assertThrows(IllegalArgumentException.class, () -> new WandTier.Power(1.0, -1.0));
		assertThrows(IllegalArgumentException.class, () -> new WandTier.Power(Double.NaN, 1.0));
		assertThrows(IllegalArgumentException.class, () -> new WandTier.Power(1.0, Double.POSITIVE_INFINITY));
		assertThrows(IllegalArgumentException.class, () -> new SpellPower(WandTier.APPRENTICE, -1.0, 1.0, 0));
		SpellPower parent = new SpellPower(WandTier.ADEPT, 1.0, 1.0, 0);
		assertThrows(IllegalArgumentException.class, () -> parent.scale(-0.1));
		assertThrows(IllegalArgumentException.class, () -> parent.scale(Double.NaN));
	}
}
