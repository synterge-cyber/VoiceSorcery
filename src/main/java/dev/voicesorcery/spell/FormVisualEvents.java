package dev.voicesorcery.spell;

import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.network.FormVisualS2C;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;

import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Server-side, fire-and-forget cosmetic form-visual emission. All builders
 * clamp through {@link FormVisualS2C}; broadcasts are limited to players within
 * 64 blocks of the relevant point and are skipped entirely when nobody is
 * nearby. No event ever reads or mutates gameplay state.
 */
public final class FormVisualEvents {
	public static final double MAX_BROADCAST_DISTANCE = 64.0;
	public static final int SHORT_VISUAL_TICKS = 6;
	public static final int BLINK_VISUAL_TICKS = 15;

	private static final AtomicLong SENT_PACKETS = new AtomicLong();
	private static final AtomicLong BUILT_EVENTS = new AtomicLong();
	private static long nextVisualId = 1L;

	private FormVisualEvents() {
	}

	/** Monotonic, bounded server visual id; wraps back to 1 instead of overflowing. */
	public static synchronized long nextVisualId() {
		long id = nextVisualId;
		nextVisualId = id >= Long.MAX_VALUE ? 1L : id + 1L;
		return id;
	}

	public static synchronized void resetVisualIds() {
		nextVisualId = 1L;
	}

	public static long sentPacketCount() {
		return SENT_PACKETS.get();
	}

	public static long builtEventCount() {
		return BUILT_EVENTS.get();
	}

	public static void resetDiagnostics() {
		SENT_PACKETS.set(0L);
		BUILT_EVENTS.set(0L);
	}

	public static double broadcastDistance(double extent) {
		return Math.max(MAX_BROADCAST_DISTANCE, Math.max(0.0, extent) + 16.0);
	}

	public static boolean withinBroadcastRange(Vec3 origin, Vec3 target) {
		return withinBroadcastRange(origin, target, 0.0);
	}

	public static boolean withinBroadcastRange(Vec3 origin, Vec3 target, double extent) {
		if (origin == null || target == null) {
			return false;
		}
		double distance = broadcastDistance(extent);
		return origin.distanceToSqr(target) <= distance * distance;
	}

	// ---------- Pure payload builders (unit-testable bounds) ----------

	public static FormVisualS2C beam(long visualId, @Nullable Identifier effect, @Nullable Identifier mutation,
			Vec3 origin, Vec3 endpoint, int count) {
		return beam(visualId, effect, mutation, origin, endpoint, count, 0, 0.0);
	}

	public static FormVisualS2C beam(long visualId, @Nullable Identifier effect, @Nullable Identifier mutation,
			Vec3 origin, Vec3 endpoint, int count, int weight, double visualMagnitude) {
		return beam(visualId, effect, mutation, origin, endpoint, count, weight, visualMagnitude, -1);
	}

	public static FormVisualS2C beam(long visualId, @Nullable Identifier effect, @Nullable Identifier mutation,
			Vec3 origin, Vec3 endpoint, int count, int weight, double visualMagnitude,
			int casterEntityId) {
		Vec3 safeOrigin = origin == null ? Vec3.ZERO : origin;
		Vec3 offset = endpoint == null ? Vec3.ZERO : endpoint.subtract(safeOrigin);
		return built(new FormVisualS2C(
				visualId, FormVisualS2C.Action.START, "beam", path(effect), path(mutation),
				safeOrigin.x, safeOrigin.y, safeOrigin.z,
				offset.x, offset.y, offset.z,
				0.0, 0.0, 0.0, SHORT_VISUAL_TICKS, 0, 0, count,
				weight, visualMagnitude, casterEntityId
		));
	}

	public static FormVisualS2C chain(long visualId, @Nullable Identifier effect, @Nullable Identifier mutation,
			Vec3 from, Vec3 to, int count) {
		return chain(visualId, effect, mutation, from, to, count, 0, 0.0);
	}

