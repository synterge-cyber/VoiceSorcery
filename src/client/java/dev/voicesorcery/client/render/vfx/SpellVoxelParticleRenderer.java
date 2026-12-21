package dev.voicesorcery.client.render.vfx;

import java.util.IdentityHashMap;
import java.util.Map;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import dev.voicesorcery.client.render.vfx.SpellVoxelParticleSystem.FlipbookSprite;
import dev.voicesorcery.client.render.vfx.SpellVoxelParticleSystem.Sheet;
import dev.voicesorcery.client.render.vfx.SpellVoxelParticleSystem.Tone;
import dev.voicesorcery.client.render.vfx.SpellVoxelParticleSystem.VoxelParticle;
import dev.voicesorcery.client.voice.ClientConfig;

import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

/**
 * Batched renderer for the Phase R2 3D voxel micro-cubes and 8-frame
 * pixel-art flipbook sprites.
 *
 * <p>Voxels emit all six outward-CCW faces of each cube rotated by sub-tick
 * interpolated Euler angles around their interpolated centers. Cube colors are
 * kept UN-BLEACHED per tone: only hot {@link Tone#CORE} cubes render
 * full-bright through the culled 1x1-white true-additive pipeline and are
 * captured by the 0.50 offscreen bloom pass; saturated {@link Tone#MID} cubes
 * render non-additive full-bright (no face lighting, no bloom washout) and
 * vibrant profile-hue-normalized {@link Tone#EDGE} / obsidian
 * {@link Tone#DARK_CORE} cubes render with authentic Minecraft directional
 * face shading (1.00 / 0.88 / 0.82 / 0.72). MID/EDGE/DARK_CORE all route
 * through the opaque depth-writing, backface-culled voxel pipeline so back
 * faces never overwrite front faces and never feed bloom.
 *
 * <p>Flipbook sprites render as camera-facing billboard quads using the
 * exact {@code 4x2} atlas UVs from {@link SpellRenderPipelines#flipbookUv(int)}.
 * Vanilla custom-shader mode routes through {@code SURFACE_FLIPBOOK}
 * ({@code glowMode == 8}) in {@code spell_energy.fsh}; Iris mode binds the
 * bundled white-RGB+alpha NEAREST sheet from {@link IrisMaskTextureCache} and
 * tints it with the Effect's midColor/coreColor so no black rectangles appear.
 */
public final class SpellVoxelParticleRenderer {
	/** Authentic Minecraft directional face shading for non-emissive cubes. */
	private static final float[] FACE_SHADES = {
			1.00f, // +Y top
			0.72f, // -Y bottom
			0.88f, // +Z
			0.88f, // -Z
			0.82f, // +X
			0.82f  // -X
	};
	// Each face uses canonical U/V axes with U x V == outward normal, so the
	// QUAD_SIGNS corner order is CCW seen from outside: (edge1 x edge2) . n > 0.
	// Culling-enabled voxel pipelines rely on this exact outward winding.
	static final float[][] FACE_NORMALS = {
			{ 0.0f, 1.0f, 0.0f },
			{ 0.0f, -1.0f, 0.0f },
			{ 0.0f, 0.0f, 1.0f },
			{ 0.0f, 0.0f, -1.0f },
			{ 1.0f, 0.0f, 0.0f },
			{ -1.0f, 0.0f, 0.0f }
	};
	static final float[][] FACE_U = {
			{ 1.0f, 0.0f, 0.0f },
			{ 1.0f, 0.0f, 0.0f },
			{ 1.0f, 0.0f, 0.0f },
			{ 1.0f, 0.0f, 0.0f },
			{ 0.0f, 0.0f, 1.0f },
			{ 0.0f, 0.0f, 1.0f }
	};
	static final float[][] FACE_V = {
			{ 0.0f, 0.0f, -1.0f }, // +Y
			{ 0.0f, 0.0f, 1.0f },  // -Y
			{ 0.0f, 1.0f, 0.0f },  // +Z
			{ 0.0f, -1.0f, 0.0f }, // -Z
			{ 0.0f, -1.0f, 0.0f }, // +X
			{ 0.0f, 1.0f, 0.0f }   // -X
	};
	static final int[][] QUAD_SIGNS = {
			{ -1, -1 },
			{ 1, -1 },
			{ 1, 1 },
			{ -1, 1 }
	};
	private static final double[] IDENTITY_BASIS = {
			0.0, 0.0, -1.0,
			1.0, 0.0, 0.0,
			0.0, 1.0, 0.0
	};
	private static final float DARK_CORE_BLEND = 0.72f;
	// Iris-only soft RGBA halo behind hot CORE cubes (glow.png via EYES).
	static final float CORE_HALO_SCALE = 2.4f;
	static final float CORE_HALO_ALPHA = 0.30f;

