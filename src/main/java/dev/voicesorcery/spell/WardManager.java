package dev.voicesorcery.spell;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.balance.SpellPower;
import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.network.FormVisualS2C;
import dev.voicesorcery.spell.modifiers.ChainModifier;
import dev.voicesorcery.spell.modifiers.DetonateModifier;
import dev.voicesorcery.spell.plan.ResolvedCastPlan;
import dev.voicesorcery.spell.plan.ResolvedOperation;

import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Active Ward shields. A Ward grants config-driven absorption HP (default 4)
 * for config-driven duration (default 100 ticks), both scaled by the cast's
 * stored control power; when a melee attacker hits the caster, the Ward
 * applies the page's Effect through {@link EffectApplier} (respecting
 * target/PvP rules) with that stored power and ends.
 *
 * <p>Cosmetic FormVisualEvents START/PULSE/IMPACT/END are emitted alongside
 * the existing feedback/audio paths; they never affect gameplay outcomes.
 */
public final class WardManager {
	/** Existing config ceiling for a scaled Ward duration. */
	public static final int MAX_WARD_DURATION_TICKS = 1200;
	public static final int WARD_PULSE_INTERVAL_TICKS = 20;
	public static final double DEFAULT_VISUAL_EXTENT = 2.0;

	private record Ward(Blueprint blueprint, SpellPower power, long endGameTick, UUID pageId, UUID castId,
			long visualId, double visualExtent, int visualWeight, double visualMagnitude,
			Vec3 direction, Vec3 lastCenter, long nextPulseTick, int casterEntityId) {
		Ward withPulse(long nextPulse, Vec3 center, Vec3 nextDirection) {
			return new Ward(blueprint, power, endGameTick, pageId, castId, visualId, visualExtent,
					visualWeight, visualMagnitude, nextDirection, center, nextPulse, casterEntityId);
		}

		Ward withNextPulse(long nextPulse) {
			return new Ward(blueprint, power, endGameTick, pageId, castId, visualId, visualExtent,
					visualWeight, visualMagnitude, direction, lastCenter, nextPulse, casterEntityId);
		}
	}

	private final Map<UUID, Ward> active = new HashMap<>();

