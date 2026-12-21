package dev.voicesorcery.client.render.vfx;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

/**
 * Shared procedural mesh emitters for the Batch A geometry builders: 3D
 * spheres, feathered camera-facing ribbons, feathered 3D ring bands and
 * near-camera alpha attenuation. Every ribbon/ring maps its width across
 * UV.y so {@code spell_energy.fsh} can feather polygon edges smoothly.
 */
final class SpellFxMeshUtil {
	private SpellFxMeshUtil() {
	}

	static float nearCameraAlpha(double vx, double vy, double vz,
			double camLocalX, double camLocalY, double camLocalZ) {
		return nearCameraAlpha(vx, vy, vz, camLocalX, camLocalY, camLocalZ, 0.45f, 1.15f);
	}

	static float nearCameraAlpha(double vx, double vy, double vz,
			double camLocalX, double camLocalY, double camLocalZ,
			float nearStart, float nearSpan) {
		double dx = camLocalX - vx;
		double dy = camLocalY - vy;
		double dz = camLocalZ - vz;
		float distToCam = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
		float span = Math.max(0.001f, nearSpan);
		return SpellGeometryUtil.clamp01((distToCam - nearStart) / span);
	}

	static void emitSphere(VertexConsumer vc, PoseStack.Pose pose,
			double cx, double cy, double cz, double[] right, double[] up, double[] forward,
			float radius, float alpha, float dissolve, EffectVfxProfile profile,
			boolean shaderMode, float scrollU, float scrollV, float emissive,
			int surfaceMode, double camLocalX, double camLocalY, double camLocalZ) {
		emitSphere(vc, pose, cx, cy, cz, right, up, forward, radius, alpha, dissolve,
				profile, shaderMode, scrollU, scrollV, emissive, surfaceMode,
				camLocalX, camLocalY, camLocalZ, 0.45f, 1.15f);
	}

	static void emitSphere(VertexConsumer vc, PoseStack.Pose pose,
			double cx, double cy, double cz, double[] right, double[] up, double[] forward,
			float radius, float alpha, float dissolve, EffectVfxProfile profile,
			boolean shaderMode, float scrollU, float scrollV, float emissive,
			int surfaceMode, double camLocalX, double camLocalY, double camLocalZ,
			float nearStart, float nearSpan) {
		emitSphere(vc, pose, cx, cy, cz, right, up, forward, radius, alpha, dissolve,
				profile, shaderMode, scrollU, scrollV, emissive, surfaceMode,
				camLocalX, camLocalY, camLocalZ, nearStart, nearSpan, 0.0f);
	}

	/**
	 * Sphere emitter with an optional view-facing transparency gradient:
	 * {@code viewEdgeFadePower > 0} multiplies vertex alpha by
	 * {@code pow(abs(dot(normal, viewToCamera)), power)}, keeping the sphere
	 * center opaque while fading silhouette/back faces toward transparent.
	 */
	static void emitSphere(VertexConsumer vc, PoseStack.Pose pose,
			double cx, double cy, double cz, double[] right, double[] up, double[] forward,
			float radius, float alpha, float dissolve, EffectVfxProfile profile,
			boolean shaderMode, float scrollU, float scrollV, float emissive,
			int surfaceMode, double camLocalX, double camLocalY, double camLocalZ,
			float nearStart, float nearSpan, float viewEdgeFadePower) {
		int sides = radius >= 4.0f ? 32 : radius >= 1.5f ? 20 : 12;
		int rings = radius >= 4.0f ? 16 : radius >= 1.5f ? 10 : 6;
		emitSphereImpl(vc, pose, cx, cy, cz, right, up, forward,
				radius, 0.0f, 0.0f, 0.0f, 1.0f, sides, rings,
				alpha, dissolve, profile, shaderMode, scrollU, scrollV,
				emissive, surfaceMode, camLocalX, camLocalY, camLocalZ,
				nearStart, nearSpan, viewEdgeFadePower);
	}

	/**
	 * Deformed billowing sphere for fireball/blast volumes. Each vertex radius
	 * is modulated by deterministic 3D {@link #billowNoise} driven by
	 * {@code noiseTime}/{@code noiseSeed}, and the shape is stretched along the
	 * supplied {@code forward} axis by {@code forwardStretch} to break the
	 * perfect-sphere silhouette.
	 */
	static void emitDeformedSphere(VertexConsumer vc, PoseStack.Pose pose,
			double cx, double cy, double cz, double[] right, double[] up, double[] forward,
			float radius, float noiseAmplitude, float noiseTime, float noiseSeed,
			float forwardStretch, int sides, int rings,
			float alpha, float dissolve, EffectVfxProfile profile,
			boolean shaderMode, float scrollU, float scrollV, float emissive,
			int surfaceMode, double camLocalX, double camLocalY, double camLocalZ,
			float nearStart, float nearSpan, float viewEdgeFadePower) {
		emitSphereImpl(vc, pose, cx, cy, cz, right, up, forward,
				radius, noiseAmplitude, noiseTime, noiseSeed, forwardStretch,
				sides, rings, alpha, dissolve, profile, shaderMode, scrollU, scrollV,
				emissive, surfaceMode, camLocalX, camLocalY, camLocalZ,
				nearStart, nearSpan, viewEdgeFadePower);
	}

