package dev.voicesorcery.client.render.vfx;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import dev.voicesorcery.client.voice.ClientConfig;
import dev.voicesorcery.network.FormVisualS2C;
import dev.voicesorcery.vfx.EffectVisualProfile;
import dev.voicesorcery.vfx.EffectVisualProfiles;

import org.jetbrains.annotations.Nullable;

/**
 * Pure client-side timeline, registry, expiry, and particle-budget state for
 * form visuals. No Minecraft world/render classes are referenced here, so the
 * exact same state machine is unit-tested with a fake tick clock. The client
 * glue drains {@link #tick(long, ClientConfig.VfxDetail)} particle requests and
 * the renderer draws snapshots from this manager.
 */
public final class FormVisualManager {
	public static final int MAX_ACTIVE_VISUALS = 64;
	public static final int MAX_ONE_SHOTS = 48;
	public static final int GRACE_TICKS = 10;
	public static final int MAX_PARTICLES_PER_TICK_FULL = 96;
	public static final int MAX_PARTICLES_PER_TICK_REDUCED = 32;
	public static final int DEFAULT_PULSE_LIFETIME_TICKS = 14;
	public static final int DEFAULT_IMPACT_LIFETIME_TICKS = 10;
	public static final int DEFAULT_END_FADE_LIFETIME_TICKS = 8;
	public static final int MAX_PERSISTENT_DURATION_TICKS = 6000;
	public static final int MAX_SHORT_DURATION_TICKS = 20;

	public enum OneShotKind {
		PULSE,
		IMPACT,
		END_FADE
	}

	public record ParticleSpawn(
			double x,
			double y,
			double z,
			double vx,
			double vy,
			double vz,
			EffectVisualProfile.AccentParticle particle
	) {
	}

	/** Immutable snapshot of one START emitter after payload clamping. */
	public static final class ActiveVisual {
		private final long visualId;
		private final long sequence;
		private final VisualForm form;
		private final String effect;
		private final String mutation;
		private final EffectVisualProfile profile;
		private final double x;
		private final double y;
		private final double z;
		private final double dx;
		private final double dy;
		private final double dz;
		private final double radius;
		private final double halfAngle;
		private final double spacing;
		private final int durationTicks;
		private final int delayTicks;
		private final int intervalTicks;
		private final int count;
		private final long startedAtTick;
		private final long expiresAtTick;
		private final long armAtTick;

		ActiveVisual(long sequence, FormVisualS2C payload, VisualForm form, EffectVisualProfile profile,
				int durationTicks, int delayTicks, int intervalTicks, long nowTick) {
			this.visualId = payload.visualId();
			this.sequence = sequence;
			this.form = form;
			this.effect = payload.effect();
			this.mutation = payload.mutation();
			this.profile = profile;
			this.x = payload.x();
			this.y = payload.y();
			this.z = payload.z();
			this.dx = payload.dx();
			this.dy = payload.dy();
			this.dz = payload.dz();
			this.radius = effectiveRadius(payload, form);
			this.halfAngle = effectiveHalfAngle(payload, form);
			this.spacing = payload.spacing();
			this.durationTicks = durationTicks;
			this.delayTicks = delayTicks;
			this.intervalTicks = intervalTicks;
			this.count = payload.count();
			this.startedAtTick = nowTick;
			this.expiresAtTick = nowTick + durationTicks + GRACE_TICKS;
			this.armAtTick = nowTick + delayTicks;
		}

		public long visualId() {
			return visualId;
		}

		public long sequence() {
			return sequence;
		}

		public VisualForm form() {
			return form;
		}

		public String effect() {
			return effect;
		}

		public String mutation() {
			return mutation;
		}

		public EffectVisualProfile profile() {
			return profile;
		}

		public double x() {
			return x;
		}

		public double y() {
			return y;
		}

		public double z() {
			return z;
		}

		public double dx() {
			return dx;
		}

		public double dy() {
			return dy;
		}

		public double dz() {
			return dz;
		}

		public double radius() {
			return radius;
		}

		public double halfAngleDegrees() {
			return halfAngle;
		}

		public double spacing() {
			return spacing;
		}

