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
import net.minecraft.world.phys.Vec3;

/**
 * Quake: armor-respecting physical impact damage with light knockback and a
 * bounded stagger (Slowness) that never weakens or shortens a stronger/longer
 * existing Slowness. The Form-level Quake pulse applies this Effect to
 * additional area targets through the central EffectApplier path. The
 * Concussion mutation extends the stagger and applies Weakness without
 * shortening or weakening an existing longer/stronger Weakness.
 */
public final class QuakeEffect implements SpellEffect {
	/** Existing safe ceiling for the Quake stagger duration. */
	public static final int MAX_STAGGER_TICKS = 100;
	public static final int MAX_STAGGER_AMPLIFIER = 4;
	public static final int MAX_WEAKNESS_TICKS = 200;

	/** Pure scaled output for one Quake application. */
	public record Scaled(
			double damage,
			double horizontalKnockback,
			double upwardKnockback,
			int staggerTicks,
			int staggerAmplifier
	) {
	}

	/** Result of merging a new stagger with any existing Slowness. */
	public record SlownessMerge(boolean apply, int durationTicks, int amplifier) {
	}

	/** Result of merging Concussion Weakness with any existing Weakness. */
	public record WeaknessMerge(boolean apply, int durationTicks, int amplifier) {
	}

	public static Scaled scaled(
			ServerConfig.Spells spells,
			SpellPower power,
			SpellTargeting.Scaling scaling
	) {
		double damage = sanitizeNonNegative(spells.quakeDamage) * power.damage() * scaling.damageScale();
		double control = power.control() * scaling.controlScale();
		double horizontal = sanitizeNonNegative(spells.quakeKnockbackHorizontal) * control;
		double upward = sanitizeNonNegative(spells.quakeKnockbackUpward) * control;
		long scaledTicks = Math.round(Math.max(0, Math.min(MAX_STAGGER_TICKS, spells.quakeStaggerTicks)) * control);
		int staggerTicks = (int) Math.max(0L, Math.min(MAX_STAGGER_TICKS, scaledTicks));
		int staggerAmplifier = Math.max(0, Math.min(MAX_STAGGER_AMPLIFIER, spells.quakeStaggerAmplifier));
		return new Scaled(damage, horizontal, upward, staggerTicks, staggerAmplifier);
	}

	public static double directDamage(
			ServerConfig.Spells spells,
			SpellPower power,
			SpellTargeting.Scaling scaling
	) {
		return scaled(spells, power, scaling).damage();
	}

	/**
	 * Pure Slowness merge preserving the stronger amplifier and longer
	 * duration. An existing infinite duration (-1) is never shortened.
	 */
	public static SlownessMerge mergeSlowness(
			int existingDurationTicks,
			int existingAmplifier,
			int newDurationTicks,
			int newAmplifier
	) {
		int duration = Math.max(0, Math.min(MAX_STAGGER_TICKS, newDurationTicks));
		int amplifier = Math.max(0, Math.min(MAX_STAGGER_AMPLIFIER, newAmplifier));
		if (duration <= 0) {
			return new SlownessMerge(false, 0, 0);
		}
		if (existingDurationTicks == -1) {
			int mergedAmplifier = Math.max(existingAmplifier, amplifier);
			return new SlownessMerge(mergedAmplifier != existingAmplifier, -1, mergedAmplifier);
		}
		if (existingDurationTicks <= 0) {
			return new SlownessMerge(true, duration, amplifier);
		}
		int mergedDuration = Math.max(existingDurationTicks, duration);
		int mergedAmplifier = Math.max(existingAmplifier, amplifier);
		boolean changes = mergedDuration != existingDurationTicks || mergedAmplifier != existingAmplifier;
		if (!changes) {
			return new SlownessMerge(false, existingDurationTicks, existingAmplifier);
		}
		return new SlownessMerge(true, mergedDuration, mergedAmplifier);
	}

	/**
	 * Pure Weakness merge preserving the stronger amplifier and longer
	 * duration. An existing infinite duration (-1) is never shortened.
	 */
	public static WeaknessMerge mergeWeakness(
			int existingDurationTicks,
			int existingAmplifier,
			int newDurationTicks,
			int newAmplifier
	) {
		int duration = Math.max(0, Math.min(MAX_WEAKNESS_TICKS, newDurationTicks));
		int amplifier = Math.max(0, newAmplifier);
		if (duration <= 0) {
			return new WeaknessMerge(false, 0, 0);
		}
		if (existingDurationTicks == -1) {
			int mergedAmplifier = Math.max(existingAmplifier, amplifier);
			return new WeaknessMerge(mergedAmplifier != existingAmplifier, -1, mergedAmplifier);
		}
		if (existingDurationTicks <= 0) {
			return new WeaknessMerge(true, duration, amplifier);
		}
		int mergedDuration = Math.max(existingDurationTicks, duration);
		int mergedAmplifier = Math.max(existingAmplifier, amplifier);
		boolean changes = mergedDuration != existingDurationTicks || mergedAmplifier != existingAmplifier;
		if (!changes) {
			return new WeaknessMerge(false, existingDurationTicks, existingAmplifier);
		}
		return new WeaknessMerge(true, mergedDuration, mergedAmplifier);
	}

