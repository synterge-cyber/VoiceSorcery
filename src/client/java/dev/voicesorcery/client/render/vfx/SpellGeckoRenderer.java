package dev.voicesorcery.client.render.vfx;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import com.mojang.blaze3d.vertex.PoseStack;

import dev.voicesorcery.client.voice.ClientConfig.VfxDetail;

import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

import software.bernie.geckolib.constant.dataticket.DataTicket;
import software.bernie.geckolib.renderer.GeoObjectRenderer;
import software.bernie.geckolib.renderer.base.BoneSnapshots;
import software.bernie.geckolib.renderer.base.GeoRenderState;
import software.bernie.geckolib.renderer.base.RenderPassInfo;

/**
 * Shared GeckoLib 5.4.7 VFX renderer built on {@link GeoObjectRenderer} (the
 * non-entity object renderer). Renders the Effect-remapped base model and, via
 * {@link SpellEmissiveGeoLayer}, the emissive highlight layer. No dummy
 * {@code EntityType} is registered: per-visual animatable wrappers are keyed by
 * {@code visualId} + slot and pruned when visuals expire or on lifecycle
 * cleanup.
 */
public final class SpellGeckoRenderer
		extends GeoObjectRenderer<SpellGeckoAnimatable, Object, GeoRenderState> {
	public static final DataTicket<SpellGeckoRenderData> RENDER_DATA =
			DataTicket.create("voicesorcery_gecko_render_data", SpellGeckoRenderData.class);

	public static final String FORM_SIGIL = "sigil";
	public static final String FORM_WARD = "ward";
	public static final String FORM_SKYFALL = "skyfall";
	public static final String FORM_AURA = "aura";
	public static final String MODEL_SIGIL = GeckoAnimationState.MODEL_SIGIL;
	public static final String MODEL_WARD = GeckoAnimationState.MODEL_WARD;
	public static final String MODEL_SKYFALL = GeckoAnimationState.MODEL_SKYFALL;
	public static final String MODEL_AURA = GeckoAnimationState.MODEL_AURA;

	private record VisualState(SpellGeckoAnimatable animatable, SpellGeckoRenderer renderer, String modelId) {
	}

	private record VisualKey(long visualId, long slot) {
	}

	private static final Map<String, SpellGeckoRenderer> RENDERERS = new LinkedHashMap<>();
	private static final Map<VisualKey, VisualState> VISUAL_STATES = new LinkedHashMap<>();

	private final String modelId;

	private SpellGeckoRenderer(String modelId) {
		super(new SpellGeckoModel(modelId));
		this.modelId = modelId;
		withRenderLayer(new SpellEmissiveGeoLayer(this));
	}

	public String modelId() {
		return modelId;
	}

	/** Maps a migrated hybrid form name to its GeckoLib model id. */
	public static @Nullable String modelIdForForm(@Nullable String rawForm) {
		if (rawForm == null) {
			return null;
		}
		String form = rawForm.trim().toLowerCase(java.util.Locale.ROOT);
		int colon = form.indexOf(':');
		if (colon >= 0) {
			form = form.substring(colon + 1);
		}
		return switch (form) {
			case FORM_SIGIL -> MODEL_SIGIL;
			case FORM_WARD -> MODEL_WARD;
			case FORM_SKYFALL -> MODEL_SKYFALL;
			case FORM_AURA -> MODEL_AURA;
			default -> null;
		};
	}

	public static @Nullable SpellGeckoRenderer forModel(String modelId) {
		if (modelId == null || modelId.isBlank()) {
			return null;
		}
		return RENDERERS.computeIfAbsent(modelId, SpellGeckoRenderer::new);
	}

	/**
	 * Renders one hybrid-form snapshot item into the given
	 * {@link SubmitNodeCollector} (which may wrap the world
	 * {@code MultiBufferSource} for live drawing or the offscreen bloom capture
	 * source). Honors detail tiers: FULL renders base + emissive, REDUCED renders
	 * base only (the layer skips emissive), OFF nothing.
	 */
	public static void renderVisual(SpellRenderState.Item item, PoseStack poseStack,
			SubmitNodeCollector collector, @Nullable CameraRenderState cameraState,
			@Nullable VfxDetail detail, boolean irisActive, boolean captureOnly,
			double camLocalX, double camLocalY, double camLocalZ) {
		if (item == null || poseStack == null || collector == null || detail == null
				|| detail == VfxDetail.OFF) {
			return;
		}
		String modelId = modelIdForForm(item.form());
		if (modelId == null) {
			return;
		}
		SpellGeckoRenderData data = buildRenderData(item, modelId, detail, irisActive, captureOnly,
				camLocalX, camLocalY, camLocalZ);
		if (data == null || data.alpha() <= 0.005f) {
			return;
		}
		renderWithData(item.visualId(), 0L, modelId, data, poseStack, collector, cameraState);
	}

	/**
	 * Renders a single explicit GeckoLib model instance (used for each
	 * descending Skyfall meteor and its impact trigger). The caller positions
	 * the pose stack at the meteor nose/impact point; {@code rotation} aligns the
	 * local {@code -Y} axis along the velocity.
	 */
	public static void renderModelInstance(long visualId, long slot, String modelId,
			SpellRenderState.Item item, PoseStack poseStack, SubmitNodeCollector collector,
			@Nullable CameraRenderState cameraState, @Nullable VfxDetail detail,
			boolean irisActive, boolean captureOnly, float ageSeconds,
			float triggerAgeSeconds, float modelScale, @Nullable Quaternionf rotation, float alpha) {
		if (item == null || poseStack == null || collector == null || detail == null
				|| detail == VfxDetail.OFF || modelId == null || modelId.isBlank()) {
			return;
		}
		SpellGeckoRenderData data = new SpellGeckoRenderData(modelId, item.profile(), item.mutation(),
				detail, irisActive, captureOnly, false, ageSeconds, triggerAgeSeconds, alpha,
				modelScale, 0.0f, 0.0f, 0.0f, 0.0f, false, rotation, 0.0f);
		if (data.alpha() <= 0.005f) {
			return;
		}
		renderWithData(visualId, slot, modelId, data, poseStack, collector, cameraState);
	}

	private static void renderWithData(long visualId, long slot, String modelId,
			SpellGeckoRenderData data, PoseStack poseStack, SubmitNodeCollector collector,
			@Nullable CameraRenderState cameraState) {
		SpellGeckoRenderer renderer = forModel(modelId);
		if (renderer == null) {
			return;
		}
		VisualKey key = new VisualKey(visualId, slot);
		SpellGeckoAnimatable animatable;
		synchronized (VISUAL_STATES) {
			VisualState existing = VISUAL_STATES.get(key);
			if (existing == null || !modelId.equals(existing.modelId())) {
				existing = new VisualState(new SpellGeckoAnimatable(modelId), renderer, modelId);
				VISUAL_STATES.put(key, existing);
			}
			animatable = existing.animatable();
		}
		animatable.update(data);
		CameraRenderState safeCamera = cameraState == null ? new CameraRenderState() : cameraState;
		if (MODEL_AURA.equals(modelId) && data.orbitOffsetBlocks() > 0.0f) {
			float extraOrbit = data.orbitOffsetBlocks();
			RenderPassInfo.BoneUpdater<GeoRenderState> updater =
					(pass, snapshots) -> applyAuraOrbitOffset(snapshots, extraOrbit);
			renderer.performRenderPass(animatable, null, poseStack, collector, safeCamera,
					LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, updater);
		} else {
			renderer.performRenderPass(animatable, null, poseStack, collector, safeCamera,
					LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
		}
	}

	/**
	 * Pushes the four Aura shard bodies radially outward from the model center
	 * without scaling their cubes, decoupling orbit radius from shard mesh scale.
	 * Gecko's Bedrock-compatible translation negates X when applying a bone's
	 * translation, so model +X (shard_2, rendered -X) needs a positive translateX
	 * and model -X (shard_4, rendered +X) needs a negative translateX. Z is not
	 * negated: shard_1 (+Z) uses +translateZ and shard_3 (-Z) uses -translateZ.
	 */
	private static void applyAuraOrbitOffset(BoneSnapshots snapshots, float extraBlocks) {
		if (snapshots == null || extraBlocks <= 0.0f) {
			return;
		}
		float deltaPx = extraBlocks * 16.0f;
		snapshots.get("shard_1_body").ifPresent(snapshot ->
				snapshot.setTranslation(snapshot.getTranslateX(), snapshot.getTranslateY(),
						snapshot.getTranslateZ() + deltaPx));
		snapshots.get("shard_2_body").ifPresent(snapshot ->
				snapshot.setTranslation(snapshot.getTranslateX() + deltaPx, snapshot.getTranslateY(),
						snapshot.getTranslateZ()));
		snapshots.get("shard_3_body").ifPresent(snapshot ->
				snapshot.setTranslation(snapshot.getTranslateX(), snapshot.getTranslateY(),
						snapshot.getTranslateZ() - deltaPx));
		snapshots.get("shard_4_body").ifPresent(snapshot ->
				snapshot.setTranslation(snapshot.getTranslateX() - deltaPx, snapshot.getTranslateY(),
						snapshot.getTranslateZ()));
	}

	private static @Nullable SpellGeckoRenderData buildRenderData(SpellRenderState.Item item,
			String modelId, VfxDetail detail, boolean irisActive, boolean captureOnly,
			double camLocalX, double camLocalY, double camLocalZ) {
		float progress = SpellGeometryUtil.clamp01(item.progress());
		boolean ending = item.ending();
		float endingFade = ending ? 1.0f - SpellGeometryUtil.smoothstep(progress) : 1.0f;
		float endingScale = 1.0f - 0.20f * (ending ? SpellGeometryUtil.smoothstep(progress) : 0.0f);
		float scale;
		float yaw = 0.0f;
		float pitch = 0.0f;
		float offsetY;
		float offsetZ = 0.0f;
		boolean pivotCenterY = false;
		float orbitOffsetBlocks = 0.0f;
		float alpha = endingFade;
		if (MODEL_SIGIL.equals(modelId)) {
			scale = SigilGeometryBuilder.modelScale(item.radius(), item.weightScale()) * endingScale;
			offsetY = 0.04f;
		} else if (MODEL_SKYFALL.equals(modelId)) {
			scale = SkyfallGeometryBuilder.modelScale(item.radius(), item.weightScale()) * endingScale;
			offsetY = 0.0f;
		} else if (MODEL_AURA.equals(modelId)) {
			scale = AuraGeometryBuilder.shardScale(item.radius(), item.weightScale()) * endingScale;
			offsetY = -AuraGeometryBuilder.MODEL_CENTER_Y;
			orbitOffsetBlocks = AuraGeometryBuilder.orbitBoneOffset(item.radius(), item.weightScale());
			pivotCenterY = true;
		} else {
			scale = WardGeometryBuilder.modelScale(item.radius(), item.weightScale()) * endingScale;
			yaw = WardGeometryBuilder.yawRadians(item.dx(), item.dy(), item.dz());
			pitch = WardGeometryBuilder.pitchRadians(item.dx(), item.dy(), item.dz());
			double dx = item.dx();
			double dy = item.dy();
			double dz = item.dz();
			double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
			if (!Double.isFinite(len) || len < 1.0E-8) {
				dx = 0.0;
				dy = 0.0;
				dz = 1.0;
				len = 1.0;
			}
			double nx = dx / len;
			double ny = dy / len;
			double nz = dz / len;
			float forward = WardGeometryBuilder.forwardOffset();
			double centerX = nx * forward;
			double centerY = 1.0 + ny * forward;
			double centerZ = nz * forward;
			double distX = camLocalX - centerX;
			double distY = camLocalY - centerY;
			double distZ = camLocalZ - centerZ;
			double cameraDistance = Math.sqrt(distX * distX + distY * distY + distZ * distZ);
			alpha *= WardGeometryBuilder.nearCameraAlpha(cameraDistance);
			offsetY = -WardGeometryBuilder.nearCameraDrop(cameraDistance);
			offsetZ = forward + WardGeometryBuilder.nearCameraPush(cameraDistance);
			pivotCenterY = true;
		}
		return new SpellGeckoRenderData(modelId, item.profile(), item.mutation(), detail,
				irisActive, captureOnly, ending, item.ageSeconds(), item.triggerAgeSeconds(),
				alpha, scale, yaw, pitch, offsetY, offsetZ, pivotCenterY,
				new Quaternionf(), orbitOffsetBlocks);
	}

	/** Removes animatable state for visuals that no longer exist in the manager. */
	public static void prune(@Nullable Set<Long> liveVisualIds) {
		synchronized (VISUAL_STATES) {
			if (liveVisualIds == null) {
				VISUAL_STATES.clear();
				return;
			}
			VISUAL_STATES.keySet().removeIf(key -> !liveVisualIds.contains(key.visualId()));
		}
	}

	/** Full lifecycle cleanup on disconnect, dimension change, or client stop. */
	public static void clear() {
		synchronized (VISUAL_STATES) {
			VISUAL_STATES.clear();
		}
	}

	public static int trackedVisualCount() {
		synchronized (VISUAL_STATES) {
			return VISUAL_STATES.size();
		}
	}

	@Override
	public void adjustRenderPose(RenderPassInfo<GeoRenderState> pass) {
		// GeoObjectRenderer shifts block objects by (0.5, 0.51, 0.5); VFX places
		// each model explicitly at its resolved world point instead.
	}

	@Override
	public int getRenderColor(SpellGeckoAnimatable animatable, Object renderObject, float partialTick) {
		float alpha = animatable == null ? 1.0f : animatable.data().alpha();
		int a = Math.round(SpellGeometryUtil.clamp01(alpha) * 255.0f);
		return (a << 24) | 0xFFFFFF;
	}

	@Override
	public void addRenderData(SpellGeckoAnimatable animatable, Object renderObject,
			GeoRenderState renderState, float partialTick) {
		if (animatable != null && renderState != null) {
			renderState.addGeckolibData(RENDER_DATA, animatable.data());
		}
	}

	@Override
	public @Nullable RenderType getRenderType(GeoRenderState renderState, Identifier texture) {
		if (renderState == null || texture == null) {
			return null;
		}
		SpellGeckoRenderData data = renderState.hasGeckolibData(RENDER_DATA)
				? renderState.getGeckolibData(RENDER_DATA) : null;
		if (data == null || data.detail() == VfxDetail.OFF) {
			return null;
		}
		return SpellRenderPipelines.geckoBaseRenderType(texture, data.irisActive());
	}

	@Override
	public void submitRenderTasks(RenderPassInfo<GeoRenderState> pass,
			OrderedSubmitNodeCollector collector, RenderType renderType) {
		SpellGeckoRenderData data = pass.getOrDefaultGeckolibData(RENDER_DATA, null);
		if (data != null && data.captureOnly()) {
			// Bloom capture renders only the emissive highlight layer; the base
			// structural model must not contribute to the halo.
			Identifier emissiveId = GeckoEffectTextureCache.emissiveTexture(data.modelId(), data.profile());
			RenderType emissiveType = emissiveId == null ? null
					: SpellRenderPipelines.geckoEmissiveRenderType(emissiveId, data.irisActive());
			if (emissiveType == null || renderType != emissiveType) {
				return;
			}
		}
		super.submitRenderTasks(pass, collector, renderType);
	}

	@Override
	public void scaleModelForRender(RenderPassInfo<GeoRenderState> pass, float scaleWidth, float scaleHeight) {
		SpellGeckoRenderData data = pass.getOrDefaultGeckolibData(RENDER_DATA, null);
		if (data == null) {
			return;
		}
		PoseStack poseStack = pass.poseStack();
		if (data.offsetY() != 0.0f) {
			poseStack.translate(0.0f, data.offsetY(), 0.0f);
		}
		if (data.yawRadians() != 0.0f || data.pitchRadians() != 0.0f) {
			poseStack.mulPose(new Quaternionf().rotationY(data.yawRadians()).rotateX(data.pitchRadians()));
		}
		Quaternionf rotation = data.rotation();
		if (rotation != null && (Math.abs(rotation.x) + Math.abs(rotation.y)
				+ Math.abs(rotation.z) > 1.0E-6f || Math.abs(Math.abs(rotation.w) - 1.0f) > 1.0E-6f)) {
			poseStack.mulPose(new Quaternionf(rotation));
		}
		if (data.offsetZ() != 0.0f) {
			poseStack.translate(0.0f, 0.0f, data.offsetZ());
		}
		float scale = data.modelScale();
		if (data.pivotCenterY()) {
			poseStack.translate(0.0f, AuraGeometryBuilder.MODEL_CENTER_Y, 0.0f);
			poseStack.scale(scale, scale, scale);
			poseStack.translate(0.0f, -AuraGeometryBuilder.MODEL_CENTER_Y, 0.0f);
		} else {
			poseStack.scale(scale, scale, scale);
		}
	}
}