		public int durationTicks() {
			return durationTicks;
		}

		public int delayTicks() {
			return delayTicks;
		}

		public int intervalTicks() {
			return intervalTicks;
		}

		public int count() {
			return count;
		}

		public long startedAtTick() {
			return startedAtTick;
		}

		public long expiresAtTick() {
			return expiresAtTick;
		}

		public long armAtTick() {
			return armAtTick;
		}

		public long ageTicks(long nowTick) {
			return Math.max(0L, nowTick - startedAtTick);
		}

		public boolean armed(long nowTick) {
			return nowTick >= armAtTick;
		}

		public boolean expired(long nowTick) {
			return nowTick >= expiresAtTick;
		}

		/** 0..1 fade-in progress during the sigil arm delay / start fade. */
		public float appearProgress(long nowTick) {
			if (nowTick <= startedAtTick) {
				return 0.05f;
			}
			long age = nowTick - startedAtTick;
			long total = Math.max(1L, durationTicks);
			if (age > total) {
				return 1.0f;
			}
			return Math.max(0.0f, Math.min(1.0f, age / (float) total));
		}
	}

	/** Mutable one-shot cue (pulse ring, impact burst, or end fade). */
	public static final class OneShot {
		private final long visualId;
		private final long sequence;
		private final OneShotKind kind;
		private final VisualForm form;
		private final String effect;
		private final String mutation;
		private final EffectVisualProfile profile;
		private final double x;
		private final double y;
		private final double z;
		private final double radius;
		private final int count;
		private final long startedAtTick;
		private final int lifetimeTicks;
		private boolean particlesEmitted;

		OneShot(long sequence, long visualId, OneShotKind kind, VisualForm form, String effect, String mutation,
				EffectVisualProfile profile, double x, double y, double z, double radius, int count,
				long nowTick, int lifetimeTicks) {
			this.sequence = sequence;
			this.visualId = visualId;
			this.kind = kind;
			this.form = form;
			this.effect = effect;
			this.mutation = mutation;
			this.profile = profile;
			this.x = x;
			this.y = y;
			this.z = z;
			this.radius = radius;
			this.count = count;
			this.startedAtTick = nowTick;
			this.lifetimeTicks = lifetimeTicks;
		}

		public long visualId() {
			return visualId;
		}

		public long sequence() {
			return sequence;
		}

		public OneShotKind kind() {
			return kind;
		}

		public VisualForm form() {
			return form;
		}

		public String effect() {
			return effect;
		}

		public String mutation() {
			return mutation;
		}

		public EffectVisualProfile profile() {
			return profile;
		}

		public double x() {
			return x;
		}

		public double y() {
			return y;
		}

		public double z() {
			return z;
		}

		public double radius() {
			return radius;
		}

		public int count() {
			return count;
		}

		public long startedAtTick() {
			return startedAtTick;
		}

		public int lifetimeTicks() {
			return lifetimeTicks;
		}

		public long ageTicks(long nowTick) {
			return Math.max(0L, nowTick - startedAtTick);
		}

		public float progress(long nowTick) {
			return Math.max(0.0f, Math.min(1.0f, ageTicks(nowTick) / (float) Math.max(1, lifetimeTicks)));
		}

		public boolean expired(long nowTick) {
			return nowTick - startedAtTick >= lifetimeTicks;
		}
	}

	private final Map<Long, ActiveVisual> active = new LinkedHashMap<>();
	private final List<OneShot> oneShots = new ArrayList<>();
	private long currentTick;
	private long nextSequence = 1L;
	private long tickParticleBudget;

	public long currentTick() {
		return currentTick;
	}

	public void clear() {
		active.clear();
		oneShots.clear();
		currentTick = 0L;
		tickParticleBudget = 0L;
	}

	public int activeCount() {
		return active.size();
	}

	public int oneShotCount() {
		return oneShots.size();
	}

	public @Nullable ActiveVisual activeVisual(long visualId) {
		return active.get(visualId);
	}

	/** Live read-only view for rendering; do not mutate while iterating. */
	public Iterable<ActiveVisual> activeVisuals() {
		return active.values();
	}

	public List<OneShot> oneShots() {
		return Collections.unmodifiableList(oneShots);
	}