	private static void emitSphereImpl(VertexConsumer vc, PoseStack.Pose pose,
			double cx, double cy, double cz, double[] right, double[] up, double[] forward,
			float radius, float noiseAmplitude, float noiseTime, float noiseSeed,
			float forwardStretch, int sides, int rings,
			float alpha, float dissolve, EffectVfxProfile profile,
			boolean shaderMode, float scrollU, float scrollV, float emissive,
			int surfaceMode, double camLocalX, double camLocalY, double camLocalZ,
			float nearStart, float nearSpan, float viewEdgeFadePower) {
		if (vc == null || radius <= 0.0015f || alpha <= 0.002f || dissolve >= 0.999f) {
			return;
		}
		int safeSides = Math.max(3, sides);
		int safeRings = Math.max(2, rings);
		float effectiveStretch = Float.isFinite(forwardStretch) && forwardStretch > 0.01f
				? forwardStretch : 1.0f;
		float rampU = surfaceMode == SpellGeometryUtil.SURFACE_SLEEVE ? 0.42f
				: (surfaceMode == SpellGeometryUtil.SURFACE_CORE
						|| surfaceMode == SpellGeometryUtil.SURFACE_GLOW_CORE) ? 1.0f : 0.58f;
		float fresnelNorm = surfaceMode == SpellGeometryUtil.SURFACE_SLEEVE
				|| surfaceMode == SpellGeometryUtil.SURFACE_STANDARD
				? SpellGeometryUtil.fresnelNorm(profile) : 0.0f;
		for (int ring = 0; ring < safeRings; ring++) {
			double theta0 = Math.PI * ring / safeRings;
			double theta1 = Math.PI * (ring + 1) / safeRings;
			for (int i = 0; i < safeSides; i++) {
				double phi0 = Math.PI * 2.0 * i / safeSides;
				double phi1 = Math.PI * 2.0 * (i + 1) / safeSides;
				emitSphereVertex(vc, pose, cx, cy, cz, right, up, forward,
						theta0, phi0, radius, noiseAmplitude, noiseTime, noiseSeed,
						effectiveStretch, alpha, dissolve, profile, shaderMode,
						scrollU, scrollV, emissive, surfaceMode, rampU, fresnelNorm,
						camLocalX, camLocalY, camLocalZ, 0.0f, 1.0f, nearStart, nearSpan,
						viewEdgeFadePower);
				emitSphereVertex(vc, pose, cx, cy, cz, right, up, forward,
						theta1, phi0, radius, noiseAmplitude, noiseTime, noiseSeed,
						effectiveStretch, alpha, dissolve, profile, shaderMode,
						scrollU, scrollV, emissive, surfaceMode, rampU, fresnelNorm,
						camLocalX, camLocalY, camLocalZ, 0.0f, 0.0f, nearStart, nearSpan,
						viewEdgeFadePower);
				emitSphereVertex(vc, pose, cx, cy, cz, right, up, forward,
						theta1, phi1, radius, noiseAmplitude, noiseTime, noiseSeed,
						effectiveStretch, alpha, dissolve, profile, shaderMode,
						scrollU, scrollV, emissive, surfaceMode, rampU, fresnelNorm,
						camLocalX, camLocalY, camLocalZ, 1.0f, 0.0f, nearStart, nearSpan,
						viewEdgeFadePower);
				emitSphereVertex(vc, pose, cx, cy, cz, right, up, forward,
						theta0, phi1, radius, noiseAmplitude, noiseTime, noiseSeed,
						effectiveStretch, alpha, dissolve, profile, shaderMode,
						scrollU, scrollV, emissive, surfaceMode, rampU, fresnelNorm,
						camLocalX, camLocalY, camLocalZ, 1.0f, 1.0f, nearStart, nearSpan,
						viewEdgeFadePower);
			}
		}
	}

	/**
	 * Deterministic low-frequency billow noise in {@code [-1, 1]} keyed on a
	 * unit direction, evolving with {@code time} and {@code seed}.
	 */
	static float billowNoise(double nx, double ny, double nz, float time, float seed) {
		double value = 0.46 * Math.sin(nx * 3.7 + ny * 2.9 + nz * 4.4 + time * 1.9 + seed)
				+ 0.30 * Math.sin(ny * 5.3 - nx * 4.1 + nz * 3.2 - time * 1.4 + seed * 1.7)
				+ 0.18 * Math.cos((nx + nz) * 5.7 + ny * 2.1 + time * 1.1 + seed * 2.3)
				+ 0.14 * Math.sin(nx * nx * 6.5 + ny * ny * 4.2 + nz * 2.4
						- time * 2.2 + seed * 0.7);
		return (float) Math.max(-1.0, Math.min(1.0, value));
	}

	private static void emitSphereVertex(VertexConsumer vc, PoseStack.Pose pose,
			double cx, double cy, double cz, double[] right, double[] up, double[] forward,
			double theta, double phi, float radius, float noiseAmplitude, float noiseTime,
			float noiseSeed, float forwardStretch, float alpha, float dissolve,
			EffectVfxProfile profile, boolean shaderMode, float scrollU, float scrollV,
			float emissive, int surfaceMode, float rampU, float fresnelNorm,
			double camLocalX, double camLocalY, double camLocalZ, float u, float v,
			float nearStart, float nearSpan, float viewEdgeFadePower) {
		double sinT = Math.sin(theta);
		double cosT = Math.cos(theta);
		double cosP = Math.cos(phi);
		double sinP = Math.sin(phi);
		double nx = sinT * cosP;
		double ny = sinT * sinP;
		double nz = cosT;
		double dxN = right[0] * nx + up[0] * ny + forward[0] * nz;
		double dyN = right[1] * nx + up[1] * ny + forward[1] * nz;
		double dzN = right[2] * nx + up[2] * ny + forward[2] * nz;
		double radialScale = 1.0;
		if (noiseAmplitude > 0.0001f) {
			radialScale = Math.max(0.20,
					1.0 + noiseAmplitude * billowNoise(nx, ny, nz, noiseTime, noiseSeed));
		}
		double lx = nx * radius * radialScale;
		double ly = ny * radius * radialScale;
		double lz = nz * radius * radialScale * forwardStretch;
		float x = (float) (cx + right[0] * lx + up[0] * ly + forward[0] * lz);
		float y = (float) (cy + right[1] * lx + up[1] * ly + forward[1] * lz);
		float z = (float) (cz + right[2] * lx + up[2] * ly + forward[2] * lz);
		float vAlpha = alpha * nearCameraAlpha(x, y, z, camLocalX, camLocalY, camLocalZ,
				nearStart, nearSpan);
		if (viewEdgeFadePower > 0.001f) {
			double vx = camLocalX - x;
			double vy = camLocalY - y;
			double vz = camLocalZ - z;
			double viewLen = Math.sqrt(vx * vx + vy * vy + vz * vz);
			double ndotv = viewLen < 1.0E-7 ? 0.0
					: (dxN * vx + dyN * vy + dzN * vz) / viewLen;
			float facing = SpellGeometryUtil.clamp01((float) ndotv);
			vAlpha *= (float) Math.pow(facing, viewEdgeFadePower);
		}
		// Never drop individual vertices: quad streams must stay aligned even
		// when a vertex fades to zero alpha at silhouette/near-camera edges.
		SpellGeometryUtil.vertex(vc, pose, x, y, z, u, v,
				(float) dxN, (float) dyN, (float) dzN,
				shaderMode, profile, rampU, dissolve, fresnelNorm, vAlpha,
				emissive, scrollU, scrollV, 0.0f, surfaceMode);
	}

