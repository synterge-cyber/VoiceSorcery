package dev.voicesorcery.spell;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/** Base class for server-authoritative spell projectiles. */
public abstract class SpellProjectile extends Projectile {
	protected SpellProjectile(EntityType<? extends SpellProjectile> type, Level level) {
		super(type, level);
	}

	@Nullable
	protected ServerPlayer resolveServerCaster() {
		Entity owner = getOwner();
		if (owner instanceof ServerPlayer player && player.isAlive() && !player.isRemoved() && !player.isSpectator()) {
			return player;
		}
		return null;
	}
}
