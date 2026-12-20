package dev.voicesorcery.client.render.vfx;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import dev.voicesorcery.client.voice.ClientConfig;
import dev.voicesorcery.network.FormVisualS2C;

import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

/**
 * Pure-Java state machine for the migrated spell forms ({@code beam} and
 * {@code chain}). It deliberately references no Minecraft render classes so
 * the lifecycle, caps, culling, detail-tier particle budgets and extraction
 * snapshots can be unit-tested directly with a fake tick clock.
 */
public final class ActiveSpellVfxManager {
	public static final String FORM_BEAM = "beam";
	public static final String FORM_CHAIN = "chain";
	public static final int MAX_ACTIVE_VISUALS = 64;
	public static final int MAX_ONE_SHOTS = 48;
	public static final int MAX_DURATION_TICKS = 6000;
	public static final int BEAM_DEFAULT_DURATION_TICKS = 19;
	public static final int CHAIN_DEFAULT_DURATION_TICKS = 7;
	public static final int ONE_SHOT_DURATION_TICKS = 8;
	public static final double BASE_CULL_DISTANCE = 64.0;
	public static final double CULL_EXTENT_MARGIN = 16.0;
	public static final int MAX_PARTICLES_PER_TICK_FULL = 96;
	public static final int MAX_PARTICLES_PER_TICK_REDUCED = 32;
	public static final int MAX_PARTICLES_PER_VISUAL_FULL = 8;
	public static final int MAX_PARTICLES_PER_VISUAL_REDUCED = 3;

	/** Immutable active beam/chain visual. */
	public record ActiveVisual(
			long visualId,
			long sequence,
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
			int weight,
			double magnitude,
			float weightScale,
			int durationTicks,
			long startedAtTick,
			double reach,
			double cullDistance
	) {
		public ActiveVisual {
			form = form == null ? "" : form.trim().toLowerCase(Locale.ROOT);
			effect = effect == null ? "" : effect;
			mutation = mutation == null ? "" : mutation;
			profile = profile == null ? EffectVfxRegistry.FALLBACK : profile;
			length = Math.max(0.0, length);
			weight = Math.max(0, weight);
			magnitude = Double.isFinite(magnitude) ? Math.max(0.0, magnitude) : 1.0;
			weightScale = Math.max(0.75f, Math.min(2.25f, weightScale));
			durationTicks = Math.max(1, Math.min(MAX_DURATION_TICKS, durationTicks));
			reach = Math.max(0.0, reach);
			cullDistance = Math.max(BASE_CULL_DISTANCE, cullDistance);
		}

		public boolean isBeam() {
			return FORM_BEAM.equals(form);
		}

		public boolean isChain() {
			return FORM_CHAIN.equals(form);
		}

		public long ageTicks(long nowTick) {
			return Math.max(0L, nowTick - startedAtTick);
		}

		public boolean expired(long nowTick) {
			return nowTick >= startedAtTick + durationTicks;
		}

		public float progress(long nowTick) {
			return clamp01(ageTicks(nowTick) / (float) Math.max(1, durationTicks));
		}

		public float ageSeconds(long nowTick) {
			return ageTicks(nowTick) / 20.0f;
		}
	}

	/** Mutable one-shot flare for beam/chain impact/pulse events. */
	public static final class OneShot {
		private final long visualId;
		private final long sequence;
		private final String form;
		private final String effect;
		private final String mutation;
		private final EffectVfxProfile profile;
		private final double x;
		private final double y;
		private final double z;
		private final double radius;
		private final int count;
		private final float weightScale;
		private final double magnitude;
		private final int durationTicks;
		private final long startedAtTick;
		private final double reach;
		private final double cullDistance;
		private boolean particlesEmitted;

		OneShot(long sequence, long visualId, String form, String effect, String mutation,
				EffectVfxProfile profile, double x, double y, double z, double radius, int count,
				float weightScale, double magnitude, int durationTicks, long startedAtTick,
				double reach, double cullDistance) {
			this.visualId = visualId;
			this.sequence = sequence;
			this.form = form;
			this.effect = effect == null ? "" : effect;
			this.mutation = mutation == null ? "" : mutation;
			this.profile = profile == null ? EffectVfxRegistry.FALLBACK : profile;
			this.x = x;
			this.y = y;
			this.z = z;
			this.radius = Math.max(0.0, radius);
			this.count = Math.max(0, count);
			this.weightScale = Math.max(0.75f, Math.min(2.25f, weightScale));
			this.magnitude = Double.isFinite(magnitude) ? Math.max(0.0, magnitude) : 1.0;
			this.durationTicks = Math.max(1, durationTicks);
			this.startedAtTick = startedAtTick;
			this.reach = Math.max(0.0, reach);
			this.cullDistance = Math.max(BASE_CULL_DISTANCE, cullDistance);
		}

