package dev.voicesorcery.client.render.vfx;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import dev.voicesorcery.client.voice.ClientConfig.VfxDetail;
import dev.voicesorcery.network.FormVisualS2C;

import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

/**
 * Hybrid Sigil support: 5-layer 2D+3D ground composition (soft bounce pool,
 * dark abyss disc for non-additive Effects, three counter-rotating crisp
 * pixel-art decals, rising perimeter veil, trigger shockwave/column) paired
 * with a compact, capped {@code sigil_rings} GeckoLib crystal centerpiece.
 * Every layer is driven by sub-tick {@code partialTick}, resolved extent and
 * weight and stays razor-sharp from 2 to 64 blocks.
 */
public final class SigilGeometryBuilder {
	static final float DEFAULT_EXTENT = 2.5f;
	static final double OUTER_PERIMETER_THRESHOLD = 4.0;
	static final float GROUND_RING_Y = 0.055f;

	public static final Identifier DECAL_OUTER_TEXTURE = Identifier.fromNamespaceAndPath(
			"voicesorcery", "textures/spells/masks/sigil_decal_outer.png");
	public static final Identifier DECAL_MID_TEXTURE = Identifier.fromNamespaceAndPath(
			"voicesorcery", "textures/spells/masks/sigil_decal_mid.png");
	public static final Identifier DECAL_INNER_TEXTURE = Identifier.fromNamespaceAndPath(
			"voicesorcery", "textures/spells/masks/sigil_decal_inner.png");

	// Layer heights / layout.
	static final float BOUNCE_Y = 0.02f;
	static final float ABYSS_Y = 0.025f;
	static final float OUTER_DECAL_Y = 0.038f;
	static final float MID_DECAL_Y = 0.062f;
	static final float INNER_DECAL_Y = 0.086f;
	static final float SHOCKWAVE_Y = 0.105f;
	static final float VEIL_BASE_Y = 0.04f;

	// Layer 1-2 parameters.
	static final float BOUNCE_RADIUS_FACTOR = 1.15f;
	static final float BOUNCE_ALPHA = 0.20f;
	static final float ABYSS_RADIUS_FACTOR = 0.92f;
	static final float ABYSS_ALPHA = 0.58f;

	// Layer 3 decal parameters.
	static final float OUTER_DECAL_RADIUS_FACTOR = 1.0f;
	static final float MID_DECAL_RADIUS_FACTOR = 0.74f;
	static final float INNER_DECAL_RADIUS_FACTOR = 0.42f;
	static final float INNER_DECAL_MIN_RADIUS = 0.65f;
	static final float INNER_DECAL_MAX_RADIUS = 2.0f;
	static final float OUTER_DECAL_ALPHA = 0.92f;
	static final float MID_DECAL_ALPHA = 0.78f;
	static final float INNER_DECAL_ALPHA = 0.90f;
	static final float OUTER_SPIN_DEG_PER_SEC = 14.0f;
	static final float MID_SPIN_DEG_PER_SEC = -22.0f;
	static final float INNER_SPIN_DEG_PER_SEC = 36.0f;
	static final float DECAL_MASK_HALF_PIXELS = 64.0f;

	// Layer 4 veil parameters.
	static final float VEIL_RADIUS_FACTOR = 0.96f;
	static final float VEIL_ALPHA = 0.18f;
	static final float VEIL_HEIGHT_MIN = 0.55f;
	static final float VEIL_HEIGHT_MAX = 0.85f;

	// Phase timings / layer 5 shockwave parameters.
	static final float SPAWN_SECONDS = GeckoAnimationState.SIGIL_SPAWN_SECONDS;
	static final float TRIGGER_SECONDS = GeckoAnimationState.SIGIL_TRIGGER_SECONDS;
	static final float SHOCKWAVE_START_FACTOR = 0.20f;
	static final float SHOCKWAVE_END_FACTOR = 1.35f;
	static final float SHOCKWAVE_MASK_RING_RADIUS = 0.58f;

