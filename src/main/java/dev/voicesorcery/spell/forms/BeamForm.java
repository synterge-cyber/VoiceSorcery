package dev.voicesorcery.spell.forms;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.spell.EffectApplier;
import dev.voicesorcery.spell.FormVisualEvents;
import dev.voicesorcery.spell.SpellContext;
import dev.voicesorcery.spell.SpellFeedback;
import dev.voicesorcery.spell.SpellTargeting;
import dev.voicesorcery.spell.geometry.BeamGeometry;
import dev.voicesorcery.spell.modifiers.ChainModifier;
import dev.voicesorcery.spell.modifiers.DetonateModifier;
import dev.voicesorcery.spell.modifiers.PierceModifier;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Beam Form: instant, bounded straight-line delivery from the caster's eyes.
 * The ray is clipped to loaded chunks and solid blocks without loading chunks;
 * targets are selected deterministically with a candidate cap. Without Pierce
 * only the first hit is applied (primary); with Pierce, later targets are
 * non-primary at configured per-index falloff.
 */
public final class BeamForm {
	private static final double RAY_STEP = 0.5;

	public void cast(SpellContext context) {
		ServerLevel level = context.level();
		ServerPlayer caster = context.caster();
		ServerConfig config = context.config();
		Vec3 origin = caster.getEyePosition();
		Vec3 direction = BeamGeometry.normalizeDirection(caster.getLookAngle());
		int[] ranges = config.spells.beamRanges;
		int rangeIndex = Math.max(0, Math.min(ranges.length - 1, context.blueprint().rangeLevel()));
		double requestedLength = ranges[rangeIndex];
		double loadedLength = BeamGeometry.loadedRayLength(
				point -> level.hasChunkAt(BlockPos.containing(point)),
				origin,
				direction,
				requestedLength,
				RAY_STEP);
		SpellFeedback.send(level, origin, "beam_cast", context.effectId());
		if (loadedLength <= 0.0) {
			return;
		}
		Vec3 loadedEnd = origin.add(direction.scale(loadedLength));
		BlockHitResult blockHit = level.clip(new ClipContext(
				origin,
				loadedEnd,
				ClipContext.Block.COLLIDER,
				ClipContext.Fluid.NONE,
				caster
		));
		Vec3 blockImpact = null;
		double effectiveLength = loadedLength;
		if (blockHit.getType() != HitResult.Type.MISS) {
			blockImpact = blockHit.getLocation();
			effectiveLength = BeamGeometry.clipToBlockHit(origin, direction, loadedLength, blockImpact);
		}
		double hitRadius = config.spells.beamHitRadius;
		int candidateCap = Math.max(1, config.caps.maxCandidateEntitiesPerHit);
		Vec3 clippedEnd = origin.add(direction.scale(effectiveLength));
		AABB sweep = new AABB(origin, clippedEnd).inflate(hitRadius + 1.0E-4);
		int[] evaluated = { 0 };
		List<Entity> found = level.getEntities(caster, sweep, entity -> {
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
		List<BeamGeometry.Target> candidates = new ArrayList<>();
		for (Entity entity : found) {
			if (!(entity instanceof LivingEntity living)) {
				continue;
			}
			if (entities.putIfAbsent(living.getUUID(), living) != null) {
				continue;
			}
			candidates.add(new BeamGeometry.Target(living.getUUID(), EffectApplier.bodyCenter(living), living.getBoundingBox()));
		}
		int maxTargets = context.hasModifier(WordRegistry.PIERCE)
				? PierceModifier.maxTargets(config)
				: 1;
		List<BeamGeometry.Hit> hits = BeamGeometry.selectTargets(
				origin,
				direction,
				effectiveLength,
				hitRadius,
				candidates,
				candidateCap,
				maxTargets);
		Vec3 impactPoint;
		LivingEntity firstTarget = hits.isEmpty() ? null : entities.get(hits.get(0).id());
		if (firstTarget != null) {
			impactPoint = EffectApplier.bodyCenter(firstTarget);
		} else if (blockImpact != null) {
			impactPoint = blockImpact;
		} else {
			impactPoint = clippedEnd;
		}
		// Cosmetic-only ribbon event at the actual origin and resolved endpoint.
		long visualId = FormVisualEvents.nextVisualId();
		int visualWeight = context.resolvedWeight();
		double visualMagnitude = context.resolvedVisualMagnitude();
		double visualExtent = origin.distanceTo(impactPoint);
		var resolvedOperation = context.resolvedOperation();
		double impactRadius = resolvedOperation == null ? 0.0
				: resolvedOperation.burst().enabled() ? resolvedOperation.burst().radius()
				: resolvedOperation.radius();
		FormVisualEvents.sendBeam(level, origin, impactPoint, () -> FormVisualEvents.beam(
				visualId, context.effectId(), context.blueprint().mutation(), origin, impactPoint, hits.size(),
				visualWeight, visualMagnitude, caster.getId()), visualExtent);
		long impactId = FormVisualEvents.nextVisualId();
		FormVisualEvents.sendNearby(level, impactPoint, () -> FormVisualEvents.beamImpact(
				impactId, context.effectId(), context.blueprint().mutation(), impactPoint,
				impactRadius, hits.size(), visualWeight, visualMagnitude),
				Math.max(visualExtent, impactRadius));
		if (context.hasModifier(WordRegistry.PIERCE)) {
			double pierceExtent = resolvedOperation == null ? 0.0
					: Math.max(resolvedOperation.width(), resolvedOperation.radius());
			int pierceHits = 0;
			for (BeamGeometry.Hit hit : hits) {
				LivingEntity target = entities.get(hit.id());
				Vec3 hitPoint = target != null ? EffectApplier.bodyCenter(target)
						: origin.add(direction.scale(Math.max(0.0, hit.projectedDistance())));
				PierceModifier.emitPierceVisual(level, context.effectId(), context.blueprint().mutation(),
						hitPoint, direction, pierceExtent, hits.size(), visualWeight, visualMagnitude);
				pierceHits++;
			}
			if (pierceHits == 0) {
				PierceModifier.emitPierceVisual(level, context.effectId(), context.blueprint().mutation(),
						impactPoint, direction, pierceExtent, 1, visualWeight, visualMagnitude);
			}
		}
		for (BeamGeometry.Hit hit : hits) {
			context.hits().reserve(hit.id());
		}
		for (int i = 0; i < hits.size(); i++) {
			LivingEntity target = entities.get(hits.get(i).id());
			if (target == null) {
				continue;
			}
			double potency = i == 0 ? 1.0 : PierceModifier.potency(config, i);
			EffectApplier.applyTo(context, target, i == 0, context.power().scale(potency));
		}
		if (context.effectId() != null) {
			SpellFeedback.send(level, impactPoint, "impact", context.effectId());
		}
		if (WordRegistry.QUAKE.equals(context.effectId())) {
			EffectApplier.triggerQuakePulse(context, impactPoint, direction);
		} else if (context.effectId() != null) {
			DetonateModifier.applyImpactBurst(context, impactPoint, null, true);
		}
		ChainModifier.apply(context, firstTarget);
	}
}
