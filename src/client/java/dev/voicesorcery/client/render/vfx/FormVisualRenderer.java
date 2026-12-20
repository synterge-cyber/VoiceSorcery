package dev.voicesorcery.client.render.vfx;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import dev.voicesorcery.client.render.vfx.FormVisualManager.ActiveVisual;
import dev.voicesorcery.client.render.vfx.FormVisualManager.OneShot;
import dev.voicesorcery.client.voice.ClientConfig;
import dev.voicesorcery.spell.geometry.SkyfallGeometry;
import dev.voicesorcery.vfx.EffectVisualProfile;
import dev.voicesorcery.vfx.EffectVisualProfile.AccentParticle;
import dev.voicesorcery.vfx.EffectVisualProfile.EmblemMotif;

import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;

import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Minimal in-house world renderer for form visuals. Colored textured quads use
 * the vanilla emissive-translucent entity pipeline (depth-tested, no custom
 * shaders): original rune-ring/band/glyph ground decals, beam ribbons with a
 * bright core, cone fan layers, skyfall marker/omen/streaks, and one-shot pulse
 * and impact bursts. All geometry is bounded and culled by distance.
 */
public final class FormVisualRenderer {
	private static final double MAX_RENDER_DISTANCE = 64.0;
	private static final float[] FULL_UV = { 0.0f, 0.0f, 1.0f, 1.0f };
	private static final float[][] GLYPH_UV = new float[EmblemMotif.values().length][];

	static {
		for (EmblemMotif motif : EmblemMotif.values()) {
			GLYPH_UV[motif.ordinal()] = VfxTextures.glyphUv(motif);
		}
	}

	private FormVisualRenderer() {
	}

	public static void render(WorldRenderContext context) {
		if (context == null || context.matrices() == null || context.consumers() == null) {
			return;
		}
		FormVisualManager manager = FormVisualClient.manager();
		if (manager.activeCount() == 0 && manager.oneShotCount() == 0) {
			return;
		}
		ClientConfig.VfxDetail detail = FormVisualClient.currentDetail();
		if (detail == ClientConfig.VfxDetail.OFF) {
			return;
		}
		Vec3 camera = cameraPosition(context);
		if (camera == null) {
			return;
		}
		PoseStack matrices = context.matrices();
		MultiBufferSource consumers = context.consumers();
		long now = FormVisualClient.localTick();
		float rotationTime = now * 0.045f;

		for (ActiveVisual visual : manager.activeVisuals()) {
			if (!inRange(visual, camera)) {
				continue;
			}
			switch (visual.form()) {
				case SIGIL -> renderSigil(matrices, consumers, camera, visual, now, rotationTime, detail);
				case ZONE -> renderZone(matrices, consumers, camera, visual, now, rotationTime, detail);
				case SKYFALL -> renderSkyfall(matrices, consumers, camera, visual, now, rotationTime, detail);
				case BEAM -> renderBeam(matrices, consumers, camera, visual, now, detail);
				case CONE -> renderCone(matrices, consumers, camera, visual, now, detail);
				case DETONATE -> {
				}
			}
		}
		for (OneShot shot : manager.oneShots()) {
			if (!shotInRange(shot, camera)) {
				continue;
			}
			switch (shot.kind()) {
				case PULSE -> renderPulse(matrices, consumers, camera, shot, now, detail);
				case IMPACT -> renderImpact(matrices, consumers, camera, shot, now, detail);
				case END_FADE -> renderEndFade(matrices, consumers, camera, shot, now, detail);
			}
		}
	}

	private static @Nullable Vec3 cameraPosition(WorldRenderContext context) {
		if (context.worldState() != null && context.worldState().cameraRenderState != null
				&& context.worldState().cameraRenderState.pos != null) {
			return context.worldState().cameraRenderState.pos;
		}
		return null;
	}

	private static boolean inRange(ActiveVisual visual, Vec3 camera) {
		double dx = visual.x() - camera.x;
		double dy = visual.y() - camera.y;
		double dz = visual.z() - camera.z;
		double reach = MAX_RENDER_DISTANCE + Math.max(0.0, visual.radius());
		return dx * dx + dy * dy + dz * dz <= reach * reach;
	}

	private static boolean shotInRange(OneShot shot, Vec3 camera) {
		double dx = shot.x() - camera.x;
		double dy = shot.y() - camera.y;
		double dz = shot.z() - camera.z;
		double reach = MAX_RENDER_DISTANCE + Math.max(0.0, shot.radius());
		return dx * dx + dy * dy + dz * dz <= reach * reach;
	}

	// ---------- Persistent forms ----------

