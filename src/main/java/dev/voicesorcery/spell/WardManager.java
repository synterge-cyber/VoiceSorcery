package dev.voicesorcery.spell;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.balance.SpellPower;
import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.spell.modifiers.ChainModifier;
import dev.voicesorcery.spell.modifiers.DetonateModifier;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/**
 * Active Ward shields. A Ward grants config-driven absorption HP (default 4)
 * for config-driven duration (default 100 ticks), both scaled by the cast's
 * stored control power; when a melee attacker hits the caster, the Ward
 * applies the page's Effect through {@link EffectApplier} (respecting
 * target/PvP rules) with that stored power and ends.
 */
public final class WardManager {
	/** Existing config ceiling for a scaled Ward duration. */
	public static final int MAX_WARD_DURATION_TICKS = 1200;

	private record Ward(Blueprint blueprint, SpellPower power, long endGameTick, UUID pageId, UUID castId) {
	}

	private final Map<UUID, Ward> active = new HashMap<>();

	public void activate(SpellContext context) {
		ServerPlayer caster = context.caster();
		ServerConfig config = context.config();
		SpellPower power = context.power();
		int duration = scaledDurationTicks(config.spells.wardDurationTicks, power.control());
		double absorption = scaledAbsorption(config.spells.wardAbsorptionHp, power.control());
		long now = context.level().getGameTime();
		active.put(caster.getUUID(), new Ward(
				context.blueprint().canonical(), power, now + duration, context.pageId(), context.castId()));
		// Vanilla Absorption grants 4 HP of capacity per amplifier level and
		// clamps setAbsorptionAmount to that capacity. Pick the smallest
		// amplifier that can hold the scaled Ward amount; keep the effect
		// flags unchanged.
		int amplifier = (int) Math.max(0L, (long) Math.ceil(Math.max(0.0, absorption) / 4.0) - 1L);
		caster.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, duration, amplifier, false, false, true));
		caster.setAbsorptionAmount((float) absorption);
		SpellFeedback.send(context.level(), caster.position(), "ward", context.effectId());
	}

	/** Scaled Ward duration in ticks, clamped to the existing 1200-tick ceiling. */
	public static int scaledDurationTicks(int baseTicks, double control) {
		long scaled = Math.round(Math.max(0, baseTicks) * control);
		return (int) Math.max(1L, Math.min(MAX_WARD_DURATION_TICKS, scaled));
	}

	/** Scaled Ward absorption HP. */
	public static double scaledAbsorption(double baseAbsorptionHp, double control) {
		return baseAbsorptionHp * control;
	}

	public boolean isActive(UUID playerId, long now) {
		Ward ward = active.get(playerId);
		if (ward == null) {
			return false;
		}
		if (now > ward.endGameTick()) {
			active.remove(playerId);
			return false;
		}
		return true;
	}

	/** Called from the server damage event after damage is applied. */
	public boolean tryTrigger(ServerPlayer caster, DamageSource source) {
		Ward ward = active.get(caster.getUUID());
		if (ward == null) {
			return false;
		}
		long now = caster.level().getGameTime();
		if (now > ward.endGameTick()) {
			active.remove(caster.getUUID());
			return false;
		}
		Entity direct = source.getDirectEntity();
		if (!(direct instanceof LivingEntity attacker) || attacker == caster) {
			return false;
		}
		if (!attacker.isAlive() || attacker.isSpectator()) {
			return false;
		}
		ServerConfig config = VoiceSorcery.serverConfig();
		if (!SpellTargeting.isEligible(caster, attacker, config)) {
			return false;
		}
		if (ward.blueprint().effect() == null) {
			endWard(caster);
			return false;
		}
		SpellContext context = new SpellContext(
				caster.level(),
				caster,
				ward.blueprint(),
				config.toBalanceDefaults(),
				config,
				caster.getEyePosition(),
				attacker.getEyePosition().subtract(caster.getEyePosition()),
				ward.power(),
				ward.pageId(),
				ward.castId()
		);
		context.hits().reserve(attacker.getUUID());
		boolean applied = EffectApplier.applyTo(context, attacker, true);
		if (applied) {
			dev.voicesorcery.progression.TrialService.recordEvent(
					caster, ward.pageId(), dev.voicesorcery.progression.TrialDefinition.WARD_BLOCK);
			SpellFeedback.send(caster.level(), caster.position(), "ward_block", ward.blueprint().effect());
			if (dev.voicesorcery.word.WordRegistry.QUAKE.equals(ward.blueprint().effect())) {
				Vec3 pulseDirection = attacker.getEyePosition().subtract(caster.getEyePosition());
				if (pulseDirection.lengthSqr() < 1.0E-8) {
					pulseDirection = caster.getLookAngle();
				}
				EffectApplier.triggerQuakePulse(
						context,
						EffectApplier.bodyCenter(attacker),
						pulseDirection);
			} else {
				// Ward bursts only when Detonate (or Quake, handled above) is present;
				// old size-radius Ward pages stay single-target.
				DetonateModifier.applyImpactBurst(context, EffectApplier.bodyCenter(attacker), attacker, false);
			}
			ChainModifier.apply(context, attacker);
			endWard(caster);
		}
		return applied;
	}

	public void endWard(ServerPlayer caster) {
		active.remove(caster.getUUID());
		caster.removeEffect(MobEffects.ABSORPTION);
		caster.setAbsorptionAmount(0.0f);
	}

	public void onDeath(ServerPlayer caster) {
		active.remove(caster.getUUID());
	}

	public void tick(long now) {
		active.entrySet().removeIf(entry -> now > entry.getValue().endGameTick());
	}

	public void clear() {
		active.clear();
	}

	public int activeCount() {
		return active.size();
	}
}
