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
