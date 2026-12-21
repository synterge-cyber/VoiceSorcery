package dev.voicesorcery.client.render.vfx;

import java.util.List;
import java.util.Locale;
import java.util.Set;

import dev.voicesorcery.client.voice.ClientConfig;
import org.jetbrains.annotations.Nullable;

/**
 * Immutable extraction-phase snapshot consumed by the draw phase for the new
 * spell VFX renderer. Built on the client render thread during
 * {@code WorldRenderEvents.END_EXTRACTION} and drawn during
 * {@code WorldRenderEvents.AFTER_ENTITIES}. No mutable world/render objects are
 * retained, and no Minecraft render imports are referenced here.
 */
public final class SpellRenderState {
	private SpellRenderState() {
	}

	public enum Kind {
		BEAM,
		CHAIN,
		FLICK,
		CONE,
		SPLIT,
		PIERCE,
		ZONE,
		ZONE_PULSE,
		BLINK,
		DETONATE,
		SIGIL,
		WARD,
		SKYFALL,
		AURA,
		IMPACT
	}

	/**
	 * One immutable drawable item. Coordinates are absolute world-space; the
	 * draw phase translates into camera-relative space using the snapshot camera.
	 */
	public record Item(
			long visualId,
			long sequence,
			Kind kind,
			String form,
			String effect,
			String mutation,
			EffectVfxProfile profile,
			double x,
			double y,
			double z,
			double dx,
			double dy,
			double dz,
			double length,
			double halfAngle,
			int weight,
			double magnitude,
			float weightScale,
			double radius,
			int count,
			float ageTicks,
			int durationTicks,
			float progress,
			float ageSeconds,
			boolean ending,
			int delayTicks,
			int intervalTicks,
			float triggerAgeSeconds,
			double spacing,
			boolean pulseEvent
	) {
		/** Backwards-compatible constructor for non-ending draw items without trigger/timing data. */
		public Item(
				long visualId,
				long sequence,
				Kind kind,
				String form,
				String effect,
				String mutation,
				EffectVfxProfile profile,
				double x,
				double y,
				double z,
				double dx,
				double dy,
				double dz,
				double length,
				double halfAngle,
				int weight,
				double magnitude,
				float weightScale,
				double radius,
				int count,
				float ageTicks,
				int durationTicks,
				float progress,
				float ageSeconds
		) {
			this(visualId, sequence, kind, form, effect, mutation, profile, x, y, z, dx, dy, dz,
					length, halfAngle, weight, magnitude, weightScale, radius, count, ageTicks,
					durationTicks, progress, ageSeconds, false, 0, 0, -1.0f, 0.0, false);
		}

		/** Backwards-compatible constructor for ending draw items without trigger/timing data. */
		public Item(
				long visualId,
				long sequence,
				Kind kind,
				String form,
				String effect,
				String mutation,
				EffectVfxProfile profile,
				double x,
				double y,
				double z,
				double dx,
				double dy,
				double dz,
				double length,
				double halfAngle,
				int weight,
				double magnitude,
				float weightScale,
				double radius,
				int count,
				float ageTicks,
				int durationTicks,
				float progress,
				float ageSeconds,
				boolean ending
		) {
			this(visualId, sequence, kind, form, effect, mutation, profile, x, y, z, dx, dy, dz,
					length, halfAngle, weight, magnitude, weightScale, radius, count, ageTicks,
					durationTicks, progress, ageSeconds, ending, 0, 0, -1.0f, 0.0, false);
		}

		public Item {
			kind = kind == null ? Kind.IMPACT : kind;
			form = form == null ? "" : form.trim().toLowerCase(Locale.ROOT);
			effect = effect == null ? "" : effect;
			mutation = mutation == null ? "" : mutation;
			profile = profile == null ? EffectVfxRegistry.FALLBACK : profile;
			length = Math.max(0.0, length);
			halfAngle = Double.isFinite(halfAngle) ? Math.max(0.0, halfAngle) : 0.0;
			weight = Math.max(0, weight);
			magnitude = Double.isFinite(magnitude) ? Math.max(0.0, magnitude) : 1.0;
			weightScale = Math.max(0.75f, Math.min(2.25f, weightScale));
			radius = Math.max(0.0, radius);
			count = Math.max(0, count);
			ageTicks = Math.max(0.0f, ageTicks);
			durationTicks = Math.max(1, durationTicks);
			progress = clamp01(progress);
			ageSeconds = Math.max(0.0f, ageSeconds);
			delayTicks = Math.max(0, Math.min(durationTicks, delayTicks));
			intervalTicks = Math.max(0, intervalTicks);
			triggerAgeSeconds = Float.isFinite(triggerAgeSeconds) && triggerAgeSeconds >= 0.0f
					? triggerAgeSeconds : -1.0f;
			spacing = Double.isFinite(spacing) ? Math.max(0.0, spacing) : 0.0;
		}

		public float durationSeconds() {
			return durationTicks / 20.0f;
		}

		public boolean isBeam() {
			return kind == Kind.BEAM;
		}

		public boolean isChain() {
			return kind == Kind.CHAIN;
		}

		public boolean isFlick() {
			return kind == Kind.FLICK;
		}

		public boolean isCone() {
			return kind == Kind.CONE;
		}

		public boolean isSplit() {
			return kind == Kind.SPLIT;
		}

		public boolean isPierce() {
			return kind == Kind.PIERCE;
		}

		public boolean isImpact() {
			return kind == Kind.IMPACT;
		}

		public boolean isZone() {
			return kind == Kind.ZONE;
		}

		public boolean isZonePulse() {
			return kind == Kind.ZONE_PULSE;
		}

		public boolean isBlink() {
			return kind == Kind.BLINK;
		}

		public boolean isDetonate() {
			return kind == Kind.DETONATE;
		}

		public boolean isSigil() {
			return kind == Kind.SIGIL;
		}

		public boolean isWard() {
			return kind == Kind.WARD;
		}

		public boolean isSkyfall() {
			return kind == Kind.SKYFALL;
		}

		public boolean isAura() {
			return kind == Kind.AURA;
		}

		public boolean isGeckoForm() {
			return kind == Kind.SIGIL || kind == Kind.WARD
					|| kind == Kind.SKYFALL || kind == Kind.AURA;
		}

		public boolean isTriggered() {
			return triggerAgeSeconds >= 0.0f;
		}

		public boolean isPulseEvent() {
			return pulseEvent;
		}
	}