	public static FormVisualS2C chain(long visualId, @Nullable Identifier effect, @Nullable Identifier mutation,
			Vec3 from, Vec3 to, int count, int weight, double visualMagnitude) {
		Vec3 safeFrom = from == null ? Vec3.ZERO : from;
		Vec3 offset = to == null ? Vec3.ZERO : to.subtract(safeFrom);
		return built(new FormVisualS2C(
				visualId, FormVisualS2C.Action.START, "chain", path(effect), path(mutation),
				safeFrom.x, safeFrom.y, safeFrom.z,
				offset.x, offset.y, offset.z,
				0.0, 0.0, 0.0, SHORT_VISUAL_TICKS, 0, 0, count,
				weight, visualMagnitude
		));
	}

	public static FormVisualS2C cone(long visualId, @Nullable Identifier effect, @Nullable Identifier mutation,
			Vec3 origin, Vec3 direction, double range, double halfAngleDegrees, int count) {
		return cone(visualId, effect, mutation, origin, direction, range, halfAngleDegrees, count, 0, 0.0);
	}

	public static FormVisualS2C cone(long visualId, @Nullable Identifier effect, @Nullable Identifier mutation,
			Vec3 origin, Vec3 direction, double range, double halfAngleDegrees, int count,
			int weight, double visualMagnitude) {
		Vec3 safeOrigin = origin == null ? Vec3.ZERO : origin;
		Vec3 dir = direction == null || direction.lengthSqr() < 1.0E-8 ? new Vec3(0.0, 0.0, 1.0)
				: direction.normalize();
		return built(new FormVisualS2C(
				visualId, FormVisualS2C.Action.START, "cone", path(effect), path(mutation),
				safeOrigin.x, safeOrigin.y, safeOrigin.z,
				dir.x, dir.y, dir.z,
				range, halfAngleDegrees, 0.0, SHORT_VISUAL_TICKS, 0, 0, count,
				weight, visualMagnitude
		));
	}

	/** Flick projectile event: {@code dx/dy/dz} stores total travel displacement over the lifetime. */
	public static FormVisualS2C flick(long visualId, @Nullable Identifier effect, @Nullable Identifier mutation,
			Vec3 origin, Vec3 velocityPerTick, int lifetimeTicks, double extent, int count) {
		return flick(visualId, effect, mutation, origin, velocityPerTick, lifetimeTicks, extent, count, 0, 0.0);
	}

	public static FormVisualS2C flick(long visualId, @Nullable Identifier effect, @Nullable Identifier mutation,
			Vec3 origin, Vec3 velocityPerTick, int lifetimeTicks, double extent, int count,
			int weight, double visualMagnitude) {
		Vec3 safeOrigin = origin == null ? Vec3.ZERO : origin;
		int ticks = Math.max(1, lifetimeTicks);
		Vec3 velocity = velocityPerTick == null ? Vec3.ZERO : velocityPerTick;
		Vec3 displacement = velocity.scale(ticks);
		return built(new FormVisualS2C(
				visualId, FormVisualS2C.Action.START, "flick", path(effect), path(mutation),
				safeOrigin.x, safeOrigin.y, safeOrigin.z,
				displacement.x, displacement.y, displacement.z,
				extent, 0.0, 0.0, ticks, 0, 0, count, weight, visualMagnitude
		));
	}

	public static FormVisualS2C flickEnd(long visualId, @Nullable Identifier effect, @Nullable Identifier mutation,
			Vec3 point, double extent) {
		Vec3 safePoint = point == null ? Vec3.ZERO : point;
		return built(new FormVisualS2C(
				visualId, FormVisualS2C.Action.END, "flick", path(effect), path(mutation),
				safePoint.x, safePoint.y, safePoint.z,
				0.0, 0.0, 0.0, extent, 0.0, 0.0, 0, 0, 0, 0
		));
	}

	public static FormVisualS2C flickImpact(long visualId, @Nullable Identifier effect,
			@Nullable Identifier mutation, Vec3 point, double radius, int count) {
		return flickImpact(visualId, effect, mutation, point, radius, count, 0, 0.0);
	}

	public static FormVisualS2C flickImpact(long visualId, @Nullable Identifier effect,
			@Nullable Identifier mutation, Vec3 point, double radius, int count,
			int weight, double visualMagnitude) {
		return pointImpact(visualId, "flick", effect, mutation, point, radius, count, weight, visualMagnitude);
	}