	/**
	 * Emits a vertical 3D cylinder wall (or curtain) centered at
	 * {@code (cx, baseY, cz)}. Outward/inward radial normals drive 3D Fresnel
	 * shading; {@code uTile} tiles the mask around the circumference and
	 * {@code vScale} tiles vertically. Vertex alpha supports independent
	 * bottom/top edge fade spans, so taller walls/columns can ramp smoothly
	 * from opaque near the base to transparent toward the top, in addition to
	 * a per-vertex noise dissolve gradient.
	 */
	static void emitVerticalCylinder(VertexConsumer vc, PoseStack.Pose pose,
			float cx, float baseY, float cz, float radius, float height,
			int sides, int verticalSegments, float uTile, float vScale,
			float alpha, boolean fadeBottom, boolean fadeTop,
			float bottomEdgeFadeFraction, float topEdgeFadeFraction,
			float dissolveBottom, float dissolveTop, boolean outwardNormals,
			EffectVfxProfile profile, boolean shaderMode, float scrollU, float scrollV,
			float emissive, float fresnelNorm, int surfaceMode,
			double camLocalX, double camLocalY, double camLocalZ,
			float nearStart, float nearSpan) {
		if (vc == null || radius <= 0.0015f || height <= 0.0015f || alpha <= 0.002f
				|| sides < 3 || verticalSegments < 1) {
			return;
		}
		float bottomFade = Math.max(0.02f, Math.min(1.0f, bottomEdgeFadeFraction));
		float topFade = Math.max(0.02f, Math.min(1.0f, topEdgeFadeFraction));
		float rampU = surfaceMode == SpellGeometryUtil.SURFACE_SLEEVE ? 0.42f : 0.55f;
		float normalSign = outwardNormals ? 1.0f : -1.0f;
		for (int seg = 0; seg < verticalSegments; seg++) {
			float f0 = seg / (float) verticalSegments;
			float f1 = (seg + 1) / (float) verticalSegments;
			float y0 = baseY + height * f0;
			float y1 = baseY + height * f1;
			float v0 = f0 * vScale;
			float v1 = f1 * vScale;
			float a0 = alpha * verticalEdgeFade(f0, fadeBottom, fadeTop, bottomFade, topFade);
			float a1 = alpha * verticalEdgeFade(f1, fadeBottom, fadeTop, bottomFade, topFade);
			float d0 = SpellGeometryUtil.lerp(dissolveBottom, dissolveTop, f0);
			float d1 = SpellGeometryUtil.lerp(dissolveBottom, dissolveTop, f1);
			if ((a0 <= 0.002f && a1 <= 0.002f) || (d0 >= 0.999f && d1 >= 0.999f)) {
				continue;
			}
			for (int i = 0; i < sides; i++) {
				int i1 = (i + 1) % sides;
				double a0Rad = Math.PI * 2.0 * i / sides;
				double a1Rad = Math.PI * 2.0 * i1 / sides;
				float u0 = (i / (float) sides) * uTile;
				float u1 = (i1 / (float) sides) * uTile;
				emitCylinderVertex(vc, pose, cx, y0, cz, radius, a0Rad, u0, v0,
						a0, d0, normalSign, profile, shaderMode, scrollU, scrollV,
						emissive, fresnelNorm, surfaceMode, rampU, camLocalX, camLocalY,
						camLocalZ, nearStart, nearSpan);
				emitCylinderVertex(vc, pose, cx, y0, cz, radius, a1Rad, u1, v0,
						a0, d0, normalSign, profile, shaderMode, scrollU, scrollV,
						emissive, fresnelNorm, surfaceMode, rampU, camLocalX, camLocalY,
						camLocalZ, nearStart, nearSpan);
				emitCylinderVertex(vc, pose, cx, y1, cz, radius, a1Rad, u1, v1,
						a1, d1, normalSign, profile, shaderMode, scrollU, scrollV,
						emissive, fresnelNorm, surfaceMode, rampU, camLocalX, camLocalY,
						camLocalZ, nearStart, nearSpan);
				emitCylinderVertex(vc, pose, cx, y1, cz, radius, a0Rad, u0, v1,
						a1, d1, normalSign, profile, shaderMode, scrollU, scrollV,
						emissive, fresnelNorm, surfaceMode, rampU, camLocalX, camLocalY,
						camLocalZ, nearStart, nearSpan);
			}
		}
	}

