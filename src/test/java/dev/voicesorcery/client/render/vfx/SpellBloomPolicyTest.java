package dev.voicesorcery.client.render.vfx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.imageio.ImageIO;

import dev.voicesorcery.client.voice.ClientConfig.VfxDetail;
import dev.voicesorcery.network.FormVisualS2C;

import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Pure-Java gating and shader-resource guards for SpellBloomRenderer. */
class SpellBloomPolicyTest {
	private static final Path SHADER_DIR =
			Path.of("src/main/resources/assets/voicesorcery/shaders/core");

	@BeforeEach
	void loadBundledProfiles() {
		EffectVfxRegistry.reloadFromClasspath();
	}

	private static SpellRenderState.Snapshot glowingFullSnapshot() {
		ActiveSpellVfxManager manager = new ActiveSpellVfxManager();
		FormVisualS2C beam = new FormVisualS2C(1L, FormVisualS2C.Action.START, "beam", "ember", "",
				0, 64, 0, 12, 0, 0, 0.0, 0.0, 0.0, 19, 0, 0, 1, 2, 1.0);
		assertTrue(manager.accept(beam, 1L, VfxDetail.FULL));
		SpellRenderState.Snapshot snapshot =
				manager.extract(2L, 0.5f, VfxDetail.FULL, 0.0, 64.0, 0.0, 200L);
		assertFalse(snapshot.isEmpty());
		return snapshot;
	}

	@Test
	void offDetailSkipsBloom() {
		SpellRenderState.Snapshot snapshot = glowingFullSnapshot();
		assertFalse(ActiveSpellVfxManager.shouldRunBloom(VfxDetail.OFF, false, snapshot));
		assertFalse(ActiveSpellVfxManager.shouldRunBloom(null, false, snapshot));
	}

	@Test
	void irisShaderPackSkipsBloom() {
		SpellRenderState.Snapshot snapshot = glowingFullSnapshot();
		assertFalse(ActiveSpellVfxManager.shouldRunBloom(VfxDetail.FULL, true, snapshot));
	}

	@Test
	void emptyRenderStateSkipsBloom() {
		assertFalse(ActiveSpellVfxManager.shouldRunBloom(VfxDetail.FULL, false,
				SpellRenderState.Snapshot.empty()));
		assertFalse(ActiveSpellVfxManager.shouldRunBloom(VfxDetail.FULL, false,
				new SpellRenderState.Snapshot(java.util.List.of(), 0.0, 0.0, 0.0,
						VfxDetail.FULL, 0L)));
		assertFalse(ActiveSpellVfxManager.shouldRunBloom(VfxDetail.FULL, false, null));
	}

	@Test
	void fullDetailWithRenderedGlowingSpellEnablesBloom() {
		SpellRenderState.Snapshot snapshot = glowingFullSnapshot();
		assertTrue(ActiveSpellVfxManager.shouldRunBloom(VfxDetail.FULL, false, snapshot));
		assertFalse(ActiveSpellVfxManager.shouldRunBloom(VfxDetail.REDUCED, false, snapshot),
				"reduced tier deliberately skips the offscreen bloom pass");
	}

	@Test
	void zeroUboBloomShadersAreBundled() throws Exception {
		String vsh = Files.readString(SHADER_DIR.resolve("spell_bloom_quad.vsh"));
		String blurH = Files.readString(SHADER_DIR.resolve("spell_bloom_blur_h.fsh"));
		String blurV = Files.readString(SHADER_DIR.resolve("spell_bloom_blur_v.fsh"));
		String composite = Files.readString(SHADER_DIR.resolve("spell_bloom_composite.fsh"));
		for (String shader : new String[] { vsh, blurH, blurV, composite }) {
			assertTrue(shader.contains("#version 330"));
			assertFalse(shader.contains("#moj_import"),
					"bloom shaders must stay zero-UBO/self-contained");
		}
		assertTrue(blurH.contains("uniform sampler2D Sampler0;"));
		assertTrue(blurV.contains("uniform sampler2D Sampler0;"));
		assertTrue(composite.contains("uniform sampler2D Sampler0;"));
		assertTrue(vsh.contains("texCoord0 = UV0;"),
				"shared bloom fullscreen shader must pass UV0 through unchanged so every pass has zero UV flip");
		assertFalse(vsh.contains("1.0 - UV0"), "shared fullscreen shader must not mirror U");
		assertFalse(vsh.contains("UV0.yx"), "shared fullscreen shader must not swap U/V");
		for (String shader : new String[] { blurH, blurV, composite }) {
			assertFalse(shader.contains("1.0 - texCoord0.x"),
					"bloom fragment shaders must not mirror U");
			assertFalse(shader.contains("texCoord0.yx"),
					"bloom fragment shaders must not swap U/V");
		}
		assertTrue(blurH.contains("textureSize(Sampler0, 0).x"));
		assertTrue(blurV.contains("textureSize(Sampler0, 0).y"));
		assertTrue(Files.exists(Path.of("src/client/java/dev/voicesorcery/client/render/vfx/"
				+ "SpellBloomRenderer.java")));
	}