	/** Split event at the split point; {@code halfAngle} stores the resolved spread in degrees. */
	public static FormVisualS2C split(long visualId, @Nullable Identifier effect, @Nullable Identifier mutation,
			Vec3 point, Vec3 direction, double branchExtent, double spreadDegrees, int count,
			int durationTicks, int weight, double visualMagnitude) {
		Vec3 safePoint = point == null ? Vec3.ZERO : point;
		Vec3 dir = direction == null || direction.lengthSqr() < 1.0E-8 ? new Vec3(0.0, 0.0, 1.0)
				: direction.normalize();
		return built(new FormVisualS2C(
				visualId, FormVisualS2C.Action.START, "split", path(effect), path(mutation),
				safePoint.x, safePoint.y, safePoint.z,
				dir.x, dir.y, dir.z,
				branchExtent, spreadDegrees, 0.0, Math.max(0, durationTicks), 0, 0, count,
				weight, visualMagnitude
		));
	}

	/** Pierce event at a penetration point; {@code dx/dy/dz} is the trajectory direction. */
	public static FormVisualS2C pierce(long visualId, @Nullable Identifier effect, @Nullable Identifier mutation,
			Vec3 point, Vec3 direction, double extent, int count, int weight, double visualMagnitude) {
		Vec3 safePoint = point == null ? Vec3.ZERO : point;
		Vec3 dir = direction == null || direction.lengthSqr() < 1.0E-8 ? new Vec3(0.0, 0.0, 1.0)
				: direction.normalize();
		return built(new FormVisualS2C(
				visualId, FormVisualS2C.Action.START, "pierce", path(effect), path(mutation),
				safePoint.x, safePoint.y, safePoint.z,
				dir.x, dir.y, dir.z,
				extent, 0.0, 0.0, SHORT_VISUAL_TICKS, 0, 0, count, weight, visualMagnitude
		));
	}

	public static FormVisualS2C beamImpact(long visualId, @Nullable Identifier effect, @Nullable Identifier mutation,
			Vec3 point, int count) {
		return pointImpact(visualId, "beam", effect, mutation, point, 0.0, count);
	}

	public static FormVisualS2C beamImpact(long visualId, @Nullable Identifier effect, @Nullable Identifier mutation,
			Vec3 point, double radius, int count, int weight, double visualMagnitude) {
		return pointImpact(visualId, "beam", effect, mutation, point, radius, count, weight, visualMagnitude);
	}

	public static FormVisualS2C coneImpact(long visualId, @Nullable Identifier effect, @Nullable Identifier mutation,
			Vec3 point, double radius, int count) {
		return pointImpact(visualId, "cone", effect, mutation, point, radius, count);
	}

	public static FormVisualS2C coneImpact(long visualId, @Nullable Identifier effect, @Nullable Identifier mutation,
			Vec3 point, double radius, int count, int weight, double visualMagnitude) {
		return pointImpact(visualId, "cone", effect, mutation, point, radius, count, weight, visualMagnitude);
	}

	public static FormVisualS2C skyfallStart(long visualId, @Nullable Identifier effect, @Nullable Identifier mutation,
			Vec3 center, double radius, double spacing, int durationTicks, int delayTicks, int intervalTicks,
			int count) {
		return skyfallStart(visualId, effect, mutation, center, radius, spacing, durationTicks,
				delayTicks, intervalTicks, count, 0, 0.0);
	}

	public static FormVisualS2C skyfallStart(long visualId, @Nullable Identifier effect, @Nullable Identifier mutation,
			Vec3 center, double radius, double spacing, int durationTicks, int delayTicks, int intervalTicks,
			int count, int weight, double visualMagnitude) {
		Vec3 safeCenter = center == null ? Vec3.ZERO : center;
		return built(new FormVisualS2C(
				visualId, FormVisualS2C.Action.START, "skyfall", path(effect), path(mutation),
				safeCenter.x, safeCenter.y, safeCenter.z,
				0.0, 0.0, 0.0,
				radius, 0.0, spacing, durationTicks, delayTicks, intervalTicks, count,
				weight, visualMagnitude
		));
	}

	public static FormVisualS2C skyfallImpact(long visualId, @Nullable Identifier effect, @Nullable Identifier mutation,
			Vec3 point, double radius, int count) {
		return skyfallImpact(visualId, effect, mutation, point, radius, count, 0, 0.0);
	}