	public enum DecalLayer {
		OUTER(DECAL_OUTER_TEXTURE, OUTER_DECAL_Y, 58.0f, OUTER_DECAL_ALPHA,
				OUTER_SPIN_DEG_PER_SEC, 0.0f),
		MID(DECAL_MID_TEXTURE, MID_DECAL_Y, 54.0f, MID_DECAL_ALPHA,
				MID_SPIN_DEG_PER_SEC, 0.9f),
		INNER(DECAL_INNER_TEXTURE, INNER_DECAL_Y, 50.0f, INNER_DECAL_ALPHA,
				INNER_SPIN_DEG_PER_SEC, 1.7f);

		public final Identifier texture;
		final float y;
		final float maskRadiusPixels;
		final float baseAlpha;
		final float spinDegreesPerSecond;
		final float pulsePhase;

		DecalLayer(Identifier texture, float y, float maskRadiusPixels, float baseAlpha,
				float spinDegreesPerSecond, float pulsePhase) {
			this.texture = texture;
			this.y = y;
			this.maskRadiusPixels = maskRadiusPixels;
			this.baseAlpha = baseAlpha;
			this.spinDegreesPerSecond = spinDegreesPerSecond;
			this.pulsePhase = pulsePhase;
		}
	}

	private SigilGeometryBuilder() {
	}

	static float resolvedExtent(double rawExtent) {
		if (!Double.isFinite(rawExtent) || rawExtent <= 0.0) {
			return DEFAULT_EXTENT;
		}
		return (float) Math.min(FormVisualS2C.MAX_RADIUS, rawExtent);
	}

	/**
	 * Compact floating centerpiece scale:
	 * {@code clamp(0.75 + 0.14 * sqrt(radius), 0.75, 1.65) * clamp(weightScale, 0.8, 1.3)}.
	 * The crystal/gyroscope never scales linearly at large footprints; the
	 * 2D pixel-art decals own the full resolved radius instead.
	 */
	public static float modelScale(double rawExtent, float weightScale) {
		float extent = resolvedExtent(rawExtent);
		float base = clamp(0.75f + 0.14f * (float) Math.sqrt(extent), 0.75f, 1.65f);
		return base * clampWeight(weightScale, 0.8f, 1.3f);
	}

	static boolean needsOuterPerimeter(double rawExtent) {
		return resolvedExtent(rawExtent) > OUTER_PERIMETER_THRESHOLD;
	}

	static float armProgress(float ageTicks, int delayTicks) {
		if (delayTicks <= 0) {
			return 1.0f;
		}
		return SpellGeometryUtil.clamp01(ageTicks / (float) delayTicks);
	}

	static float armingRingRadius(double rawExtent, float armProgress) {
		float extent = resolvedExtent(rawExtent);
		float p = SpellGeometryUtil.clamp01(armProgress);
		return extent * (1.35f - 0.35f * p);
	}

	static float armingRingAlpha(float armProgress) {
		float p = SpellGeometryUtil.clamp01(armProgress);
		return 0.78f * (1.0f - SpellGeometryUtil.smoothstep(p));
	}

	static float perimeterRingAlpha(float ageSeconds, double rawExtent) {
		float extent = resolvedExtent(rawExtent);
		float breath = 0.82f + 0.18f * (float) Math.sin(ageSeconds * 2.4 + extent * 0.17);
		return 0.74f * SpellGeometryUtil.clamp01(breath);
	}

	static float ringBandWidth(double rawExtent, float weightScale) {
		float extent = resolvedExtent(rawExtent);
		return clamp(0.05f + extent * 0.012f, 0.05f, 0.35f)
				* clampWeight(weightScale, 0.8f, 1.3f);
	}

	// ---------- Sub-tick animation helpers (pure-Java, unit-testable) ----------