	private SpellVoxelParticleRenderer() {
	}

	public static boolean hasBloomParticles(@Nullable SpellVoxelParticleSystem system) {
		return system != null && system.hasBloomParticles();
	}

	/** Only hot CORE cubes render through the additive/emissive pipeline. */
	static boolean isAdditiveTone(Tone tone) {
		return tone == Tone.CORE;
	}

	/** EDGE/DARK_CORE get Minecraft directional face shading; MID stays full-bright. */
	static boolean isShadedTone(Tone tone) {
		return tone == Tone.EDGE || tone == Tone.DARK_CORE;
	}

	/** Only CORE cubes are captured into the offscreen 0.50 bloom pass. */
	static boolean isBloomTone(Tone tone) {
		return tone == Tone.CORE;
	}

	/**
	 * Renders all active voxels/sprites. When {@code captureOnly} is true only
	 * bloom-eligible geometry (CORE/MID cubes and additive flipbooks) is
	 * emitted into the bloom capture consumers; EDGE/DARK_CORE cubes and
	 * non-additive sprites are skipped completely.
	 */
	public static void render(@Nullable SpellVoxelParticleSystem system, @Nullable PoseStack matrices,
			@Nullable MultiBufferSource consumers, double camX, double camY, double camZ,
			@Nullable double[] cameraBasis, float partialTick, @Nullable ClientConfig.VfxDetail detail,
			boolean captureOnly, boolean irisActive) {
		if (system == null || matrices == null || consumers == null || detail == null
				|| detail == ClientConfig.VfxDetail.OFF || !system.isActive()) {
			return;
		}
		float partial = Float.isFinite(partialTick)
				? Math.max(0.0f, Math.min(1.0f, partialTick)) : 0.0f;
		double[] basis = cameraBasis == null ? IDENTITY_BASIS : cameraBasis;
		if (basis.length < 9) {
			basis = IDENTITY_BASIS;
		}
		PoseStack.Pose pose = matrices.last();
		Map<RenderType, VertexConsumer> consumerCache = new IdentityHashMap<>();

		renderVoxels(system, pose, consumers, consumerCache, camX, camY, camZ,
				basis, partial, detail, captureOnly, irisActive);
		renderFlipbooks(system, pose, consumers, consumerCache, camX, camY, camZ,
				basis, partial, captureOnly, irisActive);
	}

