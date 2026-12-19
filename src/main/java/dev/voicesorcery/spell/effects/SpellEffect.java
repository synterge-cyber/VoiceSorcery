package dev.voicesorcery.spell.effects;

import dev.voicesorcery.spell.SpellContext;
import dev.voicesorcery.spell.SpellTargeting;

import net.minecraft.world.entity.LivingEntity;

/** Applies one Effect Word after target rules and PvP scaling were resolved. */
public interface SpellEffect {
	void apply(SpellContext context, LivingEntity target, SpellTargeting.Scaling scaling);

	/**
	 * Primary direct-hit entry point (Flick direct hit or Ward retaliation).
	 * Area bursts and Blink arrival use {@link #apply} instead. Effects that do
	 * not care about primary status keep their existing behavior.
	 */
	default void applyPrimary(SpellContext context, LivingEntity target, SpellTargeting.Scaling scaling) {
		apply(context, target, scaling);
	}
}