	private static void renderSigil(PoseStack matrices, MultiBufferSource consumers, Vec3 camera,
			ActiveVisual visual, long now, float time, ClientConfig.VfxDetail detail) {
		long age = visual.ageTicks(now);
		if (age > visual.durationTicks()) {
			return;
		}
		float appear = visual.delayTicks() > 0
				? clamp01(age / (float) visual.delayTicks()) : 1.0f;
		float alpha = 0.20f + 0.68f * appear;
		long remaining = visual.durationTicks() - age;
		if (remaining < 10L) {
			alpha *= clamp01(remaining / 10.0f);
		}
		boolean armed = visual.armed(now);
		if (armed) {
			alpha *= 0.82f + 0.14f * (float) Math.sin((now + visual.visualId()) * 0.23f);
		}
		if (alpha <= 0.01f) {
			return;
		}
		float radius = (float) visual.radius() * (0.78f + 0.22f * appear);
		EffectVisualProfile profile = visual.profile();
		matrices.pushPose();
		matrices.translate(visual.x() - camera.x, visual.y() - camera.y + 0.055, visual.z() - camera.z);
		PoseStack.Pose pose = matrices.last();
		drawGroundDecal(consumers, pose, VfxTextures.RUNE_RING_LAYER, radius,
				time + visual.visualId() * 0.3f, 0.0f,
				argb(profile.primaryColor(), alpha * 0.92f), FULL_UV);
		if (detail == ClientConfig.VfxDetail.FULL) {
			drawGroundDecal(consumers, pose, VfxTextures.RUNE_BAND_LAYER, radius * 0.72f,
					-time * 1.5f, 0.012f,
					argb(accentColor(profile), alpha * 0.72f), FULL_UV);
		}
		drawGroundDecal(consumers, pose, VfxTextures.GLYPH_LAYER, radius * 0.48f,
				-time * 0.6f, 0.022f,
				argb(profile.brightCoreColor(), alpha * 0.96f), glyphUv(profile.motif()));
		if (!armed && detail == ClientConfig.VfxDetail.FULL) {
			// Drawn-in converging ring during the arm delay.
			drawGroundDecal(consumers, pose, VfxTextures.RUNE_RING_LAYER,
					radius * (1.35f - 0.35f * appear), -time * 2.2f, 0.032f,
					argb(profile.brightCoreColor(), alpha * 0.35f * (1.0f - appear)), FULL_UV);
		}
		matrices.popPose();
	}

	private static void renderZone(PoseStack matrices, MultiBufferSource consumers, Vec3 camera,
			ActiveVisual visual, long now, float time, ClientConfig.VfxDetail detail) {
		long age = visual.ageTicks(now);
		if (age > visual.durationTicks()) {
			return;
		}
		float fadeIn = clamp01(age / 10.0f);
		float fadeOut = clamp01((visual.durationTicks() - age) / 10.0f);
		float alpha = fadeIn * fadeOut * (0.86f + 0.09f * (float) Math.sin((now + visual.visualId()) * 0.18f));
		if (alpha <= 0.01f) {
			return;
		}
		float radius = (float) visual.radius();
		EffectVisualProfile profile = visual.profile();
		matrices.pushPose();
		matrices.translate(visual.x() - camera.x, visual.y() - camera.y + 0.055, visual.z() - camera.z);
		PoseStack.Pose pose = matrices.last();
		// Center glow fill.
		drawGroundDecal(consumers, pose, VfxTextures.GLOW_LAYER, radius * 0.85f, 0.0f, 0.005f,
				argb(profile.primaryColor(), alpha * 0.14f), FULL_UV);
		// Outer boundary ring.
		drawGroundDecal(consumers, pose, VfxTextures.RUNE_RING_LAYER, radius,
				time + visual.visualId() * 0.21f, 0.015f,
				argb(profile.primaryColor(), alpha * 0.95f), FULL_UV);
		if (detail == ClientConfig.VfxDetail.FULL) {
			// Inner rotating band and secondary boundary line.
			drawGroundDecal(consumers, pose, VfxTextures.RUNE_BAND_LAYER, radius * 0.74f,
					-time * 1.8f, 0.025f,
					argb(accentColor(profile), alpha * 0.78f), FULL_UV);
			drawGroundDecal(consumers, pose, VfxTextures.RUNE_RING_LAYER, radius * 0.30f,
					time * 0.6f, 0.03f,
					argb(profile.brightCoreColor(), alpha * 0.32f), FULL_UV);
		}
		// Center emblem.
		drawGroundDecal(consumers, pose, VfxTextures.GLYPH_LAYER, radius * 0.42f,
				-time * 0.8f, 0.035f,
				argb(profile.brightCoreColor(), alpha * 0.95f), glyphUv(profile.motif()));
		matrices.popPose();
	}

