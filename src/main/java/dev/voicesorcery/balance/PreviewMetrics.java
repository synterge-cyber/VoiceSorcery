package dev.voicesorcery.balance;

import java.util.Objects;

import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.spell.CastHits;
import dev.voicesorcery.spell.EffectApplier;
import dev.voicesorcery.spell.SpellTargeting;
import dev.voicesorcery.spell.effects.EmberEffect;
import dev.voicesorcery.spell.effects.QuakeEffect;
import dev.voicesorcery.spell.effects.RendEffect;
import dev.voicesorcery.spell.effects.RimeEffect;
import dev.voicesorcery.spell.effects.ShockEffect;
import dev.voicesorcery.spell.geometry.QuakePulse;
import dev.voicesorcery.spell.modifiers.ChainModifier;
import dev.voicesorcery.spell.modifiers.DetonateModifier;
import dev.voicesorcery.spell.modifiers.PierceModifier;
import dev.voicesorcery.word.FormWord;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

/**
 * Deterministic server/client preview metrics for a valid forged Blueprint.
 * All formulas use the same pure geometry, cap helpers, and Effect damage
 * formulas as runtime.
 *
 * <ul>
 *   <li>{@code maxTargets}: bounded maximum Effect applications expected for
 *   one cast: initial delivery targets (1 for Flick/Beam/Ward, the Pierce cap
 *   when Pierce pierces Flick/Beam, the Cone cap for Cone, the arrival burst
 *   cap for Blink when a burst exists else 1, or zero for a Blink Quake pulse)
 *   plus Detonate burst targets for non-Quake Effect pages (arrival already
 *   includes Blink's Detonate burst), the Quake pulse target cap, a second
 *   pulse cap when Aftershock is selected, every Chain Modifier jump, and the
 *   legacy Shock Chain mutation hops. The total is bounded by the per-cast
 *   {@link CastHits#HARD_CAP} guard.</li>
 *   <li>{@code areaBlocks}: square-block footprint of the largest relevant
 *   shape: a sphere for area/Detonate/Quake bursts ({@code pi * r^2}), the
 *   forward cone sector ({@code halfAngleRadians * range^2}, including Flare's
 *   Cone bonus), or the Fault Line corridor ({@code 2 * halfWidth * length}).
 *   Single-target deliveries report zero.</li>
 *   <li>{@code expectedTotalDamage}: nominal direct damage summed across those
 *   capped applications using the preview tier's {@link SpellPower#damage()}
 *   and the pure Effect damage formulas, including Pierce and Chain falloff,
 *   the Shock Chain mutation's hop falloff, Overload's primary-only bonus,
 *   and Aftershock potency. Damage-over-time burn/bleed ticks, armor,
 *   Resistance, immunities, Frostbite/other state-conditional bonuses,
 *   control-only Effects (Gale = 0), and Split children are excluded.</li>
 * </ul>
 */
public record PreviewMetrics(int maxTargets, double areaBlocks, double expectedTotalDamage) {
	private static final SpellTargeting.Scaling PVE = new SpellTargeting.Scaling(1.0, 1.0);

	public PreviewMetrics {
		maxTargets = Math.max(0, maxTargets);
		areaBlocks = sanitizeNonNegative(areaBlocks);
		expectedTotalDamage = sanitizeNonNegative(expectedTotalDamage);
	}

