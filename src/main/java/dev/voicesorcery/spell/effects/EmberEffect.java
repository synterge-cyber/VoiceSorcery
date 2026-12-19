package dev.voicesorcery.spell.effects;

import dev.voicesorcery.balance.SpellPower;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.registry.ModDamageTypes;
import dev.voicesorcery.spell.SpellContext;
import dev.voicesorcery.spell.SpellTargeting;
import dev.voicesorcery.spell.damage.DamageService;

import net.minecraft.world.entity.LivingEntity;

/**
 * Ember: config-driven fire-tagged damage (default 8) scaled by the cast's
 * damage power, plus entity fire ticks (default 80, 4 seconds) scaled by
 * control power. Never places fire blocks. A new hit extends the target's
 * remaining burn instead of refreshing it, capped at
 * {@code spells.emberMaxFireTicks}; Cinder adds 2 seconds of ignite time and
 * Flare widens the radius in {@link EffectApplier}.
 */
public final class EmberEffect implements SpellEffect {
	/** Pure direct-damage and burn-duration output for one Ember hit. */
	public record ScaledOutput(double directDamage, int fireTicks) {
	}

	/** Computes Ember's scaled direct damage and burn duration (Cinder included when requested). */
	public static ScaledOutput scaled(
			ServerConfig.Spells spells,
			SpellPower power,
			SpellTargeting.Scaling scaling,
			boolean cinder
	) {
		double directDamage = spells.emberDamage * power.damage() * scaling.damageScale();
		int baseFireTicks = spells.emberFireTicks;
		if (cinder) {
			baseFireTicks += spells.cinderBonusFireTicks;
		}
		int fireTicks = (int) Math.round(baseFireTicks * power.control() * scaling.controlScale());
		return new ScaledOutput(directDamage, fireTicks);
	}

	@Override
	public void apply(SpellContext context, LivingEntity target, SpellTargeting.Scaling scaling) {
		ScaledOutput output = scaled(
				context.config().spells,
				context.power(),
				scaling,
				MutationRegistry.CINDER.equals(context.blueprint().mutation()));
		double damage = output.directDamage();
		if (damage > 0.0) {
			DamageService.DamageOutcome outcome = DamageService.apply(context, target, ModDamageTypes.EMBER, damage);
			if (outcome == DamageService.DamageOutcome.IMMUNE || !target.isAlive()) {
				return;
			}
		}
		if (!target.isAlive()) {
			return;
		}
		int fireTicks = output.fireTicks();
		if (fireTicks > 0) {
			int stacked = stackedFireTicks(
					target.getRemainingFireTicks(),
					fireTicks,
					context.config().spells.emberMaxFireTicks);
			target.setRemainingFireTicks(stacked);
		}
	}

	/**
	 * Pure burn-stacking rule shared with balance simulations: add the new
	 * scaled duration to the target's remaining fire ticks (never below zero)
	 * and clamp to the configured cap. A non-positive addition leaves the
	 * existing burn untouched.
	 */
	public static int stackedFireTicks(int currentTicks, int addedTicks, int maxTicks) {
		int existing = Math.max(0, currentTicks);
		if (addedTicks <= 0) {
			return existing;
		}
		int cap = Math.max(0, maxTicks);
		return Math.min(cap, existing + addedTicks);
	}
}