	@Override
	public void apply(SpellContext context, LivingEntity target, SpellTargeting.Scaling scaling) {
		ServerConfig.Spells spells = context.config().spells;
		Scaled output = scaled(spells, context.power(), scaling);
		double damage = output.damage();
		if (damage > 0.0 && Double.isFinite(damage)) {
			DamageService.apply(context, target, ModDamageTypes.QUAKE, damage);
		}
		if (!target.isAlive() || target.isRemoved() || target.isSpectator()) {
			return;
		}
		applyKnockback(context, target, output, context.shoutKnockbackMultiplier());
		boolean concussion = MutationRegistry.CONCUSSION.equals(context.blueprint().mutation());
		int staggerTicks = output.staggerTicks();
		int weaknessTicks = 0;
		if (concussion) {
			double control = context.power().control() * scaling.controlScale();
			int bonus = scaledTicks(spells.quakeConcussionBonusStaggerTicks, control);
			staggerTicks = Math.min(MAX_STAGGER_TICKS, staggerTicks + bonus);
			weaknessTicks = scaledTicks(spells.quakeConcussionWeaknessTicks, control);
		}
		applyStagger(target, staggerTicks, output.staggerAmplifier());
		if (concussion && weaknessTicks > 0) {
			applyWeakness(target, weaknessTicks);
		}
	}

	private static int scaledTicks(double configuredTicks, double control) {
		if (!Double.isFinite(configuredTicks) || !Double.isFinite(control) || configuredTicks <= 0.0
				|| control <= 0.0) {
			return 0;
		}
		return (int) Math.max(0L, Math.round(configuredTicks * control));
	}

	private static void applyKnockback(SpellContext context, LivingEntity target, Scaled output,
			double shoutMultiplier) {
		Vec3 away = target.position().subtract(context.origin());
		Vec3 flat = new Vec3(away.x, 0.0, away.z);
		if (flat.lengthSqr() < 1.0E-6) {
			Vec3 look = context.direction();
			flat = new Vec3(look.x, 0.0, look.z);
		}
		if (flat.lengthSqr() < 1.0E-6) {
			flat = new Vec3(1.0, 0.0, 0.0);
		}
		flat = flat.normalize();
		double multiplier = Double.isFinite(shoutMultiplier) && shoutMultiplier > 0.0 ? shoutMultiplier : 1.0;
		Vec3 current = target.getDeltaMovement();
		target.setDeltaMovement(
				current.x + flat.x * output.horizontalKnockback() * multiplier,
				current.y + output.upwardKnockback() * multiplier,
				current.z + flat.z * output.horizontalKnockback() * multiplier);
		target.hurtMarked = true;
	}

	private static void applyStagger(LivingEntity target, int staggerTicks, int staggerAmplifier) {
		if (staggerTicks <= 0) {
			return;
		}
		MobEffectInstance existing = target.getEffect(MobEffects.SLOWNESS);
		SlownessMerge merge = mergeSlowness(
				existing == null ? 0 : existing.getDuration(),
				existing == null ? -1 : existing.getAmplifier(),
				staggerTicks,
				staggerAmplifier);
		if (!merge.apply() || merge.durationTicks() == 0) {
			return;
		}
		target.addEffect(new MobEffectInstance(
				MobEffects.SLOWNESS,
				merge.durationTicks(),
				merge.amplifier(),
				false,
				true,
				true
		));
	}

	private static void applyWeakness(LivingEntity target, int weaknessTicks) {
		MobEffectInstance existing = target.getEffect(MobEffects.WEAKNESS);
		WeaknessMerge merge = mergeWeakness(
				existing == null ? 0 : existing.getDuration(),
				existing == null ? 0 : existing.getAmplifier(),
				weaknessTicks,
				0);
		if (!merge.apply() || merge.durationTicks() == 0) {
			return;
		}
		target.addEffect(new MobEffectInstance(
				MobEffects.WEAKNESS,
				merge.durationTicks(),
				merge.amplifier(),
				false,
				true,
				true
		));
	}

	private static double sanitizeNonNegative(double value) {
		return Double.isFinite(value) && value > 0.0 ? value : 0.0;
	}
}