	static float easeOutCubic(float p) {
		float k = SpellGeometryUtil.clamp01(p);
		float inv = 1.0f - k;
		return 1.0f - inv * inv * inv;
	}

	static float easeInCubic(float p) {
		float k = SpellGeometryUtil.clamp01(p);
		return k * k * k;
	}

	static float easeOutBack(float p) {
		float k = SpellGeometryUtil.clamp01(p);
		float c1 = 1.70158f;
		float c3 = c1 + 1.0f;
		float x = k - 1.0f;
		return 1.0f + c3 * x * x * x + c1 * x * x;
	}

	/** 0.35s radial snap-open scale driven by sub-tick age (easeOutBack). */
	static float spawnOpenScale(float ageSeconds) {
		float age = Float.isFinite(ageSeconds) ? Math.max(0.0f, ageSeconds) : 0.0f;
		float p = SpellGeometryUtil.clamp01(age / SPAWN_SECONDS);
		return SpellGeometryUtil.lerp(0.05f, 1.0f, easeOutBack(p));
	}

	static float spawnAlpha(float ageSeconds) {
		float age = Float.isFinite(ageSeconds) ? Math.max(0.0f, ageSeconds) : 0.0f;
		float p = SpellGeometryUtil.clamp01(age / (SPAWN_SECONDS * 0.8f));
		return SpellGeometryUtil.smoothstep(p);
	}

	/** 0.40s trigger compression: 1.0 -> 0.82 -> 1.12 -> 1.0. */
	static float triggerCompressionScale(float triggerAgeSeconds) {
		if (!Float.isFinite(triggerAgeSeconds) || triggerAgeSeconds < 0.0f
				|| triggerAgeSeconds >= TRIGGER_SECONDS) {
			return 1.0f;
		}
		float t = triggerAgeSeconds;
		if (t <= 0.08f) {
			return SpellGeometryUtil.lerp(1.0f, 0.82f, easeInCubic(t / 0.08f));
		}
		if (t <= 0.20f) {
			return SpellGeometryUtil.lerp(0.82f, 1.12f, easeOutCubic((t - 0.08f) / 0.12f));
		}
		return SpellGeometryUtil.lerp(1.12f, 1.0f,
				SpellGeometryUtil.smoothstep((t - 0.20f) / 0.20f));
	}

	/** 0.40s trigger flash intensity in [0, 1], peaking at ~0.16s. */
	static float triggerFlash(float triggerAgeSeconds) {
		if (!Float.isFinite(triggerAgeSeconds) || triggerAgeSeconds < 0.0f
				|| triggerAgeSeconds >= TRIGGER_SECONDS) {
			return 0.0f;
		}
		float t = triggerAgeSeconds;
		if (t < 0.16f) {
			return SpellGeometryUtil.clamp01(t / 0.16f);
		}
		return 1.0f - SpellGeometryUtil.smoothstep((t - 0.16f) / 0.24f);
	}

	static float endingFade(SpellRenderState.Item item) {
		return item.ending() ? 1.0f - SpellGeometryUtil.smoothstep(item.progress()) : 1.0f;
	}

	static float endingShrink(SpellRenderState.Item item) {
		return item.ending()
				? SpellGeometryUtil.lerp(1.0f, 0.55f, SpellGeometryUtil.smoothstep(item.progress()))
				: 1.0f;
	}

	static float decalBaseRadius(DecalLayer layer, double rawExtent) {
		float extent = resolvedExtent(rawExtent);
		return switch (layer) {
			case OUTER -> extent * OUTER_DECAL_RADIUS_FACTOR;
			case MID -> extent * MID_DECAL_RADIUS_FACTOR;
			case INNER -> clamp(extent * INNER_DECAL_RADIUS_FACTOR,
					INNER_DECAL_MIN_RADIUS, INNER_DECAL_MAX_RADIUS);
		};
	}

