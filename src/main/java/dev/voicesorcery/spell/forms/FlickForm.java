package dev.voicesorcery.spell.forms;

import dev.voicesorcery.spell.FlickProjectile;
import dev.voicesorcery.spell.SpellContext;
import dev.voicesorcery.spell.SpellFeedback;

import net.minecraft.world.phys.Vec3;

/** Flick Form: launches one server-authoritative projectile along the caster's look. */
public final class FlickForm {
	public void cast(SpellContext context) {
		Vec3 look = context.caster().getLookAngle();
		if (look.lengthSqr() < 1.0E-8) {
			look = new Vec3(0.0, 0.0, 1.0);
		}
		look = look.normalize();
		Vec3 spawnPosition = context.caster().getEyePosition().add(look.scale(0.6));
		Vec3 velocity = look.scale(context.config().spells.flickSpeed);
		FlickProjectile projectile = FlickProjectile.spawnWithHook(
				context.level(),
				context.caster(),
				context.blueprint().canonical(),
				context.power(),
				true,
				context.config().spells.flickLifetimeTicks,
				spawnPosition,
				velocity,
				context.pageId(),
				context.castId(),
				null,
				context.shoutRadiusMultiplier(),
				context.shoutKnockbackMultiplier()
		);
		if (projectile != null) {
			SpellFeedback.send(context.level(), spawnPosition, "flick_cast", context.effectId());
		}
	}
}