	private static void renderVoxels(SpellVoxelParticleSystem system, PoseStack.Pose pose,
			MultiBufferSource consumers, Map<RenderType, VertexConsumer> consumerCache,
			double camX, double camY, double camZ, double[] basis, float partial,
			ClientConfig.VfxDetail detail, boolean captureOnly, boolean irisActive) {
		for (VoxelParticle particle : system.voxels()) {
			if (particle == null) {
				continue;
			}
			Tone tone = particle.tone == null ? Tone.MID : particle.tone;
			boolean additive = isAdditiveTone(tone);
			boolean shaded = isShadedTone(tone);
			if (captureOnly && !isBloomTone(tone)) {
				continue;
			}
			float progress = particle.progress(partial);
			float scale = particle.baseScale * SpellVoxelParticleSystem.scaleEnvelope(progress);
			if (!Float.isFinite(scale) || scale <= 0.0005f) {
				continue;
			}
			RenderType type = SpellRenderPipelines.voxelCubeRenderType(additive, irisActive);
			VertexConsumer vc = bufferFor(consumers, consumerCache, type);
			if (vc == null) {
				continue;
			}
			EffectVfxProfile profile = particle.profile == null
					? EffectVfxRegistry.FALLBACK : particle.profile;
			double centerX = particle.interpolatedX(partial) - camX;
			double centerY = particle.interpolatedY(partial) - camY;
			double centerZ = particle.interpolatedZ(partial) - camZ;
			double rotX = particle.interpolatedRotX(partial);
			double rotY = particle.interpolatedRotY(partial);
			double rotZ = particle.interpolatedRotZ(partial);
			double cosX = Math.cos(rotX);
			double sinX = Math.sin(rotX);
			double cosY = Math.cos(rotY);
			double sinY = Math.sin(rotY);
			double cosZ = Math.cos(rotZ);
			double sinZ = Math.sin(rotZ);
			if (irisActive && detail == ClientConfig.VfxDetail.FULL
					&& !captureOnly && tone == Tone.CORE) {
				// Soft radial halo ONLY behind hot CORE cubes; MID/EDGE/DARK_CORE
				// opaque cubes stay solid and razor-sharp with no halo.
				RenderType haloType = SpellRenderPipelines.irisSoftHaloRenderType();
				VertexConsumer haloVc = bufferFor(consumers, consumerCache, haloType);
				if (haloVc != null) {
					float haloSize = scale * CORE_HALO_SCALE;
					emitHaloBillboard(haloVc, pose,
							(float) centerX, (float) centerY, (float) centerZ,
							haloSize * 0.5f, profile.coreColor(), CORE_HALO_ALPHA, basis);
				}
			}
			float half = scale * 0.5f;
			int baseRgb = baseRgb(tone, profile);
			int alpha = 255;
			for (int face = 0; face < 6; face++) {
				float nx = FACE_NORMALS[face][0];
				float ny = FACE_NORMALS[face][1];
				float nz = FACE_NORMALS[face][2];
				float ux = FACE_U[face][0];
				float uy = FACE_U[face][1];
				float uz = FACE_U[face][2];
				float vx = FACE_V[face][0];
				float vy = FACE_V[face][1];
				float vz = FACE_V[face][2];
				float shade = shaded ? FACE_SHADES[face] : 1.0f;
				int shadedRgb = shadeRgb(baseRgb, shade);
				// Rotate the canonical face normal for proper view lighting.
				double[] rotatedNormal = rotateEuler(nx, ny, nz, cosX, sinX, cosY, sinY, cosZ, sinZ);
				for (int cornerIndex = 0; cornerIndex < 4; cornerIndex++) {
					int sx = QUAD_SIGNS[cornerIndex][0];
					int sy = QUAD_SIGNS[cornerIndex][1];
					float lx = nx * half + ux * (sx * half) + vx * (sy * half);
					float ly = ny * half + uy * (sx * half) + vy * (sy * half);
					float lz = nz * half + uz * (sx * half) + vz * (sy * half);
					double[] rotated = rotateEuler(lx, ly, lz,
							cosX, sinX, cosY, sinY, cosZ, sinZ);
					vc.addVertex(pose,
									(float) (centerX + rotated[0]),
									(float) (centerY + rotated[1]),
									(float) (centerZ + rotated[2]))
							.setColor((shadedRgb >> 16) & 0xFF,
									(shadedRgb >> 8) & 0xFF,
									shadedRgb & 0xFF, alpha)
							.setUv(0.5f, 0.5f)
							.setOverlay(OverlayTexture.NO_OVERLAY)
							.setLight(LightTexture.FULL_BRIGHT)
							.setNormal(pose,
									(float) rotatedNormal[0],
									(float) rotatedNormal[1],
									(float) rotatedNormal[2]);
				}
			}
		}
	}

