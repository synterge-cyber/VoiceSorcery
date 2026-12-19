package dev.voicesorcery.registry;

import dev.voicesorcery.VoiceSorcery;

import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/** Datapack damage types registered by this mod. */
public final class ModDamageTypes {
	public static final ResourceKey<DamageType> EMBER = ResourceKey.create(Registries.DAMAGE_TYPE,
			VoiceSorcery.id("ember"));
	public static final ResourceKey<DamageType> RIME = ResourceKey.create(Registries.DAMAGE_TYPE,
			VoiceSorcery.id("rime"));
	public static final ResourceKey<DamageType> SHOCK = ResourceKey.create(Registries.DAMAGE_TYPE,
			VoiceSorcery.id("shock"));
	public static final ResourceKey<DamageType> REND = ResourceKey.create(Registries.DAMAGE_TYPE,
			VoiceSorcery.id("rend"));
	public static final ResourceKey<DamageType> IMPACT = ResourceKey.create(Registries.DAMAGE_TYPE,
			VoiceSorcery.id("impact"));
	public static final ResourceKey<DamageType> QUAKE = ResourceKey.create(Registries.DAMAGE_TYPE,
			VoiceSorcery.id("quake"));

	private ModDamageTypes() {
	}

	public static void init() {
		// Registry entries come from data/voicesorcery/damage_type; nothing to do eagerly.
	}

	public static DamageSource source(ServerLevel level, ResourceKey<DamageType> type, @Nullable Entity causingEntity) {
		Holder<DamageType> holder = level.registryAccess()
				.lookupOrThrow(Registries.DAMAGE_TYPE)
				.getOrThrow(type);
		return new DamageSource(holder, causingEntity, causingEntity);
	}

	public static DamageSource ember(ServerLevel level, Entity causingEntity) {
		return source(level, EMBER, causingEntity);
	}

	public static DamageSource rime(ServerLevel level, @Nullable Entity causingEntity) {
		return source(level, RIME, causingEntity);
	}

	public static DamageSource shock(ServerLevel level, @Nullable Entity causingEntity) {
		return source(level, SHOCK, causingEntity);
	}

	public static DamageSource rend(ServerLevel level, @Nullable Entity causingEntity) {
		return source(level, REND, causingEntity);
	}

	public static DamageSource impact(ServerLevel level, @Nullable Entity causingEntity) {
		return source(level, IMPACT, causingEntity);
	}

	public static DamageSource quake(ServerLevel level, @Nullable Entity causingEntity) {
		return source(level, QUAKE, causingEntity);
	}
}
