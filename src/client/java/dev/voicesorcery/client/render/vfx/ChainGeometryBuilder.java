package dev.voicesorcery.client.render.vfx;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import dev.voicesorcery.client.voice.ClientConfig.VfxDetail;

/**
 * Procedural chain lightning ribbon between a chain hop's endpoints. The
 * polyline is pinned at both endpoints, displaced by a
 * {@code sin(pi * u)} envelope with deterministic 14 Hz stepped crackle, and
 * extruded as camera-facing quad ribbons in two passes: an outer masked energy
 * ribbon (FULL detail only) plus an inner bright core.
 */
public final class ChainGeometryBuilder {
	private static final double CRACKLE_HZ = 14.0;

	private ChainGeometryBuilder() {
	}

	public static void build(VertexConsumer vc, PoseStack.Pose pose, SpellRenderState.Item item,
			boolean shaderMode, float scrollU, float scrollV,
			double camLocalX, double camLocalY, double camLocalZ, VfxDetail detail) {
		if (item == null || vc == null || pose == null || detail == VfxDetail.OFF) {
			return;
		}
		double dx = item.dx();
		double dy = item.dy();
		double dz = item.dz();
		double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
		if (length < 0.01) {
			return;
		}
		EffectVfxProfile profile = item.profile();
		int segments = (int) Math.round(length * 2.5);
		segments = Math.max(6, Math.min(24, segments));
		if (detail == VfxDetail.REDUCED) {
			segments = Math.min(12, segments);
		}
		double amplitude = SpellGeometryUtil.clamp(length * 0.14, 0.16, 0.85);
		double[] basis = SpellGeometryUtil.orthonormalBasis(dx, dy, dz);
		double fx = basis[0];
		double fy = basis[1];
		double fz = basis[2];
		double rx = basis[3];
		double ry = basis[4];
		double rz = basis[5];
		double ux = basis[6];
		double uy = basis[7];
		double uz = basis[8];

		long step = (long) Math.floor(item.ageSeconds() * CRACKLE_HZ);
		int points = segments + 1;
		double[] px = new double[points];
		double[] py = new double[points];
		double[] pz = new double[points];
		for (int i = 0; i < points; i++) {
			double u = i / (double) segments;
			double envelope = Math.sin(Math.PI * u);
			double offR = 0.0;
			double offU = 0.0;
			if (i > 0 && i < segments) {
				double n1 = SpellGeometryUtil.hashSigned(item.visualId(), step, i, 0x51A7L + 11L);
				double n2 = SpellGeometryUtil.hashSigned(item.visualId(), step, i, 0x51A7L + 29L);
				// A small second harmonic keeps the crackle jagged between samples.
				n1 += SpellGeometryUtil.hashSigned(item.visualId(), step, i * 2L + 1L, 71L) * 0.22;
				n2 += SpellGeometryUtil.hashSigned(item.visualId(), step, i * 2L + 1L, 97L) * 0.22;
				offR = n1 * amplitude * envelope;
				offU = n2 * amplitude * envelope;
			}
			px[i] = fx * length * u + rx * offR + ux * offU;
			py[i] = fy * length * u + ry * offR + uy * offU;
			pz[i] = fz * length * u + rz * offR + uz * offU;
		}

		float t = item.progress();
		float dissolve = SpellGeometryUtil.smoothstep(t);
		float ws = item.weightScale();
		float emissive = SpellGeometryUtil.emissiveBoost(profile, item.magnitude());
		float fresnel = SpellGeometryUtil.fresnelNorm(profile);

		// Outer masked energy ribbon (FULL only) first, then the bright inner core.
		if (detail == VfxDetail.FULL) {
			emitRibbonPass(vc, pose, px, py, pz, length, 0.13f * ws,
					camLocalX, camLocalY, camLocalZ, shaderMode, profile,
					0.55f, dissolve, fresnel, 0.88f, emissive, scrollU, scrollV, 0.0f);
		}
		boolean additive = profile != null && profile.additive();
		emitRibbonPass(vc, pose, px, py, pz, length, 0.045f * ws,
				camLocalX, camLocalY, camLocalZ, shaderMode, profile,
				1.0f, dissolve, 0.0f, additive ? 0.95f : 1.0f, emissive, scrollU, scrollV,
				additive ? 1.0f : 0.0f);
	}

	private static void emitRibbonPass(VertexConsumer vc, PoseStack.Pose pose,
			double[] px, double[] py, double[] pz, double length, float halfWidth,
			double camLocalX, double camLocalY, double camLocalZ,
			boolean shaderMode, EffectVfxProfile profile,
			float rampU, float dissolve, float fresnelNorm, float alpha,
			float emissive, float scrollU, float scrollV, float coreMix) {
		if (halfWidth <= 0.0005f) {
			return;
		}
		int segments = px.length - 1;
		for (int i = 0; i < segments; i++) {
			double ax = px[i];
			double ay = py[i];
			double az = pz[i];
			double bx = px[i + 1];
			double by = py[i + 1];
			double bz = pz[i + 1];
			double tx = bx - ax;
			double ty = by - ay;
			double tz = bz - az;
			double tLen = Math.sqrt(tx * tx + ty * ty + tz * tz);
			if (tLen < 1.0E-6) {
				continue;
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
				// Degenerate view alignment: pick any perpendicular vector.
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
			sx = sx / sLen * halfWidth;
			sy = sy / sLen * halfWidth;
			sz = sz / sLen * halfWidth;
			// Face normal = normalized cross(side, tangent).
			double nx = (sy * tz - sz * ty) / (halfWidth * tLen);
			double ny = (sz * tx - sx * tz) / (halfWidth * tLen);
			double nz = (sx * ty - sy * tx) / (halfWidth * tLen);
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
			float u0 = (float) (length * (i / (double) segments) * 0.5);
			float u1 = (float) (length * ((i + 1) / (double) segments) * 0.5);
			float fnx = (float) nx;
			float fny = (float) ny;
			float fnz = (float) nz;
			SpellGeometryUtil.vertex(vc, pose,
					(float) (ax + sx), (float) (ay + sy), (float) (az + sz),
					u0, 0.0f, fnx, fny, fnz,
					shaderMode, profile, rampU, dissolve, fresnelNorm, alpha,
					emissive, scrollU, scrollV, coreMix);
			SpellGeometryUtil.vertex(vc, pose,
					(float) (ax - sx), (float) (ay - sy), (float) (az - sz),
					u0, 1.0f, fnx, fny, fnz,
					shaderMode, profile, rampU, dissolve, fresnelNorm, alpha,
					emissive, scrollU, scrollV, coreMix);
			SpellGeometryUtil.vertex(vc, pose,
					(float) (bx - sx), (float) (by - sy), (float) (bz - sz),
					u1, 1.0f, fnx, fny, fnz,
					shaderMode, profile, rampU, dissolve, fresnelNorm, alpha,
					emissive, scrollU, scrollV, coreMix);
			SpellGeometryUtil.vertex(vc, pose,
					(float) (bx + sx), (float) (by + sy), (float) (bz + sz),
					u1, 0.0f, fnx, fny, fnz,
					shaderMode, profile, rampU, dissolve, fresnelNorm, alpha,
					emissive, scrollU, scrollV, coreMix);
		}
	}
}
