package dev.voicesorcery.spell.effects;

import dev.voicesorcery.balance.SpellPower;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.spell.SpellContext;
import dev.voicesorcery.spell.SpellTargeting;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/**
 * Gale: config-driven pure knockback (default 2.0 horizontal, 0.35 upward)
 * scaled by the cast's control power, no direct damage. Gust raises horizontal
 * knockback by 35%; Updraft adds 0.45 upward lift.
 */
public final class GaleEffect implements SpellEffect {
	/** Pure scaled horizontal/upward knockback for one Gale hit. */
	public record Impulse(double horizontal, double upward) {
	}

	/** Computes Gale's control-scaled knockback with Gust/Updraft bonuses applied. */
	public static Impulse scaledImpulse(
			ServerConfig.Spells spells,
			SpellPower power,
			SpellTargeting.Scaling scaling,
			boolean gust,
			boolean updraft
	) {
		double control = power.control() * scaling.controlScale();
		double horizontal = spells.galeHorizontal;
		double upward = spells.galeUpward;
		if (gust) {
			horizontal *= spells.gustMultiplier;
		}
		if (updraft) {
			upward += spells.updraftBonusLift;
		}
		return new Impulse(horizontal * control, upward * control);
	}

	@Override
	public void apply(SpellContext context, LivingEntity target, SpellTargeting.Scaling scaling) {
		Impulse impulse = scaledImpulse(
				context.config().spells,
				context.power(),
				scaling,
				MutationRegistry.GUST.equals(context.blueprint().mutation()),
				MutationRegistry.UPDRAFT.equals(context.blueprint().mutation()));
		double horizontal = impulse.horizontal() * context.shoutKnockbackMultiplier();
		double upward = impulse.upward() * context.shoutKnockbackMultiplier();

		Vec3 away = target.position().subtract(context.origin());
		Vec3 flat = new Vec3(away.x, 0.0, away.z);
		if (flat.lengthSqr() < 1.0E-6) {
			Vec3 look = context.direction();
			flat = new Vec3(look.x, 0.0, look.z);
		}
		if (flat.lengthSqr() < 1.0E-6) {
			flat = new Vec3(1.0, 0.0, 0.0);
		}
		flat = flat.normalize();
		Vec3 current = target.getDeltaMovement();
		target.setDeltaMovement(current.x + flat.x * horizontal, current.y + upward, current.z + flat.z * horizontal);
		target.hurtMarked = true;
	}
}