		public long visualId() {
			return visualId;
		}

		public long sequence() {
			return sequence;
		}

		public String form() {
			return form;
		}

		public String effect() {
			return effect;
		}

		public String mutation() {
			return mutation;
		}

		public EffectVfxProfile profile() {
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

		public float weightScale() {
			return weightScale;
		}

		public double magnitude() {
			return magnitude;
		}

		public int durationTicks() {
			return durationTicks;
		}

		public long startedAtTick() {
			return startedAtTick;
		}

		public double reach() {
			return reach;
		}

		public double cullDistance() {
			return cullDistance;
		}

		public long ageTicks(long nowTick) {
			return Math.max(0L, nowTick - startedAtTick);
		}

		public float progress(long nowTick) {
			return clamp01(ageTicks(nowTick) / (float) Math.max(1, durationTicks));
		}

		public float ageSeconds(long nowTick) {
			return ageTicks(nowTick) / 20.0f;
		}

		public boolean expired(long nowTick) {
			return nowTick >= startedAtTick + durationTicks;
		}
	}

	/** Immutable client-side particle request resolved by the client glue. */
	public record ParticleSpawn(
			double x,
			double y,
			double z,
			double vx,
			double vy,
			double vz,
			Identifier particleId
	) {
	}

	private final Map<Long, ActiveVisual> active = new LinkedHashMap<>();
	private final List<OneShot> oneShots = new ArrayList<>();
	private long currentTick;
	private long nextSequence = 1L;
	private long tickParticleBudget;
	private Object trackedWorld;
	private Object trackedDimension;
	private boolean lifecycleTracked;