	private static float verticalEdgeFade(float vNorm, boolean fadeBottom, boolean fadeTop,
			float bottomFade, float topFade) {
		float alpha = 1.0f;
		if (fadeBottom) {
			alpha *= SpellGeometryUtil.smoothstep(vNorm / bottomFade);
		}
		if (fadeTop) {
			alpha *= SpellGeometryUtil.smoothstep((1.0f - vNorm) / topFade);
		}
		return alpha;
	}

	private static void emitCylinderVertex(VertexConsumer vc, PoseStack.Pose pose,
			float cx, float y, float cz, float radius, double angle,
			float u, float v, float alpha, float dissolve, float normalSign,
			EffectVfxProfile profile, boolean shaderMode, float scrollU, float scrollV,
			float emissive, float fresnelNorm, int surfaceMode, float rampU,
			double camLocalX, double camLocalY, double camLocalZ,
			float nearStart, float nearSpan) {
		double cos = Math.cos(angle);
		double sin = Math.sin(angle);
		float nx = (float) (cos * normalSign);
		float nz = (float) (sin * normalSign);
		float x = cx + (float) cos * radius;
		float z = cz + (float) sin * radius;
		float vAlpha = alpha * nearCameraAlpha(x, y, z, camLocalX, camLocalY, camLocalZ,
				nearStart, nearSpan);
		SpellGeometryUtil.vertex(vc, pose, x, y, z, u, v, nx, 0.0f, nz,
				shaderMode, profile, rampU, dissolve, fresnelNorm, vAlpha,
				emissive, scrollU, scrollV, 0.0f, surfaceMode);
	}

	/**
	 * Emits a horizontal feathered ground disc/annulus at {@code y}. UVs are
	 * world-tiled ({@code localX/localZ * uvScale}) so Effect masks scroll
	 * crisply at any radius; vertex alpha feathers from inner to outer edge.
	 */
	static void emitGroundField(VertexConsumer vc, PoseStack.Pose pose,
			float cx, float cy, float cz, float innerR, float outerR,
			int sides, int rings, float uvScale, float alphaInner, float alphaOuter,
			float dissolve, float fresnelNorm, EffectVfxProfile profile,
			boolean shaderMode, float scrollU, float scrollV, float emissive,
			double camLocalX, double camLocalY, double camLocalZ) {
		if (vc == null || sides < 3 || rings < 1 || outerR <= innerR + 0.001f
				|| dissolve >= 0.999f || (alphaInner <= 0.002f && alphaOuter <= 0.002f)) {
			return;
		}
		for (int ring = 0; ring < rings; ring++) {
			float f0 = ring / (float) rings;
			float f1 = (ring + 1) / (float) rings;
			float r0 = SpellGeometryUtil.lerp(innerR, outerR, f0);
			float r1 = SpellGeometryUtil.lerp(innerR, outerR, f1);
			float a0 = SpellGeometryUtil.lerp(alphaInner, alphaOuter, f0);
			float a1 = SpellGeometryUtil.lerp(alphaInner, alphaOuter, f1);
			for (int i = 0; i < sides; i++) {
				int i1 = (i + 1) % sides;
				double ang0 = Math.PI * 2.0 * i / sides;
				double ang1 = Math.PI * 2.0 * i1 / sides;
				emitGroundFieldVertex(vc, pose, cx, cy, cz, r0, ang0, u(uvScale, r0, ang0),
						v(uvScale, r0, ang0), a0, dissolve, fresnelNorm, profile,
						shaderMode, scrollU, scrollV, emissive, camLocalX, camLocalY, camLocalZ);
				emitGroundFieldVertex(vc, pose, cx, cy, cz, r0, ang1, u(uvScale, r0, ang1),
						v(uvScale, r0, ang1), a0, dissolve, fresnelNorm, profile,
						shaderMode, scrollU, scrollV, emissive, camLocalX, camLocalY, camLocalZ);
				emitGroundFieldVertex(vc, pose, cx, cy, cz, r1, ang1, u(uvScale, r1, ang1),
						v(uvScale, r1, ang1), a1, dissolve, fresnelNorm, profile,
						shaderMode, scrollU, scrollV, emissive, camLocalX, camLocalY, camLocalZ);
				emitGroundFieldVertex(vc, pose, cx, cy, cz, r1, ang0, u(uvScale, r1, ang0),
						v(uvScale, r1, ang0), a1, dissolve, fresnelNorm, profile,
						shaderMode, scrollU, scrollV, emissive, camLocalX, camLocalY, camLocalZ);
			}
		}
	}

	private static float u(float uvScale, float radius, double angle) {
		return (float) Math.cos(angle) * radius * uvScale;
	}

	private static float v(float uvScale, float radius, double angle) {
		return (float) Math.sin(angle) * radius * uvScale;
	}

	private static void emitGroundFieldVertex(VertexConsumer vc, PoseStack.Pose pose,
			float cx, float cy, float cz, float radius, double angle, float u, float v,
			float alpha, float dissolve, float fresnelNorm, EffectVfxProfile profile,
			boolean shaderMode, float scrollU, float scrollV, float emissive,
			double camLocalX, double camLocalY, double camLocalZ) {
		float x = cx + (float) Math.cos(angle) * radius;
		float z = cz + (float) Math.sin(angle) * radius;
		float vAlpha = alpha * nearCameraAlpha(x, cy, z, camLocalX, camLocalY, camLocalZ);
		SpellGeometryUtil.vertex(vc, pose, x, cy, z, u, v, 0.0f, 1.0f, 0.0f,
				shaderMode, profile, 0.48f, dissolve, fresnelNorm, vAlpha,
				emissive, scrollU, scrollV, 0.0f, SpellGeometryUtil.SURFACE_STANDARD);
	}

