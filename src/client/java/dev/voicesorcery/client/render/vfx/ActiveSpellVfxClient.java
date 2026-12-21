package dev.voicesorcery.client.render.vfx;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import dev.voicesorcery.client.render.vfx.ActiveSpellVfxManager.ParticleSpawn;
import dev.voicesorcery.client.voice.ClientConfig;
import dev.voicesorcery.network.FormVisualS2C;

import net.fabricmc.fabric.api.client.rendering.v1.world.WorldExtractionContext;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.CameraRenderState;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Client glue for the migrated Beam/Chain VFX. Receives bounded payloads,
 * drives {@link ActiveSpellVfxManager} tick/particle budgets, captures an
 * immutable extraction snapshot on {@code WorldRenderEvents.END_EXTRACTION},
 * captures frame camera state during {@code AFTER_ENTITIES}, and draws
 * {@link SpellRenderState} in the late framegraph pass after clouds/weather
 * (so clouds never overlay the spell geometry). Cleared by
 * {@link FormVisualClient} on disconnect, world/dimension change and stop.
 */
public final class ActiveSpellVfxClient {
	private static final ActiveSpellVfxManager MANAGER = new ActiveSpellVfxManager();
	private static final SpellVoxelParticleSystem PARTICLES = new SpellVoxelParticleSystem();
	private static final Set<Long> EMITTED_ONE_SHOTS = new HashSet<>();
	private static final Set<Long> EMITTED_START_VISUALS = new HashSet<>();
	/** Deduplicates the single hero Detonate puff/burst per visualId across START + IMPACT. */
	private static final Set<Long> EMITTED_DETONATE_VISUAL_IDS = new HashSet<>();
	private static final Map<Long, Integer> CHAIN_CRACKLE_STEPS = new HashMap<>();
	private static volatile SpellRenderState.Snapshot lastSnapshot = SpellRenderState.Snapshot.empty();
	private static volatile float lastParticlePartialTick;
	private static volatile double[] lastCameraBasis = WardFirstPersonCue.identityBasis();
	/**
	 * Copy of the AFTER_ENTITIES frame camera pose (camera-relative modelview
	 * transform). The late post-cloud VFX pass and offscreen bloom capture reuse
	 * it so geometry stays pixel-aligned with the frame camera.
	 */
	private static volatile @Nullable PoseStack.Pose lastFrameCameraPose;
	/**
	 * Copy of the AFTER_ENTITIES camera render state (position + orientation)
	 * used to billboard/face spell geometry in the late post-cloud pass.
	 */
	private static volatile @Nullable CameraRenderState lastFrameCameraState;
	/**
	 * First-person beam voxel streams skip this much of the shaft ahead of the
	 * hand muzzle so near-camera orbit cubes cannot swing across the viewport as
	 * a second ring/beam. Clamped to 35% of short point-blank beams.
	 */
	static final double FIRST_PERSON_VOXEL_START_TRIM = 1.25;
	/** Maximum downward ray distance for floor bounce decals. */
	private static final double GROUND_SEARCH_DEPTH = 5.0;
	/** Deeper floor search so grounded Zone fields and Detonate hoops snap to terrain. */
	private static final double GROUND_FIELD_SEARCH_DEPTH = 8.0;
	/** Discards vertices for dark non-additive cores during bloom capture. */
	private static final VertexConsumer NO_OP_CONSUMER = new VertexConsumer() {
		@Override
		public VertexConsumer addVertex(float x, float y, float z) {
			return this;
		}

		@Override
		public VertexConsumer setColor(int r, int g, int b, int a) {
			return this;
		}

		@Override
		public VertexConsumer setColor(int color) {
			return this;
		}

		@Override
		public VertexConsumer setUv(float u, float v) {
			return this;
		}

		@Override
		public VertexConsumer setUv1(int u, int v) {
			return this;
		}

		@Override
		public VertexConsumer setUv2(int u, int v) {
			return this;
		}

		@Override
		public VertexConsumer setNormal(float x, float y, float z) {
			return this;
		}

		@Override
		public VertexConsumer setLineWidth(float width) {
			return this;
		}
	};

	private ActiveSpellVfxClient() {
	}

	public static ActiveSpellVfxManager manager() {
		return MANAGER;
	}

	public static SpellVoxelParticleSystem particleSystem() {
		return PARTICLES;
	}

	public static SpellRenderState.Snapshot lastSnapshot() {
		return lastSnapshot;
	}

	/** Forms owned by the new renderer during migration (Beam + Chain + Batch A/B). */
	public static boolean ownsForm(@Nullable String rawForm) {
		if (rawForm == null) {
			return false;
		}
		String value = rawForm.trim().toLowerCase(Locale.ROOT);
		int colon = value.indexOf(':');
		if (colon >= 0) {
			value = value.substring(colon + 1);
		}
		return ActiveSpellVfxManager.ownsForm(value);
	}

	public static void accept(FormVisualS2C payload, long localTick, ClientConfig.VfxDetail detail,
			double viewerX, double viewerY, double viewerZ) {
		MANAGER.accept(payload, localTick, detail, viewerX, viewerY, viewerZ);
	}

	/** Client end-tick: expire visuals and spawn bounded particles. */
	public static void tick(@Nullable Minecraft client, long localTick, ClientConfig.VfxDetail detail) {
		if (client == null) {
			return;
		}
		ClientLevel level = client.level;
		if (level == null) {
			if (MANAGER.activeCount() > 0 || MANAGER.oneShotCount() > 0 || PARTICLES.isActive()
					|| !EMITTED_ONE_SHOTS.isEmpty() || !EMITTED_START_VISUALS.isEmpty()
					|| !EMITTED_DETONATE_VISUAL_IDS.isEmpty()
					|| !CHAIN_CRACKLE_STEPS.isEmpty()) {
				clear();
			}
			return;
		}
		Vec3 viewer = client.player != null ? client.player.position() : null;
		double vx = viewer == null ? Double.NaN : viewer.x;
		double vy = viewer == null ? Double.NaN : viewer.y;
		double vz = viewer == null ? Double.NaN : viewer.z;
		List<ParticleSpawn> spawns = MANAGER.tick(localTick, detail, vx, vy, vz,
				wardViewResolver(1.0f));
		pruneGeckoStates();
		if (detail == null || detail == ClientConfig.VfxDetail.OFF) {
			PARTICLES.tick(1.0f / 20.0f, detail);
			PARTICLES.clear();
			EMITTED_ONE_SHOTS.clear();
			EMITTED_START_VISUALS.clear();
			EMITTED_DETONATE_VISUAL_IDS.clear();
			CHAIN_CRACKLE_STEPS.clear();
			return;
		}
		// Emit BEFORE advancing the voxel simulation: freshly spawned cubes
		// therefore reach the renderer with ageSec > 0 and a non-zero pop-in
		// scale on their very first frame instead of progress=0 -> scale=0.
		PARTICLES.setDetail(detail);
		PARTICLES.setViewer(vx, vy, vz);
		emitVoxelEffects(client, localTick, detail, vx, vy, vz);
		PARTICLES.tick(1.0f / 20.0f, detail);
		if (spawns.isEmpty()) {
			return;
		}
		for (ParticleSpawn spawn : spawns) {
			ParticleOptions option = resolveParticle(spawn.particleId());
			level.addParticle(option, spawn.x(), spawn.y(), spawn.z(),
					spawn.vx(), spawn.vy(), spawn.vz());
		}
	}

