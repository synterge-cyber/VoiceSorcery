package dev.voicesorcery.client.render.vfx;

import dev.voicesorcery.client.voice.ClientConfig.VfxDetail;

import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;

import software.bernie.geckolib.constant.DataTickets;
import software.bernie.geckolib.renderer.base.GeoRenderState;
import software.bernie.geckolib.renderer.base.GeoRenderer;
import software.bernie.geckolib.renderer.base.RenderPassInfo;
import software.bernie.geckolib.renderer.layer.GeoRenderLayer;

/**
 * Custom GeckoLib 5.4.7 render layer drawing the cached emissive highlight
 * texture at {@link LightTexture#FULL_BRIGHT}. Uses a true-additive emissive
 * pipeline for vanilla (captured by {@link SpellBloomRenderer} into the bloom
 * scene) and the Iris-compatible emissive vanilla pipeline when a shaderpack is
 * active, so bright runes/cores bloom while dark structural faces stay sharp.
 */
public final class SpellEmissiveGeoLayer extends
		GeoRenderLayer<SpellGeckoAnimatable, Object, GeoRenderState> {
	public SpellEmissiveGeoLayer(GeoRenderer<SpellGeckoAnimatable, Object, GeoRenderState> renderer) {
		super(renderer);
	}

	@Override
	public void submitRenderTask(RenderPassInfo<GeoRenderState> pass, SubmitNodeCollector collector) {
		if (pass == null || collector == null || !pass.willRender()) {
			return;
		}
		SpellGeckoRenderData data = pass.getOrDefaultGeckolibData(SpellGeckoRenderer.RENDER_DATA, null);
		if (data == null || data.detail() != VfxDetail.FULL) {
			return;
		}
		Identifier texture = GeckoEffectTextureCache.emissiveTexture(data.modelId(), data.profile());
		if (texture == null) {
			return;
		}
		RenderType renderType = SpellRenderPipelines.geckoEmissiveRenderType(texture, data.irisActive());
		if (renderType == null) {
			return;
		}
		int savedLight = pass.renderState().getPackedLight();
		pass.renderState().addGeckolibData(DataTickets.PACKED_LIGHT, LightTexture.FULL_BRIGHT);
		try {
			renderer.submitRenderTasks(pass, collector.order(1), renderType);
		} finally {
			pass.renderState().addGeckolibData(DataTickets.PACKED_LIGHT, savedLight);
		}
	}
}