	/**
	 * Emits one camera-facing ribbon segment with independent half-widths and
	 * alphas at each end. Width maps to UV.y so the shader feathers both edges.
	 */
	static void emitRibbonSegment(VertexConsumer vc, PoseStack.Pose pose,
			double ax, double ay, double az, double bx, double by, double bz,
			float halfWidthA, float halfWidthB, double camLocalX, double camLocalY,
			double camLocalZ, EffectVfxProfile profile, boolean shaderMode,
			float scrollU, float scrollV, float emissive, float dissolve,
			float alphaA, float alphaB, float rampU, float u0, float u1) {
		if (vc == null || dissolve >= 0.999f) {
			return;
		}
		if (halfWidthA <= 0.0005f && halfWidthB <= 0.0005f) {
			return;
		}
		if (alphaA <= 0.002f && alphaB <= 0.002f) {
			return;
		}
		double tx = bx - ax;
		double ty = by - ay;
		double tz = bz - az;
		double tLen = Math.sqrt(tx * tx + ty * ty + tz * tz);
		if (tLen < 1.0E-6) {
			return;
		}
		double mx = (ax + bx) * 0.5;
		double my = (ay + by) * 0.5;
		double mz = (az + bz) * 0.5;
		double vx = camLocalX - mx;
		double vy = camLocalY - my;
		double vz = camLocalZ - mz;
		double sx = ty * vz - tz * vy;
		double sy = tz * vx - tx * vz;
		double sz = tx * vy - ty * vx;
		double sLen = Math.sqrt(sx * sx + sy * sy + sz * sz);
		if (sLen < 1.0E-7) {
			sx = -tz;
			sy = 0.0;
			sz = tx;
			sLen = Math.sqrt(sx * sx + sy * sy + sz * sz);
			if (sLen < 1.0E-7) {
				sx = 1.0;
				sy = 0.0;
				sz = 0.0;
				sLen = 1.0;
			}
		}
		sx /= sLen;
		sy /= sLen;
		sz /= sLen;
		// Face normal (perp to both tangent and ribbon width), camera-facing.
		double nx = (sy * tz - sz * ty) / tLen;
		double ny = (sz * tx - sx * tz) / tLen;
		double nz = (sx * ty - sy * tx) / tLen;
		double nLen = Math.sqrt(nx * nx + ny * ny + nz * nz);
		if (nLen > 1.0E-7) {
			nx /= nLen;
			ny /= nLen;
			nz /= nLen;
		} else {
			nx = 0.0;
			ny = 1.0;
			nz = 0.0;
		}
		float fnx = (float) nx;
		float fny = (float) ny;
		float fnz = (float) nz;
		double wax = sx * halfWidthA;
		double way = sy * halfWidthA;
		double waz = sz * halfWidthA;
		double wbx = sx * halfWidthB;
		double wby = sy * halfWidthB;
		double wbz = sz * halfWidthB;
		float axPlusX = (float) (ax + wax);
		float axPlusY = (float) (ay + way);
		float axPlusZ = (float) (az + waz);
		float axMinusX = (float) (ax - wax);
		float axMinusY = (float) (ay - way);
		float axMinusZ = (float) (az - waz);
		float bxPlusX = (float) (bx + wbx);
		float bxPlusY = (float) (by + wby);
		float bxPlusZ = (float) (bz + wbz);
		float bxMinusX = (float) (bx - wbx);
		float bxMinusY = (float) (by - wby);
		float bxMinusZ = (float) (bz - wbz);
		float aPlus = alphaA * nearCameraAlpha(axPlusX, axPlusY, axPlusZ,
				camLocalX, camLocalY, camLocalZ);
		float aMinus = alphaA * nearCameraAlpha(axMinusX, axMinusY, axMinusZ,
				camLocalX, camLocalY, camLocalZ);
		float bPlus = alphaB * nearCameraAlpha(bxPlusX, bxPlusY, bxPlusZ,
				camLocalX, camLocalY, camLocalZ);
		float bMinus = alphaB * nearCameraAlpha(bxMinusX, bxMinusY, bxMinusZ,
				camLocalX, camLocalY, camLocalZ);
		SpellGeometryUtil.vertex(vc, pose, axPlusX, axPlusY, axPlusZ,
				u0, 0.0f, fnx, fny, fnz, shaderMode, profile, rampU,
				dissolve, 0.0f, aPlus, emissive, scrollU, scrollV,
				0.0f, SpellGeometryUtil.SURFACE_RIBBON);
		SpellGeometryUtil.vertex(vc, pose, axMinusX, axMinusY, axMinusZ,
				u0, 1.0f, fnx, fny, fnz, shaderMode, profile, rampU,
				dissolve, 0.0f, aMinus, emissive, scrollU, scrollV,
				0.0f, SpellGeometryUtil.SURFACE_RIBBON);
		SpellGeometryUtil.vertex(vc, pose, bxMinusX, bxMinusY, bxMinusZ,
				u1, 1.0f, fnx, fny, fnz, shaderMode, profile, rampU,
				dissolve, 0.0f, bMinus, emissive, scrollU, scrollV,
				0.0f, SpellGeometryUtil.SURFACE_RIBBON);
		SpellGeometryUtil.vertex(vc, pose, bxPlusX, bxPlusY, bxPlusZ,
				u1, 0.0f, fnx, fny, fnz, shaderMode, profile, rampU,
				dissolve, 0.0f, bPlus, emissive, scrollU, scrollV,
				0.0f, SpellGeometryUtil.SURFACE_RIBBON);
	}

