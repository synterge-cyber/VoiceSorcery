package dev.voicesorcery.client.render.vfx;

import net.minecraft.resources.Identifier;

import software.bernie.geckolib.model.GeoModel;
import software.bernie.geckolib.renderer.base.GeoRenderState;

/**
 * GeckoLib 5.4.7 model backed by the Phase 3 neutral-grayscale assets. GeckoLib
 * loads baked models/animations from {@code geckolib/models/**} and
 * {@code geckolib/animations/**} packed with a stripped resource key, so both
 * model and animation resources resolve to
 * {@code voicesorcery:spells/<modelId>}. The base texture is replaced at render
 * time by the Effect-remapped DynamicTexture from {@link GeckoEffectTextureCache}.
 */
public final class SpellGeckoModel extends GeoModel<SpellGeckoAnimatable> {
	private final String modelId;
	private final Identifier resourceKey;
	private final Identifier fallbackTexture;

	public SpellGeckoModel(String modelId) {
		String safe = modelId == null ? "" : modelId.trim().toLowerCase(java.util.Locale.ROOT);
		this.modelId = safe.isBlank() ? "unknown" : safe;
		this.resourceKey = Identifier.fromNamespaceAndPath("voicesorcery", "spells/" + this.modelId);
		this.fallbackTexture = GeckoEffectTextureCache.sourceTexture(this.modelId);
	}

	public String modelId() {
		return modelId;
	}

	@Override
	public Identifier getModelResource(GeoRenderState renderState) {
		return resourceKey;
	}

	@Override
	public Identifier getTextureResource(GeoRenderState renderState) {
		if (renderState == null || !renderState.hasGeckolibData(SpellGeckoRenderer.RENDER_DATA)) {
			return fallbackTexture;
		}
		SpellGeckoRenderData data = renderState.getGeckolibData(SpellGeckoRenderer.RENDER_DATA);
		if (data == null) {
			return fallbackTexture;
		}
		return GeckoEffectTextureCache.baseTexture(data.modelId(), data.profile());
	}

	@Override
	public Identifier getAnimationResource(SpellGeckoAnimatable animatable) {
		return resourceKey;
	}
}