	/** Deterministic emissive preset drivers for the R2 voxel/flipbook pools. */
	private static void emitVoxelEffects(@Nullable Minecraft client, long tick,
			ClientConfig.VfxDetail detail, double viewerX, double viewerY, double viewerZ) {
		boolean full = detail == ClientConfig.VfxDetail.FULL;
		boolean firstPersonCamera = isLocalFirstPersonCamera(client);
		Vec3 firstPersonEye = firstPersonCamera && client != null && client.player != null
				? client.player.getEyePosition() : null;
		int firstPersonPlayerId = firstPersonEye != null && client != null && client.player != null
				? client.player.getId() : -1;
		double[] firstPersonBasis = null;
		if (firstPersonEye != null && client != null && client.player != null) {
			Vec3 look = client.player.getLookAngle();
			if (look.lengthSqr() > 1.0E-8) {
				firstPersonBasis = SpellGeometryUtil.orthonormalBasis(look.x, look.y, look.z);
			}
		}
		int mainArmSide = mainArmSide(client);
		Set<Long> liveVisualIds = new HashSet<>();
		for (ActiveSpellVfxManager.ActiveVisual visual : MANAGER.activeVisuals()) {
			if (visual == null || visual.expired(tick)) {
				continue;
			}
			long visualId = visual.visualId();
			liveVisualIds.add(visualId);
			String form = visual.form();
			EffectVfxProfile profile = visual.profile();
			double reach = visual.reach();
			if (ActiveSpellVfxManager.FORM_BEAM.equals(form)) {
				emitBeamActiveVoxels(visual, tick, detail, full, firstPersonEye,
						firstPersonPlayerId, firstPersonBasis, mainArmSide, reach);
			} else if (ActiveSpellVfxManager.FORM_CHAIN.equals(form)) {
				emitChainActiveVoxels(visual, tick, detail, full, reach);
			} else if (ActiveSpellVfxManager.FORM_FLICK.equals(form)) {
				if (emissionCadence(tick, visualId, full ? 2 : 4)) {
					double tipX = visual.x() + visual.dx() * visual.length();
					double tipY = visual.y() + visual.dy() * visual.length();
					double tipZ = visual.z() + visual.dz() * visual.length();
					double burstRadius = Math.max(0.35,
							(visual.radius() > 0.05 ? visual.radius() * 0.6
									: 0.55 * visual.weightScale()));
					PARTICLES.emitRadialVoxelBurst(visualId, tick, profile,
							tipX, tipY, tipZ, burstRadius, full ? 4 : 2, reach);
					if (full && Math.floorMod(tick + visualId, 5L) == 0L) {
						PARTICLES.emitFlipbook(visualId, tick, profile, tipX, tipY, tipZ,
								SpellVoxelParticleSystem.Sheet.SPARK,
								0.42f, 0.74f, 0.22f, 0.0f, true, true, reach);
					}
				}
			} else if (ActiveSpellVfxManager.FORM_CONE.equals(form)
					|| ActiveSpellVfxManager.FORM_SPLIT.equals(form)
					|| ActiveSpellVfxManager.FORM_PIERCE.equals(form)) {
				if (emissionCadence(tick, visualId, full ? 1 : 2)) {
					double length = Math.max(0.35, visual.length());
					int count = full ? (ActiveSpellVfxManager.FORM_SPLIT.equals(form) ? 4 : 3) : 2;
					double radius = Math.max(0.08,
							(ActiveSpellVfxManager.FORM_CONE.equals(form) ? 0.24 : 0.16)
									* visual.weightScale());
					PARTICLES.emitBeamHelixVoxels(visualId, tick, profile,
							visual.x(), visual.y(), visual.z(),
							visual.dx(), visual.dy(), visual.dz(),
							length, count, radius, reach);
				}
			} else if (ActiveSpellVfxManager.FORM_BLINK.equals(form)) {
				// Blink R4: supercharged departure/arrival voxel cube swarms,
				// SPARK pops and long-range CORE/MID breadcrumb trail on first tick.
				if (EMITTED_START_VISUALS.add(visualId)) {
					emitBlinkVoxels(PARTICLES, visualId, tick, profile,
							visual.x(), visual.y(), visual.z(),
							visual.dx(), visual.dy(), visual.dz(),
							visual.radius(), visual.weightScale(), detail, reach);
				}
			} else if (ActiveSpellVfxManager.FORM_DETONATE.equals(form)) {
				// Detonate R4: ONE dynamically scaled hero puff + debris burst.
				// Deduplicated per visualId against the IMPACT one-shot path.
				if (EMITTED_START_VISUALS.add(visualId)) {
					double detRadius = visual.radius() > 0.05
							? visual.radius() : ActiveSpellVfxManager.DETONATE_DEFAULT_RADIUS;
					long tickSeed = visual.startedAtTick() >= 0L ? visual.startedAtTick() : tick;
					emitDetonateVoxelsOnce(EMITTED_DETONATE_VISUAL_IDS, PARTICLES, visualId,
							tickSeed, profile, visual.x(), visual.y(), visual.z(),
							detRadius, visual.weightScale(), detail, reach);
				}
			} else if (ActiveSpellVfxManager.FORM_ZONE.equals(form)
					|| ActiveSpellVfxManager.FORM_SIGIL.equals(form)
					|| ActiveSpellVfxManager.FORM_WARD.equals(form)
					|| ActiveSpellVfxManager.FORM_SKYFALL.equals(form)
					|| ActiveSpellVfxManager.FORM_AURA.equals(form)) {
				if (emissionCadence(tick, visualId, full ? 1 : 2)) {
					double fallbackRadius = switch (form) {
						case ActiveSpellVfxManager.FORM_SIGIL -> ActiveSpellVfxManager.SIGIL_DEFAULT_EXTENT;
						case ActiveSpellVfxManager.FORM_WARD -> ActiveSpellVfxManager.WARD_DEFAULT_EXTENT;
						case ActiveSpellVfxManager.FORM_SKYFALL -> ActiveSpellVfxManager.SKYFALL_DEFAULT_EXTENT;
						case ActiveSpellVfxManager.FORM_AURA -> ActiveSpellVfxManager.AURA_DEFAULT_EXTENT;
						default -> 2.0;
					};
					double radius = visual.radius() > 0.05 ? visual.radius() : fallbackRadius;
					int count = full ? 5 : 2;
					PARTICLES.emitRisingMotes(visualId, tick, profile,
							visual.x(), visual.y(), visual.z(), radius, count, true, reach);
				}
			}
		}
		EMITTED_START_VISUALS.retainAll(liveVisualIds);
		CHAIN_CRACKLE_STEPS.keySet().retainAll(liveVisualIds);
		Set<Long> liveShotKeys = new HashSet<>();
		for (ActiveSpellVfxManager.OneShot shot : MANAGER.oneShots()) {
			if (shot == null) {
				continue;
			}
			long key = shotKey(shot);
			liveShotKeys.add(key);
			if (!EMITTED_ONE_SHOTS.add(key)) {
				continue;
			}
			emitOneShotVoxels(shot, tick, detail);
		}
		EMITTED_ONE_SHOTS.retainAll(liveShotKeys);
	}

	/**
	 * Beam R3 emission: fast-forward tumbling 3D voxel cubes streaming along the
	 * shaft during Snap-In / Peak Sustain (t &lt; 0.62), plus one-shot spawn pops
	 * (muzzle SPARK, impact BURST + SPARK flipbooks and a lively radial burst).
	 */
	private static void emitBeamActiveVoxels(ActiveSpellVfxManager.ActiveVisual visual,
			long tick, ClientConfig.VfxDetail detail, boolean full,
			@Nullable Vec3 firstPersonEye, int firstPersonPlayerId,
			double[] firstPersonBasis, int mainArmSide, double reach) {
		long visualId = visual.visualId();
		EffectVfxProfile profile = visual.profile();
		double rawLength = visual.length();
		boolean selfFirstPerson = isSelfFirstPersonBeam(visual.casterEntityId(), firstPersonPlayerId,
				firstPersonEye, visual.x(), visual.y(), visual.z());
		// Use the same resolved visual start as BeamGeometryBuilder so the voxel
		// swarm never spawns at the raw eye origin in first person or before the
		// non-first-person 0.65-block muzzle trim.
		double[] startOffset = BeamGeometryBuilder.resolveVisualStart(
				visual.dx(), visual.dy(), visual.dz(), rawLength, selfFirstPerson,
				mainArmSide, selfFirstPerson ? firstPersonBasis : null);
		double sx = visual.x() + startOffset[0];
		double sy = visual.y() + startOffset[1];
		double sz = visual.z() + startOffset[2];
		double vx = visual.dx() - startOffset[0];
		double vy = visual.dy() - startOffset[1];
		double vz = visual.dz() - startOffset[2];
		double visualLength = Math.sqrt(vx * vx + vy * vy + vz * vz);
		if (visualLength < 1.0E-4) {
			sx = visual.x();
			sy = visual.y();
			sz = visual.z();
			vx = visual.dx();
			vy = visual.dy();
			vz = visual.dz();
			visualLength = rawLength;
		}
		double invLength = visualLength > 1.0E-8 ? 1.0 / visualLength : 0.0;
		double nx = vx * invLength;
		double ny = vy * invLength;
		double nz = vz * invLength;
		float ageTicks = Math.max(0.0f, (tick - visual.startedAtTick()));
		float progress = SpellGeometryUtil.clamp01(ageTicks / Math.max(1.0f, visual.durationTicks()));
		double ws = visual.weightScale();
		double swarmWs = selfFirstPerson
				? Math.min(ws, BeamGeometryBuilder.FIRST_PERSON_WEIGHT_CAP) : ws;
		double swarmTrim = beamSwarmTrim(visualLength, selfFirstPerson);
		double swarmStartX = sx + nx * swarmTrim;
		double swarmStartY = sy + ny * swarmTrim;
		double swarmStartZ = sz + nz * swarmTrim;
		double swarmLength = Math.max(0.35, visualLength - swarmTrim);
		boolean firstTick = EMITTED_START_VISUALS.add(visualId);
		if (firstTick) {
			// Immediate spawn seed: clamp(round(length * 3.8), 22, 60) tumbling
			// 3D cube sparks spread across the whole shaft (FULL; ~35% REDUCED).
			int seedCount = beamSpawnSeedCount(rawLength, detail);
			if (seedCount > 0) {
				PARTICLES.emitBeamOrbitSwarm(visualId, tick, profile,
						swarmStartX, swarmStartY, swarmStartZ, nx, ny, nz,
						swarmLength, seedCount, swarmWs, true, reach);
			}
		}
		if (progress < 0.62f) {
			int streamCount = beamStreamVoxelCount(visualId, tick, detail);
			if (streamCount > 0) {
				PARTICLES.emitBeamOrbitSwarm(visualId, tick, profile,
						swarmStartX, swarmStartY, swarmStartZ, nx, ny, nz,
						swarmLength, streamCount, swarmWs, false, reach);
			}
		}
		if (!firstTick) {
			return;
		}
		float roll = (float) (unitHash(visualId, tick, 0x51A7L) * Math.PI * 2.0);
		// Muzzle SPARK pop (skipped in first person so casting never blinds the view)
		// plus subtle muzzle sparks.
		if (!selfFirstPerson) {
			PARTICLES.emitFlipbook(visualId, tick, profile, sx, sy, sz,
					SpellVoxelParticleSystem.Sheet.SPARK,
					(float) (0.42 * ws), (float) (0.72 * ws), 0.26f, roll, true, true, reach);
			PARTICLES.emitRadialVoxelBurst(visualId, tick + 11L, profile, sx, sy, sz,
					Math.max(0.18, 0.24 * ws), scaledDetailCount(4, detail), reach);
		}
		// Bolder impact BURST + SPARK flipbook pop and lively radial cube burst.
		double ex = visual.x() + visual.dx();
		double ey = visual.y() + visual.dy();
		double ez = visual.z() + visual.dz();
		PARTICLES.emitFlipbook(visualId, tick + 1L, profile, ex, ey, ez,
				SpellVoxelParticleSystem.Sheet.BURST,
				(float) (1.05 * ws), (float) (1.70 * ws), 0.42f, roll * 0.7f,
				true, true, reach);
		PARTICLES.emitFlipbook(visualId, tick + 2L, profile, ex, ey, ez,
				SpellVoxelParticleSystem.Sheet.SPARK,
				(float) (0.78 * ws), (float) (1.20 * ws), 0.28f, -roll,
				true, true, reach);
		PARTICLES.emitRadialVoxelBurst(visualId, tick + 3L, profile, ex, ey, ez,
				Math.max(0.55, 0.75 * ws), scaledDetailCount(24, detail), reach);
	}

