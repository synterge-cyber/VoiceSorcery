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
		assertTrue(pipelines.contains("RenderTypes.entityTranslucentEmissive"),
				"non-additive Iris cores must use vanilla ENTITY_TRANSLUCENT_EMISSIVE");
		assertTrue(pipelines.contains("RenderTypes.eyes("),
				"Iris additive/glow layers must use vanilla EYES for shaderpack emissive bloom");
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
	}

	@Test
	void irisAlphaMasksAreWhiteRgbaWithLuminanceAlpha() throws Exception {
		Path masks = Path.of("src/main/resources/assets/voicesorcery/textures/spells/masks");
		Path alpha = masks.resolve("alpha");
		java.util.List<Path> maskFiles;
		try (java.util.stream.Stream<Path> files = Files.list(masks)) {
			maskFiles = files.filter(path -> path.getFileName().toString().endsWith(".png"))
					.sorted()
					.toList();
		}
		assertEquals(17, maskFiles.size(), "expected all 17 bundled masks");
		for (Path maskFile : maskFiles) {
			Path alphaFile = alpha.resolve(maskFile.getFileName());
			assertTrue(Files.isRegularFile(alphaFile), "missing alpha copy " + alphaFile);
			BufferedImage source = ImageIO.read(maskFile.toFile());
			BufferedImage copy = ImageIO.read(alphaFile.toFile());
			assertNotNull(source);
			assertNotNull(copy);
			assertTrue(copy.getColorModel().hasAlpha(), "alpha copy must be RGBA: " + alphaFile);
			assertEquals(source.getWidth(), copy.getWidth());
			assertEquals(source.getHeight(), copy.getHeight());
			for (int y = 0; y < source.getHeight(); y++) {
				for (int x = 0; x < source.getWidth(); x++) {
					int expected = source.getRaster().getSample(x, y, 0);
					for (int channel = 0; channel < 3; channel++) {
						assertEquals(255, copy.getRaster().getSample(x, y, channel),
								"alpha copy RGB must be white at " + x + "," + y + " in " + alphaFile);
					}
					assertEquals(expected, copy.getRaster().getSample(x, y, 3),
							"alpha copy alpha must match luminance at " + x + "," + y + " in " + alphaFile);
				}
			}
		}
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