	public static FormVisualS2C skyfallImpact(long visualId, @Nullable Identifier effect, @Nullable Identifier mutation,
			Vec3 point, double radius, int count, int weight, double visualMagnitude) {
		return pointImpact(visualId, "skyfall", effect, mutation, point, radius, count, weight, visualMagnitude);
	}

	public static FormVisualS2C anchorStart(long visualId, String form, @Nullable Identifier effect,
			@Nullable Identifier mutation, Vec3 center, double radius, int durationTicks, int armDelayTicks,
			int intervalTicks, int count) {
		return anchorStart(visualId, form, effect, mutation, center, radius, durationTicks,
				armDelayTicks, intervalTicks, count, 0, 0.0);
	}

	public static FormVisualS2C anchorStart(long visualId, String form, @Nullable Identifier effect,
			@Nullable Identifier mutation, Vec3 center, double radius, int durationTicks, int armDelayTicks,
			int intervalTicks, int count, int weight, double visualMagnitude) {
		Vec3 safeCenter = center == null ? Vec3.ZERO : center;
		return built(new FormVisualS2C(
				visualId, FormVisualS2C.Action.START, form, path(effect), path(mutation),
				safeCenter.x, safeCenter.y, safeCenter.z,
				0.0, 0.0, 0.0,
				radius, 0.0, 0.0, durationTicks, armDelayTicks, intervalTicks, count,
				weight, visualMagnitude
		));
	}

	public static FormVisualS2C anchorPulse(long visualId, String form, @Nullable Identifier effect,
			@Nullable Identifier mutation, Vec3 center, double radius, int intervalTicks) {
		return anchorPulse(visualId, form, effect, mutation, center, radius, intervalTicks, 0, 0.0);
	}

	public static FormVisualS2C anchorPulse(long visualId, String form, @Nullable Identifier effect,
			@Nullable Identifier mutation, Vec3 center, double radius, int intervalTicks,
			int weight, double visualMagnitude) {
		Vec3 safeCenter = center == null ? Vec3.ZERO : center;
		return built(new FormVisualS2C(
				visualId, FormVisualS2C.Action.PULSE, form, path(effect), path(mutation),
				safeCenter.x, safeCenter.y, safeCenter.z,
				0.0, 0.0, 0.0,
				radius, 0.0, 0.0, 0, 0, intervalTicks, 0, weight, visualMagnitude
		));
	}

	public static FormVisualS2C anchorImpact(long visualId, String form, @Nullable Identifier effect,
			@Nullable Identifier mutation, Vec3 point, double radius) {
		return anchorImpact(visualId, form, effect, mutation, point, radius, 0, 0.0);
	}

	public static FormVisualS2C anchorImpact(long visualId, String form, @Nullable Identifier effect,
			@Nullable Identifier mutation, Vec3 point, double radius, int weight, double visualMagnitude) {
		return pointImpact(visualId, form, effect, mutation, point, radius, 0, weight, visualMagnitude);
	}

	/** Distinct secondary Detonate burst treatment at its own center and resolved radius. */
	public static FormVisualS2C detonateImpact(long visualId, @Nullable Identifier effect,
			@Nullable Identifier mutation, Vec3 point, double radius) {
		return detonateImpact(visualId, effect, mutation, point, radius, 0, 0.0);
	}

	public static FormVisualS2C detonateImpact(long visualId, @Nullable Identifier effect,
			@Nullable Identifier mutation, Vec3 point, double radius, int weight, double visualMagnitude) {
		return pointImpact(visualId, "detonate", effect, mutation, point, radius, 0, weight, visualMagnitude);
	}

	/** Blink event: departure at {@code x/y/z}, arrival displacement in {@code dx/dy/dz}. */
	public static FormVisualS2C blink(long visualId, @Nullable Identifier effect, @Nullable Identifier mutation,
			Vec3 departure, Vec3 arrival, double extent) {
		return blink(visualId, effect, mutation, departure, arrival, extent,
				BLINK_VISUAL_TICKS, 0, 0.0);
	}

