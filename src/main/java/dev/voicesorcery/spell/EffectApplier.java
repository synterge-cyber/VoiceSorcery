package dev.voicesorcery.spell;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.balance.SpellPower;
import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.spell.effects.SpellEffect;
import dev.voicesorcery.spell.effects.SpellEffects;
import dev.voicesorcery.spell.geometry.QuakePulse;
import dev.voicesorcery.spell.plan.ResolvedOperation;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * Central Effect dispatch. Every direct hit, area burst, Ward retaliation,
 * Blink arrival, Beam/Cone hit, and Quake pulse goes through
 * {@link SpellTargeting} here first, so friendly fire and PvP scaling cannot be
 * bypassed by a particular Form. Applied UUIDs are recorded in the per-cast
 * {@link CastHits} guard so later delivery steps never double-hit a target.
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
	 * {@code primary} is true only for a single direct primary target per cast
	 * delivery (Flick direct hit, Ward attacker, Beam first target, Cone nearest
	 * target, or a Split child's direct hit); secondary/pulse/chain targets pass
	 * false.
	 */
	public static boolean applyTo(SpellContext context, LivingEntity target, boolean primary) {
		if (context == null || context.effectId() == null || target == null) {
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
		if (!context.hits().markApplied(target.getUUID())) {
			// The bounded per-cast guard is full; fail closed rather than apply uncapped work.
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

	/** Convenience scaled-power call: applies the Effect with an overridden power. */
	public static boolean applyTo(
			SpellContext context,
			LivingEntity target,
			boolean primary,
			@Nullable SpellPower power
	) {
		return applyTo(power == null ? context : context.withPower(power), target, primary);
	}

	/**
	 * Shared area-radius formula: size dial radius + Flare bonus when present
	 * + Detonate bonus when present + Quake base radius when the Effect is
	 * Quake, capped by {@code spells.maxAreaRadius}.
	 */
	public static double areaRadius(SpellContext context) {
		if (context == null) {
			return 0.0;
		}
		double radius = areaRadius(context.blueprint(), context.config());
		double multiplier = context.shoutRadiusMultiplier();
		if (radius > 0.0 && multiplier != 1.0) {
			double cap = Double.isFinite(context.config().spells.maxAreaRadius)
					&& context.config().spells.maxAreaRadius > 0.0
					? Math.min(ServerConfig.HARD_MAX_AREA_RADIUS_CAP, context.config().spells.maxAreaRadius)
					: 8.0;
			radius = Math.min(cap, radius * multiplier);
		}
		return radius;
	}

	/** Pure area-radius calculation shared by runtime and preview helpers. */
	public static double areaRadius(Blueprint blueprint, ServerConfig config) {
		if (blueprint == null || config == null || blueprint.effect() == null) {
			return 0.0;
		}
		ServerConfig.Spells spells = config.spells;
		double radius;
		if (WordRegistry.VORTEX.equals(blueprint.effect())) {
			radius = spells.vortexDefaultRadius + Math.max(0, blueprint.sizeLevel());
			if (MutationRegistry.COLLAPSE.equals(blueprint.mutation())) {
				radius += spells.vortexCollapseRadiusBonus;
			}
		} else {
			int[] radii = spells.sizeRadii;
			int index = Math.max(0, Math.min(radii.length - 1, blueprint.sizeLevel()));
			radius = radii[index];
			if (MutationRegistry.FLARE.equals(blueprint.mutation())) {
				radius += spells.flareBonusRadius;
			}
			if (WordRegistry.QUAKE.equals(blueprint.effect())) {
				radius += spells.quakeBaseRadius;
			}
		}
		if (blueprint.modifiers().contains(WordRegistry.DETONATE)) {
			radius += spells.detonateBonusRadius;
		}
		double cap = Double.isFinite(spells.maxAreaRadius) && spells.maxAreaRadius > 0.0
				? Math.min(ServerConfig.HARD_MAX_AREA_RADIUS_CAP, spells.maxAreaRadius)
				: 8.0;
		return Math.max(0.0, Math.min(cap, radius));
	}

	/**
	 * Area burst centered on an impact point. Bounded radius, bounded candidate
	 * count, deterministic (distanceSquared, UUID) order, CastHits exclusion,
	 * and a block line-of-sight check so bursts never hit through walls.
	 */
	public static int applyArea(
			SpellContext context,
			Vec3 center,
			double radius,
			LivingEntity directHit,
			boolean requireLineOfSight
	) {
		return applyArea(context, center, radius, directHit, requireLineOfSight, 0);
	}

	/**
	 * Bounded area burst with an optional target cap ({@code maxTargets <= 0}
	 * keeps the legacy candidate-only cap used by old size-radius bursts).
	 */
	public static int applyArea(
			SpellContext context,
			Vec3 center,
			double radius,
			LivingEntity directHit,
			boolean requireLineOfSight,
			int maxTargets
	) {
		return applyArea(context, center, radius, directHit, requireLineOfSight, maxTargets,
				context == null || context.config() == null ? 16 : context.config().caps.maxCandidateEntitiesPerHit);
	}

	/** Technical-limit variant used by resolved cast plans (no gameplay target cap). */
	public static int applyArea(
			SpellContext context,
			Vec3 center,
			double radius,
			LivingEntity directHit,
			boolean requireLineOfSight,
			int maxTargets,
			int candidateCap
	) {
		if (context == null || context.effectId() == null || radius <= 0.0 || center == null) {
			return 0;
		}
		ServerLevel level = context.level();
		AABB box = new AABB(center, center).inflate(radius);
		Vec3 sightOrigin = requireLineOfSight ? burstSightOrigin(context, center) : center;
		int cap = Math.max(1, candidateCap);
		int[] evaluated = { 0 };
		List<Entity> found = level.getEntities(context.caster(), box, entity -> {
			if (evaluated[0] >= cap) {
				return false;
			}
			evaluated[0]++;
			return entity instanceof LivingEntity living
					&& evaluateCandidate(context, living, directHit, center, radius, requireLineOfSight, sightOrigin);
		});
		List<LivingEntity> candidates = new ArrayList<>();
		for (Entity entity : found) {
			if (entity instanceof LivingEntity living) {
				candidates.add(living);
			}
		}
		candidates.sort(Comparator
				.comparingDouble((LivingEntity target) -> target.position().distanceToSqr(center))
				.thenComparing(Entity::getUUID));
		int applied = 0;
		int limit = maxTargets > 0 ? maxTargets : Integer.MAX_VALUE;
		for (LivingEntity target : candidates) {
			if (applied >= limit) {
				break;
			}
			if (context.hits().isReservedOrApplied(target.getUUID())) {
				continue;
			}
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
			boolean requireLineOfSight,
			Vec3 sightOrigin
	) {
		if (target == directHit) {
			return false;
		}
		if (context.hits().isReservedOrApplied(target.getUUID())) {
			return false;
		}
		if (target.isRemoved() || !target.isAlive() || target.isSpectator()) {
			return false;
		}
		Optional<SpellTargeting.Scaling> scaling = SpellTargeting.resolve(context, target);
		if (scaling.isEmpty()) {
			return false;
		}
		Vec3 targetCenter = bodyCenter(target);
		double reach = radius + target.getBbWidth() * 0.5;
		if (targetCenter.distanceToSqr(center) > reach * reach) {
			return false;
		}
		if (requireLineOfSight && !hasLineOfSight(context, sightOrigin, target)) {
			return false;
		}
		return true;
	}

	/**
	 * Line-of-sight origin for an area burst. When the burst is centered on a
	 * struck block surface (Flick/Beam hitting a block), the exact impact
	 * point sits inside that block's collision shape, so a ray to an adjacent
	 * target starts inside the struck block and self-occludes around its
	 * corners. Backing off along the incoming cast direction into the open
	 * path the projectile/ray already traveled lets the burst reach targets
	 * beside the struck block while intervening walls still block sight.
	 */
	public static Vec3 burstSightOrigin(SpellContext context, Vec3 center) {
		if (context == null || center == null || !(context.level() instanceof ServerLevel level)) {
			return center;
		}
		if (!pointInSolidCollision(level, center)) {
			return center;
		}
		Vec3 direction = context.direction();
		if (direction == null || direction.lengthSqr() < 1.0E-8) {
			return center;
		}
		Vec3 back = direction.normalize().scale(-1.0);
		for (double distance : new double[] { 0.75, 0.5, 0.25 }) {
			Vec3 candidate = center.add(back.scale(distance));
			BlockPos pos = BlockPos.containing(candidate);
			if (level.hasChunkAt(pos) && !pointInSolidCollision(level, candidate)) {
				return candidate;
			}
		}
		return center;
	}

	private static boolean pointInSolidCollision(ServerLevel level, Vec3 point) {
		BlockPos pos = BlockPos.containing(point);
		if (!level.hasChunkAt(pos)) {
			return false;
		}
		VoxelShape shape = level.getBlockState(pos).getCollisionShape(level, pos);
		if (shape.isEmpty()) {
			return false;
		}
		return shape.bounds().move(pos).inflate(1.0E-4).contains(point);
	}

	/** Result of a Blink arrival burst: applied count and nearest target origin. */
	public record BlinkArrivalResult(int applied, @Nullable LivingEntity nearest) {
	}

	/** Arrival burst around the caster's arrival point. Radius 0 hits overlapping entities. */
	public static int applyBlinkArrival(SpellContext arrivalContext, double radius) {
		return applyBlinkArrivalWithResult(arrivalContext, radius).applied();
	}

	/**
	 * Arrival burst with the nearest arrival target reported for the general
	 * Chain Modifier. Detonate pages use the detonation target cap; old pages
	 * keep their candidate-only behavior.
	 */
	public static BlinkArrivalResult applyBlinkArrivalWithResult(SpellContext arrivalContext, double radius) {
		if (arrivalContext == null || arrivalContext.effectId() == null) {
			return new BlinkArrivalResult(0, null);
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
			if (arrivalContext.hits().isReservedOrApplied(living.getUUID())) {
				return false;
			}
			if (living.isRemoved() || !living.isAlive() || living.isSpectator()) {
				return false;
			}
			if (SpellTargeting.resolve(arrivalContext, living).isEmpty()) {
				return false;
			}
			return hasLineOfSight(arrivalContext, origin, living);
		});
		List<LivingEntity> candidates = new ArrayList<>();
		for (Entity entity : found) {
			if (entity instanceof LivingEntity living) {
				candidates.add(living);
			}
		}
		Vec3 center = bodyCenter(arrivalContext.caster());
		candidates.sort(Comparator
				.comparingDouble((LivingEntity target) -> bodyCenter(target).distanceToSqr(center))
				.thenComparing(Entity::getUUID));
		boolean detonate = arrivalContext.hasModifier(WordRegistry.DETONATE);
		int targetCap = detonate
				? dev.voicesorcery.spell.modifiers.DetonateModifier.maxTargets(arrivalContext.config())
				: 0;
		int limit = targetCap > 0 ? Math.min(targetCap, candidates.size()) : candidates.size();
		for (int i = 0; i < limit; i++) {
			arrivalContext.hits().reserve(candidates.get(i).getUUID());
		}
		int applied = 0;
		for (int i = 0; i < limit; i++) {
			LivingEntity target = candidates.get(i);
			if (applyTo(arrivalContext, target, false)) {
				applied++;
			}
		}
		if (detonate && !WordRegistry.QUAKE.equals(arrivalContext.effectId())) {
			SpellFeedback.send(level, center, "modifier_detonate", arrivalContext.effectId());
			ResolvedOperation resolved = arrivalContext.resolvedOperation();
			double visualRadius = resolved != null && resolved.burst().enabled()
					? resolved.burst().radius() : radius;
			int visualWeight = arrivalContext.resolvedWeight();
			double visualMagnitude = arrivalContext.resolvedVisualMagnitude();
			Identifier visualEffect = arrivalContext.effectId();
			Identifier visualMutation = arrivalContext.blueprint().mutation();
			long visualId = FormVisualEvents.nextVisualId();
			Vec3 visualCenter = center;
			FormVisualEvents.sendNearby(level, visualCenter, () -> FormVisualEvents.detonateImpact(
					visualId, visualEffect, visualMutation, visualCenter, visualRadius,
					visualWeight, visualMagnitude), visualRadius);
		}
		LivingEntity nearest = limit > 0 ? candidates.get(0) : null;
		return new BlinkArrivalResult(applied, nearest);
	}

	/**
	 * Executes the Form-level Quake pulse at the Form's impact point/direction,
	 * then schedules exactly one bounded Aftershock sequence (implosion pull
	 * followed by a delayed second pulse) when that mutation is selected.
	 * Never called from Chain/Detonate/pulse recursion.
	 */
	public record PulseResult(int applied, @Nullable LivingEntity nearest) {
	}

	/** Extra reach beyond the pulse radius for the Aftershock implosion pull. */
	public static final double AFTERSHOCK_PULL_MARGIN = 2.0;

	public static int triggerQuakePulse(SpellContext context, Vec3 impactCenter, Vec3 impactDirection) {
		return triggerQuakePulseWithResult(context, impactCenter, impactDirection).applied();
	}

	public static PulseResult triggerQuakePulseWithResult(
			SpellContext context,
			Vec3 impactCenter,
			Vec3 impactDirection
	) {
		if (context == null || !WordRegistry.QUAKE.equals(context.effectId())
				|| impactCenter == null || impactDirection == null) {
			return new PulseResult(0, null);
		}
		QuakePulse.Pulse pulse = QuakePulse.of(context, impactCenter, impactDirection);
		PulseResult result = applyQuakePulseWithResult(context, pulse, true);
		if (MutationRegistry.AFTERSHOCK.equals(context.blueprint().mutation())) {
			CastService service = VoiceSorcery.castService();
			if (service != null) {
				service.pendingPulses().schedule(
						context,
						pulse,
						context.config().spells.quakeAftershockPotency,
						context.config().spells.quakeAftershockDelayTicks);
			}
		}
		return result;
	}

	/**
	 * Bounded deterministic implosion for Aftershock: pulls eligible loaded
	 * targets within the pulse sphere (+ a small margin for targets already
	 * displaced by the first pulse) toward the pulse center. Uses the same
	 * candidate/target caps, LOS, and distance+UUID ordering as the pulse; never
	 * damages, never excludes earlier CastHits targets, and never loads chunks.
	 */
	public static int applyAftershockPull(SpellContext context, QuakePulse.Pulse pulse, double pullStrength) {
		if (context == null || context.effectId() == null || pulse == null
				|| !Double.isFinite(pullStrength) || pullStrength <= 0.0) {
			return 0;
		}
		ServerLevel level = context.level();
		Vec3 center = pulse.center();
		double pullRadius = pulse.radius() + AFTERSHOCK_PULL_MARGIN;
		if (!(pullRadius > 0.0) || !Double.isFinite(pullRadius)) {
			return 0;
		}
		AABB query = new AABB(center, center).inflate(pullRadius + 2.0);
		Vec3 sightOrigin = burstSightOrigin(context, center);
		int candidateCap = Math.max(1, context.config().caps.maxCandidateEntitiesPerHit);
		int[] evaluated = { 0 };
		List<Entity> found = level.getEntities(context.caster(), query, entity -> {
			if (evaluated[0] >= candidateCap) {
				return false;
			}
			evaluated[0]++;
			if (!(entity instanceof LivingEntity living)) {
				return false;
			}
			if (living.isRemoved() || !living.isAlive() || living.isSpectator()) {
				return false;
			}
			if (SpellTargeting.resolve(context, living).isEmpty()) {
				return false;
			}
			Vec3 body = bodyCenter(living);
			double reach = pullRadius + Math.max(0.0, living.getBbWidth()) * 0.5;
			if (body.distanceToSqr(center) > reach * reach + 1.0E-9) {
				return false;
			}
			return hasLineOfSight(context, sightOrigin, living);
		});
		List<LivingEntity> candidates = new ArrayList<>();
		for (Entity entity : found) {
			if (entity instanceof LivingEntity living) {
				candidates.add(living);
			}
		}
		candidates.sort(Comparator
				.comparingDouble((LivingEntity target) -> bodyCenter(target).distanceToSqr(center))
				.thenComparing(Entity::getUUID));
		int targetCap = dev.voicesorcery.spell.modifiers.DetonateModifier.maxTargets(context.config());
		int selectedCount = Math.min(targetCap, candidates.size());
		int pulled = 0;
		for (int i = 0; i < selectedCount; i++) {
			LivingEntity target = candidates.get(i);
			Optional<SpellTargeting.Scaling> scaling = SpellTargeting.resolve(context, target);
			if (scaling.isEmpty()) {
				continue;
			}
			Vec3 away = bodyCenter(target).subtract(center);
			Vec3 flat = new Vec3(away.x, 0.0, away.z);
			if (flat.lengthSqr() < 1.0E-6) {
				continue;
			}
			flat = flat.normalize();
			double strength = pullStrength * context.power().control() * scaling.get().controlScale();
			if (!Double.isFinite(strength) || strength <= 0.0) {
				continue;
			}
			Vec3 current = target.getDeltaMovement();
			target.setDeltaMovement(
					current.x - flat.x * strength,
					current.y,
					current.z - flat.z * strength);
			target.hurtMarked = true;
			pulled++;
		}
		return pulled;
	}

	/**
	 * Applies one bounded Quake pulse. Immediate pulses exclude targets already
	 * reserved/applied by the initial delivery; delayed Aftershock pulses pass
	 * {@code excludeCastHits=false} on a fresh CastHits guard so they may hit
	 * the same targets again while still respecting every cap and LOS check.
	 */
	public static int applyQuakePulse(SpellContext context, QuakePulse.Pulse pulse, boolean excludeCastHits) {
		return applyQuakePulseWithResult(context, pulse, excludeCastHits).applied();
	}

	public static PulseResult applyQuakePulseWithResult(
			SpellContext context,
			QuakePulse.Pulse pulse,
			boolean excludeCastHits
	) {
		if (context == null || context.effectId() == null || pulse == null) {
			return new PulseResult(0, null);
		}
		ServerLevel level = context.level();
		AABB query = pulse.queryBox();
		Vec3 sightOrigin = burstSightOrigin(context, pulse.center());
		int candidateCap = Math.max(1, context.config().caps.maxCandidateEntitiesPerHit);
		int[] evaluated = { 0 };
		List<Entity> found = level.getEntities(context.caster(), query, entity -> {
			if (evaluated[0] >= candidateCap) {
				return false;
			}
			evaluated[0]++;
			if (!(entity instanceof LivingEntity living)) {
				return false;
			}
			if (living.isRemoved() || !living.isAlive() || living.isSpectator()) {
				return false;
			}
			if (excludeCastHits && context.hits().isReservedOrApplied(living.getUUID())) {
				return false;
			}
			if (SpellTargeting.resolve(context, living).isEmpty()) {
				return false;
			}
			if (!pulse.contains(bodyCenter(living), living.getBbWidth(), living.getBoundingBox())) {
				return false;
			}
			return hasLineOfSight(context, sightOrigin, living);
		});
		List<LivingEntity> candidates = new ArrayList<>();
		for (Entity entity : found) {
			if (entity instanceof LivingEntity living) {
				candidates.add(living);
			}
		}
		Vec3 center = pulse.center();
		candidates.sort(Comparator
				.comparingDouble((LivingEntity target) -> bodyCenter(target).distanceToSqr(center))
				.thenComparing(Entity::getUUID));
		int targetCap = dev.voicesorcery.spell.modifiers.DetonateModifier.maxTargets(context.config());
		int selectedCount = Math.min(targetCap, candidates.size());
		for (int i = 0; i < selectedCount; i++) {
			context.hits().reserve(candidates.get(i).getUUID());
		}
		int applied = 0;
		for (int i = 0; i < selectedCount; i++) {
			LivingEntity target = candidates.get(i);
			if (applyTo(context, target, false)) {
				applied++;
			}
		}
		SpellFeedback.send(level, center, "quake_pulse", WordRegistry.QUAKE);
		int visualWeight = context.resolvedWeight();
		double visualMagnitude = context.resolvedVisualMagnitude();
		double pulseRadius = pulse.radius();
		long pulseVisualId = FormVisualEvents.nextVisualId();
		Vec3 pulseCenter = center;
		FormVisualEvents.sendNearby(level, pulseCenter, () -> FormVisualEvents.anchorPulse(
				pulseVisualId, "zone", WordRegistry.QUAKE, null, pulseCenter, pulseRadius, 20,
				visualWeight, visualMagnitude), pulseRadius);
		LivingEntity nearest = selectedCount > 0 ? candidates.get(0) : null;
		return new PulseResult(applied, nearest);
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

	/** Entity body center used consistently by deterministic target ordering. */
	public static Vec3 bodyCenter(LivingEntity entity) {
		return entity.position().add(0.0, entity.getBbHeight() * 0.5, 0.0);
	}
}
