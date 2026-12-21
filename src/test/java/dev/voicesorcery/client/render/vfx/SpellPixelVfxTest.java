package dev.voicesorcery.client.render.vfx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

/** Pure-Java invariants for Phase R1 pixel-art atlas/math helpers and shaders. */
class SpellPixelVfxTest {
	private static final Path SHADER_DIR =
			Path.of("src/main/resources/assets/voicesorcery/shaders/core");
	private static final Path ASSETS =
			Path.of("src/main/resources/assets/voicesorcery");

	@Test
	void flipbookUvMapsAllEightFramesOntoFourByTwoGrid() {
		Set<String> cells = new HashSet<>();
		double totalArea = 0.0;
		for (int frame = 0; frame < 8; frame++) {
			float[] uv = SpellRenderPipelines.flipbookUv(frame);
			assertEquals(4, uv.length, "flipbookUv returns (u0, v0, u1, v1)");
			float u0 = uv[0];
			float v0 = uv[1];
			float u1 = uv[2];
			float v1 = uv[3];
			assertTrue(u0 >= 0.0f && u0 < 1.0f, "u0 in [0,1)");
			assertTrue(v0 >= 0.0f && v0 < 1.0f, "v0 in [0,1)");
			assertTrue(u1 > u0 && u1 <= 1.0f, "u1 in (u0,1]");
			assertTrue(v1 > v0 && v1 <= 1.0f, "v1 in (v0,1]");
			assertEquals(0.25f, u1 - u0, 1.0E-6f);
			assertEquals(0.50f, v1 - v0, 1.0E-6f);
			assertEquals(frame % 4 * 0.25f, u0, 1.0E-6f);
			assertEquals(frame / 4 * 0.50f, v0, 1.0E-6f);
			assertTrue(cells.add(u0 + "," + v0), "flipbook cells must be unique");
			totalArea += (u1 - u0) * (v1 - v0);
		}
		assertEquals(8, cells.size());
		assertEquals(1.0, totalArea, 1.0E-6, "frames must tile the 4x2 atlas exactly");
		// Out-of-range indices stay safely bounded on the atlas.
		float[] wrapped = SpellRenderPipelines.flipbookUv(8);
		assertEquals(0.0f, wrapped[0], 1.0E-6f);
		assertEquals(0.0f, wrapped[1], 1.0E-6f);
		assertEquals(0.25f, wrapped[2], 1.0E-6f);
		assertEquals(0.50f, wrapped[3], 1.0E-6f);
	}

	@Test
	void pixelAtlasLocationsAndFilesExist() {
		Identifier[] ids = {
				SpellRenderPipelines.VFX_BURST_SHEET_TEXTURE,
				SpellRenderPipelines.VFX_SLASH_SHEET_TEXTURE,
				SpellRenderPipelines.VFX_SPARK_SHEET_TEXTURE,
				SpellRenderPipelines.VFX_RING_PIXEL_TEXTURE
		};
		String[] expected = {
				"textures/spells/masks/vfx_burst_sheet.png",
				"textures/spells/masks/vfx_slash_sheet.png",
				"textures/spells/masks/vfx_spark_sheet.png",
				"textures/spells/masks/vfx_ring_pixel.png"
		};
		for (int i = 0; i < ids.length; i++) {
			assertEquals("voicesorcery", ids[i].getNamespace());
			assertEquals(expected[i], ids[i].getPath());
			assertTrue(Files.isRegularFile(ASSETS.resolve(ids[i].getPath())),
					"missing bundled pixel atlas " + ids[i]);
			assertTrue(IrisMaskTextureCache.requiresNearestSampler(ids[i]));
			assertEquals("textures/spells/masks/alpha/" + ids[i].getPath()
					.substring("textures/spells/masks/".length()),
					SpellRenderPipelines.irisMaskTexture(ids[i]).getPath());
		}
		assertTrue(IrisMaskTextureCache.requiresNearestSampler(
				Identifier.fromNamespaceAndPath("voicesorcery",
						"textures/spells/masks/alpha/ember_mask.png")));
		assertTrue(IrisMaskTextureCache.requiresNearestSampler(
				SpellRenderPipelines.BEAM_GRADIENT_TEXTURE));
		assertFalse(IrisMaskTextureCache.requiresNearestSampler(
				SpellRenderPipelines.SOFT_GLOW_TEXTURE));
		assertFalse(IrisMaskTextureCache.blurEnabled());
		assertEquals(com.mojang.blaze3d.textures.FilterMode.NEAREST,
				IrisMaskTextureCache.REQUIRED_FILTER);
	}

