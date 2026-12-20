package dev.voicesorcery.client.render.vfx;

import java.util.List;
import java.util.Locale;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import dev.voicesorcery.client.render.vfx.ActiveSpellVfxManager.ParticleSpawn;
import dev.voicesorcery.client.voice.ClientConfig;
import dev.voicesorcery.network.FormVisualS2C;

import net.fabricmc.fabric.api.client.rendering.v1.world.WorldExtractionContext;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.jetbrains.annotations.Nullable;

/**
 * Client glue for the migrated Beam/Chain VFX. Receives bounded payloads,
 * drives {@link ActiveSpellVfxManager} tick/particle budgets, captures an
 * immutable extraction snapshot on {@code WorldRenderEvents.END_EXTRACTION},
 * and draws {@link SpellRenderState} during {@code AFTER_ENTITIES}. Cleared by
 * {@link FormVisualClient} on disconnect, world/dimension change and stop.
 */
public final class ActiveSpellVfxClient {
	private static final ActiveSpellVfxManager MANAGER = new ActiveSpellVfxManager();
	private static volatile SpellRenderState.Snapshot lastSnapshot = SpellRenderState.Snapshot.empty();
	/** Maximum downward ray distance for floor bounce decals. */
	private static final double GROUND_SEARCH_DEPTH = 3.0;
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
			if (MANAGER.activeCount() > 0 || MANAGER.oneShotCount() > 0) {
				clear();
			}
			return;
		}
		Vec3 viewer = client.player != null ? client.player.position() : null;
		double vx = viewer == null ? Double.NaN : viewer.x;
		double vy = viewer == null ? Double.NaN : viewer.y;
		double vz = viewer == null ? Double.NaN : viewer.z;
		List<ParticleSpawn> spawns = MANAGER.tick(localTick, detail, vx, vy, vz);
		if (detail == null || detail == ClientConfig.VfxDetail.OFF || spawns.isEmpty()) {
			return;
		}
		for (ParticleSpawn spawn : spawns) {
			ParticleOptions option = resolveParticle(spawn.particleId());
			level.addParticle(option, spawn.x(), spawn.y(), spawn.z(),
					spawn.vx(), spawn.vy(), spawn.vz());
		}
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

	/** Extraction phase: builds an immutable draw snapshot for this frame. */
	public static void extract(@Nullable WorldExtractionContext context) {
		ClientConfig.VfxDetail detail = FormVisualClient.currentDetail();
		long gameTime = FormVisualClient.localTick();
		if (context == null || detail == null || detail == ClientConfig.VfxDetail.OFF) {
			lastSnapshot = SpellRenderState.Snapshot.empty(detail, gameTime);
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
		lastSnapshot = MANAGER.extract(FormVisualClient.localTick(), partialTick, detail,
				camera.x, camera.y, camera.z, gameTime);
	}

	/** Draw phase: renders the immutable snapshot captured during extraction. */
	public static void render(@Nullable WorldRenderContext context) {
		if (context == null || context.matrices() == null || context.consumers() == null) {
			return;
		}
		SpellRenderState.Snapshot snapshot = lastSnapshot;
		if (snapshot == null || snapshot.isEmpty() || snapshot.detail() == ClientConfig.VfxDetail.OFF) {
			return;
		}
		if (FormVisualClient.currentDetail() == ClientConfig.VfxDetail.OFF) {
			return;
		}
		renderSnapshot(snapshot, context.matrices(), context.consumers(), false);
	}

	/**
	 * Renders only the additive glowing spell layers into a dedicated buffer
	 * source for the offscreen depth-aware bloom capture. Non-additive void
	 * cores (vortex/rend) are skipped so they never feed the halo.
	 */
	static void renderBloomCapture(SpellRenderState.Snapshot snapshot, PoseStack matrices,
			MultiBufferSource consumers) {
		if (snapshot == null || snapshot.isEmpty() || matrices == null || consumers == null) {
			return;
		}
		if (FormVisualClient.currentDetail() == ClientConfig.VfxDetail.OFF) {
			return;
		}
		renderSnapshot(snapshot, matrices, consumers, true);
	}

	private static void renderSnapshot(SpellRenderState.Snapshot snapshot, PoseStack matrices,
			MultiBufferSource consumers, boolean captureOnly) {
		SpellRenderPipelines.init();
		EffectRampLutManager.ensureBuilt();
		boolean irisActive = SpellRenderPipelines.isIrisShaderPackActive();
		if (captureOnly && irisActive) {
			return;
		}
		double camX = snapshot.cameraX();
		double camY = snapshot.cameraY();
		double camZ = snapshot.cameraZ();
		Minecraft minecraft = Minecraft.getInstance();
		ClientLevel level = minecraft != null ? minecraft.level : null;

		for (SpellRenderState.Item item : snapshot.items()) {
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
			if (coreType == null || shellType == null) {
				continue;
			}
			VertexConsumer coreVc;
			VertexConsumer shellVc;
			if (captureOnly) {
				// shellType is always additive (for additive Effects it is also
				// the core pipeline; for vortex/rend it is the additive shell).
				VertexConsumer additiveVc = consumers.getBuffer(shellType);
				if (additiveVc == null) {
					continue;
				}
				shellVc = additiveVc;
				coreVc = profile.additive() ? additiveVc : NO_OP_CONSUMER;
			} else {
				VertexConsumer coreRaw = consumers.getBuffer(coreType);
				VertexConsumer shellRaw = shellType == coreType
						? coreRaw : consumers.getBuffer(shellType);
				if (coreRaw == null && shellRaw == null) {
					continue;
				}
				coreVc = coreRaw != null ? coreRaw : shellRaw;
				shellVc = shellRaw != null ? shellRaw : coreRaw;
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
			}
			float fieldGroundLocalY = Double.isFinite(fieldGroundY)
					? (float) (fieldGroundY - item.y()) : 0.0f;
			VertexConsumer bloomGlowVc = null;
			VertexConsumer ringGlowVc = null;
			VertexConsumer bounceGlowVc = null;
			if (item.kind() == SpellRenderState.Kind.IMPACT) {
				RenderType ringGlowType = glowOverlayType(
						profile, SpellRenderPipelines.RING_MASK_TEXTURE, irisActive, custom);
				if (ringGlowType != null) {
					ringGlowVc = consumers.getBuffer(ringGlowType);
				}
			}
			if (item.kind() == SpellRenderState.Kind.BEAM) {
				RenderType bloomType = glowOverlayType(
						profile, SpellRenderPipelines.BEAM_GRADIENT_TEXTURE, irisActive, custom);
				if (bloomType != null) {
					bloomGlowVc = consumers.getBuffer(bloomType);
				}
			}
			if (item.kind() == SpellRenderState.Kind.BEAM
					|| item.kind() == SpellRenderState.Kind.IMPACT) {
				RenderType bounceType = glowOverlayType(
						profile, SpellRenderPipelines.SOFT_GLOW_TEXTURE, irisActive, custom);
				if (bounceType != null) {
					bounceGlowVc = consumers.getBuffer(bounceType);
				}
			}
			if (bounceGlowVc == null) {
				bounceGlowVc = bloomGlowVc != null ? bloomGlowVc : ringGlowVc;
			}
			matrices.pushPose();
			try {
				matrices.translate((float) (item.x() - camX),
						(float) (item.y() - camY),
						(float) (item.z() - camZ));
				PoseStack.Pose pose = matrices.last();
				switch (item.kind()) {
					case BEAM -> BeamGeometryBuilder.buildBeam(shellVc, coreVc, bloomGlowVc, bounceGlowVc,
							pose, item, custom, scrollU, scrollV, camLocalX, camLocalY, camLocalZ,
							midpointGroundY, impactGroundY, snapshot.detail());
					case CHAIN -> ChainGeometryBuilder.build(captureOnly ? shellVc : coreVc, pose, item,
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
					case BLINK -> BlinkGeometryBuilder.buildBlink(shellVc, coreVc, pose, item,
							custom, scrollU, scrollV, camLocalX, camLocalY, camLocalZ,
							snapshot.detail(), irisActive);
					case DETONATE -> DetonateGeometryBuilder.buildDetonate(shellVc, coreVc, pose, item,
							custom, scrollU, scrollV, camLocalX, camLocalY, camLocalZ,
							fieldGroundLocalY, snapshot.detail(), irisActive);
					case IMPACT -> {
						if (ActiveSpellVfxManager.FORM_FLICK.equals(item.form())) {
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
									camLocalX, camLocalY, camLocalZ, impactGroundY, snapshot.detail());
						}
					}
				}
			} finally {
				matrices.popPose();
			}
		}
	}

	private static @Nullable RenderType glowOverlayType(EffectVfxProfile profile, Identifier texture,
			boolean irisActive, boolean custom) {
		return irisActive
				? SpellRenderPipelines.irisOverlayRenderType(profile, texture)
				: SpellRenderPipelines.overlayRenderType(profile, texture, custom);
	}

	public static void clear() {
		MANAGER.clear();
		lastSnapshot = SpellRenderState.Snapshot.empty();
	}

	/** World/dimension change cleanup; drops the extraction snapshot on transition. */
	public static void onWorldOrDimensionChange(@Nullable Object world, @Nullable Object dimension) {
		if (MANAGER.onWorldOrDimensionChange(world, dimension)) {
			lastSnapshot = SpellRenderState.Snapshot.empty();
		}
	}

	/** Disconnect cleanup. */
	public static void onDisconnect() {
		MANAGER.onDisconnect();
		lastSnapshot = SpellRenderState.Snapshot.empty();
	}

	/** Client stop cleanup. */
	public static void onClientStop() {
		MANAGER.onClientStop();
		lastSnapshot = SpellRenderState.Snapshot.empty();
	}
}