	public static FormVisualS2C blink(long visualId, @Nullable Identifier effect, @Nullable Identifier mutation,
			Vec3 departure, Vec3 arrival, double extent, int durationTicks, int weight,
			double visualMagnitude) {
		Vec3 safeDeparture = departure == null ? Vec3.ZERO : departure;
		Vec3 delta = arrival == null ? Vec3.ZERO : arrival.subtract(safeDeparture);
		int ticks = durationTicks > 0 ? durationTicks : BLINK_VISUAL_TICKS;
		return built(new FormVisualS2C(
				visualId, FormVisualS2C.Action.START, "blink", path(effect), path(mutation),
				safeDeparture.x, safeDeparture.y, safeDeparture.z,
				delta.x, delta.y, delta.z,
				extent, 0.0, 0.0, ticks, 0, 0, 0, weight, visualMagnitude
		));
	}

	public static FormVisualS2C anchorEnd(long visualId, String form, @Nullable Identifier effect,
			@Nullable Identifier mutation, Vec3 center, double radius) {
		return anchorEnd(visualId, form, effect, mutation, center, radius, 0, 0.0);
	}

	public static FormVisualS2C anchorEnd(long visualId, String form, @Nullable Identifier effect,
			@Nullable Identifier mutation, Vec3 center, double radius, int weight, double visualMagnitude) {
		Vec3 safeCenter = center == null ? Vec3.ZERO : center;
		return built(new FormVisualS2C(
				visualId, FormVisualS2C.Action.END, form, path(effect), path(mutation),
				safeCenter.x, safeCenter.y, safeCenter.z,
				0.0, 0.0, 0.0,
				radius, 0.0, 0.0, 0, 0, 0, 0, weight, visualMagnitude
		));
	}

	/**
	 * Ward START event carrying the resolved extent/duration/weight/magnitude
	 * plus the outward facing direction ({@code dx/dy/dz}) away from the caster.
	 */
	public static FormVisualS2C wardStart(long visualId, @Nullable Identifier effect,
			@Nullable Identifier mutation, Vec3 center, Vec3 outwardDirection, double extent,
			int durationTicks, int weight, double visualMagnitude) {
		return wardStart(visualId, effect, mutation, center, outwardDirection, extent,
				durationTicks, weight, visualMagnitude, -1);
	}

	/** Ward START with cosmetic caster entity id for first-person caster detection and follow. */
	public static FormVisualS2C wardStart(long visualId, @Nullable Identifier effect,
			@Nullable Identifier mutation, Vec3 center, Vec3 outwardDirection, double extent,
			int durationTicks, int weight, double visualMagnitude, int casterEntityId) {
		Vec3 safeCenter = center == null ? Vec3.ZERO : center;
		Vec3 dir = normalizedDirection(outwardDirection);
		return built(new FormVisualS2C(
				visualId, FormVisualS2C.Action.START, "ward", path(effect), path(mutation),
				safeCenter.x, safeCenter.y, safeCenter.z,
				dir.x, dir.y, dir.z,
				extent, 0.0, 0.0, durationTicks, 0, 0, 0, weight, visualMagnitude, casterEntityId
		));
	}

	/** Ward periodic PULSE event carrying resolved envelope and facing direction. */
	public static FormVisualS2C wardPulse(long visualId, @Nullable Identifier effect,
			@Nullable Identifier mutation, Vec3 center, Vec3 outwardDirection, double extent,
			int intervalTicks, int weight, double visualMagnitude) {
		return wardPulse(visualId, effect, mutation, center, outwardDirection, extent,
				intervalTicks, weight, visualMagnitude, -1);
	}

	public static FormVisualS2C wardPulse(long visualId, @Nullable Identifier effect,
			@Nullable Identifier mutation, Vec3 center, Vec3 outwardDirection, double extent,
			int intervalTicks, int weight, double visualMagnitude, int casterEntityId) {
		Vec3 safeCenter = center == null ? Vec3.ZERO : center;
		Vec3 dir = normalizedDirection(outwardDirection);
		return built(new FormVisualS2C(
				visualId, FormVisualS2C.Action.PULSE, "ward", path(effect), path(mutation),
				safeCenter.x, safeCenter.y, safeCenter.z,
				dir.x, dir.y, dir.z,
				extent, 0.0, 0.0, 0, 0, intervalTicks, 0, weight, visualMagnitude, casterEntityId
		));
	}

