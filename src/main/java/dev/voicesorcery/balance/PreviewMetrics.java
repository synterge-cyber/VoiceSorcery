package dev.voicesorcery.balance;

import java.util.Objects;

import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.program.SpellDocument;
import dev.voicesorcery.program.compile.CompiledOp;
import dev.voicesorcery.program.compile.CompiledSpell;
import dev.voicesorcery.program.compile.CompileContext;
import dev.voicesorcery.program.compile.SpellCompiler;
import dev.voicesorcery.program.model.EffectNode;
import dev.voicesorcery.program.model.EmitterNode;
import dev.voicesorcery.program.model.ShapeKind;
import dev.voicesorcery.program.model.ShapeNode;
import dev.voicesorcery.program.model.TimingKind;
import dev.voicesorcery.program.model.TimingNode;
import dev.voicesorcery.program.model.TriggerNode;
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
 *   Cone bonus). Single-target deliveries report zero.</li>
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
		if (WordRegistry.form(canonical.form()).isEmpty() || WordRegistry.effect(canonical.effect()).isEmpty()) {
			return new PreviewMetrics(0, 0.0, 0.0);
		}
		var result = SpellCompiler.compile(canonical, new CompileContext(config.toBalanceDefaults(), config, null));
		if (!result.success()) {
			return new PreviewMetrics(0, 0.0, 0.0);
		}
		return compute(result.orThrow(), config, tier);
	}

	/** Shared compiled representation overload. Legacy programs keep exact v0.1.4 metrics. */
	public static PreviewMetrics compute(CompiledSpell compiled, ServerConfig config, WandTier tier) {
		Objects.requireNonNull(compiled, "compiled");
		Objects.requireNonNull(config, "config");
		Objects.requireNonNull(tier, "tier");
		Blueprint legacy = compiled.legacyBlueprint();
		if (legacy != null && !isNewForm(legacy.form())) {
			return computeLegacy(legacy, config, tier);
		}
		return computeGraph(compiled, config, tier);
	}

	private static boolean isNewForm(Identifier formId) {
		return WordRegistry.AURA.equals(formId) || WordRegistry.ZONE.equals(formId)
				|| WordRegistry.SIGIL.equals(formId) || WordRegistry.SKYFALL.equals(formId);
	}

	public static PreviewMetrics compute(SpellDocument document, ServerConfig config, WandTier tier) {
		Objects.requireNonNull(document, "document");
		Objects.requireNonNull(config, "config");
		Objects.requireNonNull(tier, "tier");
		var result = SpellCompiler.compile(document, new CompileContext(config.toBalanceDefaults(), config, null));
		if (!result.success()) {
			return new PreviewMetrics(0, 0.0, 0.0);
		}
		return compute(result.orThrow(), config, tier);
	}

	private static PreviewMetrics computeLegacy(Blueprint blueprint, ServerConfig config, WandTier tier) {
		Blueprint canonical = blueprint.canonical();
		if (canonical.isCantrip() || canonical.effect() == null || canonical.form() == null) {
			return new PreviewMetrics(0, 0.0, 0.0);
		}
		FormWord form = WordRegistry.form(canonical.form()).orElse(null);
		if (form == null || WordRegistry.effect(canonical.effect()).isEmpty()) {
			return new PreviewMetrics(0, 0.0, 0.0);
		}
		BalanceDefaults balance = config.toBalanceDefaults();
		SpellPower power = compiledPower(canonical, tier, balance);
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

	private static SpellPower compiledPower(Blueprint canonical, WandTier tier, BalanceDefaults balance) {
		if (canonical.isCantrip()) {
			return new SpellPower(tier, 1.0, 1.0, 0);
		}
		int focus = SpellPower.focusPoints(canonical, balance);
		WandTier.Power tierPower = balance.power(tier);
		return new SpellPower(tier,
				tierPower.damage() * (1.0 + focus * balance.focusDamageBonusPerPoint()),
				tierPower.control() * (1.0 + focus * balance.focusControlBonusPerPoint()),
				focus);
	}

	/** Graph-walker metrics for an already-resolved compiled spell (used by Shout preview). */
	public static PreviewMetrics computeResolvedGraph(CompiledSpell compiled, ServerConfig config, WandTier tier) {
		return computeGraph(compiled, config == null ? new ServerConfig() : config,
				tier == null ? WandTier.APPRENTICE : tier);
	}

	/** Generic schema-2 walker: sums per-action/target capped applications and nominal direct damage. */
	private static PreviewMetrics computeGraph(CompiledSpell compiled, ServerConfig config, WandTier tier) {
		BalanceDefaults balance = config.toBalanceDefaults();
		SpellPower power = SpellPower.of(compiled, tier, balance);
		GraphWalk walk = new GraphWalk(config, power);
		walk.visit(compiled.entryOp(), 1, 1);
		double area = graphArea(compiled.entryOp(), config);
		return new PreviewMetrics(Math.min(CastHits.HARD_CAP, walk.targets), area, walk.damage);
	}

	private static double graphArea(CompiledOp op, ServerConfig config) {
		double largest = 0.0;
		if (op instanceof CompiledOp.ShapeOp shapeOp) {
			ShapeNode shape = shapeOp.node();
			largest = Math.max(largest, shapeArea(shape));
			if (shape.kind() == ShapeKind.SPHERE || shape.kind() == ShapeKind.ZONE
					|| shape.kind() == ShapeKind.SELF) {
				double cap = dev.voicesorcery.spell.plan.SpellLimits.from(config).maxEffectRadius();
				double radius = Math.min(cap, Math.max(0.0, shape.radius()));
				largest = Math.max(largest, Math.PI * radius * radius);
			}
		}
		for (CompiledOp.Child child : op.children()) {
			largest = Math.max(largest, graphArea(child.op(), config));
		}
		return sanitizeNonNegative(largest);
	}

	private static double shapeArea(ShapeNode shape) {
		return switch (shape.kind()) {
			case SPHERE, ZONE -> Math.PI * shape.radius() * shape.radius();
			case CONE -> Math.toRadians(Math.max(0.0, shape.halfAngleDegrees())) * shape.range() * shape.range();
			case LINE -> Math.max(0.0, shape.length()) * Math.max(0.0, shape.width());
			case POINT, SELF, SEEK -> 0.0;
		};
	}

	private static final class GraphWalk {
		final ServerConfig config;
		final SpellPower power;
		int targets;
		double damage;

		GraphWalk(ServerConfig config, SpellPower power) {
			this.config = config;
			this.power = power;
		}

		void visit(CompiledOp op, int invocations, int targetCap) {
			if (targets >= CastHits.HARD_CAP) {
				return;
			}
			switch (op) {
				case CompiledOp.EmitterOp emitterOp -> {
					EmitterNode emitter = emitterOp.node();
					ShapeNode childShape = null;
					for (CompiledOp.Child child : emitterOp.children()) {
						if (child.port() == dev.voicesorcery.program.model.ProgramPort.SHAPE
								&& child.op() instanceof CompiledOp.ShapeOp shapeOp) {
							childShape = shapeOp.node();
						}
					}
					int shapeCap = emitterShapeCap(emitterOp);
					boolean areaShape = childShape != null && (childShape.kind() == ShapeKind.SPHERE
							|| childShape.kind() == ShapeKind.ZONE || childShape.kind() == ShapeKind.SELF);
					boolean lineOrCone = childShape != null && (childShape.kind() == ShapeKind.LINE
							|| childShape.kind() == ShapeKind.CONE);
					int effectiveCap = areaShape ? shapeCap
							: (lineOrCone ? Math.max(shapeCap, Math.max(1, emitter.maxTargets()))
									: Math.max(1, emitter.maxTargets()));
					for (CompiledOp.Child child : emitterOp.children()) {
						if (child.port() == dev.voicesorcery.program.model.ProgramPort.COST) {
							continue;
						}
						visit(child.op(), invocations, effectiveCap);
					}
				}
				case CompiledOp.ShapeOp shapeOp -> {
					int cap = shapeCap(shapeOp.node(), config, targetCap);
					for (CompiledOp.Child child : shapeOp.children()) {
						visit(child.op(), invocations, Math.min(cap, targetCap <= 0 ? cap : cap));
					}
				}
				case CompiledOp.TimingOp timingOp -> {
					TimingNode timing = timingOp.node();
					long multiplier = switch (timing.kind()) {
						case INSTANT, DELAY, CHARGE -> 1L;
						case REPEAT -> Math.max(0, timing.count());
						case PERSIST -> Math.max(0, timing.intervalTicks()) > 0
								? (timing.durationTicks() + timing.intervalTicks() - 1) / timing.intervalTicks() : 0L;
					};
					int bounded = (int) Math.min(Integer.MAX_VALUE / 64L, Math.max(0L, multiplier)) * invocations;
					for (CompiledOp.Child child : timingOp.children()) {
						visit(child.op(), Math.max(0, bounded), targetCap);
					}
				}
				case CompiledOp.TriggerOp triggerOp -> {
					TriggerNode trigger = triggerOp.node();
					int fires = Math.max(0, Math.min(trigger.maxFires(), config.caps.maxTriggerFiresPerNode));
					int bounded = (int) Math.min(Integer.MAX_VALUE / 64L, (long) invocations * fires);
					for (CompiledOp.Child child : triggerOp.children()) {
						visit(child.op(), Math.max(0, bounded), targetCap);
					}
				}
				case CompiledOp.EffectOp effectOp -> {
					EffectNode effect = effectOp.node();
					long applications = (long) Math.max(0, invocations) * Math.max(1, targetCap);
					for (long i = 0; i < applications && targets < CastHits.HARD_CAP; i++) {
						GraphEffectResult result = graphEffectDamage(effect, config, power);
						targets++;
						if (result.damage() > 0.0) {
							damage += result.damage();
						}
					}
					for (CompiledOp.Child child : effectOp.children()) {
						if (child.op() instanceof CompiledOp.EffectOp) {
							visit(child.op(), invocations, 1);
						}
					}
				}
				case CompiledOp.CostOp costOp -> {
				}
			}
		}

		private int emitterShapeCap(CompiledOp.EmitterOp emitterOp) {
			for (CompiledOp.Child child : emitterOp.children()) {
				if (child.port() == dev.voicesorcery.program.model.ProgramPort.SHAPE
						&& child.op() instanceof CompiledOp.ShapeOp shapeOp) {
					return shapeCap(shapeOp.node(), config, emitterOp.node().maxTargets());
				}
			}
			return Math.max(1, emitterOp.node().maxTargets());
		}
	}

	private record GraphEffectResult(double damage) {
	}

	private static int shapeCap(ShapeNode shape, ServerConfig config, int emitterCap) {
		int scan = dev.voicesorcery.spell.plan.SpellLimits.from(config).maxCandidateEntitiesPerScan();
		return switch (shape.kind()) {
			case POINT, SEEK -> 1;
			case SELF, SPHERE, ZONE -> scan;
			case CONE -> Math.max(1, Math.min(scan,
					Math.max(config.caps.maxConeTargets, emitterCap)));
			case LINE -> Math.max(1, Math.min(scan,
					Math.max(config.caps.maxPierceTargets, emitterCap)));
		};
	}

	private static GraphEffectResult graphEffectDamage(EffectNode effect, ServerConfig config, SpellPower power) {
		Identifier effectId = effect.effect();
		if (effectId == null) {
			return new GraphEffectResult(0.0);
		}
		ServerConfig.Spells spells = config.spells;
		SpellPower scaled = power.scale(Math.max(0.0, effect.potency()));
		Identifier mutation = effect.mutation();
		double damage;
		if (WordRegistry.EMBER.equals(effectId)) {
			damage = EmberEffect.scaled(spells, scaled, PVE,
					MutationRegistry.CINDER.equals(mutation)).directDamage();
		} else if (WordRegistry.RIME.equals(effectId)) {
			damage = RimeEffect.scaled(spells, scaled, PVE,
					MutationRegistry.DEEP_CHILL.equals(mutation),
					MutationRegistry.FROSTBITE.equals(mutation), false).damage();
		} else if (WordRegistry.SHOCK.equals(effectId)) {
			boolean overload = effect.primary() && MutationRegistry.OVERLOAD.equals(mutation);
			damage = ShockEffect.scaled(spells, scaled, PVE, overload).damage();
		} else if (WordRegistry.REND.equals(effectId)) {
			damage = RendEffect.directDamage(spells, scaled, PVE);
		} else if (WordRegistry.QUAKE.equals(effectId)) {
			damage = QuakeEffect.directDamage(spells, scaled, PVE);
		} else {
			damage = 0.0;
		}
		return new GraphEffectResult(Double.isFinite(damage) && damage > 0.0 ? damage : 0.0);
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
		if (isNewForm(form.id())) {
			var result = SpellCompiler.compile(canonical, new CompileContext(config.toBalanceDefaults(), config, null));
			return result.success() ? graphArea(result.orThrow().entryOp(), config) : 0.0;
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
			largest = Math.max(largest, Math.PI * pulse.radius() * pulse.radius());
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

	public static double areaBlocks(CompiledSpell compiled, ServerConfig config) {
		Objects.requireNonNull(compiled, "compiled");
		Objects.requireNonNull(config, "config");
		Blueprint legacy = compiled.legacyBlueprint();
		if (legacy != null && !isNewForm(legacy.form())) {
			return areaBlocks(legacy, config);
		}
		return graphArea(compiled.entryOp(), config);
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
