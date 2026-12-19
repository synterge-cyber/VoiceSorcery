package dev.voicesorcery.spell;

import java.util.Objects;
import java.util.Optional;

import dev.voicesorcery.config.ServerConfig;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.scores.PlayerTeam;

/**
 * Single place that decides whether an Effect may land on a target and what
 * PvP multipliers apply. Spectators, dead entities, the caster, same-team
 * targets (when friendly fire is off), and players when PvP is disabled are
 * rejected here before any Effect implementation runs.
 */
public final class SpellTargeting {
	public record Scaling(double damageScale, double controlScale) {
	}

	private SpellTargeting() {
	}

	public static Optional<Scaling> resolve(SpellContext context, LivingEntity target) {
		return resolve(context.caster(), target, context.config());
	}

	public static Optional<Scaling> resolve(ServerPlayer caster, LivingEntity target, ServerConfig config) {
		Objects.requireNonNull(config, "config");
		if (target == null || target == caster || target.isRemoved() || !target.isAlive() || target.isSpectator()) {
			return Optional.empty();
		}
		if (target instanceof ServerPlayer targetPlayer && targetPlayer.isSpectator()) {
			return Optional.empty();
		}
		ServerConfig.Pvp pvp = config.pvp;
		if (!pvp.friendlyFire && isSameTeam(caster, target)) {
			return Optional.empty();
		}
		if (target instanceof Player) {
			if (!pvp.enabled) {
				return Optional.empty();
			}
			return Optional.of(new Scaling(pvp.damageScale, pvp.controlScale));
		}
		return Optional.of(new Scaling(1.0, 1.0));
	}

	public static boolean isEligible(SpellContext context, LivingEntity target) {
		return resolve(context, target).isPresent();
	}

	public static boolean isEligible(ServerPlayer caster, LivingEntity target, ServerConfig config) {
		return resolve(caster, target, config).isPresent();
	}

	private static boolean isSameTeam(ServerPlayer caster, LivingEntity target) {
		PlayerTeam casterTeam = caster.getTeam();
		if (casterTeam == null) {
			return false;
		}
		PlayerTeam targetTeam = target.getTeam();
		return casterTeam == targetTeam;
	}
}
