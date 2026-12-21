package dev.voicesorcery.client.render.vfx;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.OptionalInt;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;

import dev.voicesorcery.client.voice.ClientConfig.VfxDetail;

import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Reusable, self-contained 1.21.11 Blaze3D offscreen bloom for VoiceSorcery
 * Beam/Chain spell VFX (zero external mod dependencies).
 *
 * <p>Pipeline (dual-radius halo):
 * <ol>
 *   <li>Capture additive glowing spell meshes into a full-resolution
 *       {@code bloomScene} target (cleared to transparent). Main depth is
 *       copied from {@code Minecraft#getMainRenderTarget()} with vanilla's
 *       {@code RenderTarget.copyDepthFrom}, and the captured geometry is
 *       rendered through {@code RenderSystem.outputColorTextureOverride} /
 *       {@code outputDepthTextureOverride} so it is depth-tested against the
 *       real world depth buffer (spells never bloom through solid blocks).</li>
 *   <li>Tight half-res pass: {@code SPELL_BLOOM_BLUR_H} ({@code scene} ->
 *       half-res {@code bloomPing}), then {@code SPELL_BLOOM_BLUR_V}
 *       ({@code bloomPing} -> half-res {@code bloomPong}), spread 1.75.</li>
 *   <li>Wide quarter-res pass: {@code SPELL_BLOOM_BLUR_H} with spread 2.2
 *       ({@code bloomPong} -> quarter-res {@code bloomQuarterPing}), then
 *       {@code SPELL_BLOOM_BLUR_V} with spread 2.2 ({@code bloomQuarterPing} ->
 *       quarter-res {@code bloomQuarterPong}).</li>
 *   <li>{@code SPELL_BLOOM_COMPOSITE} additive blend of the tight half-res
 *       {@code bloomPong} onto the main color texture at 0.65 gain, then the
 *       wide quarter-res {@code bloomQuarterPong} at 0.55 gain.</li>
 * </ol>
 *
 * <p>All post passes are zero-UBO 1.21.11 {@link RenderPipeline}s using
 * {@link DefaultVertexFormat#POSITION_TEX} fullscreen quads, no depth
 * test/write, only {@code Sampler0}, and a clamp-to-edge linear sampler.
 * Per-pass spread/gain values are compiled through pipeline shader defines so
 * no extra shader sources are needed. They execute at
 * {@code WorldRenderEvents.END_MAIN} (after translucent terrain, before
 * particles/clouds/weather) and are completely bypassed for VFX OFF, Iris
 * shaderpacks, reduced detail, or an empty render snapshot.
 */
public final class SpellBloomRenderer {
	private static final Logger LOGGER = LoggerFactory.getLogger("voicesorcery-vfx");
	/** Tight half-res composite gain (shader default 0.78 is overridden per pass). */
	static final float TIGHT_HALF_GAIN = 0.65f;
	/** Wide quarter-res composite gain. */
	static final float WIDE_QUARTER_GAIN = 0.55f;
	/** Wide quarter-res blur spread. */
	static final float WIDE_BLUR_SPREAD = 2.2f;
	private static final int CAPTURE_BUFFER_BYTES = 256 * 1024;
	private static final int FULLSCREEN_VERTEX_COUNT = 4;
	private static final int FULLSCREEN_INDEX_COUNT = 6;
	private static final ByteBuffer FULLSCREEN_QUAD = createFullscreenQuad();

	private static @Nullable TextureTarget bloomScene;
	private static @Nullable TextureTarget bloomPing;
	private static @Nullable TextureTarget bloomPong;
	private static @Nullable TextureTarget bloomQuarterPing;
	private static @Nullable TextureTarget bloomQuarterPong;
	private static int targetWidth;
	private static int targetHeight;
	private static volatile boolean disabled;
	private static boolean failureWarned;
	private static boolean captureLogged;

	private SpellBloomRenderer() {
	}

	/**
	 * Late post-cloud entry point: captures the additive spell layers into the
	 * offscreen scene with main-target depth and composites the dual-radius
	 * blurred halo onto the main color target after clouds/weather so the glow
	 * is not dimmed by the cloud pass.
	 */
	public static void renderLatePass() {
		renderEndMain(null);
	}

	/**
	 * Captures the additive spell layers into the offscreen scene with
	 * main-target depth and composites the two-pass blurred halo onto the main
	 * color target.
	 */
	public static void renderEndMain(@Nullable WorldRenderContext context) {
		if (disabled) {
			return;
		}
		try {
			Minecraft client = Minecraft.getInstance();
			if (client == null) {
				return;
			}
			VfxDetail detail = FormVisualClient.currentDetail();
			SpellRenderState.Snapshot snapshot = ActiveSpellVfxClient.lastSnapshot();
			boolean hasBloomParticles = ActiveSpellVfxClient.particleSystem().hasBloomParticles();
			if (!ActiveSpellVfxManager.shouldRunBloom(detail,
					SpellRenderPipelines.isIrisShaderPackActive(), snapshot,
					hasBloomParticles)) {
				return;
			}
			if (!SpellRenderPipelines.bloomPipelinesReady()) {
				return;
			}
			RenderTarget main = client.getMainRenderTarget();
			if (main == null || main.width <= 0 || main.height <= 0) {
				return;
			}
			if (main.getColorTexture() == null || main.getColorTextureView() == null
					|| main.getDepthTexture() == null || main.getDepthTextureView() == null) {
				return;
			}
			ensureTargets(main.width, main.height);
			TextureTarget scene = bloomScene;
			TextureTarget ping = bloomPing;
			TextureTarget pong = bloomPong;
			TextureTarget quarterPing = bloomQuarterPing;
			TextureTarget quarterPong = bloomQuarterPong;
			if (scene == null || ping == null || pong == null
					|| quarterPing == null || quarterPong == null) {
				return;
			}
			RenderPipeline blurH = SpellRenderPipelines.bloomBlurHPipeline();
			RenderPipeline blurV = SpellRenderPipelines.bloomBlurVPipeline();
			RenderPipeline composite = SpellRenderPipelines.bloomCompositePipeline();
			RenderPipeline wideBlurH = SpellRenderPipelines.bloomWideBlurHPipeline();
			RenderPipeline wideBlurV = SpellRenderPipelines.bloomWideBlurVPipeline();
			RenderPipeline wideComposite = SpellRenderPipelines.bloomWideCompositePipeline();
			if (blurH == null || blurV == null || composite == null
					|| wideBlurH == null || wideBlurV == null || wideComposite == null) {
				return;
			}

			// Reuse the exact AFTER_ENTITIES frame camera pose so capture aligns
			// pixel-for-pixel with the drawn beam. END_MAIN's context/modelview
			// matrix can differ after terrain/translucent passes; also record
			// whether they match on the first capture for diagnostics.
			PoseStack captureMatrices = new PoseStack();
			PoseStack.Pose savedCameraPose = ActiveSpellVfxClient.frameCameraPose();
			boolean endMainContextMatches = false;
			boolean endMainModelViewMatches = false;
			if (savedCameraPose != null) {
				captureMatrices.last().set(savedCameraPose);
				if (context != null && context.matrices() != null) {
					endMainContextMatches = savedCameraPose.pose()
							.equals(context.matrices().last().pose(), 1.0E-4f);
				}
				endMainModelViewMatches = RenderSystem.getModelViewMatrix()
						.equals(savedCameraPose.pose(), 1.0E-4f);
			} else if (context != null && context.matrices() != null) {
				captureMatrices.last().set(context.matrices().last());
			}
			if (!captureLogged) {
				captureLogged = true;
				LOGGER.info("VoiceSorcery spell bloom capture: {}x{}, items={}, "
								+ "hasBloomParticles={}, customPipelineReady={}, "
								+ "afterEntitiesCameraPose={}, endMainContextMatches={}, "
								+ "endMainModelViewMatches={}",
						main.width, main.height, snapshot.items().size(),
						hasBloomParticles, SpellRenderPipelines.customPipelineReady(),
						savedCameraPose != null, endMainContextMatches,
						endMainModelViewMatches);
			}

			GpuDevice device = RenderSystem.getDevice();
			CommandEncoder encoder = device.createCommandEncoder();

			// Clear the full-res capture color target to (0, 0, 0, 0), then copy
			// main world depth so additive spell geometry is occluded by solid
			// terrain/entities exactly like the visible spell meshes are.
			encoder.clearColorTexture(scene.getColorTexture(), 0);
			scene.copyDepthFrom(main);

			GpuTextureView previousColorOverride = RenderSystem.outputColorTextureOverride;
			GpuTextureView previousDepthOverride = RenderSystem.outputDepthTextureOverride;
			try {
				RenderSystem.outputColorTextureOverride = scene.getColorTextureView();
				RenderSystem.outputDepthTextureOverride = scene.getDepthTextureView();
				try (CaptureBufferSource capture = new CaptureBufferSource()) {
					// Geometry builders expect a camera-relative local pose stack;
					// each item pushes/translates/pops its own origin.
					ActiveSpellVfxClient.renderBloomCapture(snapshot, captureMatrices, capture);
					capture.endBatch();
				}
			} finally {
				RenderSystem.outputColorTextureOverride = previousColorOverride;
				RenderSystem.outputDepthTextureOverride = previousDepthOverride;
			}

			GpuSampler linearClamp = RenderSystem.getSamplerCache()
					.getClampToEdge(FilterMode.LINEAR);
			// Pass 1: tight horizontal blur, full-res scene -> half-res ping.
			drawFullscreen(encoder, "voicesorcery_bloom_blur_h", ping.getColorTextureView(),
					blurH, scene.getColorTextureView(), linearClamp);
			// Pass 2: tight vertical blur, half-res ping -> half-res pong.
			drawFullscreen(encoder, "voicesorcery_bloom_blur_v", pong.getColorTextureView(),
					blurV, ping.getColorTextureView(), linearClamp);
			// Pass 3: wide horizontal blur, half-res pong -> quarter-res ping
			// (spread 2.2 compiled into the wide pipeline).
			drawFullscreen(encoder, "voicesorcery_bloom_wide_blur_h",
					quarterPing.getColorTextureView(), wideBlurH,
					pong.getColorTextureView(), linearClamp);
			// Pass 4: wide vertical blur, quarter-res ping -> quarter-res pong.
			drawFullscreen(encoder, "voicesorcery_bloom_wide_blur_v",
					quarterPong.getColorTextureView(), wideBlurV,
					quarterPing.getColorTextureView(), linearClamp);
			// Pass 5: additive tight composite, half-res pong -> main at 0.65 gain.
			drawFullscreen(encoder, "voicesorcery_bloom_composite", main.getColorTextureView(),
					composite, pong.getColorTextureView(), linearClamp);
			// Pass 6: additive wide composite, quarter-res pong -> main at 0.55 gain.
			drawFullscreen(encoder, "voicesorcery_bloom_wide_composite",
					main.getColorTextureView(), wideComposite,
					quarterPong.getColorTextureView(), linearClamp);
		} catch (Throwable failure) {
			failOnce(failure);
		}
	}

	private static void ensureTargets(int width, int height) {
		int halfWidth = Math.max(1, width / 2);
		int halfHeight = Math.max(1, height / 2);
		int quarterWidth = Math.max(1, width / 4);
		int quarterHeight = Math.max(1, height / 4);
		if (bloomScene != null && bloomPing != null && bloomPong != null
				&& bloomQuarterPing != null && bloomQuarterPong != null
				&& targetWidth == width && targetHeight == height
				&& bloomScene.width == width && bloomScene.height == height
				&& bloomPing.width == halfWidth && bloomPing.height == halfHeight
				&& bloomPong.width == halfWidth && bloomPong.height == halfHeight
				&& bloomQuarterPing.width == quarterWidth
				&& bloomQuarterPing.height == quarterHeight
				&& bloomQuarterPong.width == quarterWidth
				&& bloomQuarterPong.height == quarterHeight) {
			return;
		}
		releaseTargets();
		bloomScene = new TextureTarget("voicesorcery_bloom_scene", width, height, true);
		bloomPing = new TextureTarget("voicesorcery_bloom_ping", halfWidth, halfHeight, false);
		bloomPong = new TextureTarget("voicesorcery_bloom_pong", halfWidth, halfHeight, false);
		bloomQuarterPing = new TextureTarget("voicesorcery_bloom_quarter_ping",
				quarterWidth, quarterHeight, false);
		bloomQuarterPong = new TextureTarget("voicesorcery_bloom_quarter_pong",
				quarterWidth, quarterHeight, false);
		targetWidth = width;
		targetHeight = height;
	}

	private static void drawFullscreen(CommandEncoder encoder, String label,
			GpuTextureView targetColor, RenderPipeline pipeline, GpuTextureView source,
			GpuSampler sampler) {
		GpuBuffer vertexBuffer = DefaultVertexFormat.POSITION_TEX
				.uploadImmediateVertexBuffer(FULLSCREEN_QUAD.duplicate());
		RenderSystem.AutoStorageIndexBuffer sequential =
				RenderSystem.getSequentialBuffer(VertexFormat.Mode.QUADS);
		GpuBuffer indexBuffer = sequential.getBuffer(FULLSCREEN_INDEX_COUNT);
		try (RenderPass pass = encoder.createRenderPass(() -> label, targetColor, OptionalInt.empty())) {
			pass.setPipeline(pipeline);
			pass.bindTexture("Sampler0", source, sampler);
			pass.setVertexBuffer(0, vertexBuffer);
			pass.setIndexBuffer(indexBuffer, sequential.type());
			pass.drawIndexed(0, 0, FULLSCREEN_INDEX_COUNT, 1);
		}
	}

	/**
	 * Releases all offscreen GPU color/depth textures and views. Safe to call
	 * from client stop or resource reload; schedules on the render thread when
	 * called from another thread.
	 */
	public static void close() {
		if (bloomScene == null && bloomPing == null && bloomPong == null
				&& bloomQuarterPing == null && bloomQuarterPong == null) {
			return;
		}
		try {
			if (!RenderSystem.isOnRenderThread()) {
				Minecraft client = Minecraft.getInstance();
				if (client != null) {
					client.execute(SpellBloomRenderer::releaseTargetsQuietly);
					return;
				}
			}
			releaseTargets();
		} catch (Throwable failure) {
			releaseTargetsQuietly();
		}
	}

	private static void releaseTargets() {
		TextureTarget scene = bloomScene;
		TextureTarget ping = bloomPing;
		TextureTarget pong = bloomPong;
		TextureTarget quarterPing = bloomQuarterPing;
		TextureTarget quarterPong = bloomQuarterPong;
		bloomScene = null;
		bloomPing = null;
		bloomPong = null;
		bloomQuarterPing = null;
		bloomQuarterPong = null;
		targetWidth = 0;
		targetHeight = 0;
		destroy(scene);
		destroy(ping);
		destroy(pong);
		destroy(quarterPing);
		destroy(quarterPong);
	}

	private static void releaseTargetsQuietly() {
		try {
			releaseTargets();
		} catch (Throwable ignored) {
			// Best-effort cleanup; disable further offscreen work.
			disabled = true;
		}
	}

	private static void destroy(@Nullable TextureTarget target) {
		if (target == null) {
			return;
		}
		try {
			target.destroyBuffers();
		} catch (Throwable failure) {
			LOGGER.debug("Failed to release voiceSorcery bloom target buffers: {}",
					failure.toString());
		}
	}

	private static void failOnce(Throwable failure) {
		disabled = true;
		releaseTargetsQuietly();
		if (!failureWarned) {
			failureWarned = true;
			LOGGER.warn("VoiceSorcery offscreen spell bloom disabled after GPU failure: {}",
					failure.toString(), failure);
		}
	}

	/**
	 * Capture buffer source that owns an independent {@link ByteBufferBuilder}
	 * per {@link RenderType}. Vanilla's {@code MultiBufferSource.immediate}
	 * shares one builder between render types and finalizes the previous type
	 * as soon as another is requested; because a beam/impact emits several
	 * render types (shell, bloom ribbon, ring, bounce glow) after acquiring
	 * their consumers, that shared source invalidates earlier consumers with
	 * {@code IllegalStateException: Not building!}. Keeping one builder per
	 * type lets all consumers stay live until the capture pass finishes.
	 */
	private static final class CaptureBufferSource implements MultiBufferSource, AutoCloseable {
		private final Map<RenderType, BufferBuilder> builders = new LinkedHashMap<>();
		private final Map<RenderType, ByteBufferBuilder> buffers = new LinkedHashMap<>();
		private @Nullable ByteBufferBuilder sortScratch;
		private boolean ended;

		@Override
		public VertexConsumer getBuffer(RenderType type) {
			if (ended) {
				throw new IllegalStateException("Bloom capture buffer source already ended");
			}
			BufferBuilder existing = builders.get(type);
			if (existing != null) {
				return existing;
			}
			ByteBufferBuilder bytes = new ByteBufferBuilder(CAPTURE_BUFFER_BYTES);
			buffers.put(type, bytes);
			BufferBuilder builder = new BufferBuilder(bytes, type.mode(), type.format());
			builders.put(type, builder);
			return builder;
		}

		void endBatch() {
			if (ended) {
				return;
			}
			ended = true;
			for (Map.Entry<RenderType, BufferBuilder> entry : builders.entrySet()) {
				RenderType type = entry.getKey();
				try (MeshData mesh = entry.getValue().build()) {
					if (mesh == null) {
						continue;
					}
					if (type.sortOnUpload()) {
						mesh.sortQuads(sortScratch(), RenderSystem.getProjectionType().vertexSorting());
					}
					type.draw(mesh);
				}
			}
		}

		private ByteBufferBuilder sortScratch() {
			if (sortScratch == null) {
				sortScratch = new ByteBufferBuilder(CAPTURE_BUFFER_BYTES);
			}
			return sortScratch;
		}

		@Override
		public void close() {
			ended = true;
			for (ByteBufferBuilder bytes : buffers.values()) {
				closeQuietly(bytes);
			}
			buffers.clear();
			builders.clear();
			if (sortScratch != null) {
				closeQuietly(sortScratch);
				sortScratch = null;
			}
		}

		private static void closeQuietly(ByteBufferBuilder bytes) {
			try {
				bytes.close();
			} catch (Throwable failure) {
				LOGGER.debug("Failed to release spell bloom capture buffer: {}", failure.toString());
			}
		}
	}

	private static ByteBuffer createFullscreenQuad() {
		int vertexSize = DefaultVertexFormat.POSITION_TEX.getVertexSize();
		ByteBuffer buffer = ByteBuffer.allocateDirect(FULLSCREEN_VERTEX_COUNT * vertexSize)
				.order(ByteOrder.nativeOrder());
		// NDC quad (-1,-1)..(1,1) with matching bottom-left UV origin.
		putVertex(buffer, -1.0f, -1.0f, 0.0f, 0.0f);
		putVertex(buffer, 1.0f, -1.0f, 1.0f, 0.0f);
		putVertex(buffer, 1.0f, 1.0f, 1.0f, 1.0f);
		putVertex(buffer, -1.0f, 1.0f, 0.0f, 1.0f);
		buffer.flip();
		return buffer;
	}

	private static void putVertex(ByteBuffer buffer, float x, float y, float u, float v) {
		buffer.putFloat(x).putFloat(y).putFloat(0.0f);
		buffer.putFloat(u).putFloat(v);
	}
}