	private static void renderSkyfall(PoseStack matrices, MultiBufferSource consumers, Vec3 camera,
			ActiveVisual visual, long now, float time, ClientConfig.VfxDetail detail) {
		long age = visual.ageTicks(now);
		if (age > visual.durationTicks() + 2L) {
			return;
		}
		float fadeIn = clamp01(age / 6.0f);
		float fadeOut = clamp01((visual.durationTicks() - age) / 10.0f);
		float alpha = fadeIn * fadeOut;
		if (alpha <= 0.01f) {
			return;
		}
		float radius = (float) visual.radius();
		EffectVisualProfile profile = visual.profile();
		Vec3 camLocal = new Vec3(camera.x - visual.x(), camera.y - visual.y(), camera.z - visual.z());
		matrices.pushPose();
		matrices.translate(visual.x() - camera.x, visual.y() - camera.y + 0.06, visual.z() - camera.z);
		PoseStack.Pose pose = matrices.last();
		// Targeting marker.
		drawGroundDecal(consumers, pose, VfxTextures.RUNE_RING_LAYER, radius,
				time + visual.visualId() * 0.17f, 0.0f,
				argb(profile.primaryColor(), alpha * 0.95f), FULL_UV);
		if (detail == ClientConfig.VfxDetail.FULL) {
			drawGroundDecal(consumers, pose, VfxTextures.RUNE_BAND_LAYER, radius * 0.68f,
					-time * 1.7f, 0.012f,
					argb(accentColor(profile), alpha * 0.70f), FULL_UV);
		}
		drawGroundDecal(consumers, pose, VfxTextures.GLYPH_LAYER, radius * 0.46f,
				-time * 0.5f, 0.022f,
				argb(profile.brightCoreColor(), alpha * 0.95f), glyphUv(profile.motif()));

		// Brief overhead omen: light column and converging glow.
		float omenHeight = 8.5f;
		float pulse = 0.65f + 0.35f * (float) Math.sin((now + visual.visualId()) * 0.35f);
		RenderType omenLayer = VfxTextures.STREAK_LAYER;
		VertexConsumer omen = consumers.getBuffer(omenLayer);
		addVerticalColumn(omen, pose, camLocal, omenHeight, 0.14f + 0.05f * pulse,
				argb(profile.primaryColor(), alpha * 0.26f * pulse));
		if (detail == ClientConfig.VfxDetail.FULL) {
			addBillboard(consumers.getBuffer(VfxTextures.GLOW_LAYER), pose,
					new Vec3(0.0, omenHeight, 0.0), camLocal, 0.65f + 0.12f * pulse,
					0.65f + 0.12f * pulse, FULL_UV,
					argb(profile.brightCoreColor(), alpha * 0.42f * pulse));
		}

		// Descending streaks synchronized to the server START schedule.
		int count = Math.max(1, visual.count());
		int interval = Math.max(1, visual.intervalTicks());
		long firstImpact = visual.startedAtTick() + visual.delayTicks();
		int streaksDrawn = 0;
		for (int i = 0; i < Math.min(count, FormVisualManager.MAX_ONE_SHOTS + 16) && streaksDrawn < 16; i++) {
			long impactTick = firstImpact + (long) i * interval;
			long fallTicks = 5L;
			if (now < impactTick - fallTicks || now > impactTick) {
				continue;
			}
			float progress = clamp01((now - (impactTick - fallTicks)) / (float) fallTicks);
			Vec3 offset = SkyfallGeometry.impactOffset(i, count, visual.spacing());
			double ix = offset.x;
			double iz = offset.z;
			Vec3 impactLocal = new Vec3(ix, 0.06, iz);
			Vec3 top = new Vec3(ix, omenHeight, iz);
			Vec3 head = top.add(impactLocal.subtract(top).scale(progress));
			Vec3 tail = head.add(0.0, 1.8, 0.0);
			VertexConsumer streak = consumers.getBuffer(VfxTextures.STREAK_LAYER);
			addRibbon(streak, pose, head, tail, camLocal, 0.11f, FULL_UV,
					argb(profile.brightCoreColor(), alpha * 0.88f));
			addRibbon(streak, pose, head, tail, camLocal, 0.20f, FULL_UV,
					argb(profile.primaryColor(), alpha * 0.38f));
			streaksDrawn++;
		}
		matrices.popPose();
	}

	// ---------- Short-lived forms ----------