	public void activate(SpellContext context) {
		ServerPlayer caster = context.caster();
		ServerConfig config = context.config();
		SpellPower power = context.power();
		int duration = scaledDurationTicks(config.spells.wardDurationTicks, power.control());
		double absorption = scaledAbsorption(config.spells.wardAbsorptionHp, power.control());
		long now = context.level().getGameTime();
		ResolvedCastPlan plan = context.resolvedPlan();
		ResolvedOperation operation = context.resolvedOperation();
		double visualExtent = resolveVisualExtent(operation, plan);
		int visualWeight = context.resolvedWeight();
		double visualMagnitude = context.resolvedVisualMagnitude();
		Identifier visualEffect = context.effectId() != null ? context.effectId()
				: (operation == null ? null : operation.effect());
		Identifier visualMutation = context.blueprint().mutation() != null
				? context.blueprint().mutation()
				: (operation == null ? null : operation.mutation());
		Vec3 direction = normalizedDirection(context.direction(), caster.getLookAngle());
		Vec3 center = caster.position();
		long visualId = FormVisualEvents.nextVisualId();
		Ward ward = new Ward(context.blueprint().canonical(), power, now + duration,
				context.pageId(), context.castId(), visualId, visualExtent, visualWeight,
				visualMagnitude, direction, center, now + WARD_PULSE_INTERVAL_TICKS,
				caster.getId());
		active.put(caster.getUUID(), ward);
		// Vanilla Absorption grants 4 HP of capacity per amplifier level and
		// clamps setAbsorptionAmount to that capacity. Pick the smallest
		// amplifier that can hold the scaled Ward amount; keep the effect
		// flags unchanged.
		int amplifier = (int) Math.max(0L, (long) Math.ceil(Math.max(0.0, absorption) / 4.0) - 1L);
		caster.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, duration, amplifier, false, false, true));
		caster.setAbsorptionAmount((float) absorption);
		SpellFeedback.send(context.level(), center, "ward", context.effectId());
		ServerLevel level = context.level();
		Vec3 emitCenter = center;
		Vec3 emitDirection = direction;
		double emitExtent = visualExtent;
		int emitDuration = duration;
		int emitWeight = visualWeight;
		double emitMagnitude = visualMagnitude;
		Identifier emitEffect = visualEffect;
		Identifier emitMutation = visualMutation;
		int emitCasterId = caster.getId();
		FormVisualEvents.sendNearby(level, emitCenter, () -> FormVisualEvents.wardStart(
				visualId, emitEffect, emitMutation, emitCenter, emitDirection, emitExtent,
				emitDuration, emitWeight, emitMagnitude, emitCasterId), emitExtent);
	}

	/** Resolved Ward visual extent, falling back to the canonical 2-block barrier. */
	public static double resolveVisualExtent(@Nullable ResolvedOperation operation,
			@Nullable ResolvedCastPlan plan) {
		double radius = operation == null ? 0.0 : operation.radius();
		if ((!Double.isFinite(radius) || radius <= 0.0) && plan != null) {
			radius = plan.effectiveRadius();
		}
		if (!Double.isFinite(radius) || radius <= 0.0) {
			return DEFAULT_VISUAL_EXTENT;
		}
		return Math.max(0.1, Math.min(FormVisualS2C.MAX_RADIUS, radius));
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
			if (caster.level() instanceof ServerLevel level) {
				Vec3 impactDirection = normalizedDirection(
						attacker.position().subtract(caster.position()), ward.direction());
				Vec3 center = caster.position();
				Ward current = ward;
				double extent = current.visualExtent();
				Identifier effect = current.blueprint().effect();
				Identifier mutation = current.blueprint().mutation();
				int impactCasterId = caster.getId();
				FormVisualEvents.sendNearby(level, center, () -> FormVisualEvents.wardImpact(
						current.visualId(), effect, mutation, center, impactDirection, extent,
						0, current.visualWeight(), current.visualMagnitude(), impactCasterId), extent);
				Ward updated = current.withPulse(current.nextPulseTick(), center, impactDirection);
				active.put(caster.getUUID(), updated);
			}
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
		Ward ward = active.remove(caster.getUUID());
		if (ward != null && caster.level() instanceof ServerLevel level) {
			emitEnd(level, caster.position(), ward);
		}
		caster.removeEffect(MobEffects.ABSORPTION);
		caster.setAbsorptionAmount(0.0f);
	}

	public void onDeath(ServerPlayer caster) {
		Ward ward = active.remove(caster.getUUID());
		if (ward != null && caster.level() instanceof ServerLevel level) {
			emitEnd(level, caster.position(), ward);
		}
	}

	public void tick(long now) {
		tick(null, now);
	}

	/**
	 * Server tick: emits cosmetic Ward PULSE position/shield heartbeats while a
	 * caster is online and END when a ward naturally expires. Gameplay state is
	 * unchanged (natural expiry still leaves the timed Absorption effect alone).
	 */
	public void tick(@Nullable MinecraftServer server, long now) {
		Iterator<Map.Entry<UUID, Ward>> iterator = active.entrySet().iterator();
		while (iterator.hasNext()) {
			Map.Entry<UUID, Ward> entry = iterator.next();
			Ward ward = entry.getValue();
			if (now > ward.endGameTick()) {
				if (server != null) {
					ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
					if (player != null && !player.isRemoved()
							&& player.level() instanceof ServerLevel level) {
						emitEnd(level, player.position(), ward);
					}
				}
				iterator.remove();
				continue;
			}
			if (server == null || now < ward.nextPulseTick()) {
				continue;
			}
			ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
			if (player == null || player.isRemoved() || !(player.level() instanceof ServerLevel level)) {
				entry.setValue(ward.withNextPulse(now + WARD_PULSE_INTERVAL_TICKS));
				continue;
			}
			Vec3 center = player.position();
			Vec3 direction = normalizedDirection(player.getLookAngle(), ward.direction());
			Ward updated = ward.withPulse(now + WARD_PULSE_INTERVAL_TICKS, center, direction);
			entry.setValue(updated);
			Vec3 emitCenter = center;
			Vec3 emitDirection = direction;
			Ward current = updated;
			double extent = current.visualExtent();
			Identifier effect = current.blueprint().effect();
			Identifier mutation = current.blueprint().mutation();
			int pulseCasterId = player.getId();
			FormVisualEvents.sendNearby(level, emitCenter, () -> FormVisualEvents.wardPulse(
					current.visualId(), effect, mutation, emitCenter, emitDirection, extent,
					WARD_PULSE_INTERVAL_TICKS, current.visualWeight(), current.visualMagnitude(),
					pulseCasterId), extent);
		}
	}

	private static void emitEnd(ServerLevel level, Vec3 center, Ward ward) {
		if (level == null || center == null || ward == null) {
			return;
		}
		double extent = ward.visualExtent();
		Identifier effect = ward.blueprint().effect();
		Identifier mutation = ward.blueprint().mutation();
		FormVisualEvents.sendNearby(level, center, () -> FormVisualEvents.wardEnd(
				ward.visualId(), effect, mutation, center, ward.direction(), extent,
				ward.visualWeight(), ward.visualMagnitude(), ward.casterEntityId()), extent);
	}

	private static Vec3 normalizedDirection(@Nullable Vec3 preferred, @Nullable Vec3 fallback) {
		Vec3 candidate = preferred;
		if (candidate == null || !Double.isFinite(candidate.x) || !Double.isFinite(candidate.y)
				|| !Double.isFinite(candidate.z) || candidate.lengthSqr() < 1.0E-8) {
			candidate = fallback;
		}
		if (candidate == null || !Double.isFinite(candidate.x) || !Double.isFinite(candidate.y)
				|| !Double.isFinite(candidate.z) || candidate.lengthSqr() < 1.0E-8) {
			return new Vec3(0.0, 0.0, 1.0);
		}
		return candidate.normalize();
	}

	public void clear() {
		active.clear();
	}

	public int activeCount() {
		return active.size();
	}
}
