package dev.voicesorcery.spell;

import java.util.Objects;
import java.util.UUID;

import dev.voicesorcery.balance.BalanceDefaults;
import dev.voicesorcery.balance.SpellPower;
import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Everything a Form or Effect needs at the moment it resolves. {@code power}
 * is resolved once at cast start and carried unchanged (Split children carry
 * their already-scaled copy). {@code hits} is the optional per-cast hit guard;
 * existing constructors create a fresh one so old callers keep working.
 */
public record SpellContext(
		ServerLevel level,
		ServerPlayer caster,
		Blueprint blueprint,
		BalanceDefaults balance,
		ServerConfig config,
		Vec3 origin,
		Vec3 direction,
		SpellPower power,
		@Nullable UUID pageId,
		@Nullable UUID castId,
		CastHits hits
) {
	public SpellContext {
		Objects.requireNonNull(level, "level");
		Objects.requireNonNull(caster, "caster");
		Objects.requireNonNull(blueprint, "blueprint");
		Objects.requireNonNull(balance, "balance");
		Objects.requireNonNull(config, "config");
		Objects.requireNonNull(origin, "origin");
		Objects.requireNonNull(direction, "direction");
		Objects.requireNonNull(power, "power");
		if (hits == null) {
			hits = new CastHits();
		}
	}

	/** Compatibility constructor for callers without cast/trial attribution. */
	public SpellContext(
			ServerLevel level,
			ServerPlayer caster,
			Blueprint blueprint,
			BalanceDefaults balance,
			ServerConfig config,
			Vec3 origin,
			Vec3 direction,
			SpellPower power
	) {
		this(level, caster, blueprint, balance, config, origin, direction, power, null, null, new CastHits());
	}

	/** Compatibility constructor for callers with cast/trial attribution and a fresh guard. */
	public SpellContext(
			ServerLevel level,
			ServerPlayer caster,
			Blueprint blueprint,
			BalanceDefaults balance,
			ServerConfig config,
			Vec3 origin,
			Vec3 direction,
			SpellPower power,
			@Nullable UUID pageId,
			@Nullable UUID castId
	) {
		this(level, caster, blueprint, balance, config, origin, direction, power, pageId, castId, new CastHits());
	}

	public Identifier effectId() {
		return blueprint.effect();
	}

	public boolean isCantrip() {
		return blueprint.isCantrip();
	}

	public boolean hasModifier(Identifier modifierId) {
		return blueprint.modifiers().contains(modifierId);
	}

	public boolean hasSplit() {
		return hasModifier(WordRegistry.SPLIT);
	}

	public SpellContext withOriginAndDirection(Vec3 newOrigin, Vec3 newDirection) {
		return new SpellContext(level, caster, blueprint, balance, config, newOrigin, newDirection, power,
				pageId, castId, hits);
	}

	public SpellContext withPower(SpellPower newPower) {
		return new SpellContext(level, caster, blueprint, balance, config, origin, direction, newPower,
				pageId, castId, hits);
	}
}