	/** Quad half-size so the mask's principal ring/star radius matches the nominal radius. */
	static float decalHalfSize(DecalLayer layer, double rawExtent) {
		return decalBaseRadius(layer, rawExtent)
				* (DECAL_MASK_HALF_PIXELS / layer.maskRadiusPixels);
	}

	static float decalSpinRadians(DecalLayer layer, float ageSeconds, long visualId) {
		float age = Float.isFinite(ageSeconds) ? Math.max(0.0f, ageSeconds) : 0.0f;
		float spin = (float) Math.toRadians(layer.spinDegreesPerSecond) * age;
		return spin + (visualId & 0xFFL) * 0.024543f;
	}

	static float decalIdlePulse(DecalLayer layer, float ageSeconds) {
		float age = Float.isFinite(ageSeconds) ? Math.max(0.0f, ageSeconds) : 0.0f;
		return 1.0f + 0.025f * (float) Math.sin(age * 2.4f + layer.pulsePhase);
	}

	static float decalAlpha(DecalLayer layer, SpellRenderState.Item item) {
		float breath = 0.94f + 0.06f * (float) Math.sin(
				item.ageSeconds() * 2.3f + layer.pulsePhase);
		float flash = 1.0f + 0.30f * triggerFlash(item.triggerAgeSeconds());
		return SpellGeometryUtil.clamp01(layer.baseAlpha * breath
				* spawnAlpha(item.ageSeconds()) * endingFade(item) * flash);
	}

	static float decalRadiusScale(DecalLayer layer, SpellRenderState.Item item) {
		return spawnOpenScale(item.ageSeconds())
				* triggerCompressionScale(item.triggerAgeSeconds())
				* decalIdlePulse(layer, item.ageSeconds())
				* endingShrink(item);
	}

	static float lifeFade(SpellRenderState.Item item) {
		return spawnAlpha(item.ageSeconds()) * endingFade(item)
				* (1.0f + 0.12f * triggerFlash(item.triggerAgeSeconds()));
	}

	static float lifeRadiusScale(SpellRenderState.Item item) {
		return spawnOpenScale(item.ageSeconds()) * endingShrink(item);
	}

	static float veilHeight(double rawExtent, float weightScale) {
		float extent = resolvedExtent(rawExtent);
		float height = VEIL_HEIGHT_MIN + 0.035f * (float) Math.sqrt(extent)
				+ 0.10f * clampWeight(weightScale, 0.8f, 1.3f);
		return clamp(height, VEIL_HEIGHT_MIN, VEIL_HEIGHT_MAX);
	}

	/** Normalized 0..1 trigger time over the 0.40s shockwave/flash window. */
	static float triggerTime(SpellRenderState.Item item) {
		float age = Float.isFinite(item.ageSeconds()) ? Math.max(0.0f, item.ageSeconds()) : 0.0f;
		return SpellGeometryUtil.clamp01(age / TRIGGER_SECONDS);
	}

	static float shockwaveRadius(double rawExtent, float normalizedTime) {
		float extent = resolvedExtent(rawExtent);
		float t = SpellGeometryUtil.clamp01(normalizedTime);
		return extent * SpellGeometryUtil.lerp(SHOCKWAVE_START_FACTOR,
				SHOCKWAVE_END_FACTOR, easeOutCubic(t));
	}

	static float shockwaveAlpha(float normalizedTime) {
		float t = SpellGeometryUtil.clamp01(normalizedTime);
		return 0.92f * (1.0f - SpellGeometryUtil.smoothstep(t)) * (0.78f + 0.22f * (1.0f - t));
	}

	// ---------- Layer orchestration ----------

