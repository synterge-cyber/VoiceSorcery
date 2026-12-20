package dev.voicesorcery.client.render.vfx;

import java.util.List;
import java.util.Locale;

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
			boolean ending
	) {
		/** Backwards-compatible constructor for non-ending draw items. */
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
					durationTicks, progress, ageSeconds, false);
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
	}

	/** Immutable per-frame snapshot; an empty snapshot draws nothing. */
	public record Snapshot(
			List<Item> items,
			double cameraX,
			double cameraY,
			double cameraZ,
			ClientConfig.VfxDetail detail,
			long gameTime
	) {
		public Snapshot {
			items = items == null ? List.of() : List.copyOf(items);
			detail = detail == null ? ClientConfig.VfxDetail.FULL : detail;
		}

		public static Snapshot empty(ClientConfig.VfxDetail detail, long gameTime) {
			return new Snapshot(List.of(), 0.0, 0.0, 0.0, detail, gameTime);
		}

		public static Snapshot empty() {
			return empty(ClientConfig.VfxDetail.FULL, 0L);
		}

		public boolean isEmpty() {
			return items.isEmpty();
		}
	}

	private static float clamp01(float value) {
		if (!Float.isFinite(value)) {
			return 0.0f;
		}
		return value < 0.0f ? 0.0f : value > 1.0f ? 1.0f : value;
	}
}