	private static void renderBeam(PoseStack matrices, MultiBufferSource consumers, Vec3 camera,
			ActiveVisual visual, long now, ClientConfig.VfxDetail detail) {
		long age = visual.ageTicks(now);
		int trailTicks = renderDuration(visual, detail);
		if (age > trailTicks) {
			return;
		}
		float fade = 1.0f - clamp01(age / (float) Math.max(1, trailTicks));
		fade = (float) Math.sqrt(clamp01(fade));
		if (fade <= 0.02f) {
			return;
		}
		Vec3 end = new Vec3(visual.dx(), visual.dy(), visual.dz());
		double length = end.length();
		if (length < 0.05) {
			return;
		}
		EffectVisualProfile profile = visual.profile();
		Vec3 origin = new Vec3(visual.x(), visual.y(), visual.z());
		Vec3 camLocal = camera.subtract(origin);
		matrices.pushPose();
		matrices.translate(visual.x() - camera.x, visual.y() - camera.y, visual.z() - camera.z);
		PoseStack.Pose pose = matrices.last();
		Vec3 dir = end.scale(1.0 / length);
		float coreWidth = 0.075f;
		float edgeWidth = 0.19f;
		switch (profile.streakStyle()) {
			case CRYSTAL_SHARD -> {
				coreWidth = 0.095f;
				edgeWidth = 0.25f;
			}
			case JAGGED_ARC -> {
				coreWidth = 0.065f;
				edgeWidth = 0.16f;
			}
			case QUAKE_BEAM -> {
				coreWidth = 0.11f;
				edgeWidth = 0.30f;
			}
			case RAZOR_EDGE -> {
				coreWidth = 0.045f;
				edgeWidth = 0.13f;
			}
			case FIRE_TRAIL -> {
				coreWidth = 0.085f;
				edgeWidth = 0.22f;
			}
			default -> {
			}
		}
		VertexConsumer streak = consumers.getBuffer(VfxTextures.STREAK_LAYER);
		// Colored edge layer, then bright white-hot core over it.
		addRibbon(streak, pose, Vec3.ZERO, end, camLocal, edgeWidth, FULL_UV,
				argb(profile.primaryColor(), fade * 0.62f));
		if (detail == ClientConfig.VfxDetail.FULL) {
			addRibbon(streak, pose, Vec3.ZERO, end, camLocal, edgeWidth * 0.55f, FULL_UV,
					argb(accentColor(profile), fade * 0.45f));
		}
		addRibbon(streak, pose, Vec3.ZERO, end, camLocal, coreWidth, FULL_UV,
				argb(profile.brightCoreColor(), fade * 0.96f));

		// Effect-specific secondary streaks/layers (skipped in REDUCED).
		if (detail == ClientConfig.VfxDetail.FULL) {
			switch (profile.streakStyle()) {
				case JAGGED_ARC -> {
					for (int pass = 0; pass < 2; pass++) {
						Vec3 previous = null;
						int segments = Math.min(10, Math.max(4, (int) (length / 2.0)));
						for (int i = 0; i <= segments; i++) {
							double t = i / (double) segments;
							Vec3 base = end.scale(t);
							Vec3 side = sideVector(dir, camLocal);
							double jitter = Math.sin(t * 19.0 + pass * 2.4 + visual.visualId()) * 0.11;
							Vec3 point = base.add(side.scale(jitter * fade));
							if (previous != null) {
								addRibbon(streak, pose, previous, point, camLocal, 0.028f, FULL_UV,
										argb(pass == 0 ? profile.brightCoreColor() : profile.primaryColor(),
												fade * 0.65f));
							}
							previous = point;
						}
					}
				}
				case CRYSTAL_SHARD -> {
					for (int i = 1; i <= 5; i++) {
						double t = i / 6.0;
						Vec3 center = end.scale(t);
						Vec3 side = sideVector(dir, camLocal);
						Vec3 point = center.add(side.scale(Math.sin(i * 2.1 + visual.visualId()) * 0.12));
						addBillboard(consumers.getBuffer(VfxTextures.STREAK_LAYER), pose, point, camLocal,
								0.045f, 0.28f, FULL_UV, argb(profile.brightCoreColor(), fade * 0.72f));
					}
				}
				case FIRE_TRAIL -> {
					Vec3 side = sideVector(dir, camLocal);
					for (int sign = -1; sign <= 1; sign += 2) {
						Vec3 offset = side.scale(sign * 0.10 * fade);
						addRibbon(streak, pose, offset, end.add(offset), camLocal, 0.10f, FULL_UV,
								argb(profile.primaryColor(), fade * 0.32f));
					}
				}
				case WIND_RIBBON -> {
					Vec3 side = sideVector(dir, camLocal);
					addRibbon(streak, pose, side.scale(0.12 * Math.sin(age * 0.8)),
							end.add(side.scale(-0.12 * Math.sin(age * 0.8))), camLocal, 0.06f, FULL_UV,
							argb(profile.brightCoreColor(), fade * 0.42f));
				}
				case SPIRAL_RIBBON, ARCANE_RIBBON -> {
					Vec3 side = sideVector(dir, camLocal);
					Vec3 up = dir.cross(side).normalize();
					for (int i = 1; i <= 4; i++) {
						double t = i / 5.0;
						double angle = t * Math.PI * 2.0 + age * 0.7;
						Vec3 point = end.scale(t)
								.add(side.scale(Math.cos(angle) * 0.16))
								.add(up.scale(Math.sin(angle) * 0.16));
						addBillboard(consumers.getBuffer(VfxTextures.GLOW_LAYER), pose, point, camLocal,
								0.11f, 0.11f, FULL_UV, argb(profile.brightCoreColor(), fade * 0.75f));
					}
				}
				default -> {
				}
			}
		}

		// Endpoint impact flare.
		float flare = 0.42f + 0.40f * (1.0f - fade);
		addBillboard(consumers.getBuffer(VfxTextures.GLOW_LAYER), pose, end, camLocal,
				flare, flare, FULL_UV, argb(profile.primaryColor(), fade * 0.58f));
		addBillboard(consumers.getBuffer(VfxTextures.GLOW_LAYER), pose, end, camLocal,
				flare * 0.55f, flare * 0.55f, FULL_UV, argb(profile.brightCoreColor(), fade * 0.95f));
		matrices.popPose();
	}

