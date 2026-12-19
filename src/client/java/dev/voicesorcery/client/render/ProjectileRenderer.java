package dev.voicesorcery.client.render;

import dev.voicesorcery.spell.FlickProjectile;

import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.ThrownItemRenderer;
import net.minecraft.client.renderer.entity.state.ThrownItemRenderState;

/**
 * Flick projectile renderer with a bound client-side particle trail. The
 * entity renders the custom {@code voicesorcery:flick_projectile} item sprite
 * and shows a bounded client-only trail while flying.
 */
public final class ProjectileRenderer extends ThrownItemRenderer<FlickProjectile> {
	public ProjectileRenderer(EntityRendererProvider.Context context) {
		super(context);
	}

	@Override
	public void extractRenderState(FlickProjectile entity, ThrownItemRenderState state, float tickDelta) {
		super.extractRenderState(entity, state, tickDelta);
		ParticleTrails.flickTrail(entity);
	}
}
