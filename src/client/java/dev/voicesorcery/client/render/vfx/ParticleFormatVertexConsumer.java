package dev.voicesorcery.client.render.vfx;

import com.mojang.blaze3d.vertex.VertexConsumer;

/**
 * Adapts the existing NEW_ENTITY-style vertex emission helpers to a vanilla
 * {@code RenderPipelines.TRANSLUCENT_PARTICLE} target (POSITION, UV0, COLOR,
 * UV2/lightmap). Under Iris/Photon on 1.21.11 that pipeline is the only
 * vanilla-recognized route that lands in the translucent gbuffer layer
 * ({@code gbuffers_textured} -> {@code gbuffers_all_translucent}, colortex13)
 * instead of Photon's opaque solid entity gbuffer.
 *
 * <p>Unsupported attributes (overlay/UV1, normal, line width) are dropped;
 * geometry tested by {@code SpellGeometryUtil} is unlit/full-bright and does
 * not rely on per-vertex normals under Iris.
 */
final class ParticleFormatVertexConsumer implements VertexConsumer {
	private final VertexConsumer delegate;

	ParticleFormatVertexConsumer(VertexConsumer delegate) {
		this.delegate = delegate;
	}

	@Override
	public VertexConsumer addVertex(float x, float y, float z) {
		delegate.addVertex(x, y, z);
		return this;
	}

	@Override
	public VertexConsumer setColor(int red, int green, int blue, int alpha) {
		delegate.setColor(red, green, blue, alpha);
		return this;
	}

	@Override
	public VertexConsumer setColor(int argb) {
		delegate.setColor(argb);
		return this;
	}

	@Override
	public VertexConsumer setUv(float u, float v) {
		delegate.setUv(u, v);
		return this;
	}

	@Override
	public VertexConsumer setUv1(int u, int v) {
		// PARTICLE format has no overlay/UV1 element.
		return this;
	}

	@Override
	public VertexConsumer setUv2(int u, int v) {
		delegate.setUv2(u, v);
		return this;
	}

	@Override
	public VertexConsumer setNormal(float x, float y, float z) {
		// PARTICLE format has no normal element; pack shaders use NO_NORMAL.
		return this;
	}

	@Override
	public VertexConsumer setLineWidth(float width) {
		return this;
	}
}