	private static void renderFlipbooks(SpellVoxelParticleSystem system, PoseStack.Pose pose,
			MultiBufferSource consumers, Map<RenderType, VertexConsumer> consumerCache,
			double camX, double camY, double camZ, double[] basis, float partial,
			boolean captureOnly, boolean irisActive) {
		double forwardX = basis[0];
		double forwardY = basis[1];
		double forwardZ = basis[2];
		double rightX = basis[3];
		double rightY = basis[4];
		double rightZ = basis[5];
		double upX = basis[6];
		double upY = basis[7];
		double upZ = basis[8];
		for (FlipbookSprite sprite : system.sprites()) {
			if (sprite == null || (captureOnly && !sprite.additive)) {
				continue;
			}
			float progress = sprite.progress(partial);
			float scale = sprite.scaleAt(progress);
			if (!Float.isFinite(scale) || scale <= 0.0005f) {
				continue;
			}
			Sheet sheet = sprite.sheet == null ? Sheet.BURST : sprite.sheet;
			Identifier sheetTexture = sheetTexture(sheet);
			EffectVfxProfile profile = sprite.profile == null
					? EffectVfxRegistry.FALLBACK : sprite.profile;
			boolean additive = sprite.additive;
			boolean shaderMode = SpellRenderPipelines.customFlipbookShaderReady(profile, irisActive);
			RenderType type = null;
			if (shaderMode) {
				type = SpellRenderPipelines.customFlipbookRenderType(profile, sheetTexture, additive);
				if (type == null) {
					shaderMode = false;
				}
			}
			if (!shaderMode) {
				type = irisActive
						? SpellRenderPipelines.irisFlipbookRenderType(sheetTexture, additive)
						: SpellRenderPipelines.fallbackFlipbookRenderType(profile, sheetTexture, additive);
			}
			VertexConsumer vc = bufferFor(consumers, consumerCache, type);
			if (vc == null) {
				continue;
			}
			// Exact discrete 8-frame selection: never blend adjacent frames.
			int frame = Math.min(7, Math.max(0, (int) Math.floor(progress * 8.0f)));
			float[] uv = SpellRenderPipelines.flipbookUv(frame);
			float u0 = uv[0];
			float v0 = uv[1];
			float u1 = uv[2];
			float v1 = uv[3];

			float cosRoll = (float) Math.cos(sprite.rollRad);
			float sinRoll = (float) Math.sin(sprite.rollRad);
			double rolledRightX = rightX * cosRoll + upX * sinRoll;
			double rolledRightY = rightY * cosRoll + upY * sinRoll;
			double rolledRightZ = rightZ * cosRoll + upZ * sinRoll;
			double rolledUpX = upX * cosRoll - rightX * sinRoll;
			double rolledUpY = upY * cosRoll - rightY * sinRoll;
			double rolledUpZ = upZ * cosRoll - rightZ * sinRoll;

			double centerX = sprite.interpolatedX(partial) - camX;
			double centerY = sprite.interpolatedY(partial) - camY;
			double centerZ = sprite.interpolatedZ(partial) - camZ;
			float half = scale * 0.5f;
			float tlX = (float) (centerX - rolledRightX * half + rolledUpX * half);
			float tlY = (float) (centerY - rolledRightY * half + rolledUpY * half);
			float tlZ = (float) (centerZ - rolledRightZ * half + rolledUpZ * half);
			float trX = (float) (centerX + rolledRightX * half + rolledUpX * half);
			float trY = (float) (centerY + rolledRightY * half + rolledUpY * half);
			float trZ = (float) (centerZ + rolledRightZ * half + rolledUpZ * half);
			float brX = (float) (centerX + rolledRightX * half - rolledUpX * half);
			float brY = (float) (centerY + rolledRightY * half - rolledUpY * half);
			float brZ = (float) (centerZ + rolledRightZ * half - rolledUpZ * half);
			float blX = (float) (centerX - rolledRightX * half - rolledUpX * half);
			float blY = (float) (centerY - rolledRightY * half - rolledUpY * half);
			float blZ = (float) (centerZ - rolledRightZ * half - rolledUpZ * half);
			float nx = (float) -forwardX;
			float ny = (float) -forwardY;
			float nz = (float) -forwardZ;

			// Billboard winding CCW toward the camera-facing normal (-forward):
			// tl -> bl -> br -> tr. The Iris additive EYES pipeline enables
			// backface culling, so the old tl -> tr -> br -> bl order was culled.
			if (shaderMode) {
				float dissolve = sprite.dissolveAt(progress);
				float emissive = SpellGeometryUtil.emissiveBoost(profile, 1.0);
				SpellGeometryUtil.vertex(vc, pose, tlX, tlY, tlZ, u0, v0, nx, ny, nz,
						true, profile, 0.5f, dissolve, 0.0f, 1.0f, emissive,
						0.0f, 0.0f, 0.0f, SpellGeometryUtil.SURFACE_FLIPBOOK);
				SpellGeometryUtil.vertex(vc, pose, blX, blY, blZ, u0, v1, nx, ny, nz,
						true, profile, 0.5f, dissolve, 0.0f, 1.0f, emissive,
						0.0f, 0.0f, 0.0f, SpellGeometryUtil.SURFACE_FLIPBOOK);
				SpellGeometryUtil.vertex(vc, pose, brX, brY, brZ, u1, v1, nx, ny, nz,
						true, profile, 0.5f, dissolve, 0.0f, 1.0f, emissive,
						0.0f, 0.0f, 0.0f, SpellGeometryUtil.SURFACE_FLIPBOOK);
				SpellGeometryUtil.vertex(vc, pose, trX, trY, trZ, u1, v0, nx, ny, nz,
						true, profile, 0.5f, dissolve, 0.0f, 1.0f, emissive,
						0.0f, 0.0f, 0.0f, SpellGeometryUtil.SURFACE_FLIPBOOK);
			} else {
				float alpha = 1.0f;
				if (sprite.dissolveTail) {
					float tail = Math.max(0.0f, Math.min(1.0f, (progress - 0.60f) / 0.40f));
					alpha *= 1.0f - tail;
				}
				if (alpha <= 0.002f) {
					continue;
				}
				int rgb = additive ? profile.coreColor() : profile.midColor();
				int argb = ((Math.round(alpha * 255.0f) & 0xFF) << 24) | rgb;
				emitDirectSpriteVertex(vc, pose, tlX, tlY, tlZ, u0, v0, nx, ny, nz, argb);
				emitDirectSpriteVertex(vc, pose, blX, blY, blZ, u0, v1, nx, ny, nz, argb);
				emitDirectSpriteVertex(vc, pose, brX, brY, brZ, u1, v1, nx, ny, nz, argb);
				emitDirectSpriteVertex(vc, pose, trX, trY, trZ, u1, v0, nx, ny, nz, argb);
			}
		}
	}

