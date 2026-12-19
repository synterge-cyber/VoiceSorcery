package dev.voicesorcery.spell.damage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

final class DamageServiceTest {
	@Test
	void fireImmuneTargetIsImmuneToFireSourcesOnly() {
		assertTrue(DamageService.isImmune(false, true, true));
		assertFalse(DamageService.isImmune(false, true, false));
		assertFalse(DamageService.isImmune(false, false, true));
		assertTrue(DamageService.isImmune(true, false, false), "vanilla invulnerability is reported as immune");
	}

	@Test
	void armorAndResistanceResistUnlessTheSourceBypassesThem() {
		assertTrue(DamageService.isResisted(true, false, false, false));
		assertFalse(DamageService.isResisted(true, true, false, false), "armor bypass is not resisted");
		assertTrue(DamageService.isResisted(false, false, true, false));
		assertFalse(DamageService.isResisted(false, false, true, true), "resistance bypass is not resisted");
		assertFalse(DamageService.isResisted(false, false, false, false));
		assertTrue(DamageService.isResisted(true, false, true, false));
	}

	@Test
	void feedbackKeysAndCuesAreStable() {
		assertEquals("voicesorcery.combat.immune", DamageService.ACTION_BAR_IMMUNE);
		assertEquals("voicesorcery.combat.resisted", DamageService.ACTION_BAR_RESISTED);
		assertEquals("damage_immune", DamageService.CUE_IMMUNE);
		assertEquals("damage_resisted", DamageService.CUE_RESISTED);
	}
}