	/**
	 * Emits the full 5-layer Sigil ground composition sequentially by render
	 * type (so shared live buffers can never invalidate an earlier consumer):
	 * bounce pool -> dark abyss (non-additive only) -> three crisp decals ->
	 * FULL-only rising veil.
	 */
	public static void buildSigil(MultiBufferSource buffers, PoseStack.Pose pose,
			SpellRenderState.Item item, @Nullable RenderType coreType,
			@Nullable RenderType shellType, boolean shaderMode, float scrollU, float scrollV,
			double camLocalX, double camLocalY, double camLocalZ, VfxDetail detail,
			boolean irisActive, boolean captureOnly) {
		if (buffers == null || pose == null || item == null || detail == null
				|| detail == VfxDetail.OFF) {
			return;
		}
		EffectVfxProfile profile = item.profile();
		if (lifeFade(item) <= 0.002f && item.ageSeconds() > SPAWN_SECONDS) {
			return;
		}

		// Layer 1: soft additive ground bounce pool at y + 0.02.
		RenderType bounceType = SpellRenderPipelines.overlayRenderType(profile,
				SpellRenderPipelines.SOFT_GLOW_TEXTURE, shaderMode, irisActive);
		if (bounceType != null) {
			VertexConsumer vc = buffers.getBuffer(bounceType);
			if (vc != null) {
				buildBouncePool(vc, pose, item, shaderMode);
			}
		}

		// Layer 2: soft feathered dark abyss disc only for non-additive Effects.
		if (!profile.additive() && !captureOnly) {
			RenderType abyssType = SpellRenderPipelines.translucentOverlayRenderType(profile,
					SpellRenderPipelines.SOFT_GLOW_TEXTURE, shaderMode, irisActive);
			if (abyssType == null) {
				abyssType = coreType;
			}
			if (abyssType != null) {
				VertexConsumer vc = buffers.getBuffer(abyssType);
				if (vc != null) {
					buildAbyssDisc(vc, pose, item, shaderMode);
				}
			}
		}

		// Layer 3: three counter-rotating additive pixel-art decals (NEAREST).
		buildDecalLayer(buffers, pose, item, DecalLayer.OUTER, shaderMode, irisActive);
		buildDecalLayer(buffers, pose, item, DecalLayer.MID, shaderMode, irisActive);
		buildDecalLayer(buffers, pose, item, DecalLayer.INNER, shaderMode, irisActive);

		// Layer 4: subtle rising perimeter energy veil (FULL detail only).
		if (detail == VfxDetail.FULL && shellType != null) {
			VertexConsumer vc = buffers.getBuffer(shellType);
			if (vc != null) {
				buildVeil(vc, pose, item, shaderMode, scrollU, scrollV,
						camLocalX, camLocalY, camLocalZ);
			}
		}
	}

	private static void buildDecalLayer(MultiBufferSource buffers, PoseStack.Pose pose,
			SpellRenderState.Item item, DecalLayer layer, boolean shaderMode, boolean irisActive) {
		RenderType type = SpellRenderPipelines.overlayRenderType(item.profile(),
				layer.texture, shaderMode, irisActive);
		if (type == null) {
			return;
		}
		VertexConsumer vc = buffers.getBuffer(type);
		if (vc != null) {
			buildDecal(vc, pose, item, layer, shaderMode);
		}
	}

	public static void buildBouncePool(VertexConsumer vc, PoseStack.Pose pose,
			SpellRenderState.Item item, boolean shaderMode) {
		if (vc == null || pose == null || item == null) {
			return;
		}
		EffectVfxProfile profile = item.profile();
		float radius = resolvedExtent(item.radius()) * BOUNCE_RADIUS_FACTOR
				* lifeRadiusScale(item);
		float alpha = SpellGeometryUtil.clamp01(BOUNCE_ALPHA * lifeFade(item));
		if (radius <= 0.02f || alpha <= 0.002f) {
			return;
		}
		emitFlatQuad(vc, pose, 0.0f, BOUNCE_Y, 0.0f, radius, 0.0f,
				0.0f, 0.0f, 1.0f, 1.0f, profile.midColor(), alpha,
				shaderMode, true);
	}