	private static void renderCone(PoseStack matrices, MultiBufferSource consumers, Vec3 camera,
			ActiveVisual visual, long now, ClientConfig.VfxDetail detail) {
		long age = visual.ageTicks(now);
		int trailTicks = renderDuration(visual, detail);
		if (age > trailTicks) {
			return;
		}
		float progress = clamp01(age / (float) Math.max(1, trailTicks));
		float fade = 1.0f - progress;
		fade = (float) Math.sqrt(clamp01(fade));
		if (fade <= 0.02f) {
			return;
		}
		Vec3 dir = new Vec3(visual.dx(), visual.dy(), visual.dz());
		if (dir.lengthSqr() < 1.0E-8) {
			dir = new Vec3(0.0, 0.0, 1.0);
		}
		dir = dir.normalize();
		float halfAngle = (float) Math.toRadians(visual.halfAngleDegrees());
		float expansion = 0.30f + 0.70f * (float) Math.sqrt(progress);
		float rangeNow = (float) visual.radius() * expansion;
		EffectVisualProfile profile = visual.profile();
		Vec3 origin = new Vec3(visual.x(), visual.y(), visual.z());
		Vec3 camLocal = camera.subtract(origin);
		matrices.pushPose();
		matrices.translate(visual.x() - camera.x, visual.y() - camera.y, visual.z() - camera.z);
		PoseStack.Pose pose = matrices.last();

		// Camera-facing fan plane plus a rotated secondary plane for volume.
		Vec3 side = dir.cross(camLocal);
		if (side.lengthSqr() < 1.0E-8) {
			side = dir.cross(new Vec3(0.0, 1.0, 0.0));
			if (side.lengthSqr() < 1.0E-8) {
				side = new Vec3(1.0, 0.0, 0.0);
			}
		}
		side = side.normalize();
		Vec3 up = dir.cross(side).normalize();
		int segments = detail == ClientConfig.VfxDetail.FULL ? 10 : 6;
		drawConeFan(consumers, pose, dir, side, rangeNow, halfAngle, segments, profile,
				fade, detail, 1.0f);
		if (detail == ClientConfig.VfxDetail.FULL) {
			Vec3 rotatedSide = side.scale(0.5).add(up.scale(0.8660254)).normalize();
			drawConeFan(consumers, pose, dir, rotatedSide, rangeNow, halfAngle, segments, profile,
					fade * 0.55f, detail, 0.55f);
		}

		// Leading edge arcs (camera-facing ribbons along the expanding front).
		VertexConsumer streak = consumers.getBuffer(VfxTextures.STREAK_LAYER);
		int arcSegments = segments;
		Vec3 prev = null;
		for (int i = 0; i <= arcSegments; i++) {
			float theta = -halfAngle + (2.0f * halfAngle) * (i / (float) arcSegments);
			Vec3 point = dir.scale((float) Math.cos(theta) * rangeNow)
					.add(side.scale((float) Math.sin(theta) * rangeNow));
			if (prev != null) {
				addRibbon(streak, pose, prev, point, camLocal, 0.075f, FULL_UV,
						argb(profile.brightCoreColor(), fade * 0.85f));
				addRibbon(streak, pose, prev, point, camLocal, 0.14f, FULL_UV,
						argb(profile.primaryColor(), fade * 0.30f));
			}
			prev = point;
		}
		if (detail == ClientConfig.VfxDetail.FULL) {
			// Boundary rays and a few interior effect streaks.
			for (int sign = -1; sign <= 1; sign += 2) {
				float theta = sign * halfAngle;
				Vec3 end = dir.scale((float) Math.cos(theta) * rangeNow)
						.add(side.scale((float) Math.sin(theta) * rangeNow));
				addRibbon(streak, pose, Vec3.ZERO, end, camLocal, 0.028f, FULL_UV,
						argb(profile.primaryColor(), fade * 0.36f));
			}
			for (int i = 1; i < 4; i++) {
				float theta = -halfAngle + (2.0f * halfAngle) * (i / 4.0f);
				Vec3 radial = dir.scale((float) Math.cos(theta)).add(side.scale((float) Math.sin(theta)));
				Vec3 from = radial.scale(rangeNow * 0.18f);
				Vec3 to = radial.scale(rangeNow * 0.94f);
				addRibbon(streak, pose, from, to, camLocal, 0.022f, FULL_UV,
						argb(accentColor(profile), fade * 0.24f));
			}
			styleConeAccents(consumers, pose, dir, side, rangeNow, halfAngle, profile, fade, camLocal);
		}
		matrices.popPose();
	}

	private static void drawConeFan(MultiBufferSource consumers, PoseStack.Pose pose, Vec3 dir, Vec3 side,
			float range, float halfAngle, int segments, EffectVisualProfile profile, float fade,
			ClientConfig.VfxDetail detail, float alphaScale) {
		float fillAlpha = switch (profile.streakStyle()) {
			case FIRE_TRAIL -> 0.30f;
			case CRYSTAL_SHARD -> 0.20f;
			case WIND_RIBBON -> 0.18f;
			case QUAKE_BEAM -> 0.32f;
			case JAGGED_ARC -> 0.22f;
			case RAZOR_EDGE -> 0.16f;
			default -> 0.24f;
		} * alphaScale;
		VertexConsumer vc = consumers.getBuffer(VfxTextures.GLOW_LAYER);
		int fillColor = argb(profile.primaryColor(), fade * fillAlpha);
		Vec3 prevArc = null;
		float prevTheta = 0.0f;
		for (int i = 0; i <= segments; i++) {
			float theta = -halfAngle + (2.0f * halfAngle) * (i / (float) segments);
			Vec3 radial = dir.scale((float) Math.cos(theta)).add(side.scale((float) Math.sin(theta)));
			Vec3 arc = radial.scale(range);
			if (i > 0) {
				float u0 = 0.5f + 0.48f * (float) Math.sin(prevTheta);
				float v0 = 0.5f - 0.48f * (float) Math.cos(prevTheta);
				float u1 = 0.5f + 0.48f * (float) Math.sin(theta);
				float v1 = 0.5f - 0.48f * (float) Math.cos(theta);
				// Degenerate quad forming a triangle fan wedge: origin, arc0, arc1, origin.
				vertex(vc, pose, 0.0f, 0.0f, 0.0f, 0.5f, 0.5f, fillColor);
				vertex(vc, pose, (float) prevArc.x, (float) prevArc.y, (float) prevArc.z, u0, v0, fillColor);
				vertex(vc, pose, (float) arc.x, (float) arc.y, (float) arc.z, u1, v1, fillColor);
				vertex(vc, pose, 0.0f, 0.0f, 0.0f, 0.5f, 0.5f, fillColor);
			}
			prevArc = arc;
			prevTheta = theta;
		}
	}

