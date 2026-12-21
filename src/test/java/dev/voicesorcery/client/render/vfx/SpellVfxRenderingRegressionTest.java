package dev.voicesorcery.client.render.vfx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;

import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.platform.DestFactor;
import com.mojang.blaze3d.platform.SourceFactor;

import org.junit.jupiter.api.Test;

/** Regression guards for the additive-blend dark-occlusion and shader fixes. */
class SpellVfxRenderingRegressionTest {
	private static final Path SHADER_DIR =
			Path.of("src/main/resources/assets/voicesorcery/shaders/core");

	@Test
	void additiveBlendIsTrueAdditiveNotTranslucent() {
		BlendFunction additive = SpellRenderPipelines.additiveBlendFunction();
		assertEquals(SourceFactor.SRC_ALPHA, additive.sourceColor());
		assertEquals(DestFactor.ONE, additive.destColor());
		assertEquals(SourceFactor.ONE, additive.sourceAlpha());
		assertEquals(DestFactor.ONE, additive.destAlpha());
		assertFalse(additive.equals(BlendFunction.TRANSLUCENT));
		assertEquals(BlendFunction.TRANSLUCENT, SpellRenderPipelines.translucentBlendFunction());
	}

	@Test
	void shaderNeverReadsMaskAlphaAndUsesMaskDrivenAdditiveBrightness() throws Exception {
		String fsh = Files.readString(SHADER_DIR.resolve("spell_energy.fsh"));
		String vsh = Files.readString(SHADER_DIR.resolve("spell_energy.vsh"));

		// L-mode grayscale masks have alpha 1.0 everywhere; black valleys must
		// never become opaque cut-outs by multiplying/reading texture alpha.
		assertFalse(fsh.matches("(?s).*texture\\([^)]*\\)\\.a.*"),
				"spell_energy.fsh must never sample texture alpha");
		assertTrue(fsh.contains("texture(Sampler0, texCoord0).r"));
		assertTrue(fsh.contains("texture(Sampler1, uv2).r"));
		assertTrue(fsh.contains("maskAlpha"));
		assertTrue(fsh.contains("#ifdef SPELL_ADDITIVE"));
		assertTrue(fsh.contains("pow(1.0 - ndotv, 2.0)"), "glass sleeve Fresnel curve present");
		assertTrue(fsh.contains("mix(energy, 1.0, core)"), "inner core unmasked override present");
		assertTrue(fsh.contains("erode"), "noise dissolve erosion present");
		assertTrue(fsh.contains("flat in float glowMode;"), "fragment glowMode must be flat");
		assertTrue(vsh.contains("flat out float glowMode;"), "vertex glowMode must be flat");
		assertTrue(vsh.contains("UV1.x") && vsh.contains("UV1.y"),
				"vertex shader must decode coreMix/glow channels from UV1");
		assertTrue(vsh.contains("glowMode = float(UV1.y);"),
				"vertex shader must pass raw glowMode without normalizing");
		assertTrue(fsh.contains("rim = pow(1.0 - ndotv, 2.0)"));
		assertTrue(fsh.contains("float edgeFade = pow(clamp(sin(texCoord0.y * 3.14159265), 0.0, 1.0), 1.4);"));
		assertTrue(fsh.contains("float hoopFeather = 0.35 + 0.65 * sin(texCoord0.y * 3.14159265);"));
		assertTrue(fsh.contains("mix(midCol, coreCol, 0.55) * 1.25"));
		String beam = Files.readString(Path.of("src/client/java/dev/voicesorcery/client/render/vfx/"
				+ "BeamGeometryBuilder.java"));
		assertTrue(beam.contains("CORE_RADIUS_FACTOR = 0.052f"));
		assertTrue(beam.contains("CORE_ALPHA = 0.94f"));
		assertTrue(beam.contains("DARK_CORE_ALPHA = 0.92f"));
		assertTrue(beam.contains("CORE_MUZZLE_TAPER_START = 0.35f"));
		assertTrue(beam.contains("CORE_MUZZLE_TAPER_LENGTH = 0.7f"));
		assertTrue(beam.contains("CORE_SPIN_DEGREES_PER_SEC = 220.0f"));
		assertTrue(beam.contains("PLANE_HALF_WIDTH_FACTOR = 0.34f"));
		assertTrue(beam.contains("PLANE_TILE_LENGTH_FACTOR = 1.6f"));
		assertTrue(beam.contains("PLANE_V_TEXEL_RESOLUTION = 16.0f"));
		assertFalse(beam.contains("PLANE_SECOND_HALF_WIDTH_FACTOR"));
		assertFalse(beam.contains("PLANE_SECONDARY_ALPHA"));
		assertTrue(beam.contains("RING_INNER_FACTOR = 0.30f"));
		assertTrue(beam.contains("RING_OUTER_FACTOR = 0.365f"));
		assertTrue(beam.contains("RING_THICKNESS_FACTOR = 0.008f"));
		assertTrue(beam.contains("RING_NODE_RADIUS_FACTOR = 0.365f"));
		assertTrue(beam.contains("RING_NODE_HALF_EXTENT_FACTOR = 0.026f"));
		assertTrue(beam.contains("RING_NODE_COUNT_FULL = 10"));
		assertTrue(beam.contains("RING_NODE_COUNT_REDUCED = 8"));
		assertTrue(beam.contains("FIRST_PERSON_WEIGHT_CAP = 1.35f"));
		assertTrue(beam.contains("FIRST_PERSON_FRAME_SCALE = 0.50f"));
		assertTrue(beam.contains("IMPACT_CRYSTAL_HALF_EXTENT_FACTOR = 0.20f"));
		assertFalse(beam.contains("BOUNCE_GLOW_ALPHA = 0.48f"));
		assertFalse(beam.contains("BOUNCE_GLOW_OUTER_ALPHA_MUL"));
		assertFalse(beam.contains("BOUNCE_GLOW_PIXEL_SIZE = 0.22f"));
		assertFalse(beam.contains("emitPixelGroundPool"));
		assertTrue(beam.contains("MUZZLE_OFFSET_BLOCKS = 0.65f"));
		assertTrue(beam.contains("(distToCam - 0.45f) / 1.15f"));
		assertTrue(beam.contains("Math.floor(ageSec * 14.0) / 14.0"));
		assertTrue(beam.contains("SURFACE_PIXEL_ENERGY"));
		assertTrue(beam.contains("SURFACE_CORE"));
		assertTrue(beam.contains("resolveVisualStart"));
		assertFalse(beam.contains("emitCylinder"));
		assertFalse(beam.contains("emitHelixRibbons"));
		assertFalse(beam.contains("emitOrb"));
		assertFalse(beam.contains("emitBloomRibbon"));
		assertFalse(beam.contains("emitBeveledVoxelFrame"));
		String chain = Files.readString(Path.of("src/client/java/dev/voicesorcery/client/render/vfx/"
				+ "ChainGeometryBuilder.java"));
		assertTrue(chain.contains("CRACKLE_FPS = 12.0f"));
		assertTrue(chain.contains("Math.floor(ageSec * 12.0f)"));
		assertTrue(chain.contains("CORE_RADIUS_FACTOR = 0.042f"));
		assertTrue(chain.contains("OUTER_RADIUS_FACTOR = 0.105f"));
		assertTrue(chain.contains("FORK_RADIUS_FACTOR = 0.028f"));
		assertTrue(chain.contains("SURFACE_PIXEL_ENERGY"));
		assertFalse(chain.contains("emitRibbonPass"));

		assertTrue(SpellRenderPipelines.SPELL_ADDITIVE_DEFINE.equals("SPELL_ADDITIVE"));
		assertTrue(Files.exists(Path.of("src/main/resources/assets/voicesorcery/"
				+ "textures/spells/masks/beam_gradient.png")));
		assertTrue(Files.exists(Path.of("src/main/resources/assets/voicesorcery/"
				+ "textures/spells/masks/ring_mask.png")));
	}
}
