package dev.voicesorcery.spell.effects;

import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.registry.ModDamageTypes;
import dev.voicesorcery.spell.EffectApplier;
import dev.voicesorcery.spell.SpellContext;
import dev.voicesorcery.spell.SpellTargeting;
import dev.voicesorcery.spell.damage.DamageService;
import dev.voicesorcery.spell.geometry.VortexMath;

import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;

/**
 * Vortex: deterministic non-damaging pull toward the action's effect center.
 * Collapse widens the radius and adds pull strength/vertical component; Crush
 * deals one bounded physical impact hit plus light stagger when the target was
 * actually displaced by at least the configured minimum. Never uses RNG.
 */
public final class VortexEffect implements SpellEffect {
	public record Result(Vec3 displacement, double distance, boolean crushed, boolean staggered) {
	}

	@Override
	public void apply(SpellContext context, LivingEntity target, SpellTargeting.Scaling scaling) {
		applyVortex(context, target, scaling);
	}

	@Override
	public void applyPrimary(SpellContext context, LivingEntity target, SpellTargeting.Scaling scaling) {
		applyVortex(context, target, scaling);
	}

	public static Result applyVortex(SpellContext context, LivingEntity target, SpellTargeting.Scaling scaling) {
		if (context == null || target == null || scaling == null) {
			return new Result(Vec3.ZERO, 0.0, false, false);
		}
		ServerConfig.Spells spells = context.config().spells;
		boolean collapse = MutationRegistry.COLLAPSE.equals(context.blueprint().mutation());
		boolean crush = MutationRegistry.CRUSH.equals(context.blueprint().mutation());
		double strength = (spells.vortexPullStrength + (collapse ? spells.vortexCollapseStrengthBonus : 0.0))
				* context.shoutKnockbackMultiplier();
		double resistance = knockbackResistance(target);
		Vec3 targetCenter = EffectApplier.bodyCenter(target);
		Vec3 center = context.origin();
		VortexMath.Pull pull = VortexMath.computePull(
				targetCenter,
				center,
				strength,
				collapse,
				context.power().control(),
				scaling.controlScale(),
				resistance);
		if (!pull.moved()) {
			return new Result(Vec3.ZERO, 0.0, false, false);
		}
		Vec3 current = target.getDeltaMovement();
		Vec3 displacement = pull.displacement();
		target.setDeltaMovement(current.add(displacement));
		target.hurtMarked = true;
		boolean crushed = false;
		boolean staggered = false;
		if (crush && target.isAlive() && VortexMath.qualifiesForCrush(pull.distance(), spells)
				&& context.hits().tryClaimCrush(target.getUUID())) {
			double damage = Math.max(0.0, spells.vortexCrushDamage)
					* context.power().damage() * scaling.damageScale();
			if (damage > 0.0 && Double.isFinite(damage)) {
				DamageService.DamageOutcome outcome = DamageService.apply(
						context, target, ModDamageTypes.IMPACT, damage);
				crushed = outcome == DamageService.DamageOutcome.APPLIED
						|| outcome == DamageService.DamageOutcome.RESISTED;
			}
			if (target.isAlive() && spells.vortexCrushStaggerTicks > 0) {
				applyStagger(target, spells.vortexCrushStaggerTicks);
				staggered = true;
			}
		}
		return new Result(displacement, pull.distance(), crushed, staggered);
	}

	private static double knockbackResistance(LivingEntity target) {
		AttributeInstance attribute = target.getAttribute(Attributes.KNOCKBACK_RESISTANCE);
		if (attribute == null) {
			return 0.0;
		}
		return attribute.getValue();
	}

	private static void applyStagger(LivingEntity target, int ticks) {
		MobEffectInstance existing = target.getEffect(MobEffects.SLOWNESS);
		QuakeEffect.SlownessMerge merge = QuakeEffect.mergeSlowness(
				existing == null ? 0 : existing.getDuration(),
				existing == null ? -1 : existing.getAmplifier(),
				Math.min(QuakeEffect.MAX_STAGGER_TICKS, ticks),
				0);
		if (!merge.apply() || merge.durationTicks() == 0) {
			return;
		}
		target.addEffect(new MobEffectInstance(
				MobEffects.SLOWNESS,
				merge.durationTicks(),
				merge.amplifier(),
				false,
				true,
				true));
	}
}
