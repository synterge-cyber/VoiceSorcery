package dev.voicesorcery.vfx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;

class VfxResourceTest {
	private static final Path VFX = Path.of("src/main/resources/assets/voicesorcery/textures/vfx");

	@Test
	void originalVfxSpritesExistArePowerOfTwoAndReadable() throws Exception {
		Map<String, int[]> expected = new LinkedHashMap<>();
		expected.put("rune_ring.png", new int[]{ 128, 128 });
		expected.put("rune_band.png", new int[]{ 128, 128 });
		expected.put("glyph_atlas.png", new int[]{ 256, 128 });
		expected.put("glow.png", new int[]{ 64, 64 });
		expected.put("streak.png", new int[]{ 64, 64 });
		for (Map.Entry<String, int[]> entry : expected.entrySet()) {
			Path file = VFX.resolve(entry.getKey());
			assertTrue(Files.exists(file), "missing VFX asset " + file);
			assertTrue(Files.size(file) > 500, "suspiciously tiny VFX asset " + file);
			BufferedImage image = ImageIO.read(file.toFile());
			assertNotNull(image, "unreadable PNG " + file);
			assertEquals(entry.getValue()[0], image.getWidth(), file + " width");
			assertEquals(entry.getValue()[1], image.getHeight(), file + " height");
			assertTrue(isPowerOfTwo(image.getWidth()) && isPowerOfTwo(image.getHeight()),
					"non power-of-two texture " + file);
			int nonTransparent = 0;
			for (int y = 0; y < image.getHeight(); y++) {
				for (int x = 0; x < image.getWidth(); x++) {
					if (((image.getRGB(x, y) >>> 24) & 0xFF) > 8) {
						nonTransparent++;
					}
				}
			}
			assertTrue(nonTransparent > (image.getWidth() * image.getHeight()) / 20,
					"texture is effectively empty: " + file);
		}
	}

	@Test
	void glowTextureIsPureWhiteRadialWithTransparentBorders() throws Exception {
		BufferedImage glow = ImageIO.read(VFX.resolve("glow.png").toFile());
		assertNotNull(glow);
		assertEquals(64, glow.getWidth());
		assertEquals(64, glow.getHeight());
		assertTrue(glow.getColorModel().hasAlpha(), "glow.png must be RGBA");
		for (int y = 0; y < 64; y++) {
			for (int x = 0; x < 64; x++) {
				int argb = glow.getRGB(x, y);
				assertEquals(0xFFFFFF, argb & 0xFFFFFF,
						"every glow.png pixel must keep pure white RGB at " + x + "," + y);
				double r = Math.hypot(x - 31.5, y - 31.5) / 31.0;
				int alpha = (argb >>> 24) & 0xFF;
				if (r >= 0.98) {
					assertEquals(0, alpha,
							"border/outer glow.png pixel must be fully transparent at " + x + "," + y);
				} else if (!((x == 31 || x == 32) && (y == 31 || y == 32))) {
					int expected = (int) Math.round(
							255.0 * Math.pow(Math.max(0.0, Math.min(1.0, 1.0 - r)), 2.2));
					assertEquals(expected, alpha, 1,
							"radial alpha falloff at " + x + "," + y);
				}
			}
		}
		assertEquals(0xFFFFFFFF, glow.getRGB(31, 31));
		assertEquals(0xFFFFFFFF, glow.getRGB(32, 32));
		assertEquals(0x00FFFFFF, glow.getRGB(0, 0));
	}

	@Test
	void glyphAtlasHasEightNonEmptyEffectCells() throws Exception {
		BufferedImage atlas = ImageIO.read(VFX.resolve("glyph_atlas.png").toFile());
		assertNotNull(atlas);
		int cellW = atlas.getWidth() / 4;
		int cellH = atlas.getHeight() / 2;
		assertEquals(64, cellW);
		assertEquals(64, cellH);
		for (int cell = 0; cell < 8; cell++) {
			int ox = (cell % 4) * cellW;
			int oy = (cell / 4) * cellH;
			int lit = 0;
			for (int y = 0; y < cellH; y++) {
				for (int x = 0; x < cellW; x++) {
					if (((atlas.getRGB(ox + x, oy + y) >>> 24) & 0xFF) > 32) {
						lit++;
					}
				}
			}
			assertTrue(lit > 40, "empty glyph atlas cell " + cell);
		}
	}

	@Test
	void deterministicGeneratorScriptIsCheckedIn() {
		Path script = Path.of("scripts/generate-vfx-assets.py");
		assertTrue(Files.exists(script), "missing deterministic VFX generation script");
		try {
			String source = Files.readString(script);
			assertTrue(source.contains("def make_rune_ring"));
			assertTrue(source.contains("def make_glyph_atlas"));
			assertTrue(source.contains("write_png"));
			assertTrue(!source.contains("http://") && !source.contains("https://"),
					"VFX generator must not use external network assets");
		} catch (Exception exception) {
			throw new AssertionError(exception);
		}
	}

	private static boolean isPowerOfTwo(int value) {
		return value > 0 && (value & (value - 1)) == 0;
	}
}
