package dev.voicesorcery.spell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.spell.effects.VortexEffect;
import dev.voicesorcery.spell.geometry.VortexMath;

import net.minecraft.world.phys.Vec3;

class VortexMathTest {
	@Test
	void pullIsDeterministicHorizontalAndBounded() {
		ServerConfig.Spells spells = new ServerConfig().spells;
		VortexMath.Pull first = VortexMath.computePull(
				new Vec3(4.0, 1.0, 0.0), Vec3.ZERO, spells.vortexPullStrength, false,
				1.0, 1.0, 0.0);
		VortexMath.Pull second = VortexMath.computePull(
				new Vec3(4.0, 1.0, 0.0), Vec3.ZERO, spells.vortexPullStrength, false,
				1.0, 1.0, 0.0);
		assertEquals(first, second);
		assertTrue(first.moved());
		assertEquals(-1.0, first.displacement().x, 1.0E-9);
		assertEquals(0.0, first.displacement().y, 1.0E-9);
		assertEquals(0.0, first.displacement().z, 1.0E-9);
		assertEquals(1.0, first.distance(), 1.0E-9);
		assertTrue(VortexMath.qualifiesForCrush(first.distance(), spells));
	}

	@Test
	void collapseWidensRadiusAndAddsStrengthWithVerticalComponent() {
		ServerConfig.Spells spells = new ServerConfig().spells;
		VortexMath.Profile base = VortexMath.profile(spells, 3.5, false, false);
		VortexMath.Profile collapse = VortexMath.profile(spells, 3.5, true, false);
		assertEquals(3.5, base.radius(), 1.0E-9);
		assertEquals(4.5, collapse.radius(), 1.0E-9);
		assertEquals(1.0, base.strength(), 1.0E-9);
		assertEquals(1.5, collapse.strength(), 1.0E-9);
		VortexMath.Pull pull = VortexMath.computePull(
				new Vec3(3.0, 2.0, 0.0), Vec3.ZERO, collapse.strength(), true,
				1.0, 1.0, 0.0);
		assertEquals(collapse.strength(), pull.distance(), 1.0E-9);
		assertTrue(pull.displacement().y < 0.0, "Collapse pulls slightly toward the center vertically");
		assertTrue(Math.abs(pull.displacement().y) < 0.25);
	}

	@Test
	void resistanceReducesDisplacementAndNeverBelowBoundedMinimum() {
		assertEquals(1.0, VortexMath.resistanceFactor(0.0), 1.0E-9);
		assertEquals(0.5, VortexMath.resistanceFactor(0.5), 1.0E-9);
		assertEquals(0.1, VortexMath.resistanceFactor(1.5), 1.0E-9);
		assertEquals(0.1, VortexMath.resistanceFactor(Double.NaN), 1.0E-9);
		VortexMath.Pull resisted = VortexMath.computePull(
				new Vec3(2.0, 1.0, 0.0), Vec3.ZERO, 1.0, false, 1.0, 1.0, 0.5);
		assertEquals(0.5, resisted.distance(), 1.0E-9);
		ServerConfig.Spells spells = new ServerConfig().spells;
		assertFalse(VortexMath.qualifiesForCrush(resisted.distance(), spells));
		assertTrue(VortexMath.qualifiesForCrush(1.0, spells));
	}

	@Test
	void zeroAndInvalidInputsFailClosed() {
		assertEquals(VortexMath.Pull.none(), VortexMath.computePull(null, Vec3.ZERO, 1.0, false, 1.0, 1.0, 0.0));
		assertEquals(VortexMath.Pull.none(), VortexMath.computePull(Vec3.ZERO, Vec3.ZERO, 1.0, false, 1.0, 1.0, 0.0));
		assertEquals(VortexMath.Pull.none(), VortexMath.computePull(
				new Vec3(1.0, 0.0, 0.0), Vec3.ZERO, 0.0, false, 1.0, 1.0, 0.0));
		assertEquals(VortexMath.Pull.none(), VortexMath.computePull(
				new Vec3(1.0, 0.0, 0.0), Vec3.ZERO, Double.NaN, false, 1.0, 1.0, 0.0));
		assertEquals(0.0, VortexMath.effectiveRadius(Double.NaN, true, new ServerConfig().spells), 1.0E-9);
		assertFalse(VortexMath.qualifiesForCrush(0.0, new ServerConfig().spells));
	}

	@Test
	void vortexMutationsAreRegisteredForVortexOnly() {
		assertEquals(2, dev.voicesorcery.progression.MutationRegistry.optionsFor(
				dev.voicesorcery.word.WordRegistry.VORTEX).size());
		assertTrue(dev.voicesorcery.progression.MutationRegistry.get(MutationRegistry.COLLAPSE).isPresent());
		assertTrue(dev.voicesorcery.progression.MutationRegistry.get(MutationRegistry.CRUSH).isPresent());
		assertEquals(dev.voicesorcery.word.WordRegistry.VORTEX,
				dev.voicesorcery.progression.MutationRegistry.get(MutationRegistry.COLLAPSE).orElseThrow().primaryEffect());
	}
}