	public static PreviewMetrics compute(Blueprint blueprint, ServerConfig config, WandTier tier) {
		Objects.requireNonNull(blueprint, "blueprint");
		Objects.requireNonNull(config, "config");
		Objects.requireNonNull(tier, "tier");
		Blueprint canonical = blueprint.canonical();
		if (canonical.isCantrip() || canonical.effect() == null || canonical.form() == null) {
			return new PreviewMetrics(0, 0.0, 0.0);
		}
		FormWord form = WordRegistry.form(canonical.form()).orElse(null);
		if (form == null || WordRegistry.effect(canonical.effect()).isEmpty()) {
			return new PreviewMetrics(0, 0.0, 0.0);
		}
		BalanceDefaults balance = config.toBalanceDefaults();
		SpellPower power = SpellPower.of(canonical, tier, balance);
		ServerConfig.Spells spells = config.spells;
		Identifier formId = form.id();
		Identifier effectId = canonical.effect();
		boolean hasPierce = canonical.modifiers().contains(WordRegistry.PIERCE);
		boolean hasDetonate = canonical.modifiers().contains(WordRegistry.DETONATE);
		boolean hasChain = canonical.modifiers().contains(WordRegistry.CHAIN);
		boolean isQuake = WordRegistry.QUAKE.equals(effectId);
		int pierceCap = PierceModifier.maxTargets(config);
		int coneCap = Math.min(
				Math.max(1, config.caps.maxConeTargets),
				ServerConfig.HARD_MAX_CONE_TARGETS);
		int burstCap = DetonateModifier.maxTargets(config);

		Accumulator acc = new Accumulator();
		int initialTargets = initialTargets(canonical, formId, config, hasPierce, hasDetonate, isQuake,
				pierceCap, coneCap, burstCap);
		for (int i = 0; i < initialTargets; i++) {
			boolean primary = isPrimaryForm(formId) && i == 0;
			double factor = 1.0;
			if ((WordRegistry.FLICK.equals(formId) || WordRegistry.BEAM.equals(formId))
					&& hasPierce && i > 0) {
				factor = PierceModifier.potency(config, i);
			}
			acc.add(damageFor(canonical, spells, power.scale(factor), primary));
		}

		// Legacy Shock Chain mutation: triggers only from a primary target and
		// uses the unchanged shockChain* config fields.
		if (initialTargets > 0 && isPrimaryForm(formId)
				&& WordRegistry.SHOCK.equals(effectId)
				&& MutationRegistry.SHOCK_CHAIN.equals(canonical.mutation())) {
			int shockJumps = clampInt(spells.shockChainMaxJumps, 0, ServerConfig.HARD_MAX_SHOCK_CHAIN_JUMPS);
			for (int hop = 1; hop <= shockJumps; hop++) {
				acc.add(ShockEffect.chainHopDamage(spells, power, PVE, hop));
			}
		}

		// Detonate adds one cap-bounded burst for non-Quake pages. Blink's
		// arrival burst already uses the Detonate bonus/cap as its initial delivery.
		double effectiveAreaRadius = EffectApplier.areaRadius(canonical, config);
		if (hasDetonate && !isQuake && effectiveAreaRadius > 0.0
				&& !WordRegistry.BLINK.equals(formId)
				&& !WordRegistry.CONE.equals(formId)) {
			double damagePerTarget = damageFor(canonical, spells, power, false);
			for (int i = 0; i < burstCap; i++) {
				acc.add(damagePerTarget);
			}
		}

		if (isQuake) {
			double pulseDamage = damageFor(canonical, spells, power, false);
			for (int i = 0; i < burstCap; i++) {
				acc.add(pulseDamage);
			}
			if (MutationRegistry.AFTERSHOCK.equals(canonical.mutation())) {
				double potency = sanitizePotency(spells.quakeAftershockPotency);
				double aftershockDamage = damageFor(canonical, spells, power.scale(potency), false);
				for (int i = 0; i < burstCap; i++) {
					acc.add(aftershockDamage);
				}
			}
		}

		if (hasChain) {
			int jumps = ChainModifier.maxJumps(config);
			for (int hop = 1; hop <= jumps; hop++) {
				acc.add(damageFor(canonical, spells, power.scale(ChainModifier.potency(config, hop)), false));
			}
		}

		double area = areaBlocks(canonical, config);
		return new PreviewMetrics(acc.targets, area, acc.damage);
	}

	/** Square-block footprint of the largest relevant area/shape, or 0. */
	public static double areaBlocks(Blueprint blueprint, ServerConfig config) {
		Objects.requireNonNull(blueprint, "blueprint");
		Objects.requireNonNull(config, "config");
		Blueprint canonical = blueprint.canonical();
		if (canonical.isCantrip() || canonical.effect() == null || canonical.form() == null) {
			return 0.0;
		}
		FormWord form = WordRegistry.form(canonical.form()).orElse(null);
		if (form == null || WordRegistry.effect(canonical.effect()).isEmpty()) {
			return 0.0;
		}
		Identifier formId = form.id();
		Identifier effectId = canonical.effect();
		ServerConfig.Spells spells = config.spells;
		double largest = 0.0;
		if (WordRegistry.CONE.equals(formId)) {
			double range = indexedInt(spells.coneRanges, canonical.rangeLevel(), 4);
			double halfAngleDegrees = indexedDouble(spells.coneHalfAnglesDegrees, canonical.sizeLevel(), 30.0);
			if (WordRegistry.EMBER.equals(effectId)
					&& MutationRegistry.FLARE.equals(canonical.mutation())) {
				halfAngleDegrees += finiteOr(spells.flareConeHalfAngleBonusDegrees, 10.0);
			}
			double halfAngleRadians = Math.toRadians(Math.max(0.0, halfAngleDegrees));
			largest = Math.max(largest, halfAngleRadians * range * range);
		}
		if (WordRegistry.QUAKE.equals(effectId)) {
			QuakePulse.Pulse pulse = QuakePulse.forBlueprint(canonical, config, Vec3.ZERO, new Vec3(0.0, 0.0, 1.0));
			double pulseArea = pulse.shape() == QuakePulse.Shape.FAULT_LINE
					? 2.0 * pulse.halfWidth() * pulse.length()
					: Math.PI * pulse.radius() * pulse.radius();
			largest = Math.max(largest, pulseArea);
		} else {
			boolean hasFormBurst = WordRegistry.FLICK.equals(formId)
					|| WordRegistry.BEAM.equals(formId)
					|| WordRegistry.BLINK.equals(formId)
					|| (WordRegistry.WARD.equals(formId)
							&& canonical.modifiers().contains(WordRegistry.DETONATE));
			if (hasFormBurst) {
				double radius = EffectApplier.areaRadius(canonical, config);
				if (radius > 0.0 && Double.isFinite(radius)) {
					largest = Math.max(largest, Math.PI * radius * radius);
				}
			}
		}
		return sanitizeNonNegative(largest);
	}