	public long currentTick() {
		return currentTick;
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

	public Iterable<ActiveVisual> activeVisuals() {
		return Collections.unmodifiableCollection(active.values());
	}

	public List<OneShot> oneShots() {
		return Collections.unmodifiableList(oneShots);
	}

	public long lastTickParticleCount() {
		return tickParticleBudget;
	}

	public void clear() {
		active.clear();
		oneShots.clear();
		currentTick = 0L;
		nextSequence = 1L;
		tickParticleBudget = 0L;
	}

	/**
	 * Clears client visuals when the observed world or dimension changes.
	 * Returns true when a transition (including first observation) cleared state.
	 */
	public boolean onWorldOrDimensionChange(@Nullable Object world, @Nullable Object dimension) {
		if (world == null) {
			boolean changed = lifecycleTracked;
			onDisconnect();
			return changed;
		}
		boolean changed = !lifecycleTracked || world != trackedWorld
				|| !Objects.equals(dimension, trackedDimension);
		trackedWorld = world;
		trackedDimension = dimension;
		lifecycleTracked = true;
		if (changed) {
			clear();
		}
		return changed;
	}

	/** Disconnect cleanup: drops all active/one-shot visuals and world tracking. */
	public void onDisconnect() {
		clear();
		trackedWorld = null;
		trackedDimension = null;
		lifecycleTracked = false;
	}

	/** Client stop cleanup: same full teardown as disconnect. */
	public void onClientStop() {
		onDisconnect();
	}

	public static boolean ownsForm(@Nullable String rawForm) {
		return FORM_BEAM.equals(normalizeForm(rawForm)) || FORM_CHAIN.equals(normalizeForm(rawForm));
	}

	public static double cullDistanceFor(double reach) {
		return Math.max(BASE_CULL_DISTANCE, Math.max(0.0, reach) + CULL_EXTENT_MARGIN);
	}

	public static int maxParticlesPerTick(@Nullable ClientConfig.VfxDetail detail) {
		if (detail == null || detail == ClientConfig.VfxDetail.OFF) {
			return 0;
		}
		return detail == ClientConfig.VfxDetail.REDUCED
				? MAX_PARTICLES_PER_TICK_REDUCED : MAX_PARTICLES_PER_TICK_FULL;
	}

	/**
	 * Pure bloom-gating policy for the offscreen spell bloom renderer. Bloom is
	 * skipped when VFX are off, when an Iris shaderpack owns the pipeline, when
	 * no glowing Beam/Chain item was extracted this frame, or when the user
	 * selected the reduced detail tier (the reduced tier renders direct VFX
	 * without the offscreen halo pass to save fill-rate). Full detail with at
	 * least one extracted item enables the two-pass bloom.
	 */
	public static boolean shouldRunBloom(@Nullable ClientConfig.VfxDetail detail,
			boolean irisShaderPackActive, @Nullable SpellRenderState.Snapshot snapshot) {
		if (detail == null || detail == ClientConfig.VfxDetail.OFF || irisShaderPackActive) {
			return false;
		}
		if (snapshot == null || snapshot.isEmpty()
				|| snapshot.detail() == ClientConfig.VfxDetail.OFF) {
			return false;
		}
		return detail == ClientConfig.VfxDetail.FULL;
	}

	public boolean accept(FormVisualS2C payload, long nowTick, ClientConfig.VfxDetail detail) {
		return accept(payload, nowTick, detail, Double.NaN, Double.NaN, Double.NaN);
	}

	/**
	 * Applies one bounded cosmetic event. Returns true when this manager owns
	 * and processed the form/action. {@code OFF} ignores new visuals completely.
	 */
	public boolean accept(FormVisualS2C payload, long nowTick, ClientConfig.VfxDetail detail,
			double viewerX, double viewerY, double viewerZ) {
		if (payload == null || detail == null || detail == ClientConfig.VfxDetail.OFF) {
			return false;
		}
		FormVisualS2C.Action action = payload.action();
		if (action == null || action == FormVisualS2C.Action.UNKNOWN) {
			return false;
		}
		String form = normalizeForm(payload.form());
		if (!ownsForm(form)) {
			return false;
		}
		currentTick = Math.max(currentTick, nowTick);
		switch (action) {
			case START -> {
				EffectVfxProfile profile = EffectVfxRegistry.resolvePath(payload.effect());
				double dx = payload.dx();
				double dy = payload.dy();
				double dz = payload.dz();
				double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
				int rawDuration = payload.durationTicks();
				int defaultDuration = FORM_BEAM.equals(form)
						? BEAM_DEFAULT_DURATION_TICKS : CHAIN_DEFAULT_DURATION_TICKS;
				// Beams get a 19-tick (0.95s) lifecycle, overriding the legacy
				// 6-tick SHORT_VISUAL_TICKS floor so Snap-In/Peak/Dissolve can finish.
				int duration = rawDuration > defaultDuration ? rawDuration : defaultDuration;
				duration = Math.max(1, Math.min(MAX_DURATION_TICKS, duration));
				double reach = Math.max(payload.visualReach(), length);
				double cullDistance = cullDistanceFor(reach);
				ActiveVisual visual = new ActiveVisual(
						payload.visualId(), nextSequence++, form, payload.effect(), payload.mutation(),
						profile, payload.x(), payload.y(), payload.z(), dx, dy, dz, length,
						payload.weight(), payload.magnitude(), payload.weightScale(),
						duration, nowTick, reach, cullDistance);
				active.remove(payload.visualId());
				active.put(payload.visualId(), visual);
				evictOverflowVisuals(viewerX, viewerY, viewerZ);
			}
			case PULSE, IMPACT -> {
				ActiveVisual existing = active.get(payload.visualId());
				EffectVfxProfile profile = existing != null
						? existing.profile()
						: EffectVfxRegistry.resolvePath(payload.effect());
				String effect = existing != null ? existing.effect() : payload.effect();
				String mutation = existing != null ? existing.mutation() : payload.mutation();
				float weightScale = existing != null ? existing.weightScale() : payload.weightScale();
				double magnitude = existing != null ? existing.magnitude() : payload.magnitude();
				double defaultRadius = FORM_BEAM.equals(form) ? 0.55 * weightScale : 0.35 * weightScale;
				double radius = payload.radius() > 0.0 ? payload.radius() : defaultRadius;
				double reach = Math.max(radius, payload.visualReach());
				double cullDistance = cullDistanceFor(reach);
				addOneShot(new OneShot(nextSequence++, payload.visualId(), form, effect, mutation,
						profile, payload.x(), payload.y(), payload.z(), radius, payload.count(),
						weightScale, magnitude, ONE_SHOT_DURATION_TICKS, nowTick, reach, cullDistance));
			}
			case END -> active.remove(payload.visualId());
			default -> {
				return false;
			}
		}
		return true;
	}

	private void evictOverflowVisuals(double viewerX, double viewerY, double viewerZ) {
		boolean hasViewer = isFiniteViewer(viewerX, viewerY, viewerZ);
		while (active.size() > MAX_ACTIVE_VISUALS) {
			ActiveVisual victim = null;
			double victimScore = -1.0;
			for (ActiveVisual candidate : active.values()) {
				double score = hasViewer ? distanceSqToSegment(candidate, viewerX, viewerY, viewerZ) : 0.0;
				if (victim == null
						|| score > victimScore + 1.0E-6
						|| (Math.abs(score - victimScore) <= 1.0E-6
						&& candidate.sequence() < victim.sequence())) {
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

	private void addOneShot(OneShot shot) {
		while (oneShots.size() >= MAX_ONE_SHOTS) {
			oneShots.remove(0);
		}
		oneShots.add(shot);
	}

	/**
	 * Advances expiry and produces this tick's bounded particle requests.
	 * Viewer coordinates apply the extent-aware cull distance to particles.
	 */
	public List<ParticleSpawn> tick(long nowTick, ClientConfig.VfxDetail detail) {
		return tick(nowTick, detail, Double.NaN, Double.NaN, Double.NaN);
	}

	public List<ParticleSpawn> tick(long nowTick, ClientConfig.VfxDetail detail,
			double viewerX, double viewerY, double viewerZ) {
		currentTick = Math.max(currentTick, nowTick);
		for (Iterator<Map.Entry<Long, ActiveVisual>> iterator = active.entrySet().iterator(); iterator.hasNext(); ) {
			if (iterator.next().getValue().expired(currentTick)) {
				iterator.remove();
			}
		}
		oneShots.removeIf(shot -> shot.expired(currentTick));
		int budget = maxParticlesPerTick(detail);
		tickParticleBudget = 0L;
		if (budget <= 0) {
			return List.of();
		}
		boolean hasViewer = isFiniteViewer(viewerX, viewerY, viewerZ);
		List<ParticleSpawn> particles = new ArrayList<>(Math.min(budget, 32));

		for (OneShot shot : oneShots) {
			if (shot.particlesEmitted) {
				continue;
			}
			shot.particlesEmitted = true;
			if (particles.size() >= budget) {
				continue;
			}
			if (hasViewer && distanceSqPoint(shot.x(), shot.y(), shot.z(), viewerX, viewerY, viewerZ)
					> shot.cullDistance() * shot.cullDistance()) {
				continue;
			}
			int base = detail == ClientConfig.VfxDetail.FULL ? 8 : 3;
			double density = clamp(shot.profile().particleDensityMultiplier(), 0.1, 3.0);
			int count = (int) Math.round(base * Math.min(1.5, density));
			count = Math.max(1, Math.min(detail == ClientConfig.VfxDetail.FULL ? 12 : 4, count));
			for (int i = 0; i < count && particles.size() < budget; i++) {
				particles.add(oneShotParticle(shot, i, count, detail));
			}
		}

		for (ActiveVisual visual : active.values()) {
			if (particles.size() >= budget) {
				break;
			}
			if (visual.expired(currentTick)) {
				continue;
			}
			if (hasViewer && distanceSqToSegment(visual, viewerX, viewerY, viewerZ)
					> visual.cullDistance() * visual.cullDistance()) {
				continue;
			}
			int cadence = detail == ClientConfig.VfxDetail.FULL ? 1 : 3;
			if (Math.floorMod(currentTick + visual.visualId(), cadence) != 0L) {
				continue;
			}
			double density = clamp(visual.profile().particleDensityMultiplier(), 0.1, 3.0);
			int base = detail == ClientConfig.VfxDetail.FULL ? 3 : 2;
			int want = (int) Math.round(base * density);
			int cap = detail == ClientConfig.VfxDetail.FULL
					? MAX_PARTICLES_PER_VISUAL_FULL : MAX_PARTICLES_PER_VISUAL_REDUCED;
			want = Math.max(1, Math.min(cap, want));
			for (int i = 0; i < want && particles.size() < budget; i++) {
				long seed = visual.visualId() * 131L + visual.sequence() * 17L
						+ visual.startedAtTick() * 7L + currentTick * 29L + i * 13L + 0x9E3779B97F4A7C15L;
				particles.add(activeParticle(visual, i, want, seed, detail, currentTick));
			}
		}
		tickParticleBudget = particles.size();
		return Collections.unmodifiableList(particles);
	}

	/**
	 * Builds an immutable draw snapshot during extraction. Visuals beyond the
	 * extent-aware cull distance from the camera are omitted.
	 */
	public SpellRenderState.Snapshot extract(long nowTick, float partialTick,
			ClientConfig.VfxDetail detail, double cameraX, double cameraY, double cameraZ, long gameTime) {
		if (detail == null || detail == ClientConfig.VfxDetail.OFF) {
			return SpellRenderState.Snapshot.empty(detail, gameTime);
		}
		boolean hasCamera = isFiniteViewer(cameraX, cameraY, cameraZ);
		float partial = Math.max(0.0f, Math.min(1.0f, Float.isFinite(partialTick) ? partialTick : 0.0f));
		List<SpellRenderState.Item> items = new ArrayList<>();
		for (ActiveVisual visual : active.values()) {
			if (visual.expired(nowTick)) {
				continue;
			}
			if (hasCamera && distanceSqToSegment(visual, cameraX, cameraY, cameraZ)
					> visual.cullDistance() * visual.cullDistance()) {
				continue;
			}
			float ageTicks = Math.min(visual.durationTicks(),
					Math.max(0.0f, (nowTick - visual.startedAtTick()) + partial));
			float progress = clamp01(ageTicks / Math.max(1, visual.durationTicks()));
			SpellRenderState.Kind kind = visual.isBeam()
					? SpellRenderState.Kind.BEAM : SpellRenderState.Kind.CHAIN;
			items.add(new SpellRenderState.Item(
					visual.visualId(), visual.sequence(), kind, visual.form(), visual.effect(),
					visual.mutation(), visual.profile(), visual.x(), visual.y(), visual.z(),
					visual.dx(), visual.dy(), visual.dz(), visual.length(), visual.weight(),
					visual.magnitude(), visual.weightScale(), 0.0, 0, ageTicks,
					visual.durationTicks(), progress, ageTicks / 20.0f));
		}
		for (OneShot shot : oneShots) {
			if (shot.expired(nowTick)) {
				continue;
			}
			if (hasCamera && distanceSqPoint(shot.x(), shot.y(), shot.z(), cameraX, cameraY, cameraZ)
					> shot.cullDistance() * shot.cullDistance()) {
				continue;
			}
			float ageTicks = Math.min(shot.durationTicks(),
					Math.max(0.0f, (nowTick - shot.startedAtTick()) + partial));
			float progress = clamp01(ageTicks / Math.max(1, shot.durationTicks()));
			items.add(new SpellRenderState.Item(
					shot.visualId(), shot.sequence(), SpellRenderState.Kind.IMPACT, shot.form(),
					shot.effect(), shot.mutation(), shot.profile(), shot.x(), shot.y(), shot.z(),
					0.0, 0.0, 0.0, 0.0, 0, shot.magnitude(), shot.weightScale(), shot.radius(),
					shot.count(), ageTicks, shot.durationTicks(), progress, ageTicks / 20.0f));
		}
		return new SpellRenderState.Snapshot(items, cameraX, cameraY, cameraZ, detail, gameTime);
	}

	private static ParticleSpawn activeParticle(ActiveVisual visual, int index, int count, long seed,
			ClientConfig.VfxDetail detail, long nowTick) {
		double a = noise(seed);
		double b = noise(seed + 5L);
		double c = noise(seed + 11L);
		double d = noise(seed + 23L);
		Identifier ambient = visual.profile().ambientParticle();
		Identifier impact = visual.profile().impactParticle();
		double[] basis = orthonormalBasis(visual.dx(), visual.dy(), visual.dz());
		double length = visual.length();
		double fx = basis[0];
		double fy = basis[1];
		double fz = basis[2];
		double rx = basis[3];
		double ry = basis[4];
		double rz = basis[5];
		double ux = basis[6];
		double uy = basis[7];
		double uz = basis[8];

		double fraction;
		boolean useImpact;
		if (visual.isBeam()) {
			if (index == count - 1 && (count > 1 || (seed & 1L) == 0L)) {
				fraction = 0.86 + 0.13 * a;
				useImpact = true;
			} else if (index == 0 && count > 1) {
				fraction = 0.02 + 0.10 * a;
				useImpact = false;
			} else {
				fraction = clamp((index + 0.5) / Math.max(1, count)
						+ (b - 0.5) * 0.25 / Math.max(1, count), 0.0, 1.0);
				useImpact = false;
			}
		} else {
			// Chain: sample across the full hop with a sin(pi*u) kink envelope.
			if (index == count - 1 && (count > 1 || (seed & 1L) == 0L)) {
				fraction = 0.88 + 0.10 * a;
				useImpact = true;
			} else if (index == 0 && count > 1) {
				fraction = 0.02 + 0.10 * a;
				useImpact = false;
			} else {
				fraction = clamp((index + 0.5) / Math.max(1, count)
						+ (b - 0.5) * 0.20 / Math.max(1, count), 0.0, 1.0);
				useImpact = false;
			}
		}
		double px = visual.x() + visual.dx() * fraction;
		double py = visual.y() + visual.dy() * fraction;
		double pz = visual.z() + visual.dz() * fraction;
		double envelope = visual.isChain() ? Math.sin(Math.PI * fraction) : 0.0;
		double spread = visual.isBeam()
				? (detail == ClientConfig.VfxDetail.FULL ? 0.20 : 0.14) * visual.weightScale()
				: clamp(length * 0.14, 0.16, 0.85) * envelope;
		double offR = (c - 0.5) * 2.0 * spread;
		double offU = (d - 0.5) * 2.0 * spread;
		if (visual.isChain()) {
			double crackle = noise(seed ^ 0xC2B2AE3D27D4EB4FL) * 2.0 - 1.0;
			offR += crackle * spread * 0.35;
		}
		double x = px + rx * offR + ux * offU;
		double y = py + ry * offR + uy * offU;
		double z = pz + rz * offR + uz * offU;
		double speed = visual.isBeam()
				? (detail == ClientConfig.VfxDetail.FULL ? 0.06 : 0.04)
				: (detail == ClientConfig.VfxDetail.FULL ? 0.10 : 0.06);
		double vx = fx * speed + rx * offR * 0.12;
		double vy = fy * speed + uy * offU * 0.12 + 0.01;
		double vz = fz * speed + rz * offR * 0.12;
		Identifier id = useImpact && impact != null ? impact : (ambient != null ? ambient : impact);
		return new ParticleSpawn(x, y, z, vx, vy, vz, id);
	}

	private static ParticleSpawn oneShotParticle(OneShot shot, int index, int count,
			ClientConfig.VfxDetail detail) {
		long seed = shot.visualId() * 97L + shot.sequence() * 31L + index * 13L + shot.startedAtTick() * 3L;
		double a = noise(seed);
		double b = noise(seed + 1L);
		double c = noise(seed + 2L);
		double d = noise(seed + 3L);
		double angle = a * Math.PI * 2.0;
		double extent = Math.max(0.0, shot.radius());
		double radial;
		if (extent > 0.0) {
			// Guarantee the outer shell is sampled so bursts visually span the
			// full resolved radius at every detail tier.
			double fraction = index == 0 ? 0.88 + 0.10 * b
					: Math.sqrt((index + 0.5) / Math.max(1.0, count)) * (0.55 + 0.30 * b);
			radial = extent * Math.min(1.0, Math.max(0.0, fraction));
		} else {
			radial = 0.35 * (0.15 + 0.5 * b);
		}
		double speed = detail == ClientConfig.VfxDetail.FULL ? 0.16 : 0.10;
		double outward = detail == ClientConfig.VfxDetail.FULL
				? Math.max(speed, extent * 0.025) : speed * 0.6;
		Identifier primary = shot.profile().impactParticle();
		Identifier secondary = shot.profile().ambientParticle();
		Identifier id = (index & 1) == 0
				? (primary != null ? primary : secondary)
				: (secondary != null ? secondary : primary);
		return new ParticleSpawn(
				shot.x() + Math.cos(angle) * radial,
				shot.y() + 0.10 + 0.40 * c,
				shot.z() + Math.sin(angle) * radial,
				Math.cos(angle) * outward * (0.7 + 0.5 * c),
				0.06 + 0.08 * d,
				Math.sin(angle) * outward * (0.7 + 0.5 * d),
				id);
	}

	private static double distanceSqToSegment(ActiveVisual visual, double px, double py, double pz) {
		double dx = visual.dx();
		double dy = visual.dy();
		double dz = visual.dz();
		double lenSq = dx * dx + dy * dy + dz * dz;
		double t;
		if (lenSq < 1.0E-8) {
			t = 0.0;
		} else {
			t = ((px - visual.x()) * dx + (py - visual.y()) * dy + (pz - visual.z()) * dz) / lenSq;
			t = Math.max(0.0, Math.min(1.0, t));
		}
		double cx = visual.x() + dx * t;
		double cy = visual.y() + dy * t;
		double cz = visual.z() + dz * t;
		return distanceSqPoint(cx, cy, cz, px, py, pz);
	}

	private static double distanceSqPoint(double ax, double ay, double az,
			double bx, double by, double bz) {
		double dx = ax - bx;
		double dy = ay - by;
		double dz = az - bz;
		return dx * dx + dy * dy + dz * dz;
	}

	/** Returns {@code [fx,fy,fz, rx,ry,rz, ux,uy,uz]} for a segment direction. */
	private static double[] orthonormalBasis(double dx, double dy, double dz) {
		double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
		double fx;
		double fy;
		double fz;
		if (length < 1.0E-8) {
			fx = 0.0;
			fy = 0.0;
			fz = 1.0;
		} else {
			fx = dx / length;
			fy = dy / length;
			fz = dz / length;
		}
		// right = normalize(cross(forward, worldUp)) with vertical fallback.
		double brx;
		double bry;
		double brz;
		if (Math.abs(fy) > 0.95) {
			// cross(forward, (1, 0, 0)) = (0, fz, -fy)
			brx = 0.0;
			bry = fz;
			brz = -fy;
		} else {
			// cross(forward, (0, 1, 0)) = (-fz, 0, fx)
			brx = -fz;
			bry = 0.0;
			brz = fx;
		}
		double brLen = Math.sqrt(brx * brx + bry * bry + brz * brz);
		if (brLen < 1.0E-8) {
			brx = 1.0;
			bry = 0.0;
			brz = 0.0;
		} else {
			brx /= brLen;
			bry /= brLen;
			brz /= brLen;
		}
		// up = cross(right, forward)
		double ux = bry * fz - brz * fy;
		double uy = brz * fx - brx * fz;
		double uz = brx * fy - bry * fx;
		double upLen = Math.sqrt(ux * ux + uy * uy + uz * uz);
		if (upLen < 1.0E-8) {
			ux = 0.0;
			uy = 1.0;
			uz = 0.0;
		} else {
			ux /= upLen;
			uy /= upLen;
			uz /= upLen;
		}
		return new double[]{ fx, fy, fz, brx, bry, brz, ux, uy, uz };
	}

	private static boolean isFiniteViewer(double x, double y, double z) {
		return Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z);
	}

	private static String normalizeForm(@Nullable String rawForm) {
		if (rawForm == null) {
			return "";
		}
		String value = rawForm.trim().toLowerCase(Locale.ROOT);
		int colon = value.indexOf(':');
		if (colon >= 0) {
			value = value.substring(colon + 1);
		}
		return value;
	}

	private static double noise(long seed) {
		long z = seed * 0x9E3779B97F4A7C15L + 0x632BE59BD9B4E019L;
		z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
		z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
		z = z ^ (z >>> 31);
		return (z >>> 11) * 0x1.0p-53;
	}

	private static double clamp(double value, double min, double max) {
		return Math.max(min, Math.min(max, value));
	}

	private static float clamp01(float value) {
		if (!Float.isFinite(value)) {
			return 0.0f;
		}
		return value < 0.0f ? 0.0f : value > 1.0f ? 1.0f : value;
	}
}