	public static int maxParticlesPerTick(ClientConfig.VfxDetail detail) {
		if (detail == ClientConfig.VfxDetail.OFF) {
			return 0;
		}
		return detail == ClientConfig.VfxDetail.REDUCED
				? MAX_PARTICLES_PER_TICK_REDUCED : MAX_PARTICLES_PER_TICK_FULL;
	}

	/**
	 * Applies one server cosmetic event with no viewer coordinates (oldest
	 * eviction on cap overflow). Returns true when a supported form/action was
	 * processed. Unknown actions/forms/effects are ignored safely.
	 */
	public boolean accept(FormVisualS2C payload, long nowTick, ClientConfig.VfxDetail detail) {
		return accept(payload, nowTick, detail, Double.NaN, Double.NaN, Double.NaN);
	}

	/**
	 * Applies one server cosmetic event. When viewer coordinates are finite,
	 * cap overflow evicts the farthest emitter first (recent wins ties).
	 */
	public boolean accept(FormVisualS2C payload, long nowTick, ClientConfig.VfxDetail detail,
			double viewerX, double viewerY, double viewerZ) {
		if (payload == null) {
			return false;
		}
		currentTick = Math.max(currentTick, nowTick);
		FormVisualS2C.Action action = payload.action();
		if (action == null || action == FormVisualS2C.Action.UNKNOWN) {
			return false;
		}
		VisualForm form = VisualForm.fromName(payload.form());
		if (form == null) {
			return false;
		}
		boolean hasViewer = Double.isFinite(viewerX) && Double.isFinite(viewerY) && Double.isFinite(viewerZ);
		switch (action) {
			case START -> {
				EffectVisualProfile profile = EffectVisualProfiles.resolvePath(payload.effect(), payload.mutation());
				int duration = effectiveDuration(payload, form);
				int delay = (form == VisualForm.SIGIL || form == VisualForm.SKYFALL)
						? Math.max(0, Math.min(payload.delayTicks(), duration)) : 0;
				int interval = form.persistent() ? Math.max(1, payload.intervalTicks() > 0
						? payload.intervalTicks() : 20) : 0;
				long sequence = nextSequence++;
				ActiveVisual visual = new ActiveVisual(sequence, payload, form, profile, duration, delay,
						interval, nowTick);
				active.remove(payload.visualId());
				active.put(payload.visualId(), visual);
				evictOverflow(hasViewer, viewerX, viewerY, viewerZ);
			}
			case PULSE -> addOneShot(payload, form, () -> {
				ActiveVisual existing = active.get(payload.visualId());
				if (existing != null) {
					return new ShotData(OneShotKind.PULSE, existing.form(), existing.effect(), existing.mutation(),
							existing.profile(), payload.x(), payload.y(), payload.z(),
							payload.radius() > 0.0 ? payload.radius() : existing.radius(), 0,
							DEFAULT_PULSE_LIFETIME_TICKS);
				}
				EffectVisualProfile profile = EffectVisualProfiles.resolvePath(payload.effect(), payload.mutation());
				return new ShotData(OneShotKind.PULSE, form, payload.effect(), payload.mutation(), profile,
						payload.x(), payload.y(), payload.z(), effectiveRadius(payload, form), 0,
						DEFAULT_PULSE_LIFETIME_TICKS);
			}, nowTick);
			case IMPACT -> addOneShot(payload, form, () -> {
				ActiveVisual existing = active.get(payload.visualId());
				if (existing != null) {
					return new ShotData(OneShotKind.IMPACT, existing.form(), existing.effect(), existing.mutation(),
							existing.profile(), payload.x(), payload.y(), payload.z(),
							payload.radius() > 0.0 ? payload.radius() : existing.radius(), payload.count(),
							DEFAULT_IMPACT_LIFETIME_TICKS);
				}
				EffectVisualProfile profile = EffectVisualProfiles.resolvePath(payload.effect(), payload.mutation());
				return new ShotData(OneShotKind.IMPACT, form, payload.effect(), payload.mutation(), profile,
						payload.x(), payload.y(), payload.z(), effectiveRadius(payload, form), payload.count(),
						DEFAULT_IMPACT_LIFETIME_TICKS);
			}, nowTick);
			case END -> {
				ActiveVisual removed = active.remove(payload.visualId());
				if (removed != null && removed.form().persistent()) {
					double ex = payload.x();
					double ey = payload.y();
					double ez = payload.z();
					boolean payloadAtOrigin = ex == 0.0 && ey == 0.0 && ez == 0.0;
					double fadeX = payloadAtOrigin ? removed.x() : ex;
					double fadeY = payloadAtOrigin ? removed.y() : ey;
					double fadeZ = payloadAtOrigin ? removed.z() : ez;
					double er = payload.radius() > 0.0 ? payload.radius() : removed.radius();
					addOneShot(new ShotData(OneShotKind.END_FADE, removed.form(), removed.effect(),
							removed.mutation(), removed.profile(), fadeX, fadeY, fadeZ, er, 0,
							DEFAULT_END_FADE_LIFETIME_TICKS), payload.visualId(), nowTick);
				}
			}
			default -> {
				return false;
			}
		}
		return true;
	}

