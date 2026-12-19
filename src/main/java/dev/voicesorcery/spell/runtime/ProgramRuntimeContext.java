package dev.voicesorcery.spell.runtime;

import dev.voicesorcery.balance.BalanceDefaults;
import dev.voicesorcery.balance.SpellPower;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.spell.CastHits;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Immutable per-invocation runtime context carrying step hit scope and event payload. */
public record ProgramRuntimeContext(
		ServerLevel level,
		ServerPlayer caster,
		CastInstance instance,
		ServerConfig config,
		BalanceDefaults balance,
		Vec3 origin,
		Vec3 direction,
		SpellPower power,
		CastHits hits,
		int depth,
		@Nullable LivingEntity eventTarget,
		@Nullable PersistentEmitter anchor
) {
	public ProgramRuntimeContext withHits(CastHits newHits) {
		return new ProgramRuntimeContext(level, caster, instance, config, balance, origin, direction, power,
				newHits, depth, eventTarget, anchor);
	}

	public ProgramRuntimeContext withPower(SpellPower newPower) {
		return new ProgramRuntimeContext(level, caster, instance, config, balance, origin, direction, newPower,
				hits, depth, eventTarget, anchor);
	}

	public ProgramRuntimeContext withOriginDirection(Vec3 newOrigin, Vec3 newDirection) {
		return new ProgramRuntimeContext(level, caster, instance, config, balance, newOrigin, newDirection, power,
				hits, depth, eventTarget, anchor);
	}

	public ProgramRuntimeContext withEventTarget(@Nullable LivingEntity target) {
		return new ProgramRuntimeContext(level, caster, instance, config, balance, origin, direction, power,
				hits, depth, target, anchor);
	}

	public ProgramRuntimeContext withAnchor(@Nullable PersistentEmitter newAnchor) {
		return new ProgramRuntimeContext(level, caster, instance, config, balance, origin, direction, power,
				hits, depth, eventTarget, newAnchor);
	}

	public ProgramRuntimeContext withDepth(int newDepth) {
		return new ProgramRuntimeContext(level, caster, instance, config, balance, origin, direction, power,
				hits, newDepth, eventTarget, anchor);
	}
}