	/**
	 * Chain R3 emission: endpoint SPARK flipbooks + tiny radial burst on hop
	 * spawn, then 1-2 fast-tumbling CORE/MID voxel cubes popped off a random
	 * quantized elbow on every 12 FPS crackle step.
	 */
	private static void emitChainActiveVoxels(ActiveSpellVfxManager.ActiveVisual visual,
			long tick, ClientConfig.VfxDetail detail, boolean full, double reach) {
		long visualId = visual.visualId();
		EffectVfxProfile profile = visual.profile();
		double rawLength = visual.length();
		double ax = visual.x();
		double ay = visual.y();
		double az = visual.z();
		double bx = ax + visual.dx();
		double by = ay + visual.dy();
		double bz = az + visual.dz();
		double ws = visual.weightScale();
		float roll = (float) (unitHash(visualId, tick, 0xC4A7L) * Math.PI * 2.0);
		if (EMITTED_START_VISUALS.add(visualId)) {
			PARTICLES.emitFlipbook(visualId, tick, profile, ax, ay, az,
					SpellVoxelParticleSystem.Sheet.SPARK,
					(float) (0.40 * ws), (float) (0.68 * ws), 0.24f, roll,
					true, true, reach);
			PARTICLES.emitFlipbook(visualId, tick + 1L, profile, bx, by, bz,
					SpellVoxelParticleSystem.Sheet.SPARK,
					(float) (0.50 * ws), (float) (0.78 * ws), 0.26f, -roll,
					true, true, reach);
			PARTICLES.emitRadialVoxelBurst(visualId, tick + 2L, profile, bx, by, bz,
					Math.max(0.25, 0.35 * ws), scaledDetailCount(6, detail), reach);
		}
		float ageSec = Math.max(0.0f, (tick - visual.startedAtTick()) / 20.0f);
		int step = ChainGeometryBuilder.crackleStep(ageSec);
		Integer lastStep = CHAIN_CRACKLE_STEPS.get(visualId);
		if (lastStep != null && lastStep.intValue() == step) {
			return;
		}
		CHAIN_CRACKLE_STEPS.put(visualId, step);
		int segments = ChainGeometryBuilder.segmentCount(rawLength, detail);
		if (segments <= 1) {
			return;
		}
		int interiorCount = segments - 1;
		double h = unitHash(visualId, step, 0x12F0C4L);
		int elbowIndex = 1 + (int) Math.floorMod((long) Math.floor(h * interiorCount * 1000.0),
				interiorCount);
		double[] elbow = ChainGeometryBuilder.elbowWorldPosition(visualId, step, elbowIndex,
				segments, ax, ay, az, visual.dx(), visual.dy(), visual.dz(), rawLength);
		int crackleCount = full ? (h > 0.5 ? 2 : 1) : 1;
		PARTICLES.emitChainCrackleVoxels(visualId, tick * 31L + step, profile,
				elbow[0], elbow[1], elbow[2], crackleCount, reach);
	}

	/**
	 * Immediate Beam spawn-seed cube count: {@code clamp(round(length * 3.8),
	 * 22, 60)} at FULL, ~35% at REDUCED, 0 at OFF.
	 */
	static int beamSpawnSeedCount(double length, ClientConfig.VfxDetail detail) {
		if (detail == null || detail == ClientConfig.VfxDetail.OFF) {
			return 0;
		}
		double safeLength = Double.isFinite(length)
				? Math.max(0.35, Math.min(64.0, length)) : 4.0;
		int fullCount = Math.max(22, Math.min(60, (int) Math.round(safeLength * 3.8)));
		if (detail == ClientConfig.VfxDetail.FULL) {
			return fullCount;
		}
		return Math.max(1, (int) Math.round(fullCount * 0.35));
	}

	/**
	 * Per-tick Beam swarm stream count during Snap-In/Sustain (t &lt; 0.62):
	 * 3-5 fresh cubes per tick at FULL, ~35% at REDUCED, 0 at OFF.
	 */
	static int beamStreamVoxelCount(long visualId, long tick, ClientConfig.VfxDetail detail) {
		if (detail == null || detail == ClientConfig.VfxDetail.OFF) {
			return 0;
		}
		int fullCount = 3 + (int) Math.floor(unitHash(visualId, tick, 0x57EA3L) * 3.0);
		fullCount = Math.max(3, Math.min(5, fullCount));
		if (detail == ClientConfig.VfxDetail.FULL) {
			return fullCount;
		}
		return Math.max(1, (int) Math.round(fullCount * 0.35));
	}

	/** Detail-tier scaling for discrete burst/pop counts (~35% REDUCED, OFF 0). */
	static int scaledDetailCount(int fullCount, ClientConfig.VfxDetail detail) {
		if (detail == null || detail == ClientConfig.VfxDetail.OFF || fullCount <= 0) {
			return 0;
		}
		if (detail == ClientConfig.VfxDetail.FULL) {
			return fullCount;
		}
		return Math.max(1, (int) Math.round(fullCount * 0.35));
	}

	private static boolean isLocalFirstPersonCamera(@Nullable Minecraft client) {
		if (client == null || client.options == null || client.player == null) {
			return false;
		}
		Entity cameraEntity = client.getCameraEntity();
		return cameraEntity == client.player && client.options.getCameraType().isFirstPerson();
	}

	/**
	 * Near-camera trim for the first-person beam voxel stream. The orbit cubes
	 * would otherwise swing around the shaft only ~0.7 blocks from the eye,
	 * projecting as a second large ring/beam across the screen.
	 */
	static double beamSwarmTrim(double visualLength, boolean selfFirstPerson) {
		if (!selfFirstPerson || !Double.isFinite(visualLength) || visualLength <= 0.0) {
			return 0.0;
		}
		return Math.min(FIRST_PERSON_VOXEL_START_TRIM, visualLength * 0.35);
	}

	/**
	 * First-person Beam ownership for voxel emission. Real payloads carry the
	 * caster entity id, so beam aim/seek direction and later camera turns can
	 * never flip a self cast out of first-person presentation. Eye proximity is
	 * only a fallback for legacy/debug payloads without caster identity.
	 */
	static boolean isSelfFirstPersonBeam(int casterEntityId, int localPlayerId,
			@Nullable Vec3 firstPersonEye, double originX, double originY, double originZ) {
		if (firstPersonEye == null) {
			return false;
		}
		if (casterEntityId >= 0) {
			return localPlayerId >= 0 && casterEntityId == localPlayerId;
		}
		double dx = originX - firstPersonEye.x;
		double dy = originY - firstPersonEye.y;
		double dz = originZ - firstPersonEye.z;
		return Double.isFinite(dx) && Double.isFinite(dy) && Double.isFinite(dz)
				&& dx * dx + dy * dy + dz * dz <= 1.5 * 1.5;
	}

	private static int mainArmSide(@Nullable Minecraft client) {
		if (client != null && client.player != null
				&& client.player.getMainArm() == HumanoidArm.LEFT) {
			return -1;
		}
		return 1;
	}

	/** Clamped build-size factor used to scale the single Detonate hero puff. */
	static float detonateSizeFactor(double weightScale) {
		double ws = Double.isFinite(weightScale)
				? Math.max(0.75, Math.min(2.25, weightScale)) : 1.0;
		return (float) Math.max(0.80, Math.min(1.35, 0.85 + 0.18 * (ws - 1.0)));
	}

	/** Resolved blast radius used for the hero puff, SPARK pop and debris burst. */
	static float detonateBurstRadius(double radius) {
		return Math.max(1.2f, DetonateGeometryBuilder.resolvedRadius(radius));
	}

	/**
	 * 100%-density Detonate debris count: {@code clamp(round(28 + R * 12),
	 * 48, 160)} at FULL, ~35% at REDUCED, 0 at OFF.
	 */
	static int detonateBurstVoxelCount(double burstRadius, ClientConfig.VfxDetail detail) {
		if (detail == null || detail == ClientConfig.VfxDetail.OFF) {
			return 0;
		}
		double r = Double.isFinite(burstRadius) ? Math.max(0.0, burstRadius) : 1.0;
		int fullCount = (int) Math.max(48.0, Math.min(160.0,
				Math.round(28.0 + r * 12.0)));
		if (detail == ClientConfig.VfxDetail.FULL) {
			return fullCount;
		}
		return Math.max(1, (int) Math.round(fullCount * 0.35));
	}