	private interface ShotFactory {
		ShotData create();
	}

	private record ShotData(OneShotKind kind, VisualForm form, String effect, String mutation,
			EffectVisualProfile profile, double x, double y, double z, double radius, int count, int lifetimeTicks) {
	}

	private void addOneShot(FormVisualS2C payload, VisualForm form, ShotFactory factory, long nowTick) {
		addOneShot(factory.create(), payload.visualId(), nowTick);
	}

	private void addOneShot(ShotData data, long visualId, long nowTick) {
		while (oneShots.size() >= MAX_ONE_SHOTS) {
			oneShots.remove(0);
		}
		oneShots.add(new OneShot(nextSequence++, visualId, data.kind(), data.form(), data.effect(),
				data.mutation(), data.profile(), data.x(), data.y(), data.z(), data.radius(), data.count(),
				nowTick, data.lifetimeTicks()));
	}

	private void evictOverflow(boolean hasViewer, double viewerX, double viewerY, double viewerZ) {
		while (active.size() > MAX_ACTIVE_VISUALS) {
			ActiveVisual victim = null;
			double victimScore = -1.0;
			for (ActiveVisual candidate : active.values()) {
				double score = hasViewer ? distanceSqr(candidate, viewerX, viewerY, viewerZ) : 0.0;
				if (victim == null
						|| score > victimScore + 1.0E-6
						|| (Math.abs(score - victimScore) <= 1.0E-6 && candidate.sequence() < victim.sequence())) {
					victim = candidate;
					victimScore = score;
				}
			}
			if (victim == null) {
				break;
			}
			active.remove(victim.visualId());
		}
	}

	private static double distanceSqr(ActiveVisual visual, double x, double y, double z) {
		double dx = visual.x() - x;
		double dy = visual.y() - y;
		double dz = visual.z() - z;
		return dx * dx + dy * dy + dz * dz;
	}

	private static int effectiveDuration(FormVisualS2C payload, VisualForm form) {
		int raw = payload.durationTicks();
		if (form.shortLived()) {
			return Math.max(1, Math.min(MAX_SHORT_DURATION_TICKS, raw > 0 ? raw : 6));
		}
		if (raw <= 0) {
			raw = switch (form) {
				case SIGIL -> 200;
				case ZONE -> 100;
				case SKYFALL -> 40;
				default -> 20;
			};
		}
		return Math.min(MAX_PERSISTENT_DURATION_TICKS, raw);
	}

	private static double effectiveRadius(FormVisualS2C payload, VisualForm form) {
		double radius = payload.radius();
		if (radius > 0.0) {
			return radius;
		}
		return switch (form) {
			case SIGIL -> 2.5;
			case ZONE -> 3.0;
			case SKYFALL -> 2.0;
			case CONE -> 4.0;
			case BEAM -> 0.0;
			case DETONATE -> 1.0;
		};
	}

	private static double effectiveHalfAngle(FormVisualS2C payload, VisualForm form) {
		if (form != VisualForm.CONE) {
			return 0.0;
		}
		return payload.halfAngle() > 0.0 ? Math.min(90.0, payload.halfAngle()) : 30.0;
	}