	private static void styleConeAccents(MultiBufferSource consumers, PoseStack.Pose pose, Vec3 dir, Vec3 side,
			float range, float halfAngle, EffectVisualProfile profile, float fade, Vec3 camLocal) {
		VertexConsumer streak = consumers.getBuffer(VfxTextures.STREAK_LAYER);
		switch (profile.streakStyle()) {
			case CRYSTAL_SHARD -> {
				for (int i = -2; i <= 2; i++) {
					float theta = halfAngle * (i / 3.0f);
					Vec3 point = dir.scale((float) Math.cos(theta) * range)
							.add(side.scale((float) Math.sin(theta) * range));
					addBillboard(consumers.getBuffer(VfxTextures.GLOW_LAYER), pose, point, camLocal,
							0.09f, 0.09f, FULL_UV, argb(profile.brightCoreColor(), fade * 0.62f));
				}
			}
			case WIND_RIBBON -> {
				float midRange = range * 0.62f;
				Vec3 prev = null;
				for (int i = 0; i <= 6; i++) {
					float theta = -halfAngle + (2.0f * halfAngle) * (i / 6.0f);
					Vec3 point = dir.scale((float) Math.cos(theta) * midRange)
							.add(side.scale((float) Math.sin(theta) * midRange));
					if (prev != null) {
						addRibbon(streak, pose, prev, point, camLocal, 0.05f, FULL_UV,
								argb(profile.brightCoreColor(), fade * 0.35f));
					}
					prev = point;
				}
			}
			case JAGGED_ARC -> {
				for (int i = -1; i <= 1; i++) {
					float theta = halfAngle * 0.5f * i;
					Vec3 from = dir.scale((float) Math.cos(theta) * range * 0.25f)
							.add(side.scale((float) Math.sin(theta) * range * 0.25f));
					Vec3 to = dir.scale((float) Math.cos(theta) * range * 0.90f)
							.add(side.scale((float) Math.sin(theta) * range * 0.90f));
					Vec3 mid = from.add(to).scale(0.5).add(side.scale(0.10 * Math.sin(range + i * 2.0)));
					addRibbon(streak, pose, from, mid, camLocal, 0.026f, FULL_UV,
							argb(profile.brightCoreColor(), fade * 0.50f));
					addRibbon(streak, pose, mid, to, camLocal, 0.026f, FULL_UV,
							argb(profile.brightCoreColor(), fade * 0.50f));
				}
			}
			case FIRE_TRAIL -> {
				for (int i = -1; i <= 1; i += 2) {
					float theta = halfAngle * 0.75f * i;
					Vec3 to = dir.scale((float) Math.cos(theta) * range * 0.92f)
							.add(side.scale((float) Math.sin(theta) * range * 0.92f));
					addRibbon(streak, pose, Vec3.ZERO, to, camLocal, 0.07f, FULL_UV,
							argb(accentColor(profile), fade * 0.30f));
				}
			}
			default -> {
			}
		}
	}

	// ---------- One-shot cues ----------

	private static void renderPulse(PoseStack matrices, MultiBufferSource consumers, Vec3 camera,
			OneShot shot, long now, ClientConfig.VfxDetail detail) {
		float progress = shot.progress(now);
		float alpha = (1.0f - progress) * 0.85f;
		if (alpha <= 0.01f) {
			return;
		}
		float radius = (float) Math.max(0.35, shot.radius()) * (0.18f + 0.82f * progress);
		EffectVisualProfile profile = shot.profile();
		matrices.pushPose();
		matrices.translate(shot.x() - camera.x, shot.y() - camera.y + 0.07, shot.z() - camera.z);
		PoseStack.Pose pose = matrices.last();
		drawGroundDecal(consumers, pose, VfxTextures.RUNE_RING_LAYER, radius, progress * 0.8f, 0.0f,
				argb(profile.primaryColor(), alpha), FULL_UV);
		if (detail == ClientConfig.VfxDetail.FULL) {
			drawGroundDecal(consumers, pose, VfxTextures.GLYPH_LAYER, radius * 0.55f, -progress * 0.6f, 0.012f,
					argb(profile.brightCoreColor(), alpha * 0.85f), glyphUv(profile.motif()));
		}
		matrices.popPose();
	}

