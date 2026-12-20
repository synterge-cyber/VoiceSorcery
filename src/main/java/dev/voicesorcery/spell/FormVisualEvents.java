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
	private static final double RANGE_SQR = MAX_BROADCAST_DISTANCE * MAX_BROADCAST_DISTANCE;
	public static final int SHORT_VISUAL_TICKS = 6;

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

	public static boolean withinBroadcastRange(Vec3 origin, Vec3 target) {
		return origin != null && target != null && origin.distanceToSqr(target) <= RANGE_SQR;
	}

	// ---------- Pure payload builders (unit-testable bounds) ----------

	public static FormVisualS2C beam(long visualId, @Nullable Identifier effect, @Nullable Identifier mutation,
			Vec3 origin, Vec3 endpoint, int count) {
		Vec3 safeOrigin = origin == null ? Vec3.ZERO : origin;
		Vec3 offset = endpoint == null ? Vec3.ZERO : endpoint.subtract(safeOrigin);
		return built(new FormVisualS2C(
				visualId, FormVisualS2C.Action.START, "beam", path(effect), path(mutation),
				safeOrigin.x, safeOrigin.y, safeOrigin.z,
				offset.x, offset.y, offset.z,
				0.0, 0.0, SHORT_VISUAL_TICKS, 0, 0, count
		));
	}

	public static FormVisualS2C cone(long visualId, @Nullable Identifier effect, @Nullable Identifier mutation,
			Vec3 origin, Vec3 direction, double range, double halfAngleDegrees, int count) {
		Vec3 safeOrigin = origin == null ? Vec3.ZERO : origin;
		Vec3 dir = direction == null || direction.lengthSqr() < 1.0E-8 ? new Vec3(0.0, 0.0, 1.0)
				: direction.normalize();
		return built(new FormVisualS2C(
				visualId, FormVisualS2C.Action.START, "cone", path(effect), path(mutation),
				safeOrigin.x, safeOrigin.y, safeOrigin.z,
				dir.x, dir.y, dir.z,
				range, halfAngleDegrees, SHORT_VISUAL_TICKS, 0, 0, count
		));
	}

	public static FormVisualS2C beamImpact(long visualId, @Nullable Identifier effect, @Nullable Identifier mutation,
			Vec3 point, int count) {
		return pointImpact(visualId, "beam", effect, mutation, point, 0.0, count);
	}

	public static FormVisualS2C coneImpact(long visualId, @Nullable Identifier effect, @Nullable Identifier mutation,
			Vec3 point, double radius, int count) {
		return pointImpact(visualId, "cone", effect, mutation, point, radius, count);
	}

	public static FormVisualS2C skyfallStart(long visualId, @Nullable Identifier effect, @Nullable Identifier mutation,
			Vec3 center, double radius, int durationTicks, int delayTicks, int intervalTicks, int count) {
		Vec3 safeCenter = center == null ? Vec3.ZERO : center;
		return built(new FormVisualS2C(
				visualId, FormVisualS2C.Action.START, "skyfall", path(effect), path(mutation),
				safeCenter.x, safeCenter.y, safeCenter.z,
				0.0, 0.0, 0.0,
				radius, 0.0, durationTicks, delayTicks, intervalTicks, count
		));
	}

	public static FormVisualS2C skyfallImpact(long visualId, @Nullable Identifier effect, @Nullable Identifier mutation,
			Vec3 point, double radius, int count) {
		return pointImpact(visualId, "skyfall", effect, mutation, point, radius, count);
	}

	public static FormVisualS2C anchorStart(long visualId, String form, @Nullable Identifier effect,
			@Nullable Identifier mutation, Vec3 center, double radius, int durationTicks, int armDelayTicks,
			int intervalTicks, int count) {
		Vec3 safeCenter = center == null ? Vec3.ZERO : center;
		return built(new FormVisualS2C(
				visualId, FormVisualS2C.Action.START, form, path(effect), path(mutation),
				safeCenter.x, safeCenter.y, safeCenter.z,
				0.0, 0.0, 0.0,
				radius, 0.0, durationTicks, armDelayTicks, intervalTicks, count
		));
	}

	public static FormVisualS2C anchorPulse(long visualId, String form, @Nullable Identifier effect,
			@Nullable Identifier mutation, Vec3 center, double radius, int intervalTicks) {
		Vec3 safeCenter = center == null ? Vec3.ZERO : center;
		return built(new FormVisualS2C(
				visualId, FormVisualS2C.Action.PULSE, form, path(effect), path(mutation),
				safeCenter.x, safeCenter.y, safeCenter.z,
				0.0, 0.0, 0.0,
				radius, 0.0, 0, 0, intervalTicks, 0
		));
	}

	public static FormVisualS2C anchorImpact(long visualId, String form, @Nullable Identifier effect,
			@Nullable Identifier mutation, Vec3 point, double radius) {
		return pointImpact(visualId, form, effect, mutation, point, radius, 0);
	}

	/** Distinct secondary Detonate burst treatment at its own center and resolved radius. */
	public static FormVisualS2C detonateImpact(long visualId, @Nullable Identifier effect,
			@Nullable Identifier mutation, Vec3 point, double radius) {
		return pointImpact(visualId, "detonate", effect, mutation, point, radius, 0);
	}

	public static FormVisualS2C anchorEnd(long visualId, String form, @Nullable Identifier effect,
			@Nullable Identifier mutation, Vec3 center, double radius) {
		Vec3 safeCenter = center == null ? Vec3.ZERO : center;
		return built(new FormVisualS2C(
				visualId, FormVisualS2C.Action.END, form, path(effect), path(mutation),
				safeCenter.x, safeCenter.y, safeCenter.z,
				0.0, 0.0, 0.0,
				radius, 0.0, 0, 0, 0, 0
		));
	}

	private static FormVisualS2C pointImpact(long visualId, String form, @Nullable Identifier effect,
			@Nullable Identifier mutation, Vec3 point, double radius, int count) {
		Vec3 safePoint = point == null ? Vec3.ZERO : point;
		return built(new FormVisualS2C(
				visualId, FormVisualS2C.Action.IMPACT, form, path(effect), path(mutation),
				safePoint.x, safePoint.y, safePoint.z,
				0.0, 0.0, 0.0,
				radius, 0.0, 0, 0, 0, count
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
	 * Sends a prebuilt payload only to players within 64 blocks of the point.
	 * Returns the number of packets attempted (for diagnostics/tests).
	 */
	public static int sendNearby(ServerLevel level, @Nullable Vec3 point, @Nullable FormVisualS2C payload) {
		if (level == null || point == null || payload == null) {
			return 0;
		}
		try {
			int sent = 0;
			for (ServerPlayer player : level.players()) {
				if (player == null || player.isRemoved()) {
					continue;
				}
				if (!withinBroadcastRange(point, player.position())) {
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
		if (level == null || point == null || factory == null || !hasNearbyPlayer(level, point)) {
			return 0;
		}
		return sendNearby(level, point, factory.get());
	}

	/** Beam events are relevant to players near either the origin or the hit endpoint. */
	public static int sendBeam(ServerLevel level, @Nullable Vec3 origin, @Nullable Vec3 endpoint,
			Supplier<FormVisualS2C> factory) {
		if (level == null || origin == null || factory == null) {
			return 0;
		}
		if (!hasNearbyPlayer(level, origin) && !hasNearbyPlayer(level, endpoint)) {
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
				if (!withinBroadcastRange(origin, position)
						&& (endpoint == null || !withinBroadcastRange(endpoint, position))) {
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

	public static boolean hasNearbyPlayer(ServerLevel level, @Nullable Vec3 point) {
		if (level == null || point == null) {
			return false;
		}
		try {
			for (ServerPlayer player : level.players()) {
				if (player != null && !player.isRemoved() && withinBroadcastRange(point, player.position())) {
					return true;
				}
			}
		} catch (RuntimeException exception) {
			return false;
		}
		return false;
	}
}
