package dev.voicesorcery.network;

import java.util.Locale;

import dev.voicesorcery.VoiceSorcery;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Bounded, cosmetic-only form visual event ({@code sigil}, {@code zone},
 * {@code skyfall}, {@code beam}, {@code cone}). START creates or replaces a
 * client emitter keyed by {@code visualId}; PULSE/IMPACT trigger one-shots;
 * END removes it. All numeric fields are clamped defensively in this
 * constructor and again by the client registry. Never carries gameplay
 * authority and never affects costs, damage, or lifecycle on either side.
 *
 * <p>Vector convention: for {@code beam}, {@code dx/dy/dz} is the endpoint
 * offset from {@code x/y/z} (radius stays 0); for {@code cone}, {@code dx/dy/dz}
 * is the normalized aim direction and {@code radius} is the cone range.
 * {@code halfAngle} is expressed in degrees in {@code [0, 90]}; for
 * {@code skyfall}, {@code spacing} is the spatial spacing between impacts in
 * blocks and {@code intervalTicks} is their temporal cadence.
 */
public record FormVisualS2C(
		long visualId,
		Action action,
		String form,
		String effect,
		String mutation,
		double x,
		double y,
		double z,
		double dx,
		double dy,
		double dz,
		double radius,
		double halfAngle,
		double spacing,
		int durationTicks,
		int delayTicks,
		int intervalTicks,
		int count,
		int weight,
		double visualMagnitude,
		int casterEntityId
) implements CustomPacketPayload {
	public static final Type<FormVisualS2C> TYPE = new Type<>(VoiceSorcery.id("form_visual"));
	public static final StreamCodec<RegistryFriendlyByteBuf, FormVisualS2C> STREAM_CODEC =
			CustomPacketPayload.codec(FormVisualS2C::write, FormVisualS2C::read);

	public static final int MAX_FORM_CHARS = 16;
	public static final int MAX_ID_CHARS = 32;
	public static final int MAX_ACTION_CHARS = 16;
	public static final double MAX_COORDINATE = 30_000_000.0;
	public static final double MAX_VECTOR = 512.0;
	public static final double MAX_RADIUS = 64.0;
	public static final double MAX_HALF_ANGLE_DEGREES = 90.0;
	public static final double MAX_SPACING = 64.0;
	public static final int MAX_DURATION_TICKS = 6000;
	public static final int MAX_DELAY_TICKS = 1200;
	public static final int MAX_INTERVAL_TICKS = 1200;
	public static final int MAX_COUNT = 64;
	public static final int MAX_WEIGHT = 64;
	public static final double MAX_VISUAL_MAGNITUDE = 128.0;

	public enum Action {
		START,
		PULSE,
		IMPACT,
		END,
		UNKNOWN;

		public static Action fromName(String raw) {
			if (raw == null) {
				return UNKNOWN;
			}
			return switch (raw.trim().toUpperCase(Locale.ROOT)) {
				case "START" -> START;
				case "PULSE" -> PULSE;
				case "IMPACT" -> IMPACT;
				case "END" -> END;
				default -> UNKNOWN;
			};
		}
	}

	public FormVisualS2C {
		visualId = Math.max(0L, visualId);
		action = action == null ? Action.UNKNOWN : action;
		form = boundString(form, MAX_FORM_CHARS);
		effect = boundString(effect, MAX_ID_CHARS);
		mutation = boundString(mutation, MAX_ID_CHARS);
		x = clampFinite(x, -MAX_COORDINATE, MAX_COORDINATE);
		y = clampFinite(y, -MAX_COORDINATE, MAX_COORDINATE);
		z = clampFinite(z, -MAX_COORDINATE, MAX_COORDINATE);
		dx = clampFinite(dx, -MAX_VECTOR, MAX_VECTOR);
		dy = clampFinite(dy, -MAX_VECTOR, MAX_VECTOR);
		dz = clampFinite(dz, -MAX_VECTOR, MAX_VECTOR);
		radius = clampFinite(radius, 0.0, MAX_RADIUS);
		halfAngle = clampFinite(halfAngle, 0.0, MAX_HALF_ANGLE_DEGREES);
		spacing = clampFinite(spacing, 0.0, MAX_SPACING);
		durationTicks = clampInt(durationTicks, 0, MAX_DURATION_TICKS);
		delayTicks = clampInt(delayTicks, 0, MAX_DELAY_TICKS);
		intervalTicks = clampInt(intervalTicks, 0, MAX_INTERVAL_TICKS);
		count = clampInt(count, 0, MAX_COUNT);
		weight = clampInt(weight, 0, MAX_WEIGHT);
		visualMagnitude = clampFinite(visualMagnitude, 0.0, MAX_VISUAL_MAGNITUDE);
		casterEntityId = Math.max(-1, casterEntityId);
	}

	/** Backward-compatible constructor without caster identity (casterEntityId = -1). */
	public FormVisualS2C(
			long visualId,
			Action action,
			String form,
			String effect,
			String mutation,
			double x,
			double y,
			double z,
			double dx,
			double dy,
			double dz,
			double radius,
			double halfAngle,
			double spacing,
			int durationTicks,
			int delayTicks,
			int intervalTicks,
			int count,
			int weight,
			double visualMagnitude
	) {
		this(visualId, action, form, effect, mutation, x, y, z, dx, dy, dz, radius, halfAngle,
				spacing, durationTicks, delayTicks, intervalTicks, count, weight, visualMagnitude, -1);
	}

	/** Backward-compatible constructor for form builders without weight/magnitude data. */
	public FormVisualS2C(
			long visualId,
			Action action,
			String form,
			String effect,
			String mutation,
			double x,
			double y,
			double z,
			double dx,
			double dy,
			double dz,
			double radius,
			double halfAngle,
			double spacing,
			int durationTicks,
			int delayTicks,
			int intervalTicks,
			int count
	) {
		this(visualId, action, form, effect, mutation, x, y, z, dx, dy, dz, radius, halfAngle, spacing,
				durationTicks, delayTicks, intervalTicks, count, 0, 0.0, -1);
	}

	/** Resolved visual extent used by clients for scale/falloff; cosmetic only. */
	public double extent() {
		return radius;
	}

	/** Bounded visual magnitude derived from the event's resolved extent and count. */
	public double magnitude() {
		if (visualMagnitude > 0.0) {
			return Math.max(1.0, visualMagnitude);
		}
		double countScale = 1.0 + Math.min(16, Math.max(0, count)) * 0.02;
		return Math.max(1.0, 1.0 + radius * 0.35 * countScale);
	}

	public float weightScale() {
		float raw = 0.75f + 0.12f * Math.max(0, weight);
		return Math.max(0.75f, Math.min(2.25f, raw));
	}

	/** Effective spatial reach for broadcast/culling (handles directional vector forms). */
	public double visualReach() {
		double vecLen = Math.sqrt(dx * dx + dy * dy + dz * dz);
		return Math.max(radius, vecLen);
	}

	private static String boundString(String raw, int maxChars) {
		if (raw == null) {
			return "";
		}
		String trimmed = raw.trim();
		if (trimmed.length() <= maxChars) {
			return trimmed;
		}
		return trimmed.substring(0, maxChars);
	}

	private static double clampFinite(double value, double min, double max) {
		if (!Double.isFinite(value)) {
			return min <= 0.0 && max >= 0.0 ? 0.0 : min;
		}
		return Math.max(min, Math.min(max, value));
	}

	private static int clampInt(int value, int min, int max) {
		return Math.max(min, Math.min(max, value));
	}

	private void write(RegistryFriendlyByteBuf buffer) {
		buffer.writeLong(visualId);
		buffer.writeUtf(action.name(), MAX_ACTION_CHARS);
		buffer.writeUtf(form, MAX_FORM_CHARS);
		buffer.writeUtf(effect, MAX_ID_CHARS);
		buffer.writeUtf(mutation, MAX_ID_CHARS);
		buffer.writeDouble(x);
		buffer.writeDouble(y);
		buffer.writeDouble(z);
		buffer.writeDouble(dx);
		buffer.writeDouble(dy);
		buffer.writeDouble(dz);
		buffer.writeDouble(radius);
		buffer.writeDouble(halfAngle);
		buffer.writeDouble(spacing);
		buffer.writeVarInt(durationTicks);
		buffer.writeVarInt(delayTicks);
		buffer.writeVarInt(intervalTicks);
		buffer.writeVarInt(count);
		buffer.writeVarInt(weight);
		buffer.writeDouble(visualMagnitude);
		buffer.writeVarInt(casterEntityId);
	}

	private static FormVisualS2C read(RegistryFriendlyByteBuf buffer) {
		return new FormVisualS2C(
				buffer.readLong(),
				Action.fromName(buffer.readUtf(MAX_ACTION_CHARS)),
				buffer.readUtf(MAX_FORM_CHARS),
				buffer.readUtf(MAX_ID_CHARS),
				buffer.readUtf(MAX_ID_CHARS),
				buffer.readDouble(),
				buffer.readDouble(),
				buffer.readDouble(),
				buffer.readDouble(),
				buffer.readDouble(),
				buffer.readDouble(),
				buffer.readDouble(),
				buffer.readDouble(),
				buffer.readDouble(),
				buffer.readVarInt(),
				buffer.readVarInt(),
				buffer.readVarInt(),
				buffer.readVarInt(),
				buffer.readVarInt(),
				buffer.readDouble(),
				buffer.readVarInt()
		);
	}

	@Override
	public Type<FormVisualS2C> type() {
		return TYPE;
	}
}
