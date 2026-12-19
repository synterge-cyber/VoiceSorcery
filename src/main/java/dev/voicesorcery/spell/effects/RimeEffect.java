package dev.voicesorcery.spell.effects;

import dev.voicesorcery.balance.SpellPower;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.registry.ModDamageTypes;
import dev.voicesorcery.spell.SpellContext;
import dev.voicesorcery.spell.SpellTargeting;
import dev.voicesorcery.spell.damage.DamageService;

import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;

/**
 * Rime: config-driven cold damage (default 2), Slowness I for 4 seconds, and a
 * short freeze. Damage uses the cast's damage power; slow and freeze use the
 * control power. Deep Chill extends both slow (+2 s) and freeze (+1.5 s).
 * Frostbite adds 3 cold damage only when the target was already slowed or
 * frozen before this hit, so it rewards setup and other casters' control.
 */
public final class RimeEffect implements SpellEffect {
	/** Existing safe ceiling for scaled control durations. */
	public static final int MAX_CONTROL_TICKS = 1200;

	/** Pure scaled direct damage, slow duration, and freeze ticks for one Rime hit. */
	public record Scaled(double damage, int slowTicks, int freezeTicks) {
	}

	/** Compatibility overload treating the target as not previously controlled. */
	public static Scaled scaled(
			ServerConfig.Spells spells,
			SpellPower power,
			SpellTargeting.Scaling scaling,
			boolean deepChill,
			boolean frostbite
	) {
		return scaled(spells, power, scaling, deepChill, frostbite, false);
	}

	/** Computes Rime's damage/control output with Deep Chill/Frostbite applied. */
	public static Scaled scaled(
			ServerConfig.Spells spells,
			SpellPower power,
			SpellTargeting.Scaling scaling,
			boolean deepChill,
			boolean frostbite,
			boolean targetControlled
	) {
		double baseDamage = spells.rimeDamage;
		if (frostbite && targetControlled) {
			baseDamage += spells.frostbiteBonusDamage;
		}
		double damage = baseDamage * power.damage() * scaling.damageScale();
		int baseSlowTicks = spells.rimeSlowTicks;
		int baseFreezeTicks = spells.rimeFreezeTicks;
		if (deepChill) {
			baseSlowTicks += spells.deepChillBonusSlowTicks;
			baseFreezeTicks += spells.deepChillBonusFreezeTicks;
		}
		double control = power.control() * scaling.controlScale();
		int slowTicks = clampControlTicks(Math.round(baseSlowTicks * control));
		int freezeTicks = clampControlTicks(Math.round(baseFreezeTicks * control));
		return new Scaled(damage, slowTicks, freezeTicks);
	}

	private static int clampControlTicks(long ticks) {
		return (int) Math.max(0L, Math.min(MAX_CONTROL_TICKS, ticks));
	}

	@Override
	public void apply(SpellContext context, LivingEntity target, SpellTargeting.Scaling scaling) {
		// Frostbite checks control state before this hit applies its own slow/freeze.
		boolean targetControlled = target.hasEffect(MobEffects.SLOWNESS) || target.getTicksFrozen() > 0;
		Scaled output = scaled(
				context.config().spells,
				context.power(),
				scaling,
				MutationRegistry.DEEP_CHILL.equals(context.blueprint().mutation()),
				MutationRegistry.FROSTBITE.equals(context.blueprint().mutation()),
				targetControlled);
		double damage = output.damage();
		if (damage > 0.0) {
			DamageService.apply(context, target, ModDamageTypes.RIME, damage);
		}
		if (!target.isAlive()) {
			return;
		}
		int slowTicks = output.slowTicks();
		if (slowTicks > 0) {
			target.addEffect(new MobEffectInstance(
					MobEffects.SLOWNESS,
					slowTicks,
					context.config().spells.rimeSlowAmplifier,
					false,
					true,
					true
			));
		}
		int freezeTicks = output.freezeTicks();
		if (freezeTicks > 0) {
			target.setTicksFrozen(Math.max(target.getTicksFrozen(), freezeTicks));
		}
	}
}
