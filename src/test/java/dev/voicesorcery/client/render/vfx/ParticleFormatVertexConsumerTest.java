package dev.voicesorcery.client.render.vfx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import org.junit.jupiter.api.Test;

/** Regression coverage for the Iris particle-format vertex adapter. */
class ParticleFormatVertexConsumerTest {
	private static final class RecordingConsumer implements VertexConsumer {
		float x = Float.NaN;
		float y = Float.NaN;
		float z = Float.NaN;
		int color = Integer.MIN_VALUE;
		float u = Float.NaN;
		float v = Float.NaN;
		int uv1Calls;
		int uv2U = Integer.MIN_VALUE;
		int uv2V = Integer.MIN_VALUE;
		int normalCalls;
		int lineWidthCalls;

		@Override
		public VertexConsumer addVertex(float x, float y, float z) {
			this.x = x;
			this.y = y;
			this.z = z;
			return this;
		}

		@Override
		public VertexConsumer setColor(int red, int green, int blue, int alpha) {
			color = ((alpha & 0xFF) << 24) | ((red & 0xFF) << 16)
					| ((green & 0xFF) << 8) | (blue & 0xFF);
			return this;
		}

		@Override
		public VertexConsumer setColor(int argb) {
			color = argb;
			return this;
		}

		@Override
		public VertexConsumer setUv(float u, float v) {
			this.u = u;
			this.v = v;
			return this;
		}

		@Override
		public VertexConsumer setUv1(int u, int v) {
			uv1Calls++;
			return this;
		}

		@Override
		public VertexConsumer setUv2(int u, int v) {
			uv2U = u;
			uv2V = v;
			return this;
		}

		@Override
		public VertexConsumer setNormal(float x, float y, float z) {
			normalCalls++;
			return this;
		}

		@Override
		public VertexConsumer setLineWidth(float width) {
			lineWidthCalls++;
			return this;
		}
	}

	@Test
	void adapterForwardsParticleAttributesAndDropsUnsupportedOnes() {
		RecordingConsumer delegate = new RecordingConsumer();
		ParticleFormatVertexConsumer adapted = new ParticleFormatVertexConsumer(delegate);
		PoseStack.Pose pose = new PoseStack().last();

		adapted.addVertex(pose, 1.5f, -2.25f, 3.0f)
				.setColor(0xFF112233)
				.setUv(0.25f, 0.75f)
				.setUv1(1, 2)
				.setOverlay(0x01020304)
				.setLight(0xF000F0)
				.setNormal(pose, 0.0f, 1.0f, 0.0f)
				.setLineWidth(2.0f);

		assertEquals(1.5f, delegate.x, 1.0E-6f);
		assertEquals(-2.25f, delegate.y, 1.0E-6f);
		assertEquals(3.0f, delegate.z, 1.0E-6f);
		assertEquals(0xFF112233, delegate.color);
		assertEquals(0.25f, delegate.u, 1.0E-6f);
		assertEquals(0.75f, delegate.v, 1.0E-6f);
		assertEquals(0x00F0, delegate.uv2U);
		assertEquals(0x00F0, delegate.uv2V);
		assertTrue(delegate.uv1Calls == 0, "overlay/UV1 must be dropped for PARTICLE");
		assertTrue(delegate.normalCalls == 0, "normal must be dropped for PARTICLE");
		assertTrue(delegate.lineWidthCalls == 0, "line width must be dropped for PARTICLE");
	}

	@Test
	void externalIrisRouteUsesParticlePipelineNotSolidEntityEyes() throws Exception {
		String pipelines = java.nio.file.Files.readString(java.nio.file.Path.of(
				"src/client/java/dev/voicesorcery/client/render/vfx/SpellRenderPipelines.java"));
		assertTrue(pipelines.contains("RenderPipelines.TRANSLUCENT_PARTICLE"));
		assertTrue(pipelines.contains("ParticleFormatVertexConsumer"));
		assertTrue(!pipelines.contains("RenderTypes.eyes("));
	}
}