	/**
	 * Advances the local timeline, expires old entries (duration + grace), and
	 * produces this tick's bounded particle requests according to detail level.
	 */
	public List<ParticleSpawn> tick(long nowTick, ClientConfig.VfxDetail detail) {
		currentTick = Math.max(currentTick, nowTick);
		for (Iterator<Map.Entry<Long, ActiveVisual>> it = active.entrySet().iterator(); it.hasNext(); ) {
			if (it.next().getValue().expired(currentTick)) {
				it.remove();
			}
		}
		oneShots.removeIf(shot -> shot.expired(currentTick));
		int budget = maxParticlesPerTick(detail);
		tickParticleBudget = 0L;
		if (budget <= 0) {
			return List.of();
		}
		List<ParticleSpawn> particles = new ArrayList<>(Math.min(budget, 32));
		// Burst particles for newly started one-shots first.
		for (OneShot shot : oneShots) {
			if (shot.particlesEmitted) {
				continue;
			}
			shot.particlesEmitted = true;
			int burst = detail == ClientConfig.VfxDetail.FULL ? 8 : 3;
			if (shot.count > 0 && shot.kind == OneShotKind.IMPACT) {
				burst = Math.min(12, burst + Math.min(4, shot.count));
			}
			for (int i = 0; i < burst && particles.size() < budget; i++) {
				particles.add(oneShotParticle(shot, i, detail));
			}
		}
		// Ambient particles from active emitters.
		for (ActiveVisual visual : active.values()) {
			if (particles.size() >= budget) {
				break;
			}
			if (visual.expired(currentTick)) {
				continue;
			}
			int frequency = detail == ClientConfig.VfxDetail.FULL ? 2 : 8;
			if (Math.floorMod(currentTick + visual.visualId(), frequency) != 0) {
				continue;
			}
			int count = detail == ClientConfig.VfxDetail.FULL
					? (Math.floorMod(visual.visualId(), 3L) == 0L ? 2 : 1) : 1;
			for (int i = 0; i < count && particles.size() < budget; i++) {
				long seed = visual.visualId() * 131L + visual.sequence() * 17L
						+ visual.startedAtTick() * 7L + currentTick * 29L + i * 3L;
				particles.add(ambientParticle(visual, i, seed));
			}
		}
		tickParticleBudget = particles.size();
		return Collections.unmodifiableList(particles);
	}

	public long lastTickParticleCount() {
		return tickParticleBudget;
	}

	private static ParticleSpawn oneShotParticle(OneShot shot, int index, ClientConfig.VfxDetail detail) {
		long seed = shot.visualId * 97L + shot.sequence * 31L + index * 13L + shot.startedAtTick * 3L;
		double a = noise(seed);
		double b = noise(seed + 1L);
		double c = noise(seed + 2L);
		double d = noise(seed + 3L);
		EffectVisualProfile profile = shot.profile;
		EffectVisualProfile.AccentParticle particle = (index & 1) == 0
				? profile.primaryParticle() : profile.secondaryParticle();
		double angle = a * Math.PI * 2.0;
		double speed = detail == ClientConfig.VfxDetail.FULL ? 0.16 : 0.10;
		if (shot.kind == OneShotKind.PULSE) {
			double r = Math.max(0.25, shot.radius) * (0.75 + 0.25 * b);
			return new ParticleSpawn(shot.x + Math.cos(angle) * r, shot.y + 0.12 + 0.06 * c,
					shot.z + Math.sin(angle) * r, -Math.sin(angle) * speed * 0.5, 0.03,
					Math.cos(angle) * speed * 0.5, particle);
		}
		if (shot.kind == OneShotKind.END_FADE) {
			double r = Math.max(0.2, shot.radius) * (0.35 + 0.55 * b);
			return new ParticleSpawn(shot.x + Math.cos(angle) * r, shot.y + 0.10 + 0.25 * c,
					shot.z + Math.sin(angle) * r, 0.0, 0.035 + 0.02 * d, 0.0, particle);
		}
		// IMPACT burst spans the full resolved extent. Particle count/density is
		// budgeted separately; sampling always includes the outer front so reduced
		// quality never looks like a smaller blast.
		double extent = Math.max(0.0, shot.radius);
		double radial;
		if (extent > 0.0) {
			double fraction = index == 0 ? 0.88 + 0.10 * b
					: Math.sqrt(Math.min(1.0, (index + 0.5) / 8.0)) * (0.55 + 0.30 * b);
			radial = extent * Math.min(1.0, Math.max(0.0, fraction));
		} else {
			radial = 0.35 * (0.15 + 0.5 * b);
		}
		double outward = detail == ClientConfig.VfxDetail.FULL ? Math.max(speed, extent * 0.025) : speed * 0.6;
		return new ParticleSpawn(shot.x + Math.cos(angle) * radial, shot.y + 0.12 + 0.45 * c,
				shot.z + Math.sin(angle) * radial,
				Math.cos(angle) * outward * (0.7 + 0.5 * c), 0.08 + 0.08 * d,
				Math.sin(angle) * outward * (0.7 + 0.5 * d), particle);
	}

