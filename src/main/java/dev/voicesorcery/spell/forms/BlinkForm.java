package dev.voicesorcery.spell.forms;

import java.util.Set;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.spell.EffectApplier;
import dev.voicesorcery.spell.FormVisualEvents;
import dev.voicesorcery.spell.SpellContext;
import dev.voicesorcery.spell.SpellFeedback;
import dev.voicesorcery.spell.modifiers.ChainModifier;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Blink Form: raycasts up to the range dial distance along the caster's full
 * 3D look vector (including pitch). If the ray hits a block, Blink first tries
 * to land on top of that block; otherwise it searches back along the ray for
 * the closest safe, loaded standing position. This supports aiming up onto
 * ledges and down onto lower ground while still requiring a clear sight line,
 * free landing space, and supported ground. Never loads chunks or passes
 * through solid blocks. Applies its Effect in a bounded burst on arrival.
 */
public final class BlinkForm {
	private static final double RAY_STEP = 0.5;
	private static final double LANDING_STEP = 0.5;
	private static final double Y_SCAN_STEP = 0.25;
	private static final double SUPPORT_TOLERANCE = 0.05;

	public void cast(SpellContext context) {
		ServerLevel level = context.level();
		ServerPlayer caster = context.caster();
		ServerConfig config = context.config();
		int[] distances = config.spells.blinkDistances;
		int index = Math.max(0, Math.min(distances.length - 1, context.blueprint().rangeLevel()));
		double maxDistance = distances[index];
		Vec3 landing = findLanding(context, maxDistance);
		if (landing == null) {
			VoiceSorcery.LOGGER.debug("Blink found no safe landing for {}", caster.getUUID());
			return;
		}
		Vec3 departure = caster.position();
		boolean moved = caster.teleportTo(
				level,
				landing.x,
				landing.y,
				landing.z,
				Set.of(),
				caster.getYRot(),
				caster.getXRot(),
				true
		);
		if (!moved) {
			return;
		}
		caster.setDeltaMovement(Vec3.ZERO);
		caster.resetFallDistance();
		SpellFeedback.send(level, caster.position(), "blink", context.effectId());
		Vec3 arrivalPosition = caster.position();
		double resolvedExtent = context.resolvedOperation() == null
				? 0.0 : context.resolvedOperation().radius();
		int visualWeight = context.resolvedWeight();
		double visualMagnitude = context.resolvedVisualMagnitude();
		Identifier visualEffect = context.effectId();
		Identifier visualMutation = context.blueprint().mutation();
		long visualId = FormVisualEvents.nextVisualId();
		double travel = departure.distanceTo(arrivalPosition);
		FormVisualEvents.sendNearby(level, departure, () -> FormVisualEvents.blink(
				visualId, visualEffect, visualMutation, departure, arrivalPosition, resolvedExtent,
				FormVisualEvents.BLINK_VISUAL_TICKS, visualWeight, visualMagnitude),
				Math.max(travel, Math.max(0.0, resolvedExtent)));
		if (context.effectId() == null) {
			return;
		}
		SpellContext arrivalContext = context.withOriginAndDirection(caster.getEyePosition(), caster.getLookAngle());
		double radius = EffectApplier.areaRadius(arrivalContext);
		long dueTick = level.getGameTime() + 1L;
		VoiceSorcery.castService().scheduler().schedule(dueTick, () -> {
			if (!caster.isRemoved() && caster.isAlive() && !caster.isSpectator()) {
				if (dev.voicesorcery.word.WordRegistry.QUAKE.equals(arrivalContext.effectId())) {
					Vec3 look = arrivalContext.direction();
					if (look.lengthSqr() < 1.0E-8) {
						look = caster.getLookAngle();
					}
					EffectApplier.PulseResult pulse = EffectApplier.triggerQuakePulseWithResult(
							arrivalContext,
							EffectApplier.bodyCenter(caster),
							look);
					ChainModifier.apply(arrivalContext, pulse.nearest());
				} else {
					EffectApplier.BlinkArrivalResult arrival =
							EffectApplier.applyBlinkArrivalWithResult(arrivalContext, radius);
					ChainModifier.apply(arrivalContext, arrival.nearest());
				}
			}
		});
	}