	@Test
	void quantizeBandProducesFourCrispBands() {
		assertEquals(0.0f, SpellRenderPipelines.quantizeBand(Float.NaN), 0.0f);
		assertEquals(0.0f, SpellRenderPipelines.quantizeBand(-5.0f), 0.0f);
		assertEquals(0.0f, SpellRenderPipelines.quantizeBand(0.0f), 0.0f);
		assertEquals(0.0f, SpellRenderPipelines.quantizeBand(0.249f), 0.0f);
		assertEquals(1.0f / 3.0f, SpellRenderPipelines.quantizeBand(0.25f), 1.0E-6f);
		assertEquals(1.0f / 3.0f, SpellRenderPipelines.quantizeBand(0.499f), 1.0E-6f);
		assertEquals(2.0f / 3.0f, SpellRenderPipelines.quantizeBand(0.50f), 1.0E-6f);
		assertEquals(2.0f / 3.0f, SpellRenderPipelines.quantizeBand(0.749f), 1.0E-6f);
		assertEquals(1.0f, SpellRenderPipelines.quantizeBand(0.75f), 1.0E-6f);
		assertEquals(1.0f, SpellRenderPipelines.quantizeBand(1.0f), 1.0E-6f);
		assertEquals(1.0f, SpellRenderPipelines.quantizeBand(9.0f), 1.0E-6f);
		float previous = -1.0f;
		for (int i = 0; i <= 100; i++) {
			float value = SpellRenderPipelines.quantizeBand(i / 100.0f);
			assertTrue(value >= previous, "quantizeBand must be monotonic");
			boolean isBand = Math.abs(value) < 1.0E-6f
					|| Math.abs(value - 1.0f / 3.0f) < 1.0E-6f
					|| Math.abs(value - 2.0f / 3.0f) < 1.0E-6f
					|| Math.abs(value - 1.0f) < 1.0E-6f;
			assertTrue(isBand, "only 4 discrete bands allowed, got " + value);
			previous = value;
		}
	}

	@Test
	void bayerMatrixIsAPermutationWithPeriodicPixelCells() {
		boolean[] seen = new boolean[16];
		for (int y = 0; y < 4; y++) {
			for (int x = 0; x < 4; x++) {
				float threshold = SpellRenderPipelines.bayer4x4(x, y);
				assertTrue(threshold >= 0.0f && threshold < 1.0f);
				int step = Math.round(threshold * 16.0f);
				assertEquals(threshold, step / 16.0f, 1.0E-6f);
				assertFalse(seen[step], "Bayer thresholds must be unique");
				seen[step] = true;
				assertEquals(threshold, SpellRenderPipelines.bayer4x4(x + 4, y + 8), 0.0f);
			}
		}
		for (boolean present : seen) {
			assertTrue(present);
		}
		assertEquals(0.0f, SpellRenderPipelines.bayer4x4(0, 0), 1.0E-6f);
		assertEquals(5.0f / 16.0f, SpellRenderPipelines.bayer4x4(3, 3), 1.0E-6f);
	}