	@Test
	void pipelineRegistrationUsesAccessWidenerNotReflectiveNamedLookups() throws Exception {
		String accessWidener = Files.readString(Path.of("src/main/resources/voicesorcery.accesswidener"));
		assertTrue(accessWidener.contains(
				"accessible method net/minecraft/client/renderer/RenderPipelines register"));
		assertTrue(accessWidener.contains(
				"accessible method net/minecraft/client/renderer/rendertype/RenderType create"));
		String fabricMod = Files.readString(Path.of("src/main/resources/fabric.mod.json"));
		assertTrue(fabricMod.contains("\"accessWidener\": \"voicesorcery.accesswidener\""));
		String pipelines = Files.readString(Path.of(
				"src/client/java/dev/voicesorcery/client/render/vfx/SpellRenderPipelines.java"));
		assertFalse(pipelines.contains("getDeclaredMethod"),
				"reflection by Mojang names breaks in the remapped production jar");
		assertFalse(pipelines.contains("getDeclaredField"),
				"reflection by Mojang names breaks in the remapped production jar");
	}

	@Test
	void irisFallbackUsesVanillaRecognizedRenderTypesWithAlphaMasks() throws Exception {
		String pipelines = Files.readString(Path.of(
				"src/client/java/dev/voicesorcery/client/render/vfx/SpellRenderPipelines.java"));
		// Iris additive/emissive/translucent layers use vanilla
		// TRANSLUCENT_PARTICLE (Photon 1.21.11 maps EYES/entity translucent
		// pipelines to the opaque solid gbuffer) and never ENERGY_SWIRL/EYES.
		assertTrue(pipelines.contains("RenderPipelines.TRANSLUCENT_PARTICLE"));
		assertTrue(pipelines.contains("ParticleFormatVertexConsumer"));
		assertFalse(pipelines.contains("RenderTypes.eyes("));
		assertFalse(pipelines.contains("RenderPipelines.EYES"));
		assertFalse(pipelines.contains("RenderPipelines.ENERGY_SWIRL"));
		assertFalse(pipelines.contains("buildIrisDepthWritingEmissiveType"));
		assertTrue(pipelines.contains("irisSoftHaloRenderType()"));
		assertTrue(pipelines.contains("RenderTypes.entityCutoutNoCull("));
		assertTrue(pipelines.contains("irisMaskTexture("));
		assertTrue(pipelines.contains("IRIS_ALPHA_MASK_PREFIX"));
		assertTrue(pipelines.contains("irisEmissiveType("));
		assertTrue(pipelines.contains("irisRenderType("));
		assertTrue(pipelines.contains("irisAdditiveRenderType("));
		assertTrue(pipelines.contains("irisOverlayRenderType("));
		assertFalse(pipelines.contains("net.irisshaders"),
				"Iris compatibility stays on vanilla pipelines with no compile-time Iris dependency");
		assertEquals(
				Identifier.fromNamespaceAndPath("voicesorcery",
						"textures/spells/masks/alpha/beam_gradient.png"),
				SpellRenderPipelines.irisMaskTexture(SpellRenderPipelines.BEAM_GRADIENT_TEXTURE));
		assertEquals(SpellRenderPipelines.SOFT_GLOW_TEXTURE,
				SpellRenderPipelines.irisMaskTexture(SpellRenderPipelines.SOFT_GLOW_TEXTURE),
				"already-RGBA glow texture must stay unchanged");
		String client = Files.readString(Path.of(
				"src/client/java/dev/voicesorcery/client/render/vfx/ActiveSpellVfxClient.java"));
		assertTrue(client.contains("SpellRenderPipelines.irisRenderType("));
		assertTrue(client.contains("SpellRenderPipelines.irisAdditiveRenderType("));
		assertTrue(client.contains("SpellRenderPipelines.irisOverlayRenderType("));
		assertTrue(client.contains("SpellRenderPipelines.irisSoftHaloRenderType("));
		assertTrue(client.contains("ParticleFormatBufferSource"));
		assertTrue(client.contains("captureFrameState("));
		assertTrue(client.contains("renderLatePass("));
		String voiceClient = Files.readString(Path.of(
				"src/client/java/dev/voicesorcery/client/VoiceSorceryClient.java"));
		assertTrue(voiceClient.contains("ActiveSpellVfxClient::captureFrameState"));
		assertFalse(voiceClient.contains("WorldRenderEvents.END_MAIN.register(SpellBloomRenderer"));
		String mixin = Files.readString(Path.of(
				"src/client/java/dev/voicesorcery/client/mixin/LevelRendererLatePassMixin.java"));
		assertTrue(mixin.contains("method_75413"));
		assertTrue(mixin.contains("ActiveSpellVfxClient.renderLatePass()"));
	}

