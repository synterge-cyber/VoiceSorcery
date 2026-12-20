package dev.voicesorcery.spell.forms;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.spell.EffectApplier;
import dev.voicesorcery.spell.FormVisualEvents;
import dev.voicesorcery.spell.SpellContext;
import dev.voicesorcery.spell.SpellFeedback;
import dev.voicesorcery.spell.SpellTargeting;
import dev.voicesorcery.spell.geometry.ConeGeometry;
import dev.voicesorcery.spell.modifiers.ChainModifier;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Cone Form: short, wide directional blast whose nearest target is primary and
 * remaining targets (capped) are non-primary. Eligible targets need range,
 * half-angle (with width tolerance), and block line of sight. Cone itself does
 * not run a second generic area burst; Quake runs its Form-level pulse at the
 * nearest target or forward point.
 */
public final class ConeForm {
	public void cast(SpellContext context) {
		ServerLevel level = context.level();
		ServerPlayer caster = context.caster();
		ServerConfig config = context.config();
		Vec3 origin = caster.getEyePosition();
		Vec3 direction = ConeGeometry.normalizeDirection(caster.getLookAngle());
		int[] ranges = config.spells.coneRanges;
		int rangeIndex = Math.max(0, Math.min(ranges.length - 1, context.blueprint().rangeLevel()));
		double range = ranges[rangeIndex];
		double[] halfAngles = config.spells.coneHalfAnglesDegrees;
		int sizeIndex = Math.max(0, Math.min(halfAngles.length - 1, context.blueprint().sizeLevel()));
		double halfAngleDegrees = halfAngles[sizeIndex];
		if (WordRegistry.EMBER.equals(context.effectId())
				&& MutationRegistry.FLARE.equals(context.blueprint().mutation())) {
			halfAngleDegrees += config.spells.flareConeHalfAngleBonusDegrees;
		}
		double halfAngleRadians = Math.toRadians(Math.max(0.0, halfAngleDegrees));
		AABB query = ConeGeometry.queryBox(origin, direction, range, halfAngleRadians, 2.0);
		int candidateCap = Math.max(1, config.caps.maxCandidateEntitiesPerHit);
		int[] evaluated = { 0 };
		List<Entity> found = level.getEntities(caster, query, entity -> {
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
			return SpellTargeting.isEligible(context, living);
		});
		Map<UUID, LivingEntity> entities = new HashMap<>();
		List<ConeGeometry.Target> candidates = new ArrayList<>();
		for (Entity entity : found) {
			if (!(entity instanceof LivingEntity living)) {
				continue;
			}
			if (entities.putIfAbsent(living.getUUID(), living) != null) {
				continue;
			}
			candidates.add(new ConeGeometry.Target(
					living.getUUID(),
					EffectApplier.bodyCenter(living),
					living.getBbWidth()));
		}
		int maxTargets = Math.min(Math.max(1, config.caps.maxConeTargets), ServerConfig.HARD_MAX_CONE_TARGETS);
		List<ConeGeometry.Target> selected = ConeGeometry.selectTargets(
				origin,
				direction,
				range,
				halfAngleRadians,
				candidates,
				candidateCap,
				maxTargets,
				target -> {
					LivingEntity living = entities.get(target.id());
					return living != null && EffectApplier.hasLineOfSight(context, origin, living);
				});
		for (ConeGeometry.Target target : selected) {
			context.hits().reserve(target.id());
		}
		Vec3 impactPoint;
		if (!selected.isEmpty()) {
			LivingEntity nearest = entities.get(selected.get(0).id());
			impactPoint = nearest == null ? origin.add(direction.scale(range)) : EffectApplier.bodyCenter(nearest);
		} else {
			impactPoint = origin.add(direction.scale(range));
		}
		SpellFeedback.send(level, origin, "cone_cast", context.effectId());
		// Cosmetic-only fan event at the real origin/direction/range/half-angle.
		long visualId = FormVisualEvents.nextVisualId();
		int hitCount = selected.size();
		var resolvedOperation = context.resolvedOperation();
		double visualHalfAngle = resolvedOperation != null && resolvedOperation.halfAngleDegrees() > 0.0
				? resolvedOperation.halfAngleDegrees() : halfAngleDegrees;
		double visualRange = resolvedOperation != null && resolvedOperation.range() > 0.0
				? resolvedOperation.range() : range;
		double visualImpactRadius = resolvedOperation != null && resolvedOperation.burst().enabled()
				? resolvedOperation.burst().radius() : 0.0;
		int visualWeight = context.resolvedWeight();
		double visualMagnitude = context.resolvedVisualMagnitude();
		Vec3 visualOrigin = origin;
		Vec3 visualDirection = direction;
		Vec3 visualImpact = impactPoint;
		FormVisualEvents.sendNearby(level, visualOrigin, () -> FormVisualEvents.cone(
				visualId, context.effectId(), context.blueprint().mutation(),
				visualOrigin, visualDirection, visualRange, visualHalfAngle, hitCount,
				visualWeight, visualMagnitude), visualRange);
		FormVisualEvents.sendNearby(level, visualImpact, () -> FormVisualEvents.coneImpact(
				visualId, context.effectId(), context.blueprint().mutation(), visualImpact,
				visualImpactRadius, hitCount, visualWeight, visualMagnitude), visualRange);
		LivingEntity primaryTarget = null;
		for (int i = 0; i < selected.size(); i++) {
			LivingEntity target = entities.get(selected.get(i).id());
			if (target == null) {
				continue;
			}
			if (i == 0) {
				primaryTarget = target;
			}
			EffectApplier.applyTo(context, target, i == 0);
		}
		if (WordRegistry.QUAKE.equals(context.effectId())) {
			EffectApplier.triggerQuakePulse(context, impactPoint, direction);
		}
		ChainModifier.apply(context, primaryTarget);
	}
}