	public static void buildAbyssDisc(VertexConsumer vc, PoseStack.Pose pose,
			SpellRenderState.Item item, boolean shaderMode) {
		if (vc == null || pose == null || item == null) {
			return;
		}
		EffectVfxProfile profile = item.profile();
		if (profile.additive()) {
			return;
		}
		float radius = resolvedExtent(item.radius()) * ABYSS_RADIUS_FACTOR
				* lifeRadiusScale(item);
		float alpha = SpellGeometryUtil.clamp01(ABYSS_ALPHA * lifeFade(item));
		if (radius <= 0.02f || alpha <= 0.002f) {
			return;
		}
		emitFlatQuad(vc, pose, 0.0f, ABYSS_Y, 0.0f, radius, 0.0f,
				0.0f, 0.0f, 1.0f, 1.0f, profile.edgeColor(), alpha,
				shaderMode, true);
	}

	public static void buildDecal(VertexConsumer vc, PoseStack.Pose pose,
			SpellRenderState.Item item, DecalLayer layer, boolean shaderMode) {
		if (vc == null || pose == null || item == null || layer == null) {
			return;
		}
		float scale = decalRadiusScale(layer, item);
		float halfSize = decalHalfSize(layer, item.radius()) * scale;
		float alpha = decalAlpha(layer, item);
		if (halfSize <= 0.012f || alpha <= 0.002f) {
			return;
		}
		EffectVfxProfile profile = item.profile();
		float breath = 0.5f + 0.5f * (float) Math.sin(
				item.ageSeconds() * 2.3f + layer.pulsePhase);
		int tint = switch (layer) {
			case OUTER -> mixRgb(profile.midColor(), profile.coreColor(), 0.42f + 0.22f * breath);
			case MID -> mixRgb(profile.midColor(), profile.coreColor(), 0.10f);
			case INNER -> profile.coreColor();
		};
		float angle = decalSpinRadians(layer, item.ageSeconds(), item.visualId());
		emitFlatQuad(vc, pose, 0.0f, layer.y, 0.0f, halfSize, angle,
				0.0f, 0.0f, 1.0f, 1.0f, tint, alpha, shaderMode, false);
	}

	public static void buildVeil(VertexConsumer shellVc, PoseStack.Pose pose,
			SpellRenderState.Item item, boolean shaderMode, float scrollU, float scrollV,
			double camLocalX, double camLocalY, double camLocalZ) {
		if (shellVc == null || pose == null || item == null) {
			return;
		}
		EffectVfxProfile profile = item.profile();
		float extent = resolvedExtent(item.radius());
		float radius = extent * VEIL_RADIUS_FACTOR * lifeRadiusScale(item);
		float fade = lifeFade(item);
		float alpha = SpellGeometryUtil.clamp01(VEIL_ALPHA * fade
				* (0.88f + 0.12f * (float) Math.sin(item.ageSeconds() * 2.1f + extent * 0.17f)));
		if (radius <= 0.02f || alpha <= 0.002f) {
			return;
		}
		float height = veilHeight(item.radius(), item.weightScale());
		int sides = extent > 12.0f ? 64 : 48;
		float uTile = Math.max(1.5f, (float) (Math.PI * 2.0 * radius * 0.25));
		float vScale = Math.max(0.9f, height * 1.35f);
		float emissive = SpellGeometryUtil.emissiveBoost(profile, item.magnitude());
		float fresnelNorm = SpellGeometryUtil.fresnelNorm(profile);
		// Negative V scroll makes the Effect mask travel upward.
		float upwardScrollV = scrollV - item.ageSeconds() * 0.65f;
		SpellFxMeshUtil.emitVerticalCylinder(shellVc, pose, 0.0f, VEIL_BASE_Y, 0.0f,
				radius, height, sides, 4, uTile, vScale, alpha, true, true,
				0.28f, 0.42f, 0.0f, 0.0f, true, profile, shaderMode,
				scrollU, upwardScrollV, emissive, fresnelNorm,
				SpellGeometryUtil.SURFACE_STANDARD,
				camLocalX, camLocalY, camLocalZ, 0.45f, 1.15f);
	}