	public static Vec3 findLanding(SpellContext context, double maxDistance) {
		ServerLevel level = context.level();
		ServerPlayer caster = context.caster();
		Vec3 direction = caster.getLookAngle();
		if (direction.lengthSqr() < 1.0E-8) {
			return null;
		}
		direction = direction.normalize();
		Vec3 eye = caster.getEyePosition();
		double loadedRayMax = loadedRayMax(level, eye, direction, maxDistance);
		if (loadedRayMax <= 0.0) {
			return null;
		}
		Vec3 rayEnd = eye.add(direction.scale(loadedRayMax));
		BlockHitResult hit = level.clip(new ClipContext(
				eye,
				rayEnd,
				ClipContext.Block.COLLIDER,
				ClipContext.Fluid.NONE,
				caster
		));
		Vec3 start = caster.position();
		AABB baseBox = caster.getBoundingBox();
		double eyeHeight = Math.max(0.0, eye.y - start.y);
		double targetDistance = loadedRayMax;
		if (hit.getType() == HitResult.Type.BLOCK) {
			BlockPos hitBlock = hit.getBlockPos();
			Vec3 topOfHitBlock = new Vec3(hitBlock.getX() + 0.5, hitBlock.getY() + 1.0, hitBlock.getZ() + 0.5);
			if (isSafeLanding(level, caster, start, baseBox, eyeHeight, topOfHitBlock, loadedRayMax, eye)) {
				return topOfHitBlock;
			}
			double hitDistance = hit.getLocation().subtract(eye).dot(direction);
			targetDistance = Math.max(0.0, hitDistance - 0.5);
		}
		for (double distance = targetDistance; distance >= 0.5 - 1.0E-6; distance -= LANDING_STEP) {
			Vec3 anchor = eye.add(direction.scale(distance));
			// Align the 0.25-block scan to world steps so integer block tops are
			// sampled even when the eye height has a fractional offset.
			double scanTop = Math.floor((anchor.y + 1.0) / Y_SCAN_STEP) * Y_SCAN_STEP;
			double scanBottom = Math.ceil((anchor.y - 4.0) / Y_SCAN_STEP) * Y_SCAN_STEP;
			for (double y = scanTop; y >= scanBottom - 1.0E-6; y -= Y_SCAN_STEP) {
				Vec3 candidate = new Vec3(anchor.x, y, anchor.z);
				if (isSafeLanding(level, caster, start, baseBox, eyeHeight, candidate, loadedRayMax, eye)) {
					return candidate;
				}
			}
		}
		return null;
	}

	private static double loadedRayMax(ServerLevel level, Vec3 eye, Vec3 direction, double maxDistance) {
		if (!level.hasChunkAt(BlockPos.containing(eye))) {
			return 0.0;
		}
		double loadedRayMax = 0.0;
		for (double distance = 0.0; distance <= maxDistance + 1.0E-6; distance += RAY_STEP) {
			Vec3 point = eye.add(direction.scale(distance));
			if (!level.hasChunkAt(BlockPos.containing(point))) {
				break;
			}
			loadedRayMax = Math.min(distance, maxDistance);
		}
		return loadedRayMax;
	}

	private static boolean isSafeLanding(
			ServerLevel level,
			ServerPlayer caster,
			Vec3 start,
			AABB baseBox,
			double eyeHeight,
			Vec3 candidate,
			double loadedRayMax,
			Vec3 eye
	) {
		double candidateDistance = candidate.distanceTo(start);
		if (candidateDistance < 0.5 || candidateDistance > loadedRayMax + 0.01) {
			return false;
		}
		BlockPos feet = BlockPos.containing(candidate);
		BlockPos head = feet.above();
		if (!hasLoadedChunk(level, feet) || !hasLoadedChunk(level, head)) {
			return false;
		}
		AABB movedBox = baseBox.move(candidate.subtract(start));
		if (!level.noCollision(caster, movedBox)) {
			return false;
		}
		BlockPos supportPos = BlockPos.containing(candidate.x, movedBox.minY - SUPPORT_TOLERANCE, candidate.z);
		if (!isSupport(level, supportPos)) {
			return false;
		}
		// Treat the sight line between the caster's eyes and the destination's
		// eyes as the path, so teleporting onto a ledge above does not reject
		// simply because the body-centre line grazes the ledge's top edge.
		Vec3 losEnd = candidate.add(0.0, eyeHeight, 0.0);
		BlockHitResult pathHit = level.clip(new ClipContext(
				eye,
				losEnd,
				ClipContext.Block.COLLIDER,
				ClipContext.Fluid.NONE,
				caster
		));
		if (pathHit.getType() != HitResult.Type.MISS) {
			double segmentLengthSq = eye.distanceToSqr(losEnd);
			if (eye.distanceToSqr(pathHit.getLocation()) < segmentLengthSq - 0.05) {
				return false;
			}
		}
		return true;
	}

	private static boolean hasLoadedChunk(ServerLevel level, BlockPos pos) {
		return level.hasChunkAt(pos);
	}

	private static boolean isSupport(ServerLevel level, BlockPos supportPos) {
		if (!hasLoadedChunk(level, supportPos)) {
			return false;
		}
		BlockState state = level.getBlockState(supportPos);
		VoxelShape shape = state.getCollisionShape(level, supportPos);
		if (shape.isEmpty()) {
			return false;
		}
		// Require an upward-facing support, not a wall face or ceiling.
		return state.isFaceSturdy(level, supportPos, Direction.UP);
	}
}