	@Test
	void shadersContainPixelArtSnappingQuantizationBayerAndBloomHighPass() throws Exception {
		String fsh = Files.readString(SHADER_DIR.resolve("spell_energy.fsh"));
		String composite = Files.readString(SHADER_DIR.resolve("spell_bloom_composite.fsh"));
		String vsh = Files.readString(SHADER_DIR.resolve("spell_energy.vsh"));
		assertTrue(fsh.contains("#version 330"));
		assertTrue(fsh.contains(
				"vec2 snapUv(vec2 uv, float res) { return (floor(uv * res) + 0.5) / res; }"));
		assertTrue(fsh.contains(
				"float quantizeBand(float v) { return floor(clamp(v, 0.0, 0.999) * 4.0) / 3.0; }"));
		assertTrue(fsh.contains(
				"float stepTime = floor((GameTime * 1200.0) * 14.0) / 14.0;"));
		assertTrue(fsh.contains("ivec2 p = ivec2(floor(texCoord0 * 32.0)) & 3;"));
		assertTrue(fsh.contains("bayer4x4(p) * 0.35) < dissolve"));
		assertTrue(fsh.contains("floor(laneUv.x * 32.0)"));
		assertTrue(fsh.contains("floor(texCoord0.y * 16.0)"));
		assertTrue(fsh.contains("snapUv(texCoord0, 128.0)"));
		assertTrue(fsh.contains("glowMode > 6.5 && glowMode < 7.5"));
		assertTrue(fsh.contains("glowMode > 7.5 && glowMode < 8.5"));
		assertTrue(fsh.contains("if (rawEnergy < 0.35)"));
		assertTrue(fsh.contains("vec3 pixelCol = rawEnergy >= 0.85 ? coreCol"));
		assertTrue(fsh.contains("min(1.05, 1.0 + emissiveBoost * 0.05)"));
		assertFalse(fsh.contains("pixelEnergy > 0.82"));
		assertFalse(fsh.contains("hotPixel"));
		assertTrue(fsh.contains("texture(Sampler2, vec2(quantizeBand(rampU), 0.5)).rgb"));
		assertFalse(fsh.contains("smoothstep(cutoff"));
		assertTrue(vsh.contains("7 pixel-energy plane, 8 flipbook sheet"));
		assertFalse(composite.contains("float luma = max(bloom.r, max(bloom.g, bloom.b));"));
		assertFalse(composite.contains("smoothstep(0.22, 0.65, luma)"));
		assertFalse(composite.contains("weight * 0.50"));
		assertTrue(composite.contains("vec3 toned = bloom / (vec3(1.0) + bloom * 0.25);"));
		assertTrue(composite.contains("vec3 finalGlow = toned * 0.78;"));
		assertTrue(composite.contains("fragColor = vec4(finalGlow, 1.0);"));
		assertFalse(composite.contains("#moj_import"));
	}

	@Test
	void spellPipelinesUseStrictNearestSamplingEverywhere() throws Exception {
		String pipelines = Files.readString(Path.of(
				"src/client/java/dev/voicesorcery/client/render/vfx/SpellRenderPipelines.java"));
		assertTrue(pipelines.contains("FilterMode.NEAREST"));
		// Soft radial glow.png may use linear filtering for a smooth halo;
		// every bundled pixel-art mask/sheet still uses NEAREST sampling.
		assertTrue(pipelines.contains("clampNearestSampler"));
		assertTrue(pipelines.contains("repeatNearestSampler"));
		assertFalse(pipelines.contains("repeatLinearSampler"));
		assertTrue(pipelines.contains("irisSoftHaloRenderType"));
		assertTrue(pipelines.contains("SOFT_GLOW_TEXTURE, SpellRenderPipelines::clampLinearSampler"));
		String cache = Files.readString(Path.of(
				"src/client/java/dev/voicesorcery/client/render/vfx/IrisMaskTextureCache.java"));
		for (String sheet : new String[] {
				"vfx_burst_sheet.png", "vfx_slash_sheet.png", "vfx_spark_sheet.png",
				"vfx_ring_pixel.png"}) {
			assertTrue(cache.contains(sheet), "alpha mask registry must contain " + sheet);
		}
		assertTrue(cache.contains("FilterMode.NEAREST"));
		assertTrue(cache.contains("blurEnabled"));
	}
}