	/**
	 * Layer 5 trigger/pulse one-shot: crisp expanding ring_mask.png shockwave
	 * (0.2 -> 1.35 * radius over 0.40s) plus a brief additive vertical flash
	 * column at the crystal center.
	 */
	public static void buildTriggerImpact(MultiBufferSource buffers, PoseStack.Pose pose,
			SpellRenderState.Item item, @Nullable RenderType shellType, boolean shaderMode,
			float scrollU, float scrollV, double camLocalX, double camLocalY,
			double camLocalZ, VfxDetail detail, boolean irisActive, boolean captureOnly) {
		if (buffers == null || pose == null || item == null || detail == null
				|| detail == VfxDetail.OFF) {
			return;
		}
		float t = triggerTime(item);
		if (t >= 1.0f) {
			return;
		}
		EffectVfxProfile profile = item.profile();
		RenderType ringType = SpellRenderPipelines.overlayRenderType(profile,
				SpellRenderPipelines.RING_MASK_TEXTURE, shaderMode, irisActive);
		if (ringType != null) {
			VertexConsumer ringVc = buffers.getBuffer(ringType);
			if (ringVc != null) {
				buildShockwaveRing(ringVc, pose, item, shaderMode);
			}
		}
		if (shellType != null) {
			VertexConsumer columnVc = buffers.getBuffer(shellType);
			if (columnVc != null) {
				buildColumnFlash(columnVc, pose, item, shaderMode, scrollU, scrollV,
						camLocalX, camLocalY, camLocalZ);
			}
		}
	}

	public static void buildShockwaveRing(VertexConsumer ringVc, PoseStack.Pose pose,
			SpellRenderState.Item item, boolean shaderMode) {
		if (ringVc == null || pose == null || item == null) {
			return;
		}
		float t = triggerTime(item);
		float alpha = shockwaveAlpha(t);
		float ringR = shockwaveRadius(item.radius(), t);
		if (t >= 1.0f || alpha <= 0.002f || ringR <= 0.01f) {
			return;
		}
		float halfSize = ringR / SHOCKWAVE_MASK_RING_RADIUS;
		EffectVfxProfile profile = item.profile();
		int tint = mixRgb(profile.midColor(), profile.coreColor(),
				0.45f + 0.25f * triggerFlash(item.triggerAgeSeconds() > 0.0f
						? item.triggerAgeSeconds() : 0.16f));
		float angle = item.visualId() * 0.41f + t * 0.9f;
		emitFlatQuad(ringVc, pose, 0.0f, SHOCKWAVE_Y, 0.0f, halfSize, angle,
				0.0f, 0.0f, 1.0f, 1.0f, tint, alpha, shaderMode, false);
	}

	public static void buildColumnFlash(VertexConsumer shellVc, PoseStack.Pose pose,
			SpellRenderState.Item item, boolean shaderMode, float scrollU, float scrollV,
			double camLocalX, double camLocalY, double camLocalZ) {
		if (shellVc == null || pose == null || item == null) {
			return;
		}
		float t = triggerTime(item);
		float fade = (1.0f - t) * (1.0f - t);
		float alpha = SpellGeometryUtil.clamp01(0.55f * fade);
		if (t >= 1.0f || alpha <= 0.002f) {
			return;
		}
		EffectVfxProfile profile = item.profile();
		float extent = resolvedExtent(item.radius());
		float scale = modelScale(item.radius(), item.weightScale());
		float radius = clamp(0.30f * scale + 0.035f * (float) Math.sqrt(extent),
				0.22f, 0.85f);
		float height = clamp(2.15f * scale + 0.25f, 1.8f, 3.2f);
		float emissive = SpellGeometryUtil.emissiveBoost(profile, item.magnitude());
		float fresnelNorm = Math.max(0.22f, SpellGeometryUtil.fresnelNorm(profile));
		float upwardScrollV = scrollV - item.ageSeconds() * 0.9f;
		SpellFxMeshUtil.emitVerticalCylinder(shellVc, pose, 0.0f, 0.06f, 0.0f,
				radius, height, 28, 4, 3.0f, Math.max(1.0f, height * 1.2f),
				alpha, true, true, 0.20f, 0.32f, 0.0f, 0.0f, true, profile,
				shaderMode, scrollU, upwardScrollV, emissive, fresnelNorm,
				SpellGeometryUtil.SURFACE_SLEEVE,
				camLocalX, camLocalY, camLocalZ, 0.45f, 1.15f);
	}

