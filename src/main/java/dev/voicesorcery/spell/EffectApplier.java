package dev.voicesorcery.spell;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.spell.effects.SpellEffect;

import dev.voicesorcery.spell.effects.SpellEffects;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Central Effect dispatch. Every direct hit, area burst, Ward retaliation, and
 * Blink arrival goes through {@link SpellTargeting} here first, so friendly
 * fire and PvP scaling cannot be bypassed by a particular Form.
 */
public final class EffectApplier {
	private EffectApplier() {
	}

	/**
	 * Applies the Blueprint's Effect as a non-primary application. This is the
	 * default for area bursts, Blink arrival, and compatibility callers.
	 */
	public static boolean applyTo(SpellContext context, LivingEntity target) {
		return applyTo(context, target, false);
	}

	/**
	 * Applies the Blueprint's Effect to one target if target rules allow it.
	 * {@code primary} is true only for a direct Flick projectile hit or Ward
	 * melee retaliation; area bursts and Blink arrival pass false.
	 */
	public static boolean applyTo(SpellContext context, LivingEntity target, boolean primary) {
		if (context.effectId() == null) {
			return false;
		}
		Optional<SpellTargeting.Scaling> scaling = SpellTargeting.resolve(context, target);
		if (scaling.isEmpty()) {
			return false;
		}
		Optional<SpellEffect> effect = SpellEffects.get(context.effectId());
		if (effect.isEmpty()) {
			return false;
		}
		if (primary) {
			effect.get().applyPrimary(context, target, scaling.get());
		} else {
			effect.get().apply(context, target, scaling.get());
		}
		dev.voicesorcery.progression.TrialService.recordEffectApplied(context, target);
		return true;
	}

	/** Radius from the size dial (0/2/3), plus Flare's bonus block for Ember. */
	public static double areaRadius(SpellContext context) {
		if (context.effectId() == null) {
			return 0.0;
		}
		int sizeLevel = context.blueprint().sizeLevel();
		int[] radii = context.config().spells.sizeRadii;
		int index = Math.max(0, Math.min(radii.length - 1, sizeLevel));
		int radius = radii[index];
		if (MutationRegistry.FLARE.equals(context.blueprint().mutation())) {
			radius += context.config().spells.flareBonusRadius;
		}
		return radius;
	}

	/**
	 * Area burst centered on an impact point. Bounded radius, bounded candidate
	 * count, and a block line-of-sight check so bursts never hit through walls.
	 */
	public static int applyArea(
			SpellContext context,
			Vec3 center,
			double radius,
			LivingEntity directHit,
			boolean requireLineOfSight
	) {
		if (context.effectId() == null || radius <= 0.0) {
			return 0;
		}
		ServerLevel level = context.level();
		AABB box = new AABB(center, center).inflate(radius);
		int cap = context.config().caps.maxCandidateEntitiesPerHit;
		int[] evaluated = { 0 };
		List<Entity> found = level.getEntities(context.caster(), box, entity -> {
			if (evaluated[0] >= cap) {
				return false;
			}
			evaluated[0]++;
			return entity instanceof LivingEntity living
					&& evaluateCandidate(context, living, directHit, center, radius, requireLineOfSight);
		});
		List<LivingEntity> candidates = new ArrayList<>();
		for (Entity entity : found) {
			if (entity instanceof LivingEntity living) {
				candidates.add(living);
			}
		}
		candidates.sort(Comparator.comparingDouble(target -> target.position().distanceToSqr(center)));
		int applied = 0;
		for (LivingEntity target : candidates) {
			if (applyTo(context, target, false)) {
				applied++;
			}
		}
		return applied;
	}

	private static boolean evaluateCandidate(
			SpellContext context,
			LivingEntity target,
			LivingEntity directHit,
			Vec3 center,
			double radius,
			boolean requireLineOfSight
	) {
		if (target == directHit) {
			return false;
		}
		Optional<SpellTargeting.Scaling> scaling = SpellTargeting.resolve(context, target);
		if (scaling.isEmpty()) {
			return false;
		}
		Vec3 targetCenter = target.position().add(0.0, target.getBbHeight() * 0.5, 0.0);
		if (targetCenter.distanceToSqr(center) > (radius + target.getBbWidth() * 0.5) * (radius + target.getBbWidth() * 0.5)) {
			return false;
		}
		if (requireLineOfSight && !hasLineOfSight(context, center, target)) {
			return false;
		}
		return true;
	}

	/** Burst around the caster's arrival point for Blink. Radius 0 hits overlapping entities. */
	public static int applyBlinkArrival(SpellContext arrivalContext, double radius) {
		if (arrivalContext.effectId() == null) {
			return 0;
		}
		ServerLevel level = arrivalContext.level();
		AABB box = arrivalContext.caster().getBoundingBox().inflate(radius, radius, radius);
		int cap = arrivalContext.config().caps.maxCandidateEntitiesPerHit;
		int[] evaluated = { 0 };
		Vec3 origin = arrivalContext.caster().getEyePosition();
		List<Entity> found = level.getEntities(arrivalContext.caster(), box, entity -> {
			if (evaluated[0] >= cap) {
				return false;
			}
			evaluated[0]++;
			if (!(entity instanceof LivingEntity living)) {
				return false;
			}
			if (SpellTargeting.resolve(arrivalContext, living).isEmpty()) {
				return false;
			}
			return hasLineOfSight(arrivalContext, origin, living);
		});
		int applied = 0;
		for (Entity entity : found) {
			if (entity instanceof LivingEntity living && applyTo(arrivalContext, living, false)) {
				applied++;
			}
		}
		return applied;
	}

	public static boolean hasLineOfSight(SpellContext context, Vec3 from, LivingEntity target) {
		ServerLevel level = context.level();
		Vec3 to = target.getEyePosition();
		BlockHitResult hit = level.clip(new ClipContext(
				from,
				to,
				ClipContext.Block.COLLIDER,
				ClipContext.Fluid.NONE,
				context.caster()
		));
		return hit.getType() == HitResult.Type.MISS || hit.getLocation().distanceToSqr(to) <= 0.25;
	}
}