	@Test
	void dualRadiusBloomUsesHalfAndQuarterTargetsWithCalibratedGains() throws Exception {
		String renderer = Files.readString(Path.of(
				"src/client/java/dev/voicesorcery/client/render/vfx/SpellBloomRenderer.java"));
		assertTrue(renderer.contains("renderLatePass"));
		assertTrue(renderer.contains("bloomQuarterPing"));
		assertTrue(renderer.contains("bloomQuarterPong"));
		assertTrue(renderer.contains("TIGHT_HALF_GAIN = 0.65f"));
		assertTrue(renderer.contains("WIDE_QUARTER_GAIN = 0.55f"));
		assertTrue(renderer.contains("WIDE_BLUR_SPREAD = 2.2f"));
		assertTrue(renderer.contains("VoiceSorcery spell bloom capture:"));
		assertTrue(renderer.contains("ActiveSpellVfxClient.frameCameraPose()"));
		assertTrue(renderer.contains("RenderSystem.getModelViewMatrix()"));
		assertTrue(renderer.contains("context.matrices()"));
		String activeClient = Files.readString(Path.of(
				"src/client/java/dev/voicesorcery/client/render/vfx/ActiveSpellVfxClient.java"));
		assertTrue(activeClient.contains("copyCameraRenderState(lastFrameCameraState, snapshot)"),
				"bloom capture must reuse the main draw camera orientation instead of a bare CameraRenderState identity quaternion");
		assertFalse(activeClient.contains("CameraRenderState captureCamera = new CameraRenderState();"),
				"capture must not derive first-person hand offsets/billboards from uninitialised identity orientation");
		String blurH = Files.readString(SHADER_DIR.resolve("spell_bloom_blur_h.fsh"));
		String blurV = Files.readString(SHADER_DIR.resolve("spell_bloom_blur_v.fsh"));
		assertTrue(blurH.contains("BLOOM_SPREAD"));
		assertTrue(blurV.contains("BLOOM_SPREAD"));
		String composite = Files.readString(SHADER_DIR.resolve("spell_bloom_composite.fsh"));
		assertTrue(composite.contains("BLOOM_GAIN"));
		assertFalse(composite.contains("smoothstep(0.22"));
	}