	// ---------- Low-level flat textured/radial quad emission ----------

	/**
	 * Emits a horizontal quad centered at {@code (cx, y, cz)}, rotated around
	 * Y by {@code angleRad}. In custom shader mode {@code proceduralRadial}
	 * selects the soft radial glow mode (bounce/abyss) versus textured glow
	 * mask sampling (decals/shockwave).
	 */
	private static void emitFlatQuad(VertexConsumer vc, PoseStack.Pose pose,
			float cx, float y, float cz, float halfSize, float angleRad,
			float u0, float v0, float u1, float v1, int rgb, float alpha,
			boolean shaderMode, boolean proceduralRadial) {
		if (vc == null || pose == null || halfSize <= 0.001f || alpha <= 0.002f) {
			return;
		}
		float cos = (float) Math.cos(angleRad);
		float sin = (float) Math.sin(angleRad);
		emitFlatVertex(vc, pose, cx, y, cz, -halfSize, -halfSize, cos, sin,
				u0, v0, rgb, alpha, shaderMode, proceduralRadial);
		emitFlatVertex(vc, pose, cx, y, cz, halfSize, -halfSize, cos, sin,
				u1, v0, rgb, alpha, shaderMode, proceduralRadial);
		emitFlatVertex(vc, pose, cx, y, cz, halfSize, halfSize, cos, sin,
				u1, v1, rgb, alpha, shaderMode, proceduralRadial);
		emitFlatVertex(vc, pose, cx, y, cz, -halfSize, halfSize, cos, sin,
				u0, v1, rgb, alpha, shaderMode, proceduralRadial);
	}

	private static void emitFlatVertex(VertexConsumer vc, PoseStack.Pose pose,
			float cx, float y, float cz, float localX, float localZ, float cos, float sin,
			float u, float v, int rgb, float alpha, boolean shaderMode,
			boolean proceduralRadial) {
		float x = cx + localX * cos - localZ * sin;
		float z = cz + localX * sin + localZ * cos;
		SpellGeometryUtil.glowVertex(vc, pose, x, y, z, u, v, 0.0f, 1.0f, 0.0f,
				shaderMode, proceduralRadial, rgb, SpellGeometryUtil.clamp01(alpha));
	}

	private static int mixRgb(int from, int to, float t) {
		float k = SpellGeometryUtil.clamp01(t);
		int fr = (from >> 16) & 0xFF;
		int fg = (from >> 8) & 0xFF;
		int fb = from & 0xFF;
		int tr = (to >> 16) & 0xFF;
		int tg = (to >> 8) & 0xFF;
		int tb = to & 0xFF;
		int r = Math.round(fr + (tr - fr) * k);
		int g = Math.round(fg + (tg - fg) * k);
		int b = Math.round(fb + (tb - fb) * k);
		return ((r & 0xFF) << 16) | ((g & 0xFF) << 8) | (b & 0xFF);
	}

	private static float clampWeight(float weightScale, float min, float max) {
		return clamp(Float.isFinite(weightScale) ? weightScale : 1.0f, min, max);
	}

	private static float clamp(float value, float min, float max) {
		return Math.max(min, Math.min(max, value));
	}
}