	private static ParticleSpawn ambientParticle(ActiveVisual visual, int index, long seed) {
		double a = noise(seed);
		double b = noise(seed + 5L);
		double c = noise(seed + 11L);
		double d = noise(seed + 23L);
		EffectVisualProfile profile = visual.profile;
		EffectVisualProfile.AccentParticle particle = (index & 1) == 0
				? profile.primaryParticle() : profile.secondaryParticle();
		return switch (visual.form()) {
			case SIGIL, ZONE -> groundAmbient(visual, profile, particle, a, b, c, d);
			case SKYFALL -> skyfallAmbient(visual, profile, particle, a, b, c, d);
			case BEAM -> beamAmbient(visual, profile, particle, a, b, c);
			case CONE -> coneAmbient(visual, profile, particle, a, b, c, d);
			case DETONATE -> groundAmbient(visual, profile, particle, a, b, c, d);
		};
	}

	private static ParticleSpawn groundAmbient(ActiveVisual visual, EffectVisualProfile profile,
			EffectVisualProfile.AccentParticle particle, double a, double b, double c, double d) {
		double angle = a * Math.PI * 2.0;
		double r = Math.max(0.2, visual.radius()) * (0.25 + 0.7 * b);
		double x = visual.x() + Math.cos(angle) * r;
		double y = visual.y() + 0.12 + 0.75 * c;
		double z = visual.z() + Math.sin(angle) * r;
		double vx = 0.0;
		double vy = 0.03;
		double vz = 0.0;
		switch (profile.motion()) {
			case RISE_CURL -> {
				vx = Math.cos(angle) * 0.03;
				vy = 0.05 + 0.04 * d;
				vz = Math.sin(angle) * 0.03;
			}
			case DRIFT_SWIRL -> {
				vx = -Math.sin(angle) * 0.06;
				vy = 0.02;
				vz = Math.cos(angle) * 0.06;
			}
			case FALL_CRYSTAL -> {
				y = visual.y() + 0.8 + 0.8 * c;
				vx = 0.01 * (a - 0.5);
				vy = -(0.03 + 0.04 * d);
				vz = 0.01 * (b - 0.5);
			}
			case SHARP_JAGGED -> {
				vx = (c - 0.5) * 0.08;
				vy = 0.03 + 0.06 * d;
				vz = (d - 0.5) * 0.08;
			}
			case SLASH_STREAK -> {
				vx = -Math.cos(angle) * 0.06;
				vy = 0.02;
				vz = -Math.sin(angle) * 0.06;
			}
			case TREMOR_RISE -> {
				vx = Math.cos(angle) * 0.03;
				vy = 0.04 + 0.04 * d;
				vz = Math.sin(angle) * 0.03;
			}
			case INWARD_PULL -> {
				vx = -Math.cos(angle) * 0.08;
				vy = 0.01;
				vz = -Math.sin(angle) * 0.08;
			}
			case ARCANE_ORBIT -> {
				vx = -Math.sin(angle) * 0.05;
				vy = 0.025;
				vz = Math.cos(angle) * 0.05;
			}
		}
		return new ParticleSpawn(x, y, z, vx, vy, vz, particle);
	}