	/** Ward block-recoil IMPACT event carrying the resolved envelope and attacker direction. */
	public static FormVisualS2C wardImpact(long visualId, @Nullable Identifier effect,
			@Nullable Identifier mutation, Vec3 center, Vec3 outwardDirection, double extent,
			int count, int weight, double visualMagnitude) {
		return wardImpact(visualId, effect, mutation, center, outwardDirection, extent,
				count, weight, visualMagnitude, -1);
	}

	public static FormVisualS2C wardImpact(long visualId, @Nullable Identifier effect,
			@Nullable Identifier mutation, Vec3 center, Vec3 outwardDirection, double extent,
			int count, int weight, double visualMagnitude, int casterEntityId) {
		Vec3 safeCenter = center == null ? Vec3.ZERO : center;
		Vec3 dir = normalizedDirection(outwardDirection);
		return built(new FormVisualS2C(
				visualId, FormVisualS2C.Action.IMPACT, "ward", path(effect), path(mutation),
				safeCenter.x, safeCenter.y, safeCenter.z,
				dir.x, dir.y, dir.z,
				extent, 0.0, 0.0, 0, 0, 0, count, weight, visualMagnitude, casterEntityId
		));
	}

	/** Ward END event carrying the resolved envelope and last outward facing direction. */
	public static FormVisualS2C wardEnd(long visualId, @Nullable Identifier effect,
			@Nullable Identifier mutation, Vec3 center, Vec3 outwardDirection, double extent,
			int weight, double visualMagnitude) {
		return wardEnd(visualId, effect, mutation, center, outwardDirection, extent,
				weight, visualMagnitude, -1);
	}

	public static FormVisualS2C wardEnd(long visualId, @Nullable Identifier effect,
			@Nullable Identifier mutation, Vec3 center, Vec3 outwardDirection, double extent,
			int weight, double visualMagnitude, int casterEntityId) {
		Vec3 safeCenter = center == null ? Vec3.ZERO : center;
		Vec3 dir = normalizedDirection(outwardDirection);
		return built(new FormVisualS2C(
				visualId, FormVisualS2C.Action.END, "ward", path(effect), path(mutation),
				safeCenter.x, safeCenter.y, safeCenter.z,
				dir.x, dir.y, dir.z,
				extent, 0.0, 0.0, 0, 0, 0, 0, weight, visualMagnitude, casterEntityId
		));
	}

	/**
	 * Aura START event carrying the resolved extent/duration/interval/weight/
	 * magnitude and the caster-centered anchor position.
	 */
	public static FormVisualS2C auraStart(long visualId, @Nullable Identifier effect,
			@Nullable Identifier mutation, Vec3 center, double extent, int durationTicks,
			int intervalTicks, int weight, double visualMagnitude) {
		Vec3 safeCenter = center == null ? Vec3.ZERO : center;
		return built(new FormVisualS2C(
				visualId, FormVisualS2C.Action.START, "aura", path(effect), path(mutation),
				safeCenter.x, safeCenter.y, safeCenter.z,
				0.0, 0.0, 0.0,
				extent, 0.0, 0.0, durationTicks, 0, intervalTicks, 0, weight, visualMagnitude
		));
	}

	/** Aura PULSE event carrying the updated caster-centered anchor position and resolved envelope. */
	public static FormVisualS2C auraPulse(long visualId, @Nullable Identifier effect,
			@Nullable Identifier mutation, Vec3 center, double extent, int intervalTicks,
			int weight, double visualMagnitude) {
		Vec3 safeCenter = center == null ? Vec3.ZERO : center;
		return built(new FormVisualS2C(
				visualId, FormVisualS2C.Action.PULSE, "aura", path(effect), path(mutation),
				safeCenter.x, safeCenter.y, safeCenter.z,
				0.0, 0.0, 0.0,
				extent, 0.0, 0.0, 0, 0, intervalTicks, 0, weight, visualMagnitude
		));
	}

	/** Aura IMPACT trigger event at the caster-centered anchor with resolved envelope. */
	public static FormVisualS2C auraImpact(long visualId, @Nullable Identifier effect,
			@Nullable Identifier mutation, Vec3 center, double extent, int count,
			int weight, double visualMagnitude) {
		Vec3 safeCenter = center == null ? Vec3.ZERO : center;
		return built(new FormVisualS2C(
				visualId, FormVisualS2C.Action.IMPACT, "aura", path(effect), path(mutation),
				safeCenter.x, safeCenter.y, safeCenter.z,
				0.0, 0.0, 0.0,
				extent, 0.0, 0.0, 0, 0, 0, count, weight, visualMagnitude
		));
	}