	@Test
	void irisAlphaMasksCutOutBelow90AndPreTintEffectStreaksAt085() throws Exception {
		Path masks = Path.of("src/main/resources/assets/voicesorcery/textures/spells/masks");
		Path alpha = masks.resolve("alpha");
		java.util.List<Path> maskFiles;
		try (java.util.stream.Stream<Path> files = Files.list(masks)) {
			maskFiles = files.filter(path -> path.getFileName().toString().endsWith(".png"))
					.sorted()
					.toList();
		}
		assertEquals(24, maskFiles.size(), "expected all 24 bundled masks");
		for (Path maskFile : maskFiles) {
			String name = maskFile.getFileName().toString();
			Path alphaFile = alpha.resolve(name);
			assertTrue(Files.isRegularFile(alphaFile), "missing alpha copy " + alphaFile);
			BufferedImage source = ImageIO.read(maskFile.toFile());
			BufferedImage copy = ImageIO.read(alphaFile.toFile());
			assertNotNull(source);
			assertNotNull(copy);
			assertTrue(copy.getColorModel().hasAlpha(), "alpha copy must be RGBA: " + alphaFile);
			assertEquals(source.getWidth(), copy.getWidth());
			assertEquals(source.getHeight(), copy.getHeight());
			String effectId = name.endsWith("_mask.png")
					? name.substring(0, name.length() - "_mask.png".length())
					: (name.endsWith("_secondary.png")
							? name.substring(0, name.length() - "_secondary.png".length()) : "");
			EffectVfxProfile profile = effectId.isEmpty() ? null : EffectVfxRegistry.resolvePath(effectId);
			boolean effectMask = profile != null && profile.id().equals(effectId);
			int midRgb = effectMask ? profile.midColor() : 0xFFFFFF;
			int coreRgb = effectMask ? profile.coreColor() : 0xFFFFFF;
			for (int y = 0; y < source.getHeight(); y++) {
				for (int x = 0; x < source.getWidth(); x++) {
					int lum = source.getRaster().getSample(x, y, 0);
					int r = copy.getRaster().getSample(x, y, 0);
					int g = copy.getRaster().getSample(x, y, 1);
					int b = copy.getRaster().getSample(x, y, 2);
					int a = copy.getRaster().getSample(x, y, 3);
					if (lum < IrisMaskTextureCache.LUMINANCE_CUTOFF) {
						assertEquals(255, r);
						assertEquals(255, g);
						assertEquals(255, b);
						assertEquals(0, a, "lum<90 must be fully transparent at " + x + "," + y);
					} else if (effectMask) {
						int tint = lum >= 220 ? coreRgb : midRgb;
						assertEquals((tint >> 16) & 0xFF, r, "mid/core pre-tint R at " + x + "," + y);
						assertEquals((tint >> 8) & 0xFF, g, "mid/core pre-tint G at " + x + "," + y);
						assertEquals(tint & 0xFF, b, "mid/core pre-tint B at " + x + "," + y);
						assertEquals(IrisMaskTextureCache.STREAK_ALPHA_LEVEL, a,
								"surviving effect streak alpha must be ~0.85 at " + x + "," + y);
					} else {
						assertEquals(255, r);
						assertEquals(255, g);
						assertEquals(255, b);
						assertEquals(lum, a, "shared mask alpha must match luminance at " + x + "," + y);
					}
				}
			}
		}
		assertEquals(90, IrisMaskTextureCache.LUMINANCE_CUTOFF);
		assertEquals(0.85f, IrisMaskTextureCache.STREAK_ALPHA, 0.01f);
		assertFalse(IrisMaskTextureCache.keepsStreakPixel(89));
		assertTrue(IrisMaskTextureCache.keepsStreakPixel(90));
		assertEquals(0, IrisMaskTextureCache.irisAlpha(89, true));
		assertEquals(217, IrisMaskTextureCache.irisAlpha(90, true));
	}

	@Test
	void bloomCaptureUsesIndependentPerRenderTypeBuffers() throws Exception {
		String renderer = Files.readString(Path.of(
				"src/client/java/dev/voicesorcery/client/render/vfx/SpellBloomRenderer.java"));
		assertFalse(renderer.contains("MultiBufferSource.immediate("),
				"shared immediate capture buffers invalidate earlier VertexConsumers");
		assertTrue(renderer.contains("implements MultiBufferSource"));
		assertTrue(renderer.contains("type.draw(mesh)"));
		assertTrue(renderer.contains("new ByteBufferBuilder(CAPTURE_BUFFER_BYTES)"));
	}
}