	/**
	 * Emits a tapered camera-facing ribbon from a curved/straight polyline.
	 * {@code widthAt} and {@code alphaAt} are evaluated by the caller per
	 * segment endpoint; UV.u advances along the path for scrolling masks.
	 */
	static void emitTaperedRibbon(VertexConsumer vc, PoseStack.Pose pose,
			double[] px, double[] py, double[] pz, int points,
			float headHalfWidth, float tailHalfWidth, double camLocalX,
			double camLocalY, double camLocalZ, EffectVfxProfile profile,
			boolean shaderMode, float scrollU, float scrollV, float emissive,
			float dissolve, float headAlpha, float tailAlpha, float rampU,
			float uScale) {
		if (vc == null || points < 2 || dissolve >= 0.999f) {
			return;
		}
		for (int i = 0; i < points - 1; i++) {
			float f0 = i / (float) (points - 1);
			float f1 = (i + 1) / (float) (points - 1);
			float w0 = SpellGeometryUtil.lerp(headHalfWidth, tailHalfWidth, f0);
			float w1 = SpellGeometryUtil.lerp(headHalfWidth, tailHalfWidth, f1);
			float a0 = SpellGeometryUtil.lerp(headAlpha, tailAlpha, f0);
			float a1 = SpellGeometryUtil.lerp(headAlpha, tailAlpha, f1);
			float u0 = (float) (i * uScale);
			float u1 = (float) ((i + 1) * uScale);
			emitRibbonSegment(vc, pose,
					px[i], py[i], pz[i], px[i + 1], py[i + 1], pz[i + 1],
					w0, w1, camLocalX, camLocalY, camLocalZ, profile, shaderMode,
					scrollU, scrollV, emissive, dissolve, a0, a1, rampU, u0, u1);
		}
	}

	/**
	 * Emits a feathered 3D ring band with beveled thickness along the axis.
	 * {@code basis} is {@code [fx,fy,fz, rx,ry,rz, ux,uy,uz]} with forward the
	 * ring axis and right/up spanning the ring plane.
	 */
	static void emitFeatheredRing(VertexConsumer vc, PoseStack.Pose pose,
			float cx, float cy, float cz, double[] basis,
			float innerR, float outerR, float axialThickness, int sides,
			float spin, float alpha, float dissolve, EffectVfxProfile profile,
			boolean shaderMode, float scrollU, float scrollV, float emissive,
			double camLocalX, double camLocalY, double camLocalZ) {
		if (vc == null || alpha <= 0.002f || sides < 3 || innerR <= 0.001f
				|| outerR <= innerR || dissolve >= 0.999f) {
			return;
		}
		float halfT = Math.max(0.002f, axialThickness * 0.5f);
		float fwdX = (float) basis[0];
		float fwdY = (float) basis[1];
		float fwdZ = (float) basis[2];
		float rampU = 0.68f;
		for (int i = 0; i < sides; i++) {
			double a0 = spin + (Math.PI * 2.0 * i) / sides;
			double a1 = spin + (Math.PI * 2.0 * (i + 1)) / sides;
			float u0 = (i / (float) sides) * 2.0f;
			float u1 = ((i + 1) / (float) sides) * 2.0f;
			// Front face (+axis).
			ringVertex(vc, pose, cx, cy, cz, basis, a0, innerR, halfT, u0, 0.0f,
					fwdX, fwdY, fwdZ, alpha, dissolve, profile, shaderMode,
					scrollU, scrollV, emissive, rampU, camLocalX, camLocalY, camLocalZ);
			ringVertex(vc, pose, cx, cy, cz, basis, a0, outerR, halfT, u0, 1.0f,
					fwdX, fwdY, fwdZ, alpha, dissolve, profile, shaderMode,
					scrollU, scrollV, emissive, rampU, camLocalX, camLocalY, camLocalZ);
			ringVertex(vc, pose, cx, cy, cz, basis, a1, outerR, halfT, u1, 1.0f,
					fwdX, fwdY, fwdZ, alpha, dissolve, profile, shaderMode,
					scrollU, scrollV, emissive, rampU, camLocalX, camLocalY, camLocalZ);
			ringVertex(vc, pose, cx, cy, cz, basis, a1, innerR, halfT, u1, 0.0f,
					fwdX, fwdY, fwdZ, alpha, dissolve, profile, shaderMode,
					scrollU, scrollV, emissive, rampU, camLocalX, camLocalY, camLocalZ);
			// Back face (-axis).
			ringVertex(vc, pose, cx, cy, cz, basis, a0, innerR, -halfT, u0, 0.0f,
					-fwdX, -fwdY, -fwdZ, alpha, dissolve, profile, shaderMode,
					scrollU, scrollV, emissive, rampU, camLocalX, camLocalY, camLocalZ);
			ringVertex(vc, pose, cx, cy, cz, basis, a1, innerR, -halfT, u1, 0.0f,
					-fwdX, -fwdY, -fwdZ, alpha, dissolve, profile, shaderMode,
					scrollU, scrollV, emissive, rampU, camLocalX, camLocalY, camLocalZ);
			ringVertex(vc, pose, cx, cy, cz, basis, a1, outerR, -halfT, u1, 1.0f,
					-fwdX, -fwdY, -fwdZ, alpha, dissolve, profile, shaderMode,
					scrollU, scrollV, emissive, rampU, camLocalX, camLocalY, camLocalZ);
			ringVertex(vc, pose, cx, cy, cz, basis, a0, outerR, -halfT, u0, 1.0f,
					-fwdX, -fwdY, -fwdZ, alpha, dissolve, profile, shaderMode,
					scrollU, scrollV, emissive, rampU, camLocalX, camLocalY, camLocalZ);
			// Outer rim wall.
			ringVertex(vc, pose, cx, cy, cz, basis, a0, outerR, -halfT, u0, 0.0f,
					radialX(basis, a0), radialY(basis, a0), radialZ(basis, a0),
					alpha, dissolve, profile, shaderMode, scrollU, scrollV, emissive,
					rampU, camLocalX, camLocalY, camLocalZ);
			ringVertex(vc, pose, cx, cy, cz, basis, a0, outerR, halfT, u0, 1.0f,
					radialX(basis, a0), radialY(basis, a0), radialZ(basis, a0),
					alpha, dissolve, profile, shaderMode, scrollU, scrollV, emissive,
					rampU, camLocalX, camLocalY, camLocalZ);
			ringVertex(vc, pose, cx, cy, cz, basis, a1, outerR, halfT, u1, 1.0f,
					radialX(basis, a1), radialY(basis, a1), radialZ(basis, a1),
					alpha, dissolve, profile, shaderMode, scrollU, scrollV, emissive,
					rampU, camLocalX, camLocalY, camLocalZ);
			ringVertex(vc, pose, cx, cy, cz, basis, a1, outerR, -halfT, u1, 0.0f,
					radialX(basis, a1), radialY(basis, a1), radialZ(basis, a1),
					alpha, dissolve, profile, shaderMode, scrollU, scrollV, emissive,
					rampU, camLocalX, camLocalY, camLocalZ);
			// Inner rim wall.
			ringVertex(vc, pose, cx, cy, cz, basis, a0, innerR, halfT, u0, 0.0f,
					-radialX(basis, a0), -radialY(basis, a0), -radialZ(basis, a0),
					alpha, dissolve, profile, shaderMode, scrollU, scrollV, emissive,
					rampU, camLocalX, camLocalY, camLocalZ);
			ringVertex(vc, pose, cx, cy, cz, basis, a0, innerR, -halfT, u0, 1.0f,
					-radialX(basis, a0), -radialY(basis, a0), -radialZ(basis, a0),
					alpha, dissolve, profile, shaderMode, scrollU, scrollV, emissive,
					rampU, camLocalX, camLocalY, camLocalZ);
			ringVertex(vc, pose, cx, cy, cz, basis, a1, innerR, -halfT, u1, 1.0f,
					-radialX(basis, a1), -radialY(basis, a1), -radialZ(basis, a1),
					alpha, dissolve, profile, shaderMode, scrollU, scrollV, emissive,
					rampU, camLocalX, camLocalY, camLocalZ);
			ringVertex(vc, pose, cx, cy, cz, basis, a1, innerR, halfT, u1, 0.0f,
					-radialX(basis, a1), -radialY(basis, a1), -radialZ(basis, a1),
					alpha, dissolve, profile, shaderMode, scrollU, scrollV, emissive,
					rampU, camLocalX, camLocalY, camLocalZ);
		}
	}

