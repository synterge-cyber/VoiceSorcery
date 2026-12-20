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
		assertTrue(beam.contains("BLOOM_ALPHA = 0.28f"));
		assertTrue(beam.contains("BOUNCE_GLOW_ALPHA = 0.16f"));
		assertTrue(beam.contains("BOUNCE_GLOW_Y_OFFSET = 0.03f"));
		assertTrue(beam.contains("(distToCam - 0.45f) / 1.15f"));
		assertTrue(beam.contains("float activeLength = Math.max(0.05f, beamLength - visualStart);"));
		assertTrue(beam.contains("CORE_ALPHA = 0.88f"));
		assertTrue(beam.contains("CORE_RADIUS_FACTOR = 0.085f"));
		assertTrue(beam.contains("SLEEVE_RADIUS_FACTOR = 0.24f"));
		assertTrue(beam.contains("BLOOM_HALF_WIDTH_FACTOR = 0.48f"));
		assertTrue(beam.contains("HELIX_HALF_WIDTH_FACTOR = 0.055f"));
		assertTrue(beam.contains("Math.max(20, Math.min(96, steps))"));
		assertTrue(beam.contains("HOOP_INNER_FACTOR = 1.12f"));
		assertTrue(beam.contains("HOOP_OUTER_FACTOR = 1.38f"));
		assertTrue(beam.contains("INNER_RING_INNER_FACTOR = 1.35f"));
		assertTrue(beam.contains("INNER_RING_OUTER_FACTOR = 1.75f"));
		assertTrue(beam.contains("IMPACT_ORB_FACTOR = 0.95f"));
		assertTrue(beam.contains("MUZZLE_OFFSET_BLOCKS = 0.65f"));

		assertTrue(SpellRenderPipelines.SPELL_ADDITIVE_DEFINE.equals("SPELL_ADDITIVE"));
		assertTrue(Files.exists(Path.of("src/main/resources/assets/voicesorcery/"
				+ "textures/spells/masks/beam_gradient.png")));
		assertTrue(Files.exists(Path.of("src/main/resources/assets/voicesorcery/"
				+ "textures/spells/masks/ring_mask.png")));
	}
}