	private static void renderImpact(PoseStack matrices, MultiBufferSource consumers, Vec3 camera,
			OneShot shot, long now, ClientConfig.VfxDetail detail) {
		float progress = shot.progress(now);
		float alpha = (1.0f - progress);
		if (alpha <= 0.01f) {
			return;
		}
		EffectVisualProfile profile = shot.profile();
		double reach = Math.max(0.35, shot.radius());
		float size = (float) (0.28 + Math.min(6.0, reach * 0.18)) * (0.7f + 0.9f * progress);
		Vec3 center = new Vec3(shot.x(), shot.y(), shot.z());
		Vec3 camLocal = camera.subtract(center);
		matrices.pushPose();
		matrices.translate(shot.x() - camera.x, shot.y() - camera.y, shot.z() - camera.z);
		PoseStack.Pose pose = matrices.last();
		addBillboard(consumers.getBuffer(VfxTextures.GLOW_LAYER), pose, Vec3.ZERO, camLocal,
				size, size, FULL_UV, argb(profile.primaryColor(), alpha * 0.55f));
		addBillboard(consumers.getBuffer(VfxTextures.GLOW_LAYER), pose, Vec3.ZERO, camLocal,
				size * 0.52f, size * 0.52f, FULL_UV, argb(profile.brightCoreColor(), alpha * 0.95f));
		if (detail == ClientConfig.VfxDetail.FULL) {
			addBillboard(consumers.getBuffer(VfxTextures.GLYPH_LAYER), pose, Vec3.ZERO, camLocal,
					size * 0.55f, size * 0.55f, glyphUv(profile.motif()),
					argb(profile.brightCoreColor(), alpha * 0.65f));
		}
		// Expanding shockwave front reaches the full resolved radius under every quality setting.
		float front = (float) (reach * (0.20 + 0.80 * progress));
		drawGroundDecal(consumers, pose, VfxTextures.RUNE_RING_LAYER,
				front, progress * 0.8f, -0.06f,
				argb(profile.primaryColor(), alpha * 0.78f), FULL_UV);
		if (shot.radius() >= 4.0) {
			drawGroundDecal(consumers, pose, VfxTextures.RUNE_RING_LAYER,
					Math.max(0.2f, front * 0.72f), -progress * 0.6f, -0.055f,
					argb(profile.brightCoreColor(), alpha * 0.42f), FULL_UV);
		}
		int puffs = detail == ClientConfig.VfxDetail.FULL
				? Math.min(3, Math.max(1, shot.count())) : 1;
		for (int i = 0; i < puffs; i++) {
			double angle = (Math.PI * 2.0 * i) / Math.max(1, puffs) + shot.sequence() * 0.9;
			double dist = (0.25 + 0.35 * progress) * Math.max(0.25, reach);
			Vec3 offset = new Vec3(Math.cos(angle) * dist, 0.12 + 0.10 * i, Math.sin(angle) * dist);
			addBillboard(consumers.getBuffer(VfxTextures.GLOW_LAYER), pose, offset, camLocal,
					0.16f * alpha + 0.06f, 0.16f * alpha + 0.06f, FULL_UV,
					argb(i % 2 == 0 ? profile.brightCoreColor() : profile.primaryColor(), alpha * 0.75f));
		}
		matrices.popPose();
	}

	private static void renderEndFade(PoseStack matrices, MultiBufferSource consumers, Vec3 camera,
			OneShot shot, long now, ClientConfig.VfxDetail detail) {
		float progress = shot.progress(now);
		float alpha = (1.0f - progress) * 0.72f;
		if (alpha <= 0.01f) {
			return;
		}
		EffectVisualProfile profile = shot.profile();
		float radius = (float) Math.max(0.3, shot.radius()) * (1.0f - 0.28f * progress);
		matrices.pushPose();
		matrices.translate(shot.x() - camera.x, shot.y() - camera.y + 0.06, shot.z() - camera.z);
		PoseStack.Pose pose = matrices.last();
		drawGroundDecal(consumers, pose, VfxTextures.RUNE_RING_LAYER, radius, -progress * 0.6f, 0.0f,
				argb(profile.primaryColor(), alpha), FULL_UV);
		drawGroundDecal(consumers, pose, VfxTextures.GLYPH_LAYER, radius * 0.5f, progress * 0.4f, 0.012f,
				argb(profile.brightCoreColor(), alpha * 0.85f), glyphUv(profile.motif()));
		matrices.popPose();
	}

	// ---------- Geometry helpers ----------

	private static int renderDuration(ActiveVisual visual, ClientConfig.VfxDetail detail) {
		int duration = Math.max(1, visual.durationTicks());
		return detail == ClientConfig.VfxDetail.REDUCED ? Math.max(1, (duration + 1) / 2) : duration;
	}

	private static void drawGroundDecal(MultiBufferSource consumers, PoseStack.Pose pose, RenderType layer,
			float radius, float rotation, float yOffset, int argb, float[] uv) {
		if (radius <= 0.001f) {
			return;
		}
		float cos = (float) Math.cos(rotation);
		float sin = (float) Math.sin(rotation);
		// Unrotated square corners (-r,-r), (-r,r), (r,r), (r,-r) rotated around Y.
		float[] bx = { -radius, -radius, radius, radius };
		float[] bz = { -radius, radius, radius, -radius };
		float[] px = new float[4];
		float[] pz = new float[4];
		for (int i = 0; i < 4; i++) {
			px[i] = bx[i] * cos - bz[i] * sin;
			pz[i] = bx[i] * sin + bz[i] * cos;
		}
		float u0 = uv[0];
		float v0 = uv[1];
		float u1 = uv[2];
		float v1 = uv[3];
		float[] us = { u0, u0, u1, u1 };
		float[] vs = { v1, v0, v0, v1 };
		VertexConsumer vc = consumers.getBuffer(layer);
		for (int i = 0; i < 4; i++) {
			vertex(vc, pose, px[i], yOffset, pz[i], us[i], vs[i], argb);
		}
	}

	private static void addRibbon(VertexConsumer vc, PoseStack.Pose pose, Vec3 a, Vec3 b, Vec3 camLocal,
			float halfWidth, float[] uv, int argb) {
		Vec3 delta = b.subtract(a);
		double length = delta.length();
		if (length < 1.0E-5) {
			return;
		}
		Vec3 mid = a.add(b).scale(0.5);
		Vec3 side = delta.cross(camLocal.subtract(mid));
		if (side.lengthSqr() < 1.0E-8) {
			side = delta.cross(new Vec3(0.0, 1.0, 0.0));
			if (side.lengthSqr() < 1.0E-8) {
				side = new Vec3(1.0, 0.0, 0.0);
			}
		}
		side = side.normalize().scale(halfWidth);
		Vec3 a0 = a.add(side);
		Vec3 a1 = a.subtract(side);
		Vec3 b0 = b.add(side);
		Vec3 b1 = b.subtract(side);
		float u0 = uv[0];
		float v0 = uv[1];
		float u1 = uv[2];
		float v1 = uv[3];
		vertex(vc, pose, (float) a0.x, (float) a0.y, (float) a0.z, u0, v0, argb);
		vertex(vc, pose, (float) a1.x, (float) a1.y, (float) a1.z, u0, v1, argb);
		vertex(vc, pose, (float) b1.x, (float) b1.y, (float) b1.z, u1, v1, argb);
		vertex(vc, pose, (float) b0.x, (float) b0.y, (float) b0.z, u1, v0, argb);
	}