	/** Aura END event carrying the last caster-centered position and resolved envelope. */
	public static FormVisualS2C auraEnd(long visualId, @Nullable Identifier effect,
			@Nullable Identifier mutation, Vec3 center, double extent,
			int weight, double visualMagnitude) {
		Vec3 safeCenter = center == null ? Vec3.ZERO : center;
		return built(new FormVisualS2C(
				visualId, FormVisualS2C.Action.END, "aura", path(effect), path(mutation),
				safeCenter.x, safeCenter.y, safeCenter.z,
				0.0, 0.0, 0.0,
				extent, 0.0, 0.0, 0, 0, 0, 0, weight, visualMagnitude
		));
	}

	private static Vec3 normalizedDirection(@Nullable Vec3 direction) {
		if (direction == null || direction.lengthSqr() < 1.0E-8) {
			return new Vec3(0.0, 0.0, 1.0);
		}
		return direction.normalize();
	}

	private static FormVisualS2C pointImpact(long visualId, String form, @Nullable Identifier effect,
			@Nullable Identifier mutation, Vec3 point, double radius, int count) {
		return pointImpact(visualId, form, effect, mutation, point, radius, count, 0, 0.0);
	}

	private static FormVisualS2C pointImpact(long visualId, String form, @Nullable Identifier effect,
			@Nullable Identifier mutation, Vec3 point, double radius, int count,
			int weight, double visualMagnitude) {
		Vec3 safePoint = point == null ? Vec3.ZERO : point;
		return built(new FormVisualS2C(
				visualId, FormVisualS2C.Action.IMPACT, form, path(effect), path(mutation),
				safePoint.x, safePoint.y, safePoint.z,
				0.0, 0.0, 0.0,
				radius, 0.0, 0.0, 0, 0, 0, count, weight, visualMagnitude
		));
	}

	private static FormVisualS2C built(FormVisualS2C payload) {
		BUILT_EVENTS.incrementAndGet();
		return payload;
	}

	private static String path(@Nullable Identifier id) {
		return id == null ? "" : id.getPath();
	}

	// ---------- Broadcast helpers ----------

	/**
	 * Sends a prebuilt payload only to players within the extent-scaled broadcast
	 * range ({@code max(64, extent + 16)} blocks) of the point.
	 * Returns the number of packets attempted (for diagnostics/tests).
	 */
	public static int sendNearby(ServerLevel level, @Nullable Vec3 point, @Nullable FormVisualS2C payload) {
		return sendNearby(level, point, payload, 0.0);
	}

	public static int sendNearby(ServerLevel level, @Nullable Vec3 point, @Nullable FormVisualS2C payload,
			double extent) {
		if (level == null || point == null || payload == null) {
			return 0;
		}
		try {
			int sent = 0;
			for (ServerPlayer player : level.players()) {
				if (player == null || player.isRemoved()) {
					continue;
				}
				if (!withinBroadcastRange(point, player.position(), extent)) {
					continue;
				}
				try {
					ServerPlayNetworking.send(player, payload);
					SENT_PACKETS.incrementAndGet();
					sent++;
				} catch (RuntimeException exception) {
					VoiceSorcery.LOGGER.debug("Could not send form visual to {}: {}",
							player.getUUID(), exception.getMessage());
				}
			}
			return sent;
		} catch (RuntimeException exception) {
			VoiceSorcery.LOGGER.debug("Could not enumerate nearby form visual players: {}", exception.getMessage());
			return 0;
		}
	}

	/**
	 * Lazily builds and sends a payload only if at least one player is within
	 * range of the point, so empty-server stress runs allocate nothing.
	 */
	public static int sendNearby(ServerLevel level, @Nullable Vec3 point, Supplier<FormVisualS2C> factory) {
		return sendNearby(level, point, factory, 0.0);
	}

	public static int sendNearby(ServerLevel level, @Nullable Vec3 point, Supplier<FormVisualS2C> factory,
			double extent) {
		if (level == null || point == null || factory == null || !hasNearbyPlayer(level, point, extent)) {
			return 0;
		}
		return sendNearby(level, point, factory.get(), extent);
	}

