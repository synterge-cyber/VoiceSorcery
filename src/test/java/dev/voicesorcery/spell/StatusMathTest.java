package dev.voicesorcery.spell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.spell.status.StatusMath;

import net.minecraft.world.entity.ai.attributes.AttributeModifier;

final class StatusMathTest {
	private static final double EPSILON = 1.0E-9;

	@Test
	void bleedStacksCapAndRefreshExtendsExpiryWithoutMovingPulseTimer() {
		StatusMath.BleedState first = StatusMath.applyBleed(null, 0L, 0.75, 3, 100, 0, 200, 20);
		assertEquals(1, first.stacks());
		assertEquals(0.75, first.perStackDamage(), EPSILON);
		assertEquals(100L, first.expiryTick());
		assertEquals(20L, first.nextPulseTick());

		StatusMath.BleedState second = StatusMath.applyBleed(first, 10L, 1.25, 3, 100, 0, 200, 20);
		assertEquals(2, second.stacks());
		assertEquals(1.25, second.perStackDamage(), EPSILON, "latest application refreshes per-stack damage");
		assertEquals(200L, second.expiryTick(), "expiry extends from current expiry");
		assertEquals(20L, second.nextPulseTick(), "active status preserves pulse cadence");

		StatusMath.BleedState third = StatusMath.applyBleed(second, 15L, 1.25, 3, 100, 0, 200, 20);
		assertEquals(3, third.stacks());
		assertEquals(215L, third.expiryTick(), "expiry clamps to now + max duration");
		assertEquals(20L, third.nextPulseTick());

		StatusMath.BleedState capped = StatusMath.applyBleed(third, 18L, 2.0, 3, 100, 0, 200, 20);
		assertEquals(3, capped.stacks(), "further hits at cap do not add stacks");
		assertEquals(2.0, capped.perStackDamage(), EPSILON, "cap hits still refresh damage");
		assertEquals(218L, capped.expiryTick());
		assertEquals(20L, capped.nextPulseTick());
	}

	@Test
	void expiredOrNewStatusesRestartStacksAndPulseTimer() {
		StatusMath.BleedState existing = new StatusMath.BleedState(3, 1.0, 100L, 20L);
		StatusMath.BleedState restarted = StatusMath.applyBleed(existing, 150L, 0.8, 5, 100, 20, 200, 20);
		assertEquals(1, restarted.stacks(), "expired status starts at one stack");
		assertEquals(270L, restarted.expiryTick(), "150 + (100 base + 20 Deep Cut bonus)");
		assertEquals(170L, restarted.nextPulseTick(), "new status pulses after one interval");

		StatusMath.BleedState withBonus = StatusMath.applyBleed(null, 100L, 0.8, 5, 100, 20, 200, 20);
		assertEquals(220L, withBonus.expiryTick());

		StatusMath.BleedState deepCutFromExisting = StatusMath.applyBleed(
				new StatusMath.BleedState(1, 0.8, 220L, 140L), 110L, 0.8, 5, 100, 20, 200, 20);
		assertEquals(2, deepCutFromExisting.stacks());
		assertEquals(310L, deepCutFromExisting.expiryTick(), "max(220, 110) + 120, capped at 110 + 200");
		assertEquals(140L, deepCutFromExisting.nextPulseTick());
	}

	@Test
	void pulseCadenceAndExpiryAreDeterministic() {
		assertEquals(40L, StatusMath.nextPulseAfter(20L, 20L, 20));
		assertEquals(70L, StatusMath.nextPulseAfter(20L, 50L, 20),
				"skipped pulses advance to now + interval instead of bursting");
		assertEquals(71L, StatusMath.nextPulseAfter(20L, 50L, 51));

		StatusMath.BleedState state = new StatusMath.BleedState(1, 1.0, 100L, 100L);
		assertTrue(state.activeAt(100L));
		assertTrue(state.pulseDue(100L), "pulse fires on the expiry tick");
		assertTrue(StatusMath.isBleedExpired(state, 101L));
		assertFalse(state.activeAt(101L));
		assertFalse(state.pulseDue(101L));
	}

	@Test
	void sunderIsNonStackingFixedModifierAndClampsExpiry() {
		StatusMath.SunderState refreshed = StatusMath.applySunder(100L, 120);
		assertEquals(220L, refreshed.expiryTick());
		assertTrue(refreshed.activeAt(220L));
		assertTrue(StatusMath.isSunderExpired(refreshed, 221L));
		assertEquals(1300L, StatusMath.applySunder(100L, 5000).expiryTick(),
				"duration clamps to the 1200-tick safe ceiling");
		assertEquals(1400L, StatusMath.applySunder(200L, 1200).expiryTick());

		AttributeModifier modifier = StatusMath.sunderModifier(0.25);
		assertEquals(StatusMath.SUNDER_MODIFIER_ID, modifier.id());
		assertEquals("voicesorcery:sunder_armor", StatusMath.sunderModifierId().toString());
		assertEquals(-0.25, modifier.amount(), EPSILON);
		assertEquals(AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL, modifier.operation());
		assertEquals(-0.8, StatusMath.sunderModifier(5.0).amount(), EPSILON, "fraction clamps to 0.8");
		assertEquals(0.0, StatusMath.sunderModifier(-1.0).amount(), EPSILON);
	}
}
