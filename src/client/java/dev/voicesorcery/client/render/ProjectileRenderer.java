package dev.voicesorcery.client.render;

import dev.voicesorcery.spell.FlickProjectile;

import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.ThrownItemRenderer;

/**
 * Flick projectile entity renderer. The entity keeps its custom
 * {@code voicesorcery:flick_projectile} item sprite; the effect-driven 3D orb,
 * wake and impact burst are rendered by ActiveSpellVfxManager.
 */
public final class ProjectileRenderer extends ThrownItemRenderer<FlickProjectile> {
	public ProjectileRenderer(EntityRendererProvider.Context context) {
		super(context);
	}
}