	private static void emitHaloBillboard(VertexConsumer vc, PoseStack.Pose pose,
			float cx, float cy, float cz, float halfSize, int rgb, float alpha,
			double[] basis) {
		if (vc == null || halfSize <= 0.001f || alpha <= 0.001f) {
			return;
		}
		double rx = basis[3];
		double ry = basis[4];
		double rz = basis[5];
		double ux = basis[6];
		double uy = basis[7];
		double uz = basis[8];
		double nx = ry * uz - rz * uy;
		double ny = rz * ux - rx * uz;
		double nz = rx * uy - ry * ux;
		double nLen = Math.sqrt(nx * nx + ny * ny + nz * nz);
		if (nLen > 1.0E-8) {
			nx /= nLen;
			ny /= nLen;
			nz /= nLen;
		} else {
			nx = 0.0;
			ny = 1.0;
			nz = 0.0;
		}
		float[][] corners = {
				{ cx - (float) (rx * halfSize) - (float) (ux * halfSize),
						cy - (float) (ry * halfSize) - (float) (uy * halfSize),
						cz - (float) (rz * halfSize) - (float) (uz * halfSize), 0.0f, 1.0f },
				{ cx + (float) (rx * halfSize) - (float) (ux * halfSize),
						cy + (float) (ry * halfSize) - (float) (uy * halfSize),
						cz + (float) (rz * halfSize) - (float) (uz * halfSize), 1.0f, 1.0f },
				{ cx + (float) (rx * halfSize) + (float) (ux * halfSize),
						cy + (float) (ry * halfSize) + (float) (uy * halfSize),
						cz + (float) (rz * halfSize) + (float) (uz * halfSize), 1.0f, 0.0f },
				{ cx - (float) (rx * halfSize) + (float) (ux * halfSize),
						cy - (float) (ry * halfSize) + (float) (uy * halfSize),
						cz - (float) (rz * halfSize) + (float) (uz * halfSize), 0.0f, 0.0f }
		};
		for (int i = 0; i < 4; i++) {
			SpellGeometryUtil.glowVertex(vc, pose, corners[i][0], corners[i][1], corners[i][2],
					corners[i][3], corners[i][4], (float) nx, (float) ny, (float) nz,
					false, true, rgb, alpha);
		}
		for (int i : new int[] { 0, 3, 2, 1 }) {
			SpellGeometryUtil.glowVertex(vc, pose, corners[i][0], corners[i][1], corners[i][2],
					corners[i][3], corners[i][4], (float) -nx, (float) -ny, (float) -nz,
					false, true, rgb, alpha);
		}
	}