	/**
	 * Emits an arc of a feathered 3D ring band (used for rotating telegraph
	 * markers and broken warning cycles). {@code startAngle}/{@code sweepAngle}
	 * are in radians; segments must be at least 1.
	 */
	static void emitFeatheredArcRing(VertexConsumer vc, PoseStack.Pose pose,
			float cx, float cy, float cz, double[] basis,
			float innerR, float outerR, float axialThickness,
			double startAngle, double sweepAngle, int segments,
			float alpha, float dissolve, EffectVfxProfile profile,
			boolean shaderMode, float scrollU, float scrollV, float emissive,
			double camLocalX, double camLocalY, double camLocalZ) {
		if (vc == null || alpha <= 0.002f || segments < 1 || innerR <= 0.001f
				|| outerR <= innerR || dissolve >= 0.999f
				|| Math.abs(sweepAngle) < 1.0E-5) {
			return;
		}
		float halfT = Math.max(0.002f, axialThickness * 0.5f);
		float fwdX = (float) basis[0];
		float fwdY = (float) basis[1];
		float fwdZ = (float) basis[2];
		float rampU = 0.68f;
		float uSpan = Math.max(0.05f, (float) (Math.abs(sweepAngle) / (Math.PI * 2.0)) * 2.0f);
		for (int i = 0; i < segments; i++) {
			double t0 = i / (double) segments;
			double t1 = (i + 1) / (double) segments;
			double a0 = startAngle + sweepAngle * t0;
			double a1 = startAngle + sweepAngle * t1;
			float u0 = (float) (t0 * uSpan);
			float u1 = (float) (t1 * uSpan);
			ringVertex(vc, pose, cx, cy, cz, basis, a0, innerR, halfT, u0, 0.0f,
					fwdX, fwdY, fwdZ, alpha, dissolve, profile, shaderMode,
					scrollU, scrollV, emissive, rampU, camLocalX, camLocalY, camLocalZ);
			ringVertex(vc, pose, cx, cy, cz, basis, a0, outerR, halfT, u0, 1.0f,
					fwdX, fwdY, fwdZ, alpha, dissolve, profile, shaderMode,
					scrollU, scrollV, emissive, rampU, camLocalX, camLocalY, camLocalZ);
			ringVertex(vc, pose, cx, cy, cz, basis, a1, outerR, halfT, u1, 1.0f,
					fwdX, fwdY, fwdZ, alpha, dissolve, profile, shaderMode,
					scrollU, scrollV, emissive, rampU, camLocalX, camLocalY, camLocalZ);
			ringVertex(vc, pose, cx, cy, cz, basis, a1, innerR, halfT, u1, 0.0f,
					fwdX, fwdY, fwdZ, alpha, dissolve, profile, shaderMode,
					scrollU, scrollV, emissive, rampU, camLocalX, camLocalY, camLocalZ);
			ringVertex(vc, pose, cx, cy, cz, basis, a0, innerR, -halfT, u0, 0.0f,
					-fwdX, -fwdY, -fwdZ, alpha, dissolve, profile, shaderMode,
					scrollU, scrollV, emissive, rampU, camLocalX, camLocalY, camLocalZ);
			ringVertex(vc, pose, cx, cy, cz, basis, a1, innerR, -halfT, u1, 0.0f,
					-fwdX, -fwdY, -fwdZ, alpha, dissolve, profile, shaderMode,
					scrollU, scrollV, emissive, rampU, camLocalX, camLocalY, camLocalZ);
			ringVertex(vc, pose, cx, cy, cz, basis, a1, outerR, -halfT, u1, 1.0f,
					-fwdX, -fwdY, -fwdZ, alpha, dissolve, profile, shaderMode,
					scrollU, scrollV, emissive, rampU, camLocalX, camLocalY, camLocalZ);
			ringVertex(vc, pose, cx, cy, cz, basis, a0, outerR, -halfT, u0, 1.0f,
					-fwdX, -fwdY, -fwdZ, alpha, dissolve, profile, shaderMode,
					scrollU, scrollV, emissive, rampU, camLocalX, camLocalY, camLocalZ);
			ringVertex(vc, pose, cx, cy, cz, basis, a0, outerR, -halfT, u0, 0.0f,
					radialX(basis, a0), radialY(basis, a0), radialZ(basis, a0),
					alpha, dissolve, profile, shaderMode, scrollU, scrollV, emissive,
					rampU, camLocalX, camLocalY, camLocalZ);
			ringVertex(vc, pose, cx, cy, cz, basis, a0, outerR, halfT, u0, 1.0f,
					radialX(basis, a0), radialY(basis, a0), radialZ(basis, a0),
					alpha, dissolve, profile, shaderMode, scrollU, scrollV, emissive,
					rampU, camLocalX, camLocalY, camLocalZ);
			ringVertex(vc, pose, cx, cy, cz, basis, a1, outerR, halfT, u1, 1.0f,
					radialX(basis, a1), radialY(basis, a1), radialZ(basis, a1),
					alpha, dissolve, profile, shaderMode, scrollU, scrollV, emissive,
					rampU, camLocalX, camLocalY, camLocalZ);
			ringVertex(vc, pose, cx, cy, cz, basis, a1, outerR, -halfT, u1, 0.0f,
					radialX(basis, a1), radialY(basis, a1), radialZ(basis, a1),
					alpha, dissolve, profile, shaderMode, scrollU, scrollV, emissive,
					rampU, camLocalX, camLocalY, camLocalZ);
			ringVertex(vc, pose, cx, cy, cz, basis, a0, innerR, halfT, u0, 0.0f,
					-radialX(basis, a0), -radialY(basis, a0), -radialZ(basis, a0),
					alpha, dissolve, profile, shaderMode, scrollU, scrollV, emissive,
					rampU, camLocalX, camLocalY, camLocalZ);
			ringVertex(vc, pose, cx, cy, cz, basis, a0, innerR, -halfT, u0, 1.0f,
					-radialX(basis, a0), -radialY(basis, a0), -radialZ(basis, a0),
					alpha, dissolve, profile, shaderMode, scrollU, scrollV, emissive,
					rampU, camLocalX, camLocalY, camLocalZ);
			ringVertex(vc, pose, cx, cy, cz, basis, a1, innerR, -halfT, u1, 1.0f,
					-radialX(basis, a1), -radialY(basis, a1), -radialZ(basis, a1),
					alpha, dissolve, profile, shaderMode, scrollU, scrollV, emissive,
					rampU, camLocalX, camLocalY, camLocalZ);
			ringVertex(vc, pose, cx, cy, cz, basis, a1, innerR, halfT, u1, 0.0f,
					-radialX(basis, a1), -radialY(basis, a1), -radialZ(basis, a1),
					alpha, dissolve, profile, shaderMode, scrollU, scrollV, emissive,
					rampU, camLocalX, camLocalY, camLocalZ);
		}
	}

