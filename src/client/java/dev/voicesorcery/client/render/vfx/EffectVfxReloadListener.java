package dev.voicesorcery.client.render.vfx;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Thin Fabric resource-reload hook: collects
 * {@code assets/voicesorcery/spell_vfx/effects/*.json} from the active client
 * resource packs and hands the raw JSON text to {@link EffectVfxRegistry}.
 */
public final class EffectVfxReloadListener implements ResourceManagerReloadListener {
	private static final Logger LOGGER = LoggerFactory.getLogger("voicesorcery-vfx");
	private static final String EFFECTS_PATH = "spell_vfx/effects";

	@Override
	public void onResourceManagerReload(ResourceManager manager) {
		// Offscreen bloom targets and generated GeckoLib tint textures are
		// recreated lazily on the next frame.
		SpellBloomRenderer.close();
		GeckoEffectTextureCache.clear();
		if (manager == null) {
			EffectVfxRegistry.reload(Map.of());
			return;
		}
		Map<String, String> files = new LinkedHashMap<>();
		try {
			Map<Identifier, Resource> resources = manager.listResources(EFFECTS_PATH,
					id -> id.getPath().endsWith(".json"));
			for (Map.Entry<Identifier, Resource> entry : resources.entrySet()) {
				Identifier id = entry.getKey();
				Resource resource = entry.getValue();
				if (id == null || resource == null) {
					continue;
				}
				String path = id.getPath();
				int slash = path.lastIndexOf('/');
				String key = slash >= 0 ? path.substring(slash + 1) : path;
				try (InputStream input = resource.open()) {
					files.put(key, new String(input.readAllBytes(), StandardCharsets.UTF_8));
				} catch (Exception exception) {
					LOGGER.warn("Could not read Effect VFX profile '{}': {}", id, exception.toString());
				}
			}
		} catch (RuntimeException exception) {
			LOGGER.warn("Could not enumerate Effect VFX profiles: {}", exception.toString());
		}
		EffectVfxRegistry.reload(files);
		EffectRampLutManager.onEffectsReloaded();
	}
}
