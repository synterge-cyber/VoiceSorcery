package dev.voicesorcery.spell.modifiers;

import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.spell.EffectApplier;
import dev.voicesorcery.spell.FormVisualEvents;
import dev.voicesorcery.spell.SpellContext;
import dev.voicesorcery.spell.SpellFeedback;
import dev.voicesorcery.spell.plan.ResolvedOperation;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * General Detonate Modifier: an impact area burst using the shared additive
 * area-radius formula (size + Flare + Detonate + Quake base, capped by
 * {@code spells.maxAreaRadius}). Initial hit targets are excluded through the
 * per-cast {@link dev.voicesorcery.spell.CastHits} guard and bursts are capped
 * by {@code caps.maxDetonateTargets}. Quake pages have no second burst;
 * Detonate adds its radius bonus to the single Quake pulse instead.
 */
public final class DetonateModifier {
	private DetonateModifier() {
	}

	/** Effective detonation/pulse target cap after the hard ceiling. */
	public static int maxTargets(ServerConfig config) {
		if (config == null || config.caps == null) {
			return 1;
		}
		int configured = config.caps.maxDetonateTargets;
		return Math.max(1, Math.min(ServerConfig.HARD_MAX_DETONATE_TARGETS, configured));
	}

	/**
	 * Applies one Form-level area burst for a non-Quake Effect. When
	 * {@code allowSizeRadius} is false (Ward), only the Detonate modifier
	 * enables the burst; old non-Detonate Ward behavior stays unchanged.
	 * Quake pulses are handled separately and never run a second burst here.
	 */
	public static int applyImpactBurst(
			SpellContext context,
			Vec3 center,
			@Nullable LivingEntity directHit,
			boolean allowSizeRadius
	) {
		if (context == null || context.effectId() == null || center == null) {
			return 0;
		}
		if (WordRegistry.QUAKE.equals(context.effectId())) {
			return 0;
		}
		boolean detonate = context.hasModifier(WordRegistry.DETONATE);
		if (!detonate && !allowSizeRadius) {
			return 0;
		}
		double radius = EffectApplier.areaRadius(context);
		if (radius <= 0.0) {
			return 0;
		}
		int targetCap = detonate ? maxTargets(context.config()) : 0;
		if (WordRegistry.VORTEX.equals(context.effectId())) {
			int vortexCap = Math.max(1, Math.min(ServerConfig.HARD_MAX_VORTEX_TARGETS,
					context.config().caps.maxVortexTargets));
			targetCap = targetCap > 0 ? Math.min(targetCap, vortexCap) : vortexCap;
		}
		int applied = EffectApplier.applyArea(context, center, radius, directHit, true, targetCap);
		if (detonate) {
			SpellFeedback.send(context.level(), center, "modifier_detonate", context.effectId());
			ResolvedOperation resolved = context.resolvedOperation();
			double visualRadius = resolved != null && resolved.burst().enabled()
					? resolved.burst().radius() : radius;
			int visualWeight = context.resolvedWeight();
			double visualMagnitude = context.resolvedVisualMagnitude();
			Identifier visualEffect = context.effectId();
			Identifier visualMutation = context.blueprint().mutation();
			Vec3 visualCenter = center;
			long visualId = FormVisualEvents.nextVisualId();
			FormVisualEvents.sendNearby(context.level(), visualCenter, () -> FormVisualEvents.detonateImpact(
					visualId, visualEffect, visualMutation, visualCenter, visualRadius,
					visualWeight, visualMagnitude), visualRadius);
		}
		return applied;
	}
}
