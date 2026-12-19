package dev.voicesorcery.spell.effects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.spell.geometry.VortexMath;

import net.minecraft.world.phys.Vec3;

class VortexEffectTest {
	@Test
	void nullInputsFailClosedAndResultIsDeterministic() {
		VortexEffect.Result empty = VortexEffect.applyVortex(null, null, null);
		assertEquals(Vec3.ZERO, empty.displacement());
		assertEquals(0.0, empty.distance(), 1.0E-9);
		assertFalse(empty.crushed());
		assertFalse(empty.staggered());
		assertEquals(empty, VortexEffect.applyVortex(null, null, null));
	}

	@Test
	void collapseAndCrushProfilesUseBoundedConfigFormula() {
		ServerConfig.Spells spells = new ServerConfig().spells;
		VortexMath.Profile base = VortexMath.profile(spells, spells.vortexDefaultRadius, false, false);
		VortexMath.Profile collapse = VortexMath.profile(spells, spells.vortexDefaultRadius, true, false);
		VortexMath.Profile crush = VortexMath.profile(spells, spells.vortexDefaultRadius, false, true);
		assertEquals(spells.vortexDefaultRadius, base.radius(), 1.0E-9);
		assertEquals(spells.vortexDefaultRadius + spells.vortexCollapseRadiusBonus, collapse.radius(), 1.0E-9);
		assertTrue(collapse.strength() > base.strength());
		assertTrue(collapse.collapse());
		assertTrue(crush.crush());
		assertEquals(0.0, base.verticalFraction(), 1.0E-9);
		assertTrue(collapse.verticalFraction() > 0.0);
	}
}