	private static ParticleSpawn skyfallAmbient(ActiveVisual visual, EffectVisualProfile profile,
			EffectVisualProfile.AccentParticle particle, double a, double b, double c, double d) {
		if (a < 0.45) {
			double angle = b * Math.PI * 2.0;
			double r = Math.max(0.3, visual.radius()) * (0.2 + 0.55 * c);
			double height = 7.5 + 2.5 * d;
			return new ParticleSpawn(visual.x() + Math.cos(angle) * r, visual.y() + height,
					visual.z() + Math.sin(angle) * r, -Math.cos(angle) * 0.02, -0.06, -Math.sin(angle) * 0.02,
					particle);
		}
		return groundAmbient(visual, profile, particle, a, b, c, d);
	}

	private static ParticleSpawn beamAmbient(ActiveVisual visual, EffectVisualProfile profile,
			EffectVisualProfile.AccentParticle particle, double a, double b, double c) {
		double fraction = 0.1 + 0.85 * a;
		double ox = visual.dx() * fraction;
		double oy = visual.dy() * fraction;
		double oz = visual.dz() * fraction;
		double length = Math.sqrt(visual.dx() * visual.dx() + visual.dy() * visual.dy() + visual.dz() * visual.dz());
		double inv = length > 1.0E-6 ? 1.0 / length : 0.0;
		double nx = visual.dx() * inv;
		double ny = visual.dy() * inv;
		double nz = visual.dz() * inv;
		double sideways = (b - 0.5) * 0.16;
		double vertical = (c - 0.5) * 0.16;
		double vx = nx * 0.10 + sideways * 0.2;
		double vy = ny * 0.10 + vertical * 0.2;
		double vz = nz * 0.10;
		return new ParticleSpawn(visual.x() + ox + sideways, visual.y() + oy + vertical,
				visual.z() + oz + sideways * 0.5, vx, vy, vz, particle);
	}

	private static ParticleSpawn coneAmbient(ActiveVisual visual, EffectVisualProfile profile,
			EffectVisualProfile.AccentParticle particle, double a, double b, double c, double d) {
		double[] dir = normalize(visual.dx(), visual.dy(), visual.dz());
		double[] right;
		if (Math.abs(dir[1]) > 0.95) {
			right = normalize(dir[2], 0.0, -dir[0]);
		} else {
			// right = normalize(cross(dir, worldUp(0,1,0))) = (dir.z, 0, -dir.x)
			right = normalize(dir[2], 0.0, -dir[0]);
		}
		double[] up = normalize(
				dir[1] * right[2] - dir[2] * right[1],
				dir[2] * right[0] - dir[0] * right[2],
				dir[0] * right[1] - dir[1] * right[0]);
		double angle = (b * 2.0 - 1.0) * Math.toRadians(visual.halfAngleDegrees());
		double distance = visual.radius() * (0.25 + 0.7 * a);
		double cos = Math.cos(angle);
		double sin = Math.sin(angle);
		double px = visual.x() + (dir[0] * cos + right[0] * sin) * distance;
		double py = visual.y() + (dir[1] * cos + right[1] * sin) * distance;
		double pz = visual.z() + (dir[2] * cos + right[2] * sin) * distance;
		double vi = 0.07 + 0.06 * d;
		double vx = (dir[0] * cos + right[0] * sin) * vi;
		double vy = (dir[1] * cos + right[1] * sin) * vi + (c - 0.5) * 0.02;
		double vz = (dir[2] * cos + right[2] * sin) * vi;
		return new ParticleSpawn(px, py, pz, vx, vy, vz, particle);
	}

	private static double[] normalize(double x, double y, double z) {
		double length = Math.sqrt(x * x + y * y + z * z);
		if (length < 1.0E-8) {
			return new double[]{ 0.0, 0.0, 1.0 };
		}
		return new double[]{ x / length, y / length, z / length };
	}

	private static double noise(long seed) {
		long z = seed * 0x9E3779B97F4A7C15L + 0x632BE59BD9B4E019L;
		z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
		z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
		z = z ^ (z >>> 31);
		return (z >>> 11) * 0x1.0p-53;
	}
}