	private static void addBillboard(VertexConsumer vc, PoseStack.Pose pose, Vec3 centerLocal, Vec3 camLocal,
			float halfWidth, float halfHeight, float[] uv, int argb) {
		Vec3 toCamera = camLocal.subtract(centerLocal);
		if (toCamera.lengthSqr() < 1.0E-8) {
			toCamera = new Vec3(0.0, 0.0, 1.0);
		}
		toCamera = toCamera.normalize();
		Vec3 right = toCamera.cross(new Vec3(0.0, 1.0, 0.0));
		if (right.lengthSqr() < 1.0E-8) {
			right = toCamera.cross(new Vec3(1.0, 0.0, 0.0));
		}
		right = right.normalize().scale(halfWidth);
		Vec3 up = right.cross(toCamera);
		if (up.lengthSqr() < 1.0E-8) {
			up = new Vec3(0.0, halfHeight, 0.0);
		} else {
			up = up.normalize().scale(halfHeight);
		}
		Vec3 p00 = centerLocal.subtract(right).subtract(up);
		Vec3 p10 = centerLocal.add(right).subtract(up);
		Vec3 p11 = centerLocal.add(right).add(up);
		Vec3 p01 = centerLocal.subtract(right).add(up);
		float u0 = uv[0];
		float v0 = uv[1];
		float u1 = uv[2];
		float v1 = uv[3];
		vertex(vc, pose, (float) p00.x, (float) p00.y, (float) p00.z, u0, v1, argb);
		vertex(vc, pose, (float) p10.x, (float) p10.y, (float) p10.z, u1, v1, argb);
		vertex(vc, pose, (float) p11.x, (float) p11.y, (float) p11.z, u1, v0, argb);
		vertex(vc, pose, (float) p01.x, (float) p01.y, (float) p01.z, u0, v0, argb);
	}

	private static void addVerticalColumn(VertexConsumer vc, PoseStack.Pose pose, Vec3 camLocal,
			float height, float halfWidth, int argb) {
		double horizontal = Math.sqrt(camLocal.x * camLocal.x + camLocal.z * camLocal.z);
		Vec3 right;
		if (horizontal < 1.0E-5) {
			right = new Vec3(1.0, 0.0, 0.0);
		} else {
			right = new Vec3(-camLocal.z / horizontal, 0.0, camLocal.x / horizontal);
		}
		right = right.scale(halfWidth);
		Vec3 bottomLeft = right.scale(-1.0);
		Vec3 bottomRight = right;
		Vec3 topRight = new Vec3(right.x, height, right.z);
		Vec3 topLeft = new Vec3(-right.x, height, -right.z);
		// U runs vertically along the column; V spans its width.
		vertex(vc, pose, (float) bottomLeft.x, 0.0f, (float) bottomLeft.z, 0.0f, 0.0f, argb);
		vertex(vc, pose, (float) bottomRight.x, 0.0f, (float) bottomRight.z, 0.0f, 1.0f, argb);
		vertex(vc, pose, (float) topRight.x, height, (float) topRight.z, 1.0f, 1.0f, argb);
		vertex(vc, pose, (float) topLeft.x, height, (float) topLeft.z, 1.0f, 0.0f, argb);
	}

	private static Vec3 sideVector(Vec3 dir, Vec3 camLocal) {
		Vec3 side = dir.cross(camLocal);
		if (side.lengthSqr() < 1.0E-8) {
			side = dir.cross(new Vec3(0.0, 1.0, 0.0));
			if (side.lengthSqr() < 1.0E-8) {
				return new Vec3(1.0, 0.0, 0.0);
			}
		}
		return side.normalize();
	}

	private static void vertex(VertexConsumer vc, PoseStack.Pose pose, float x, float y, float z,
			float u, float v, int argb) {
		vc.addVertex(pose, x, y, z)
				.setColor(argb)
				.setUv(u, v)
				.setOverlay(OverlayTexture.NO_OVERLAY)
				.setLight(LightTexture.FULL_BRIGHT)
				.setNormal(pose, 0.0f, 1.0f, 0.0f);
	}

	private static float[] glyphUv(EmblemMotif motif) {
		return GLYPH_UV[motif == null ? EmblemMotif.STAR.ordinal() : motif.ordinal()];
	}

	private static int accentColor(EffectVisualProfile profile) {
		return profile.hasMutationAccent() ? profile.mutationAccentColor() : profile.primaryColor();
	}

	private static int argb(int rgb, float alpha) {
		int a = Math.round(clamp01(alpha) * 255.0f);
		return (a << 24) | (rgb & 0xFFFFFF);
	}

	private static float clamp01(float value) {
		return value < 0.0f ? 0.0f : value > 1.0f ? 1.0f : value;
	}
}