	/**
	 * Emits the ONE Detonate hero BURST puff (+ FULL-only SPARK flash pop) and
	 * the full-radius 100%-density debris burst. Deduplicated per visualId so a
	 * START ActiveVisual and an IMPACT OneShot sharing the id never double-fire.
	 */
	static int emitDetonateVoxelsOnce(Set<Long> emittedVisualIds,
			SpellVoxelParticleSystem system, long visualId, long tickSeed,
			EffectVfxProfile profile, double x, double y, double z,
			double radius, double weightScale, ClientConfig.VfxDetail detail, double reach) {
		if (emittedVisualIds == null || system == null) {
			return 0;
		}
		if (!emittedVisualIds.add(visualId)) {
			return 0;
		}
		return emitDetonateVoxels(system, visualId, tickSeed, profile,
				x, y, z, radius, weightScale, detail, reach);
	}

	static int emitDetonateVoxels(SpellVoxelParticleSystem system, long visualId, long tickSeed,
			EffectVfxProfile profile, double x, double y, double z,
			double radius, double weightScale, ClientConfig.VfxDetail detail, double reach) {
		if (system == null || detail == null || detail == ClientConfig.VfxDetail.OFF) {
			return 0;
		}
		float burstRadius = detonateBurstRadius(radius);
		float sizeFactor = detonateSizeFactor(weightScale);
		float startScale = burstRadius * 0.95f * sizeFactor;
		float endScale = burstRadius * 2.15f * sizeFactor;
		double puffY = y + Math.max(0.25, burstRadius * 0.18);
		int spawned = 0;
		// Exactly ONE dynamically scaled 8-frame BURST billboard (no puff ring).
		spawned += system.emitFlipbook(visualId, tickSeed, profile, x, puffY, z,
				SpellVoxelParticleSystem.Sheet.BURST,
				startScale, endScale, 0.58f, 0.0f, true, true, reach);
		if (detail == ClientConfig.VfxDetail.FULL) {
			// One quick frame-0 SPARK flash pop at the blast origin.
			spawned += system.emitFlipbook(visualId, tickSeed + 1L, profile, x, puffY, z,
					SpellVoxelParticleSystem.Sheet.SPARK,
					burstRadius * 0.45f, burstRadius * 1.10f, 0.24f, 0.0f,
					true, true, reach);
		}
		int debris = detonateBurstVoxelCount(burstRadius, detail);
		if (debris > 0) {
			spawned += system.emitRadialVoxelBurst(visualId, tickSeed, profile,
					x, y, z, burstRadius, debris, reach);
		}
		return spawned;
	}

	/** Blink departure suction cube count: 24 FULL / 9 REDUCED / 0 OFF. */
	static int blinkDepartureCount(ClientConfig.VfxDetail detail) {
		if (detail == null || detail == ClientConfig.VfxDetail.OFF) {
			return 0;
		}
		return detail == ClientConfig.VfxDetail.FULL ? 24 : 9;
	}

	/** Blink arrival exploding cube count: 36 FULL / 12 REDUCED / 0 OFF. */
	static int blinkArrivalCount(ClientConfig.VfxDetail detail) {
		if (detail == null || detail == ClientConfig.VfxDetail.OFF) {
			return 0;
		}
		return detail == ClientConfig.VfxDetail.FULL ? 36 : 12;
	}

	/**
	 * Long-range Blink breadcrumb count: FULL detail and distance &gt;= 2.0
	 * blocks only, {@code clamp(round(distance * 2.0), 6, 20)}.
	 */
	static int blinkBreadcrumbCount(double distance, ClientConfig.VfxDetail detail) {
		if (detail != ClientConfig.VfxDetail.FULL || !Double.isFinite(distance)
				|| distance < 2.0) {
			return 0;
		}
		return (int) Math.max(6.0, Math.min(20.0, Math.round(distance * 2.0)));
	}

	/**
	 * Emits the Blink first-tick cube swarms + SPARK pops: 24/9 inward suction
	 * cubes at departure waist height, 36/12 outward exploding cubes at arrival
	 * waist height, bold arrival SPARK pop and FULL-only breadcrumb sparks for
	 * long teleports.
	 */
	static int emitBlinkVoxels(SpellVoxelParticleSystem system, long visualId, long tickSeed,
			EffectVfxProfile profile, double x, double y, double z,
			double dx, double dy, double dz, double radius, double weightScale,
			ClientConfig.VfxDetail detail, double reach) {
		if (system == null || detail == null || detail == ClientConfig.VfxDetail.OFF) {
			return 0;
		}
		float extent = BlinkGeometryBuilder.resolvedExtent(radius);
		double ax = x + dx;
		double ay = y + dy;
		double az = z + dz;
		int spawned = 0;
		int departure = blinkDepartureCount(detail);
		if (departure > 0) {
			spawned += system.emitInwardVoxelSuction(visualId, tickSeed, profile,
					x, y + 1.0, z, extent, departure, reach);
			spawned += system.emitFlipbook(visualId, tickSeed, profile,
					x, y + 1.0, z, SpellVoxelParticleSystem.Sheet.SPARK,
					extent * 0.45f, extent * 0.85f, 0.22f, 0.0f, true, true, reach);
		}
		int arrival = blinkArrivalCount(detail);
		if (arrival > 0) {
			spawned += system.emitRadialVoxelBurst(visualId, tickSeed + 1L, profile,
					ax, ay + 1.0, az, Math.max(0.90, extent), arrival, reach);
			spawned += system.emitFlipbook(visualId, tickSeed + 1L, profile,
					ax, ay + 1.0, az, SpellVoxelParticleSystem.Sheet.SPARK,
					extent * 0.65f, extent * 1.45f, 0.28f, 0.0f, true, true, reach);
		}
		double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
		int crumbs = blinkBreadcrumbCount(distance, detail);
		if (crumbs > 0) {
			spawned += system.emitBlinkBreadcrumbs(visualId, tickSeed + 2L, profile,
					x, y + 1.0, z, ax, ay + 1.0, az, crumbs, reach);
		}
		return spawned;
	}

	private static void emitOneShotVoxels(ActiveSpellVfxManager.OneShot shot, long tick,
			ClientConfig.VfxDetail detail) {
		boolean full = detail == ClientConfig.VfxDetail.FULL;
		long visualId = shot.visualId();
		long tickSeed = shot.startedAtTick() >= 0L ? shot.startedAtTick() : tick;
		EffectVfxProfile profile = shot.profile();
		String form = shot.form();
		double reach = shot.reach();
		double radius = shot.radius() > 0.05 ? shot.radius() : Math.max(0.55, shot.weightScale());
		if (ActiveSpellVfxManager.FORM_DETONATE.equals(form)) {
			double detRadius = shot.radius() > 0.05
					? shot.radius() : ActiveSpellVfxManager.DETONATE_DEFAULT_RADIUS;
			emitDetonateVoxelsOnce(EMITTED_DETONATE_VISUAL_IDS, PARTICLES, visualId,
					tickSeed, profile, shot.x(), shot.y(), shot.z(),
					detRadius, shot.weightScale(), detail, reach);
			return;
		}
		if (ActiveSpellVfxManager.FORM_BEAM.equals(form)) {
			// Beam IMPACT one-shot: bolder BURST + SPARK flipbook pop and lively burst.
			double burstRadius = radius;
			PARTICLES.emitRadialVoxelBurst(visualId, tickSeed, profile,
					shot.x(), shot.y(), shot.z(), burstRadius,
					scaledDetailCount(24, detail), reach);
			float roll = (float) (unitHash(visualId, tickSeed, 0x9B1E7L) * Math.PI * 2.0);
			float burstStart = (float) Math.max(0.70, Math.min(2.0, burstRadius * 0.85));
			PARTICLES.emitFlipbook(visualId, tickSeed + 1L, profile,
					shot.x(), shot.y() + 0.06, shot.z(),
					SpellVoxelParticleSystem.Sheet.BURST,
					burstStart, burstStart * 1.55f, 0.40f, roll, true, true, reach);
			float sparkStart = (float) Math.max(0.48, Math.min(1.35, burstRadius * 0.55));
			PARTICLES.emitFlipbook(visualId, tickSeed + 2L, profile,
					shot.x(), shot.y() + 0.05, shot.z(),
					SpellVoxelParticleSystem.Sheet.SPARK,
					sparkStart, sparkStart * 1.30f, 0.26f, -roll, true, true, reach);
			return;
		}
		int count = full ? 34 : 12;
		if (ActiveSpellVfxManager.FORM_CHAIN.equals(form)) {
			count = full ? 22 : 8;
		} else if (shot.isZonePulse() && ActiveSpellVfxManager.FORM_ZONE.equals(form)) {
			count = full ? 26 : 10;
		}
		double burstRadius = shot.radius() > 0.05
				? Math.max(0.45, shot.radius()) : Math.max(0.55, shot.weightScale());
		PARTICLES.emitRadialVoxelBurst(visualId, tickSeed, profile,
				shot.x(), shot.y(), shot.z(), burstRadius, count, reach);
		boolean chain = ActiveSpellVfxManager.FORM_CHAIN.equals(form);
		float spriteScale = chain ? 0.62f
				: (float) Math.max(0.65, Math.min(2.2, burstRadius * 0.45));
		PARTICLES.emitFlipbook(visualId, tickSeed + 1L, profile,
				shot.x(), shot.y() + 0.05, shot.z(),
				SpellVoxelParticleSystem.Sheet.SPARK,
				spriteScale * 0.80f, spriteScale * 1.25f, chain ? 0.24f : 0.30f,
				0.0f, true, true, reach);
		if (shot.isZonePulse() && ActiveSpellVfxManager.FORM_ZONE.equals(form)) {
			PARTICLES.emitFlipbook(visualId, tickSeed + 2L, profile,
					shot.x(), shot.y() + 0.10, shot.z(),
					SpellVoxelParticleSystem.Sheet.BURST,
					(float) Math.min(2.5, burstRadius * 0.45),
					(float) Math.min(3.5, burstRadius * 0.80), 0.42f,
					0.0f, true, true, reach);
		}
	}

