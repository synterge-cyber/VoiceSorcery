package dev.voicesorcery.spell.damage;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.registry.ModDamageTypes;
import dev.voicesorcery.spell.SpellContext;
import dev.voicesorcery.spell.SpellFeedback;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/**
 * Shared server-side spell damage path. Centralises datapack damage-type
 * resolution, immunity/resistance classification, and bounded combat feedback
 * so every Effect behaves consistently against fire-immune, armored, and
 * Resistance targets.
 */
public final class DamageService {
	public enum DamageOutcome {
		APPLIED,
		RESISTED,
		IMMUNE,
		IGNORED
	}

	public static final String ACTION_BAR_IMMUNE = "voicesorcery.combat.immune";
	public static final String ACTION_BAR_RESISTED = "voicesorcery.combat.resisted";
	public static final String CUE_IMMUNE = "damage_immune";
	public static final String CUE_RESISTED = "damage_resisted";

	private DamageService() {
	}

	/**
	 * Pure immunity rule: a target is immune when the vanilla invulnerability
	 * check rejects the source, or when it is fire-immune and the source is in
	 * {@code minecraft:is_fire}.
	 */
	public static boolean isImmune(boolean invulnerableToSource, boolean targetFireImmune, boolean sourceIsFire) {
		return invulnerableToSource || (targetFireImmune && sourceIsFire);
	}

	/**
	 * Pure mitigation rule: armor resists unless the source bypasses armor;
	 * Resistance resists unless the source bypasses resistance/effects.
	 */
	public static boolean isResisted(
			boolean targetHasArmor,
			boolean sourceBypassesArmor,
			boolean targetHasResistance,
			boolean sourceBypassesResistance
	) {
		return (targetHasArmor && !sourceBypassesArmor)
				|| (targetHasResistance && !sourceBypassesResistance);
	}

	public static DamageOutcome apply(
			SpellContext context,
			LivingEntity target,
			ResourceKey<DamageType> type,
			double amount
	) {
		if (context == null || target == null || type == null
				|| !Double.isFinite(amount) || amount <= 0.0) {
			return DamageOutcome.IGNORED;
		}
		ServerLevel level = context.level();
		ServerPlayer caster = context.caster();
		if (target == caster
				|| target.isRemoved()
				|| !target.isAlive()
				|| target.isSpectator()
				|| (target instanceof ServerPlayer targetPlayer && targetPlayer.isSpectator())) {
			return DamageOutcome.IGNORED;
		}
		DamageSource source;
		try {
			source = ModDamageTypes.source(level, type, caster);
		} catch (RuntimeException exception) {
			VoiceSorcery.LOGGER.warn("Could not resolve damage type {}: {}", type.identifier(), exception.toString());
			return DamageOutcome.IGNORED;
		}
		boolean invulnerable = target.isInvulnerableTo(level, source);
		if (isImmune(invulnerable, target.fireImmune(), source.is(DamageTypeTags.IS_FIRE))) {
			emitFeedback(context, target, DamageOutcome.IMMUNE);
			return DamageOutcome.IMMUNE;
		}
		boolean resisted = isResisted(
				target.getArmorValue() > 0,
				source.is(DamageTypeTags.BYPASSES_ARMOR),
				target.hasEffect(MobEffects.RESISTANCE),
				source.is(DamageTypeTags.BYPASSES_RESISTANCE) || source.is(DamageTypeTags.BYPASSES_EFFECTS));
		if (context.hits() != null && context.hits().bypassesDamageCooldown()) {
			// Scheduled Skyfall impacts are independent deliveries; an earlier
			// impact's vanilla hurt cooldown must not suppress a later landing.
			target.invulnerableTime = 0;
		}
		boolean landed = target.hurtServer(level, source, (float) amount);
		if (!landed) {
			// Invulnerability-frame rejects are not immunity or resistance; never
			// emit feedback for a hit that simply did not tick.
			return DamageOutcome.IGNORED;
		}
		if (resisted) {
			emitFeedback(context, target, DamageOutcome.RESISTED);
			return DamageOutcome.RESISTED;
		}
		return DamageOutcome.APPLIED;
	}

	private static void emitFeedback(SpellContext context, LivingEntity target, DamageOutcome outcome) {
		if (context == null || target == null || outcome == null) {
			return;
		}
		String key = outcome == DamageOutcome.IMMUNE ? ACTION_BAR_IMMUNE : ACTION_BAR_RESISTED;
		String cue = outcome == DamageOutcome.IMMUNE ? CUE_IMMUNE : CUE_RESISTED;
		SpellFeedback.actionBar(context.caster(), key);
		Vec3 position = target.position().add(0.0, target.getBbHeight() * 0.5, 0.0);
		SpellFeedback.send(context.level(), position, cue, context.effectId());
	}

	/** Debug/self-test helper: resolves a damage source key without applying it. */
	public static ResourceKey<DamageType> typeKey(String path) {
		return net.minecraft.resources.ResourceKey.create(Registries.DAMAGE_TYPE, dev.voicesorcery.VoiceSorcery.id(path));
	}
}