	private static int initialTargets(
			Blueprint blueprint,
			Identifier formId,
			ServerConfig config,
			boolean hasPierce,
			boolean hasDetonate,
			boolean isQuake,
			int pierceCap,
			int coneCap,
			int burstCap
	) {
		if (WordRegistry.FLICK.equals(formId) || WordRegistry.BEAM.equals(formId)) {
			return hasPierce ? pierceCap : 1;
		}
		if (WordRegistry.CONE.equals(formId)) {
			return coneCap;
		}
		if (WordRegistry.WARD.equals(formId)) {
			return 1;
		}
		if (WordRegistry.BLINK.equals(formId)) {
			if (isQuake) {
				return 0;
			}
			double radius = EffectApplier.areaRadius(blueprint, config);
			return radius > 0.0 ? burstCap : 1;
		}
		return 0;
	}

	private static boolean isPrimaryForm(Identifier formId) {
		return WordRegistry.FLICK.equals(formId)
				|| WordRegistry.BEAM.equals(formId)
				|| WordRegistry.CONE.equals(formId)
				|| WordRegistry.WARD.equals(formId);
	}

	/** Pure nominal direct damage for one application (DoS ticks/conditional bonuses excluded). */
	private static double damageFor(
			Blueprint blueprint,
			ServerConfig.Spells spells,
			SpellPower power,
			boolean primary
	) {
		Identifier effectId = blueprint.effect();
		if (effectId == null) {
			return 0.0;
		}
		double damage;
		if (WordRegistry.EMBER.equals(effectId)) {
			damage = EmberEffect.scaled(spells, power, PVE, false).directDamage();
		} else if (WordRegistry.RIME.equals(effectId)) {
			damage = RimeEffect.scaled(spells, power, PVE, false, false, false).damage();
		} else if (WordRegistry.SHOCK.equals(effectId)) {
			boolean overload = primary && MutationRegistry.OVERLOAD.equals(blueprint.mutation());
			damage = ShockEffect.scaled(spells, power, PVE, overload).damage();
		} else if (WordRegistry.REND.equals(effectId)) {
			damage = RendEffect.directDamage(spells, power, PVE);
		} else if (WordRegistry.QUAKE.equals(effectId)) {
			damage = QuakeEffect.directDamage(spells, power, PVE);
		} else {
			// Gale is control-only; any unknown Effect contributes no nominal damage.
			damage = 0.0;
		}
		return Double.isFinite(damage) && damage > 0.0 ? damage : 0.0;
	}

	private static int indexedInt(int[] values, int index, int fallback) {
		if (values == null || values.length == 0) {
			return fallback;
		}
		int clamped = Math.max(0, Math.min(values.length - 1, index));
		return values[clamped];
	}

	private static double indexedDouble(double[] values, int index, double fallback) {
		if (values == null || values.length == 0) {
			return fallback;
		}
		int clamped = Math.max(0, Math.min(values.length - 1, index));
		double value = values[clamped];
		return Double.isFinite(value) ? value : fallback;
	}

	private static double sanitizePotency(double value) {
		if (!Double.isFinite(value)) {
			return 0.6;
		}
		return Math.max(0.0, Math.min(2.0, value));
	}

	private static double finiteOr(double value, double fallback) {
		return Double.isFinite(value) ? value : fallback;
	}

	private static double sanitizeNonNegative(double value) {
		return Double.isFinite(value) && value > 0.0 ? value : 0.0;
	}

	private static int clampInt(int value, int min, int max) {
		return Math.max(min, Math.min(max, value));
	}

	private static final class Accumulator {
		int targets;
		double damage;

		void add(double value) {
			if (targets >= CastHits.HARD_CAP) {
				return;
			}
			targets++;
			if (Double.isFinite(value) && value > 0.0) {
				damage += value;
			}
		}
	}
}
