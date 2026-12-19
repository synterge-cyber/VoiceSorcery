package dev.voicesorcery.spell.effects;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.balance.SpellPower;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.registry.ModDamageTypes;
import dev.voicesorcery.spell.CastService;
import dev.voicesorcery.spell.SpellContext;
import dev.voicesorcery.spell.SpellTargeting;
import dev.voicesorcery.spell.damage.DamageService;
import dev.voicesorcery.spell.status.CombatStatusService;

import net.minecraft.world.entity.LivingEntity;

/**
 * Rend: physical impact damage (armor applies) plus a bounded stacking bleed
 * that bypasses armor and expires/cleans up through {@link CombatStatusService}.
 * Deep Cut strengthens and extends bleed; Sunder applies a transient,
 * non-stacking armor break.
 */
public final class RendEffect implements SpellEffect {
	public RendEffect() {
	}

	/** Direct physical impact damage for one Rend hit (armor still applies normally). */
	public static double directDamage(
			ServerConfig.Spells spells,
			SpellPower power,
			SpellTargeting.Scaling scaling
	) {
		return spells.rendDamage * power.damage() * scaling.damageScale();
	}

	/** Per-stack bleed pulse damage, including Deep Cut when selected and target scaling. */
	public static double bleedDamagePerStack(
			ServerConfig.Spells spells,
			SpellPower power,
			SpellTargeting.Scaling scaling,
			boolean deepCut
	) {
		double multiplier = deepCut ? spells.deepCutBleedMultiplier : 1.0;
		return spells.rendBleedDamagePerStack * multiplier * power.damage() * scaling.damageScale();
	}

	/** Base bleed duration per application, including Deep Cut's bonus ticks. */
	public static int bleedDurationTicks(ServerConfig.Spells spells, boolean deepCut) {
		return spells.rendBleedDurationTicks + (deepCut ? spells.deepCutBonusDurationTicks : 0);
	}

	@Override
	public void apply(SpellContext context, LivingEntity target, SpellTargeting.Scaling scaling) {
		boolean deepCut = MutationRegistry.DEEP_CUT.equals(context.blueprint().mutation());
		boolean sunder = MutationRegistry.SUNDER.equals(context.blueprint().mutation());
		ServerConfig.Spells spells = context.config().spells;
		double damage = directDamage(spells, context.power(), scaling);
		if (damage > 0.0 && Double.isFinite(damage)) {
			DamageService.apply(context, target, ModDamageTypes.IMPACT, damage);
		}
		if (!target.isAlive() || target.isRemoved() || target.isSpectator()) {
			return;
		}
		CastService castService = VoiceSorcery.castService();
		if (castService == null) {
			return;
		}
		CombatStatusService statuses = castService.statuses();
		statuses.applyBleed(
				context,
				target,
				bleedDamagePerStack(spells, context.power(), scaling, deepCut),
				deepCut);
		if (sunder) {
			statuses.applySunder(context, target);
		}
	}
}