	private static boolean emissionCadence(long tick, long visualId, int cadence) {
		return cadence <= 1 || Math.floorMod(tick + visualId, cadence) == 0L;
	}

	private static long shotKey(ActiveSpellVfxManager.OneShot shot) {
		return shot.visualId() * 0x9E3779B97F4A7C15L
				^ shot.sequence() * 0xBF58476D1CE4E5B9L
				^ shot.startedAtTick() * 0x94D049BB133111EBL;
	}

	private static double unitHash(long a, long b, long salt) {
		long z = a * 0x9E3779B97F4A7C15L ^ b * 0xBF58476D1CE4E5B9L
				^ salt * 0x94D049BB133111EBL;
		z ^= z >>> 30;
		z *= 0xBF58476D1CE4E5B9L;
		z ^= z >>> 27;
		z *= 0x94D049BB133111EBL;
		z ^= z >>> 31;
		return (z >>> 11) * 0x1.0p-53;
	}

	/**
	 * Raycasts down up to 3 blocks from a world point to the nearest solid
	 * floor surface; returns {@link Double#NaN} when no floor is nearby.
	 */
	private static double findGroundY(@Nullable ClientLevel level, double x, double y, double z) {
		return findGroundY(level, x, y, z, GROUND_SEARCH_DEPTH);
	}

	private static double findGroundY(@Nullable ClientLevel level, double x, double y, double z,
			double depth) {
		if (level == null) {
			return Double.NaN;
		}
		try {
			Vec3 from = new Vec3(x, y + 0.05, z);
			Vec3 to = new Vec3(x, y - Math.max(0.5, depth), z);
			ClipContext clip = new ClipContext(from, to, ClipContext.Block.COLLIDER,
					ClipContext.Fluid.NONE, CollisionContext.empty());
			BlockHitResult hit = level.clip(clip);
			if (hit != null && hit.getType() == HitResult.Type.BLOCK) {
				return hit.getLocation().y;
			}
		} catch (RuntimeException ignored) {
			// Unloaded/transitioning chunks simply skip the floor decal.
		}
		return Double.NaN;
	}

	private static ParticleOptions resolveParticle(@Nullable Identifier id) {
		if (id != null) {
			try {
				ParticleType<?> type = BuiltInRegistries.PARTICLE_TYPE.getValue(id);
				if (type instanceof SimpleParticleType simple) {
					return simple;
				}
			} catch (RuntimeException ignored) {
				// Unknown/modded particle id: fall back safely.
			}
		}
		return ParticleTypes.ENCHANT;
	}

	private static ActiveSpellVfxManager.WardViewResolver wardViewResolver(float partialTick) {
		Minecraft client = Minecraft.getInstance();
		ClientLevel level = client != null ? client.level : null;
		LocalPlayer player = client != null ? client.player : null;
		boolean firstPerson = client != null && client.options != null
				&& client.options.getCameraType().isFirstPerson();
		Entity cameraEntity = client != null ? client.getCameraEntity() : null;
		boolean localCamera = player != null && cameraEntity == player;
		int localPlayerId = player != null ? player.getId() : -1;
		return new ClientWardViewResolver(level, localPlayerId,
				firstPerson && localCamera, partialTick);
	}

	private static final class ClientWardViewResolver implements ActiveSpellVfxManager.WardViewResolver {
		private final @Nullable ClientLevel level;
		private final int localPlayerId;
		private final boolean selfFirstPerson;
		private final float partialTick;

		ClientWardViewResolver(@Nullable ClientLevel level, int localPlayerId,
				boolean selfFirstPerson, float partialTick) {
			this.level = level;
			this.localPlayerId = localPlayerId;
			this.selfFirstPerson = selfFirstPerson;
			this.partialTick = partialTick;
		}

		@Override
		public ActiveSpellVfxManager.@Nullable WardAnchor sampleAnchor(int casterEntityId) {
			if (level == null || casterEntityId < 0) {
				return null;
			}
			Entity entity = level.getEntity(casterEntityId);
			if (entity == null || entity.isRemoved()) {
				return null;
			}
			Vec3 pos = entity.getPosition(partialTick);
			Vec3 view = entity.getViewVector(partialTick);
			return new ActiveSpellVfxManager.WardAnchor(pos.x, pos.y, pos.z,
					view.x, view.y, view.z);
		}

		@Override
		public boolean isSelfFirstPerson(int casterEntityId) {
			return selfFirstPerson && casterEntityId >= 0 && casterEntityId == localPlayerId;
		}

		@Override
		public boolean isFirstPersonCamera() {
			return selfFirstPerson;
		}
	}

	/** Extraction phase: builds an immutable draw snapshot for this frame. */
	public static void extract(@Nullable WorldExtractionContext context) {
		ClientConfig.VfxDetail detail = FormVisualClient.currentDetail();
		long gameTime = FormVisualClient.localTick();
		if (context == null || detail == null || detail == ClientConfig.VfxDetail.OFF) {
			lastSnapshot = SpellRenderState.Snapshot.empty(detail, gameTime);
			lastParticlePartialTick = 0.0f;
			return;
		}
		try {
			if (context.worldState() != null) {
				gameTime = context.worldState().gameTime;
			}
		} catch (RuntimeException ignored) {
			// Keep local tick fallback.
		}
		Vec3 camera = null;
		try {
			if (context.camera() != null) {
				camera = context.camera().position();
			}
		} catch (RuntimeException ignored) {
			camera = null;
		}
		if (camera == null) {
			try {
				if (context.worldState() != null && context.worldState().cameraRenderState != null) {
					camera = context.worldState().cameraRenderState.pos;
				}
			} catch (RuntimeException ignored) {
				camera = null;
			}
		}
		if (camera == null) {
			lastSnapshot = SpellRenderState.Snapshot.empty(detail, gameTime);
			lastParticlePartialTick = 0.0f;
			return;
		}
		// Sub-tick animation time drives smooth full-framerate motion instead of
		// stepping at 20 Hz. Prefer the exact 1.21.11 extraction tick delta.
		float partialTick = Float.NaN;
		try {
			if (context.tickCounter() != null) {
				partialTick = context.tickCounter().getGameTimeDeltaPartialTick(false);
			}
		} catch (RuntimeException ignored) {
			partialTick = Float.NaN;
		}
		if (!Float.isFinite(partialTick)) {
			try {
				Minecraft minecraft = Minecraft.getInstance();
				if (minecraft != null) {
					partialTick = minecraft.getDeltaTracker().getGameTimeDeltaPartialTick(false);
				}
			} catch (RuntimeException ignored) {
				partialTick = Float.NaN;
			}
		}
		if (!Float.isFinite(partialTick)) {
			partialTick = 0.0f;
		}
		lastParticlePartialTick = partialTick;
		lastSnapshot = MANAGER.extract(FormVisualClient.localTick(), partialTick, detail,
				camera.x, camera.y, camera.z, gameTime, wardViewResolver(partialTick));
	}

	/**
	 * AFTER_ENTITIES phase: records the immutable snapshot's frame camera pose
	 * and orientation. Actual drawing is deferred to the late post-cloud pass
	 * (see {@link #renderLatePass()}) so the cloud framegraph pass cannot
	 * blend over spell geometry.
	 */
	public static void captureFrameState(@Nullable WorldRenderContext context) {
		if (context == null || context.matrices() == null) {
			lastFrameCameraPose = null;
			lastFrameCameraState = null;
			return;
		}
		SpellRenderState.Snapshot snapshot = lastSnapshot;
		if (snapshot == null || snapshot.detail() == ClientConfig.VfxDetail.OFF
				|| FormVisualClient.currentDetail() == ClientConfig.VfxDetail.OFF
				|| (snapshot.isEmpty() && !PARTICLES.isActive())) {
			lastFrameCameraPose = null;
			lastFrameCameraState = null;
			return;
		}
		lastFrameCameraPose = context.matrices().last().copy();
		lastFrameCameraState = copyCameraRenderState(cameraRenderState(context, snapshot), snapshot);
	}