	private static void emitDirectSpriteVertex(VertexConsumer vc, PoseStack.Pose pose,
			float x, float y, float z, float u, float v, float nx, float ny, float nz, int argb) {
		vc.addVertex(pose, x, y, z)
				.setColor(argb)
				.setUv(u, v)
				.setOverlay(OverlayTexture.NO_OVERLAY)
				.setLight(LightTexture.FULL_BRIGHT)
				.setNormal(pose, nx, ny, nz);
	}

	private static @Nullable VertexConsumer bufferFor(MultiBufferSource consumers,
			Map<RenderType, VertexConsumer> cache, @Nullable RenderType type) {
		if (type == null) {
			return null;
		}
		VertexConsumer existing = cache.get(type);
		if (existing != null) {
			return existing;
		}
		VertexConsumer created = consumers.getBuffer(type);
		if (created != null) {
			cache.put(type, created);
		}
		return created;
	}

	private static int baseRgb(Tone tone, EffectVfxProfile profile) {
		return switch (tone) {
			case CORE -> profile.coreColor();
			case MID -> profile.midColor();
			case EDGE -> SpellVoxelParticleSystem.vividEdgeColor(profile);
			case DARK_CORE -> SpellVoxelParticleSystem.mixRgb(
					profile.edgeColor(), SpellVoxelParticleSystem.DARK_CORE_COLOR, DARK_CORE_BLEND);
		};
	}

	private static int shadeRgb(int rgb, float shade) {
		if (shade >= 0.999f) {
			return rgb;
		}
		int r = Math.round(((rgb >> 16) & 0xFF) * shade);
		int g = Math.round(((rgb >> 8) & 0xFF) * shade);
		int b = Math.round((rgb & 0xFF) * shade);
		return ((Math.max(0, Math.min(255, r)) & 0xFF) << 16)
				| ((Math.max(0, Math.min(255, g)) & 0xFF) << 8)
				| (Math.max(0, Math.min(255, b)) & 0xFF);
	}

	/** Rotates a vector by X, then Y, then Z Euler angles. */
	private static double[] rotateEuler(double x, double y, double z,
			double cosX, double sinX, double cosY, double sinY,
			double cosZ, double sinZ) {
		double y1 = y * cosX - z * sinX;
		double z1 = y * sinX + z * cosX;
		double x2 = x * cosY + z1 * sinY;
		double z2 = -x * sinY + z1 * cosY;
		double x3 = x2 * cosZ - y1 * sinZ;
		double y3 = x2 * sinZ + y1 * cosZ;
		return new double[] { x3, y3, z2 };
	}

	private static Identifier sheetTexture(Sheet sheet) {
		return switch (sheet) {
			case BURST -> SpellRenderPipelines.VFX_BURST_SHEET_TEXTURE;
			case SLASH -> SpellRenderPipelines.VFX_SLASH_SHEET_TEXTURE;
			case SPARK -> SpellRenderPipelines.VFX_SPARK_SHEET_TEXTURE;
		};
	}
}