	/** Immutable per-frame snapshot; an empty snapshot draws nothing. */
	public record Snapshot(
			List<Item> items,
			double cameraX,
			double cameraY,
			double cameraZ,
			ClientConfig.VfxDetail detail,
			long gameTime,
			Set<Long> selfFirstPersonWardIds,
			Set<Long> selfFirstPersonBeamIds
	) {
		public Snapshot {
			items = items == null ? List.of() : List.copyOf(items);
			detail = detail == null ? ClientConfig.VfxDetail.FULL : detail;
			selfFirstPersonWardIds = selfFirstPersonWardIds == null
					? Set.of() : Set.copyOf(selfFirstPersonWardIds);
			selfFirstPersonBeamIds = selfFirstPersonBeamIds == null
					? Set.of() : Set.copyOf(selfFirstPersonBeamIds);
		}

		/** Backwards-compatible constructor without first-person Beam caster ids. */
		public Snapshot(List<Item> items, double cameraX, double cameraY, double cameraZ,
				ClientConfig.VfxDetail detail, long gameTime, Set<Long> selfFirstPersonWardIds) {
			this(items, cameraX, cameraY, cameraZ, detail, gameTime, selfFirstPersonWardIds, Set.of());
		}

		/** Backwards-compatible constructor without first-person Ward/Beam caster ids. */
		public Snapshot(List<Item> items, double cameraX, double cameraY, double cameraZ,
				ClientConfig.VfxDetail detail, long gameTime) {
			this(items, cameraX, cameraY, cameraZ, detail, gameTime, Set.of(), Set.of());
		}

		public static Snapshot empty(ClientConfig.VfxDetail detail, long gameTime) {
			return new Snapshot(List.of(), 0.0, 0.0, 0.0, detail, gameTime, Set.of(), Set.of());
		}

		public static Snapshot empty() {
			return empty(ClientConfig.VfxDetail.FULL, 0L);
		}

		public boolean isEmpty() {
			return items.isEmpty();
		}

		/** True when this Ward visual belongs to the local player rendered in first person. */
		public boolean isSelfFirstPersonWard(long visualId) {
			return selfFirstPersonWardIds.contains(visualId);
		}

		public boolean hasSelfFirstPersonWard() {
			return !selfFirstPersonWardIds.isEmpty();
		}

		/** True when this Beam visual belongs to the local player rendered in first person. */
		public boolean isSelfFirstPersonBeam(long visualId) {
			return selfFirstPersonBeamIds.contains(visualId);
		}

		public boolean hasSelfFirstPersonBeam() {
			return !selfFirstPersonBeamIds.isEmpty();
		}
	}

	private static float clamp01(float value) {
		if (!Float.isFinite(value)) {
			return 0.0f;
		}
		return value < 0.0f ? 0.0f : value > 1.0f ? 1.0f : value;
	}
}