	/** Beam events are relevant to players near either the origin or the hit endpoint. */
	public static int sendBeam(ServerLevel level, @Nullable Vec3 origin, @Nullable Vec3 endpoint,
			Supplier<FormVisualS2C> factory) {
		return sendBeam(level, origin, endpoint, factory, 0.0);
	}

	public static int sendBeam(ServerLevel level, @Nullable Vec3 origin, @Nullable Vec3 endpoint,
			Supplier<FormVisualS2C> factory, double extent) {
		if (level == null || origin == null || factory == null) {
			return 0;
		}
		if (!hasNearbyPlayer(level, origin, extent) && !hasNearbyPlayer(level, endpoint, extent)) {
			return 0;
		}
		try {
			FormVisualS2C payload = factory.get();
			if (payload == null) {
				return 0;
			}
			int sent = 0;
			for (ServerPlayer player : level.players()) {
				if (player == null || player.isRemoved()) {
					continue;
				}
				Vec3 position = player.position();
				if (!withinBroadcastRange(origin, position, extent)
						&& (endpoint == null || !withinBroadcastRange(endpoint, position, extent))) {
					continue;
				}
				try {
					ServerPlayNetworking.send(player, payload);
					SENT_PACKETS.incrementAndGet();
					sent++;
				} catch (RuntimeException exception) {
					VoiceSorcery.LOGGER.debug("Could not send form visual to {}: {}",
							player.getUUID(), exception.getMessage());
				}
			}
			return sent;
		} catch (RuntimeException exception) {
			VoiceSorcery.LOGGER.debug("Could not build/send beam form visual: {}", exception.getMessage());
			return 0;
		}
	}

	/** Chain events are relevant to players within the vector's extent-scaled broadcast distance of either end. */
	public static int sendChain(ServerLevel level, @Nullable Vec3 from, @Nullable Vec3 to,
			Supplier<FormVisualS2C> factory) {
		if (from == null && to == null) {
			return 0;
		}
		Vec3 safeFrom = from == null ? Vec3.ZERO : from;
		Vec3 safeTo = to == null ? Vec3.ZERO : to;
		return sendChain(level, from, to, factory, safeTo.subtract(safeFrom).length());
	}

	public static int sendChain(ServerLevel level, @Nullable Vec3 from, @Nullable Vec3 to,
			Supplier<FormVisualS2C> factory, double extent) {
		if (level == null || factory == null || (from == null && to == null)) {
			return 0;
		}
		Vec3 safeFrom = from == null ? Vec3.ZERO : from;
		Vec3 safeTo = to == null ? Vec3.ZERO : to;
		if (!hasNearbyPlayer(level, safeFrom, extent) && !hasNearbyPlayer(level, safeTo, extent)) {
			return 0;
		}
		try {
			FormVisualS2C payload = factory.get();
			if (payload == null) {
				return 0;
			}
			int sent = 0;
			for (ServerPlayer player : level.players()) {
				if (player == null || player.isRemoved()) {
					continue;
				}
				Vec3 position = player.position();
				if (!withinBroadcastRange(safeFrom, position, extent)
						&& !withinBroadcastRange(safeTo, position, extent)) {
					continue;
				}
				try {
					ServerPlayNetworking.send(player, payload);
					SENT_PACKETS.incrementAndGet();
					sent++;
				} catch (RuntimeException exception) {
					VoiceSorcery.LOGGER.debug("Could not send form visual to {}: {}",
							player.getUUID(), exception.getMessage());
				}
			}
			return sent;
		} catch (RuntimeException exception) {
			VoiceSorcery.LOGGER.debug("Could not build/send chain form visual: {}", exception.getMessage());
			return 0;
		}
	}

	public static boolean hasNearbyPlayer(ServerLevel level, @Nullable Vec3 point) {
		return hasNearbyPlayer(level, point, 0.0);
	}

	public static boolean hasNearbyPlayer(ServerLevel level, @Nullable Vec3 point, double extent) {
		if (level == null || point == null) {
			return false;
		}
		try {
			for (ServerPlayer player : level.players()) {
				if (player != null && !player.isRemoved()
						&& withinBroadcastRange(point, player.position(), extent)) {
					return true;
				}
			}
		} catch (RuntimeException exception) {
			return false;
		}
		return false;
	}
}