	private static float radialX(double[] basis, double angle) {
		return (float) (basis[3] * Math.cos(angle) + basis[6] * Math.sin(angle));
	}

	private static float radialY(double[] basis, double angle) {
		return (float) (basis[4] * Math.cos(angle) + basis[7] * Math.sin(angle));
	}

	private static float radialZ(double[] basis, double angle) {
		return (float) (basis[5] * Math.cos(angle) + basis[8] * Math.sin(angle));
	}

	private static void ringVertex(VertexConsumer vc, PoseStack.Pose pose,
			float cx, float cy, float cz, double[] basis,
			double angle, float radius, float axialOffset,
			float u, float v, float nx, float ny, float nz,
			float alpha, float dissolve, EffectVfxProfile profile,
			boolean shaderMode, float scrollU, float scrollV, float emissive,
			float rampU, double camLocalX, double camLocalY, double camLocalZ) {
		double cos = Math.cos(angle);
		double sin = Math.sin(angle);
		float rx = (float) (basis[3] * cos + basis[6] * sin);
		float ry = (float) (basis[4] * cos + basis[7] * sin);
		float rz = (float) (basis[5] * cos + basis[8] * sin);
		float x = cx + rx * radius + (float) basis[0] * axialOffset;
		float y = cy + ry * radius + (float) basis[1] * axialOffset;
		float z = cz + rz * radius + (float) basis[2] * axialOffset;
		float vAlpha = alpha * nearCameraAlpha(x, y, z, camLocalX, camLocalY, camLocalZ);
		SpellGeometryUtil.vertex(vc, pose, x, y, z, u, v, nx, ny, nz,
				shaderMode, profile, rampU, dissolve, 0.0f, vAlpha,
				emissive, scrollU, scrollV, 0.0f, SpellGeometryUtil.SURFACE_RING);
	}
}
