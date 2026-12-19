package dev.voicesorcery.registry;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.spell.FlickProjectile;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;

public final class ModEntities {
	public static final ResourceKey<EntityType<?>> FLICK_PROJECTILE_KEY = ResourceKey.create(Registries.ENTITY_TYPE,
			VoiceSorcery.id("flick_projectile"));

	public static final EntityType<FlickProjectile> FLICK_PROJECTILE = Registry.register(
			BuiltInRegistries.ENTITY_TYPE,
			FLICK_PROJECTILE_KEY,
			EntityType.Builder.<FlickProjectile>of(FlickProjectile::new, MobCategory.MISC)
					.sized(0.25f, 0.25f)
					.clientTrackingRange(4)
					.updateInterval(1)
					.fireImmune()
					.noSave()
					.build(FLICK_PROJECTILE_KEY));

	private ModEntities() {
	}

	public static void init() {
		// Class initialization performs the registration above.
	}
}