	/**
	 * Late framegraph pass draw (after clouds/weather): renders the immutable
	 * snapshot plus vanilla offscreen bloom, then flushes all batches.
	 */
	public static void renderLatePass() {
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft == null) {
			return;
		}
		SpellRenderState.Snapshot snapshot = lastSnapshot;
		PoseStack.Pose pose = lastFrameCameraPose;
		CameraRenderState cameraState = lastFrameCameraState;
		if (snapshot == null || pose == null || snapshot.detail() == ClientConfig.VfxDetail.OFF) {
			return;
		}
		if (FormVisualClient.currentDetail() == ClientConfig.VfxDetail.OFF) {
			return;
		}
		if (snapshot.isEmpty() && !PARTICLES.isActive()) {
			return;
		}
		PoseStack matrices = new PoseStack();
		matrices.last().set(pose);
		CameraRenderState lateCamera = cameraState != null
				? cameraState : copyCameraRenderState(null, snapshot);
		minecraft.gameRenderer.getLighting().setupFor(Lighting.Entry.LEVEL);
		MultiBufferSource.BufferSource consumers = minecraft.renderBuffers().bufferSource();
		renderSnapshot(snapshot, matrices, consumers, false, lateCamera);
		consumers.endBatch();
		// Vanilla offscreen bloom (bypassed under Iris) composites after the
		// cloud/weather passes so its glow is not dimmed by clouds either.
		SpellBloomRenderer.renderLatePass();
	}

	/** Saved AFTER_ENTITIES frame camera pose for late-pass/bloom capture parity. */
	static @Nullable PoseStack.Pose frameCameraPose() {
		PoseStack.Pose pose = lastFrameCameraPose;
		return pose == null ? null : pose.copy();
	}

	private static CameraRenderState cameraRenderState(@Nullable WorldRenderContext context,
			SpellRenderState.Snapshot snapshot) {
		try {
			if (context != null && context.worldState() != null
					&& context.worldState().cameraRenderState != null) {
				return context.worldState().cameraRenderState;
			}
		} catch (RuntimeException ignored) {
			// Fall back to a minimal state below.
		}
		CameraRenderState fallback = new CameraRenderState();
		fallback.pos = new Vec3(snapshot.cameraX(), snapshot.cameraY(), snapshot.cameraZ());
		// CameraRenderState defaults orientation to an identity quaternion; keep
		// "unknown" explicit so cameraBasis() can fall back consistently.
		fallback.orientation = null;
		fallback.initialized = true;
		return fallback;
	}

	private static CameraRenderState copyCameraRenderState(@Nullable CameraRenderState source,
			SpellRenderState.Snapshot snapshot) {
		CameraRenderState copy = new CameraRenderState();
		if (source != null) {
			copy.pos = source.pos != null
					? source.pos : new Vec3(snapshot.cameraX(), snapshot.cameraY(), snapshot.cameraZ());
			copy.orientation = source.orientation != null
					? new Quaternionf(source.orientation) : null;
			copy.initialized = source.initialized;
		} else {
			copy.pos = new Vec3(snapshot.cameraX(), snapshot.cameraY(), snapshot.cameraZ());
			copy.orientation = null;
			copy.initialized = true;
		}
		return copy;
	}

	/**
	 * Renders only the additive glowing spell layers into a dedicated buffer
	 * source for the offscreen depth-aware bloom capture. Non-additive void
	 * cores (vortex/rend) are skipped so they never feed the halo.
	 */
	static void renderBloomCapture(SpellRenderState.Snapshot snapshot, PoseStack matrices,
			MultiBufferSource consumers) {
		if (snapshot == null || matrices == null || consumers == null
				|| snapshot.detail() != ClientConfig.VfxDetail.FULL) {
			return;
		}
		if (FormVisualClient.currentDetail() == ClientConfig.VfxDetail.OFF) {
			return;
		}
		if (snapshot.isEmpty() && !PARTICLES.isActive()) {
			return;
		}
		PoseStack.Pose framePose = frameCameraPose();
		if (framePose != null) {
			matrices.last().set(framePose);
		}
		// Reuse the exact camera position AND orientation captured for the main
		// draw. CameraRenderState defaults orientation to an identity quaternion,
		// so building a bare state here made the capture pass derive a world-axis
		// basis instead of the real camera basis; first-person hand offsets and
		// billboards then landed in the wrong screen location, shifting the
		// bloom source away from the visible beam.
		CameraRenderState captureCamera = copyCameraRenderState(lastFrameCameraState, snapshot);
		renderSnapshot(snapshot, matrices, consumers, true, captureCamera);
	}

	private static double[] cameraBasis(@Nullable CameraRenderState cameraState) {
		Quaternionf orientation = cameraState == null ? null : cameraState.orientation;
		if (orientation == null) {
			return WardFirstPersonCue.identityBasis();
		}
		Vector3f forward = new Vector3f(0.0f, 0.0f, -1.0f).rotate(orientation);
		Vector3f right = new Vector3f(1.0f, 0.0f, 0.0f).rotate(orientation);
		Vector3f up = new Vector3f(0.0f, 1.0f, 0.0f).rotate(orientation);
		return new double[]{
				forward.x, forward.y, forward.z,
				right.x, right.y, right.z,
				up.x, up.y, up.z
		};
	}

	private static void renderSnapshot(SpellRenderState.Snapshot snapshot, PoseStack matrices,
			MultiBufferSource consumers, boolean captureOnly, @Nullable CameraRenderState cameraState) {
		SpellRenderPipelines.init();
		EffectRampLutManager.ensureBuilt();
		boolean irisActive = SpellRenderPipelines.isIrisShaderPackActive();
		if (captureOnly && irisActive) {
			return;
		}
		if (irisActive) {
			// Spell geometry uses vanilla RenderPipelines.TRANSLUCENT_PARTICLE
			// under Iris; adapt NEW_ENTITY-style writes to PARTICLE format.
			consumers = new ParticleFormatBufferSource(consumers);
		}
		SubmitNodeCollector geckoCollector = new ImmediateSubmitCollector(consumers);
		double camX = snapshot.cameraX();
		double camY = snapshot.cameraY();
		double camZ = snapshot.cameraZ();
		Minecraft minecraft = Minecraft.getInstance();
		ClientLevel level = minecraft != null ? minecraft.level : null;
		double[] liveCameraBasis;
		if (captureOnly && (cameraState == null || cameraState.orientation == null)) {
			// Capture pass builds a minimal camera state; reuse the main view basis
			// so billboards stay aligned with the real camera orientation.
			liveCameraBasis = lastCameraBasis;
		} else {
			liveCameraBasis = cameraBasis(cameraState);
			if (!captureOnly) {
				lastCameraBasis = liveCameraBasis;
			}
		}

		for (SpellRenderState.Item item : snapshot.items()) {
			boolean selfFirstPersonWard = snapshot.isSelfFirstPersonWard(item.visualId());
			if (selfFirstPersonWard && item.kind() == SpellRenderState.Kind.IMPACT) {
				// The compact first-person cue flashes instead of a world-space
				// recoil ripple in front of the caster's camera.
				continue;
			}
			EffectVfxProfile profile = item.profile();
			EffectRampLutManager.ensureEffect(profile);
			boolean custom = false;
			RenderType coreType;
			RenderType shellType;
			if (irisActive) {
				// Iris overrides shaders by vanilla RenderPipeline identity, so
				// shaderpack mode must use vanilla's recognized core pipelines.
				coreType = SpellRenderPipelines.irisRenderType(profile);
				shellType = profile.additive()
						? coreType
						: SpellRenderPipelines.irisAdditiveRenderType(profile);
				if (coreType == null) {
					coreType = shellType;
				}
				if (shellType == null) {
					shellType = coreType;
				}
			} else {
				custom = SpellRenderPipelines.customPipelineReady()
						&& EffectRampLutManager.isBuilt(profile.id());
				coreType = custom
						? SpellRenderPipelines.customRenderType(profile)
						: SpellRenderPipelines.fallbackRenderType(profile);
				if (coreType == null) {
					coreType = SpellRenderPipelines.fallbackRenderType(profile);
					custom = false;
				}
				// Glowing sleeve/ribbons/hoops always need additive blending. For
				// additive Effects this is the same type; for translucent Effects
				// (vortex/rend) the dark core stays on the translucent pipeline.
				shellType = profile.additive() ? coreType
						: (custom
								? SpellRenderPipelines.customAdditiveRenderType(profile)
								: SpellRenderPipelines.fallbackAdditiveRenderType(profile));
				if (shellType == null) {
					shellType = profile.additive()
							? SpellRenderPipelines.fallbackRenderType(profile)
							: SpellRenderPipelines.fallbackAdditiveRenderType(profile);
				}
				if (coreType == null) {
					coreType = shellType;
				}
				if (shellType == null) {
					shellType = coreType;
				}
			}
			// Iris/fallback solid-surface parity for Beam, Blink and Detonate:
			// solid geometry (core prisms/cubes, rings, node gems, impact
			// crystals) uses the clean 1x1 white emissive surface with
			// vertex-carried Effect colors, while sparse pixel planes use the
			// thresholded/pre-tinted RGBA mask copy. This prevents the now
			// 80-85% black masks from punching holes in solid geometry and keeps
			// pixel planes as crisp floating dashes instead of a full slab.
			RenderType pixelPlaneType = null;
			if ((item.kind() == SpellRenderState.Kind.BEAM
					|| item.kind() == SpellRenderState.Kind.BLINK
					|| item.kind() == SpellRenderState.Kind.DETONATE) && !custom) {
				RenderType solidCore = SpellRenderPipelines.solidSurfaceRenderType(
						profile.additive(), irisActive);
				RenderType solidShell = SpellRenderPipelines.solidSurfaceRenderType(true, irisActive);
				if (solidCore != null) {
					coreType = solidCore;
				}
				if (solidShell != null) {
					shellType = solidShell;
				}
				pixelPlaneType = SpellRenderPipelines.pixelPlaneMaskRenderType(profile, irisActive);
			}
			if (coreType == null || shellType == null) {
				continue;
			}
			VertexConsumer coreVc;
			VertexConsumer shellVc;
			VertexConsumer pixelPlaneVc = null;
			if (captureOnly) {
				// shellType is always additive (for additive Effects it is also
				// the core pipeline; for vortex/rend it is the additive shell).
				VertexConsumer additiveVc = consumers.getBuffer(shellType);
				if (additiveVc == null) {
					continue;
				}
				shellVc = additiveVc;
				coreVc = profile.additive() ? additiveVc : NO_OP_CONSUMER;
				if (pixelPlaneType != null) {
					pixelPlaneVc = consumers.getBuffer(pixelPlaneType);
				}
			} else {
				VertexConsumer coreRaw = consumers.getBuffer(coreType);
				VertexConsumer shellRaw = shellType == coreType
						? coreRaw : consumers.getBuffer(shellType);
				if (coreRaw == null && shellRaw == null) {
					continue;
				}
				coreVc = coreRaw != null ? coreRaw : shellRaw;
				shellVc = shellRaw != null ? shellRaw : coreRaw;
				if (pixelPlaneType != null) {
					pixelPlaneVc = pixelPlaneType == shellType
							? shellVc : consumers.getBuffer(pixelPlaneType);
				}
			}
			float ageSec = item.ageSeconds();
			float scrollU;
			float scrollV;
			if (custom) {
				scrollU = (float) (profile.scrollU() * ageSec);
				scrollV = (float) (profile.scrollV() * ageSec);
			} else {
				// Vanilla fallback has only Sampler0; scroll on CPU and blend
				// both effect scroll channels into UV0.
				scrollU = (float) ((profile.scrollU() + profile.secondaryScrollU() * 0.6) * ageSec);
				scrollV = (float) ((profile.scrollV() + profile.secondaryScrollV() * 0.6) * ageSec);
			}
			double camLocalX = camX - item.x();
			double camLocalY = camY - item.y();
			double camLocalZ = camZ - item.z();
			double midpointGroundY = Double.NaN;
			double impactGroundY = Double.NaN;
			double fieldGroundY = Double.NaN;
			double auraGroundY = Double.NaN;
			if (level != null) {
				if (item.kind() == SpellRenderState.Kind.BEAM) {
					midpointGroundY = findGroundY(level,
							item.x() + item.dx() * 0.5, item.y() + item.dy() * 0.5,
							item.z() + item.dz() * 0.5);
					impactGroundY = findGroundY(level,
							item.x() + item.dx(), item.y() + item.dy(), item.z() + item.dz());
				} else if (item.kind() == SpellRenderState.Kind.IMPACT) {
					impactGroundY = findGroundY(level, item.x(), item.y(), item.z());
				} else if (item.kind() == SpellRenderState.Kind.ZONE
						|| item.kind() == SpellRenderState.Kind.ZONE_PULSE
						|| item.kind() == SpellRenderState.Kind.DETONATE) {
					fieldGroundY = findGroundY(level, item.x(), item.y(), item.z(),
							GROUND_FIELD_SEARCH_DEPTH);
				}
				if (item.kind() == SpellRenderState.Kind.AURA
						|| (item.kind() == SpellRenderState.Kind.IMPACT
								&& ActiveSpellVfxManager.FORM_AURA.equals(item.form()))) {
					auraGroundY = findGroundY(level, item.x(), item.y(), item.z());
				}
			}
			float fieldGroundLocalY = Double.isFinite(fieldGroundY)
					? (float) (fieldGroundY - item.y()) : 0.0f;
			float auraGroundLocalY = Double.isFinite(auraGroundY)
					? (float) (auraGroundY - item.y()) : -AuraGeometryBuilder.MODEL_CENTER_Y;
			VertexConsumer bloomGlowVc = null;
			VertexConsumer ringGlowVc = null;
			VertexConsumer bounceGlowVc = null;
			boolean geckoImpact = item.kind() == SpellRenderState.Kind.IMPACT
					&& (ActiveSpellVfxManager.FORM_SIGIL.equals(item.form())
							|| ActiveSpellVfxManager.FORM_WARD.equals(item.form())
							|| ActiveSpellVfxManager.FORM_SKYFALL.equals(item.form())
							|| ActiveSpellVfxManager.FORM_AURA.equals(item.form()));
			if (item.kind() == SpellRenderState.Kind.IMPACT && !geckoImpact) {
				RenderType ringGlowType = glowOverlayType(
						profile, SpellRenderPipelines.RING_MASK_TEXTURE, irisActive, custom);
				if (ringGlowType != null) {
					ringGlowVc = consumers.getBuffer(ringGlowType);
				}
			}
			// Wide blurry bloom ribbons are retired in R3: vanilla relies on the
			// offscreen SpellBloomRenderer capture and Iris uses a dedicated soft
			// RGBA halo pass (pure-white radial glow.png through emissive EYES)
			// only when a shaderpack is active.
			if (irisActive && !captureOnly
					&& (item.kind() == SpellRenderState.Kind.BEAM
							|| item.kind() == SpellRenderState.Kind.DETONATE)
					&& snapshot.detail() == ClientConfig.VfxDetail.FULL) {
				RenderType haloType = SpellRenderPipelines.irisSoftHaloRenderType();
				if (haloType != null) {
					bloomGlowVc = consumers.getBuffer(haloType);
				}
			}
			// Beam VFX no longer emits a floor bounce/ground pool. The Flick
			// impact burst keeps its legacy soft ground bounce, while Detonate
			// emits its crisp 2-band pixel scorch on bounceGlowVc OUTSIDE the
			// captureOnly bloom pass so terrain tints without blooming like lava.
			boolean flickImpact = item.kind() == SpellRenderState.Kind.IMPACT
					&& ActiveSpellVfxManager.FORM_FLICK.equals(item.form());
			boolean detonateScorch = item.kind() == SpellRenderState.Kind.DETONATE;
			if (!captureOnly && (flickImpact || detonateScorch)) {
				RenderType bounceType = glowOverlayType(
						profile, SpellRenderPipelines.SOFT_GLOW_TEXTURE, irisActive, custom);
				if (bounceType != null) {
					bounceGlowVc = consumers.getBuffer(bounceType);
				}
				if (bounceGlowVc == null && flickImpact) {
					bounceGlowVc = ringGlowVc;
				}
			}
			matrices.pushPose();
			try {
				matrices.translate((float) (item.x() - camX),
						(float) (item.y() - camY),
						(float) (item.z() - camZ));
				PoseStack.Pose pose = matrices.last();
				boolean selfFirstPersonBeam = item.kind() == SpellRenderState.Kind.BEAM
						&& snapshot.isSelfFirstPersonBeam(item.visualId());
				switch (item.kind()) {
					case BEAM -> BeamGeometryBuilder.buildBeam(shellVc, coreVc, bloomGlowVc, bounceGlowVc,
							pose, item, custom, scrollU, scrollV, camLocalX, camLocalY, camLocalZ,
							midpointGroundY, impactGroundY, snapshot.detail(), irisActive,
							selfFirstPersonBeam, mainArmSide(minecraft), liveCameraBasis,
							pixelPlaneVc);
					case CHAIN -> ChainGeometryBuilder.build(shellVc, coreVc, pose, item,
							custom, scrollU, scrollV, camLocalX, camLocalY, camLocalZ, snapshot.detail());
					case FLICK -> FlickGeometryBuilder.buildFlick(shellVc, coreVc, pose, item,
							custom, scrollU, scrollV, camLocalX, camLocalY, camLocalZ,
							snapshot.detail(), irisActive);
					case CONE -> ConeGeometryBuilder.buildCone(shellVc, coreVc, pose, item,
							custom, scrollU, scrollV, camLocalX, camLocalY, camLocalZ,
							snapshot.detail(), irisActive);
					case SPLIT -> SplitGeometryBuilder.buildBranches(shellVc, coreVc, pose, item,
							custom, scrollU, scrollV, camLocalX, camLocalY, camLocalZ,
							snapshot.detail(), irisActive);
					case PIERCE -> PierceGeometryBuilder.buildPierce(shellVc, coreVc, pose, item,
							custom, scrollU, scrollV, camLocalX, camLocalY, camLocalZ,
							snapshot.detail(), irisActive);
					case ZONE -> ZoneGeometryBuilder.buildZone(shellVc, coreVc, pose, item,
							custom, scrollU, scrollV, camLocalX, camLocalY, camLocalZ,
							fieldGroundLocalY, snapshot.detail(), irisActive);
					case ZONE_PULSE -> ZoneGeometryBuilder.buildPulse(shellVc, coreVc, pose, item,
							custom, scrollU, scrollV, camLocalX, camLocalY, camLocalZ,
							fieldGroundLocalY, snapshot.detail(), irisActive);
					case BLINK -> BlinkGeometryBuilder.buildBlink(shellVc, coreVc, pixelPlaneVc,
							pose, item, custom, scrollU, scrollV,
							camLocalX, camLocalY, camLocalZ,
							snapshot.detail(), irisActive);
					case DETONATE -> DetonateGeometryBuilder.buildDetonate(shellVc, coreVc,
							bloomGlowVc, bounceGlowVc, pose, item, custom, scrollU, scrollV,
							camLocalX, camLocalY, camLocalZ,
							fieldGroundLocalY, snapshot.detail(), irisActive, liveCameraBasis);
					case SIGIL -> {
						// Emit the 5-layer ground composition sequentially by render
						// type (bounce, dark abyss when non-additive, 3 crisp pixel
						// decals, FULL-only veil), then render the compact floating
						// GeckoLib crystal centerpiece.
						SigilGeometryBuilder.buildSigil(consumers, pose, item, coreType, shellType,
								custom, scrollU, scrollV, camLocalX, camLocalY, camLocalZ,
								snapshot.detail(), irisActive, captureOnly);
						SpellGeckoRenderer.renderVisual(item, matrices, geckoCollector, cameraState,
								snapshot.detail(), irisActive, captureOnly,
								camLocalX, camLocalY, camLocalZ);
					}
					case WARD -> {
						if (selfFirstPersonWard) {
							if (!captureOnly) {
								WardFirstPersonCue.build(shellVc, pose, item, liveCameraBasis, custom,
										scrollU, scrollV, snapshot.detail(),
										camLocalX, camLocalY, camLocalZ);
							}
						} else {
							SpellGeckoRenderer.renderVisual(item, matrices, geckoCollector, cameraState,
									snapshot.detail(), irisActive, captureOnly,
									camLocalX, camLocalY, camLocalZ);
						}
					}
					case SKYFALL -> {
						SkyfallGeometryBuilder.buildAccents(shellVc, pose, item, custom,
								scrollU, scrollV, camLocalX, camLocalY, camLocalZ,
								snapshot.detail(), irisActive);
						SkyfallGeometryBuilder.buildMeteorWakes(shellVc, pose, item, custom,
								scrollU, scrollV, camLocalX, camLocalY, camLocalZ,
								snapshot.detail(), irisActive);
						int volleyCount = Math.max(1, item.count());
						float meteorScale = SkyfallGeometryBuilder.modelScale(item.radius(),
								item.weightScale());
						float endingFade = item.ending()
								? 1.0f - SpellGeometryUtil.smoothstep(item.progress()) : 1.0f;
						for (int i = 0; i < volleyCount; i++) {
							float meteorProgress = SkyfallGeometryBuilder.descentProgress(
									item.ageTicks(), i, item.delayTicks(), item.intervalTicks());
							if (meteorProgress <= 0.0f || meteorProgress >= 1.0f) {
								continue;
							}
							double[] nose = SkyfallGeometryBuilder.meteorNoseOffset(item.visualId(), i,
									volleyCount, item.radius(), item.spacing(), meteorProgress);
							double[] spawn = SkyfallGeometryBuilder.meteorSpawnOffset(item.visualId(), i,
									item.radius());
							Quaternionf orientation = SkyfallGeometryBuilder.alignMinusYToVelocity(
									-spawn[0], -spawn[1], -spawn[2]);
							float meteorAgeSeconds = SkyfallGeometryBuilder.meteorAgeSeconds(
									item.ageTicks(), i, item.delayTicks(), item.intervalTicks());
							matrices.pushPose();
							try {
								matrices.translate((float) nose[0], (float) nose[1], (float) nose[2]);
								SpellGeckoRenderer.renderModelInstance(item.visualId(),
										1_000_000L + i, SpellGeckoRenderer.MODEL_SKYFALL, item,
										matrices, geckoCollector, cameraState, snapshot.detail(),
										irisActive, captureOnly, meteorAgeSeconds, -1.0f,
										meteorScale, orientation, endingFade);
							} finally {
								matrices.popPose();
							}
						}
					}
					case AURA -> {
						AuraGeometryBuilder.buildGroundRing(shellVc, pose, item, auraGroundLocalY,
								custom, scrollU, scrollV, camLocalX, camLocalY, camLocalZ,
								snapshot.detail(), irisActive);
						SpellGeckoRenderer.renderVisual(item, matrices, geckoCollector, cameraState,
								snapshot.detail(), irisActive, captureOnly,
								camLocalX, camLocalY, camLocalZ);
					}
					case IMPACT -> {
						if (ActiveSpellVfxManager.FORM_SIGIL.equals(item.form())) {
							SigilGeometryBuilder.buildTriggerImpact(consumers, pose, item,
									shellType, custom, scrollU, scrollV, camLocalX, camLocalY,
									camLocalZ, snapshot.detail(), irisActive, captureOnly);
						} else if (ActiveSpellVfxManager.FORM_WARD.equals(item.form())) {
							WardGeometryBuilder.buildImpactRipple(shellVc, pose, item, custom,
									scrollU, scrollV, camLocalX, camLocalY, camLocalZ,
									snapshot.detail(), irisActive);
						} else if (ActiveSpellVfxManager.FORM_SKYFALL.equals(item.form())) {
							SkyfallGeometryBuilder.buildImpactRipple(shellVc, pose, item, custom,
									scrollU, scrollV, camLocalX, camLocalY, camLocalZ,
									snapshot.detail(), irisActive);
							if (!item.isPulseEvent()) {
								float triggerAlpha = 1.0f - SpellGeometryUtil.smoothstep(item.progress());
								float triggerScale = SkyfallGeometryBuilder.modelScale(item.radius(),
										item.weightScale()) * (1.0f + 0.16f * item.progress());
								SpellGeckoRenderer.renderModelInstance(item.visualId(),
										2_000_000L + item.sequence(), SpellGeckoRenderer.MODEL_SKYFALL,
										item, matrices, geckoCollector, cameraState, snapshot.detail(),
										irisActive, captureOnly, 0.0f, 0.0f, triggerScale, null,
										triggerAlpha);
							}
						} else if (ActiveSpellVfxManager.FORM_AURA.equals(item.form())) {
							AuraGeometryBuilder.buildPulseRing(shellVc, pose, item, auraGroundLocalY,
									custom, scrollU, scrollV, camLocalX, camLocalY, camLocalZ,
									snapshot.detail(), irisActive);
						} else if (ActiveSpellVfxManager.FORM_FLICK.equals(item.form())) {
							FlickGeometryBuilder.buildImpactBurst(shellVc, coreVc, ringGlowVc,
									bounceGlowVc, pose, item, custom, scrollU, scrollV,
									camLocalX, camLocalY, camLocalZ, impactGroundY,
									snapshot.detail(), irisActive);
						} else if (ActiveSpellVfxManager.FORM_ZONE.equals(item.form())) {
							ZoneGeometryBuilder.buildPulse(shellVc, coreVc, pose, item,
									custom, scrollU, scrollV, camLocalX, camLocalY, camLocalZ,
									fieldGroundLocalY, snapshot.detail(), irisActive);
						} else {
							BeamGeometryBuilder.buildImpactFlare(shellVc, coreVc, ringGlowVc,
									bounceGlowVc, pose, item, custom, scrollU, scrollV,
									camLocalX, camLocalY, camLocalZ, impactGroundY,
									snapshot.detail(), irisActive);
						}
					}
				}
			} finally {
				matrices.popPose();
			}
		}
		SpellVoxelParticleRenderer.render(PARTICLES, matrices, consumers,
				camX, camY, camZ, liveCameraBasis, lastParticlePartialTick,
				snapshot.detail(), captureOnly, irisActive);
	}

	private static @Nullable RenderType glowOverlayType(EffectVfxProfile profile, Identifier texture,
			boolean irisActive, boolean custom) {
		return irisActive
				? SpellRenderPipelines.irisOverlayRenderType(profile, texture)
				: SpellRenderPipelines.overlayRenderType(profile, texture, custom);
	}

	private static void pruneGeckoStates() {
		Set<Long> liveVisualIds = new HashSet<>();
		for (ActiveSpellVfxManager.ActiveVisual visual : MANAGER.activeVisuals()) {
			if (visual.isGeckoForm()) {
				liveVisualIds.add(visual.visualId());
			}
		}
		for (ActiveSpellVfxManager.OneShot shot : MANAGER.oneShots()) {
			if (ActiveSpellVfxManager.FORM_SIGIL.equals(shot.form())
					|| ActiveSpellVfxManager.FORM_WARD.equals(shot.form())
					|| ActiveSpellVfxManager.FORM_SKYFALL.equals(shot.form())
					|| ActiveSpellVfxManager.FORM_AURA.equals(shot.form())) {
				liveVisualIds.add(shot.visualId());
			}
		}
		SpellGeckoRenderer.prune(liveVisualIds);
	}

	public static void clear() {
		MANAGER.clear();
		PARTICLES.clear();
		EMITTED_ONE_SHOTS.clear();
		EMITTED_START_VISUALS.clear();
		EMITTED_DETONATE_VISUAL_IDS.clear();
		CHAIN_CRACKLE_STEPS.clear();
		lastParticlePartialTick = 0.0f;
		lastCameraBasis = WardFirstPersonCue.identityBasis();
		lastFrameCameraPose = null;
		lastFrameCameraState = null;
		lastSnapshot = SpellRenderState.Snapshot.empty();
		SpellGeckoRenderer.clear();
	}

	/** World/dimension change cleanup; drops the extraction snapshot on transition. */
	public static void onWorldOrDimensionChange(@Nullable Object world, @Nullable Object dimension) {
		if (MANAGER.onWorldOrDimensionChange(world, dimension)) {
			PARTICLES.clear();
			EMITTED_ONE_SHOTS.clear();
			EMITTED_START_VISUALS.clear();
			EMITTED_DETONATE_VISUAL_IDS.clear();
			CHAIN_CRACKLE_STEPS.clear();
			lastParticlePartialTick = 0.0f;
			lastCameraBasis = WardFirstPersonCue.identityBasis();
			lastFrameCameraPose = null;
			lastFrameCameraState = null;
			lastSnapshot = SpellRenderState.Snapshot.empty();
			SpellGeckoRenderer.clear();
		}
	}

	/** Disconnect cleanup. */
	public static void onDisconnect() {
		MANAGER.onDisconnect();
		PARTICLES.clear();
		EMITTED_ONE_SHOTS.clear();
		EMITTED_START_VISUALS.clear();
		EMITTED_DETONATE_VISUAL_IDS.clear();
		CHAIN_CRACKLE_STEPS.clear();
		lastParticlePartialTick = 0.0f;
		lastCameraBasis = WardFirstPersonCue.identityBasis();
		lastFrameCameraPose = null;
		lastFrameCameraState = null;
		lastSnapshot = SpellRenderState.Snapshot.empty();
		SpellGeckoRenderer.clear();
	}

	/** Client stop cleanup. */
	public static void onClientStop() {
		MANAGER.onClientStop();
		PARTICLES.clear();
		EMITTED_ONE_SHOTS.clear();
		EMITTED_START_VISUALS.clear();
		EMITTED_DETONATE_VISUAL_IDS.clear();
		CHAIN_CRACKLE_STEPS.clear();
		lastParticlePartialTick = 0.0f;
		lastCameraBasis = WardFirstPersonCue.identityBasis();
		lastFrameCameraPose = null;
		lastFrameCameraState = null;
		lastSnapshot = SpellRenderState.Snapshot.empty();
		SpellGeckoRenderer.clear();
		GeckoEffectTextureCache.clear();
	}
}
