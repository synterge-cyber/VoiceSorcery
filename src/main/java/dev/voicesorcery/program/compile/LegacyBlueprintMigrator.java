package dev.voicesorcery.program.compile;

import java.util.ArrayList;
import java.util.List;

import dev.voicesorcery.balance.BalanceDefaults;
import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.program.SpellProgram;
import dev.voicesorcery.program.model.CostKind;
import dev.voicesorcery.program.model.CostNode;
import dev.voicesorcery.program.model.EffectNode;
import dev.voicesorcery.program.model.EmitterKind;
import dev.voicesorcery.program.model.EmitterNode;
import dev.voicesorcery.program.model.ProgramEdge;
import dev.voicesorcery.program.model.ProgramNode;
import dev.voicesorcery.program.model.ProgramPort;
import dev.voicesorcery.program.model.ShapeKind;
import dev.voicesorcery.program.model.ShapeNode;
import dev.voicesorcery.program.model.TimingKind;
import dev.voicesorcery.program.model.TimingNode;
import dev.voicesorcery.program.model.TriggerKind;
import dev.voicesorcery.program.model.TriggerNode;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

/**
 * Deterministic lowering of every schema-1 Blueprint into a schema-2 graph.
 * Resolved config/balance values become typed node parameters; no display
 * name, page id, or signature ever participates.
 */
public final class LegacyBlueprintMigrator {
	private LegacyBlueprintMigrator() {
	}

	public static SpellProgram migrate(Blueprint blueprint) {
		return migrate(blueprint, BalanceDefaults.defaults(), new ServerConfig());
	}

	public static SpellProgram migrate(Blueprint blueprint, @Nullable BalanceDefaults balance, @Nullable ServerConfig config) {
		if (blueprint == null) {
			throw new IllegalArgumentException("blueprint is null");
		}
		BalanceDefaults bal = balance == null ? BalanceDefaults.defaults() : balance;
		ServerConfig cfg = config == null ? new ServerConfig() : config;
		Blueprint bp = blueprint.canonical();
		if (bp.form() == null || WordRegistry.form(bp.form()).isEmpty()) {
			throw new IllegalArgumentException("Unknown or non-Form word: " + bp.form());
		}
		if (bp.effect() != null && WordRegistry.effect(bp.effect()).isEmpty()) {
			throw new IllegalArgumentException("Unknown or non-Effect word: " + bp.effect());
		}
		Identifier form = bp.form();
		List<ProgramNode> nodes = new ArrayList<>();
		List<ProgramEdge> edges = new ArrayList<>();
		ServerConfig.Spells spells = cfg.spells;
		int rangeLevel = Math.max(0, bp.rangeLevel());
		int sizeLevel = Math.max(0, bp.sizeLevel());
		boolean pierce = bp.modifiers().contains(WordRegistry.PIERCE);
		boolean chain = bp.modifiers().contains(WordRegistry.CHAIN);
		boolean detonate = bp.modifiers().contains(WordRegistry.DETONATE);
		boolean split = bp.modifiers().contains(WordRegistry.SPLIT);
		int pierceCap = Math.max(1, Math.min(ServerConfig.HARD_MAX_PIERCE_TARGETS, cfg.caps.maxPierceTargets));
		int coneCap = Math.max(1, Math.min(ServerConfig.HARD_MAX_CONE_TARGETS, cfg.caps.maxConeTargets));
		int areaCap = Math.max(1, Math.min(ServerConfig.HARD_MAX_DETONATE_TARGETS, cfg.caps.maxDetonateTargets));
		double areaRadius = legacyAreaRadius(bp, cfg);
		boolean aftershock = WordRegistry.QUAKE.equals(bp.effect()) && MutationRegistry.AFTERSHOCK.equals(bp.mutation());

		if (WordRegistry.FLICK.equals(form)) {
			EmitterNode emitter = new EmitterNode("main", EmitterKind.PROJECTILE,
					spells.flickSpeed, spells.flickLifetimeTicks,
					pierce ? pierceCap : 1, spells.pierceFalloff,
					0.0, 0.0, 0.0, 1, 0.0, 0.0, 0.0, areaRadius, 0.0,
					split ? Math.max(0, Math.min(ServerConfig.HARD_MAX_SPLIT_CHILDREN, cfg.caps.maxSplitChildrenPerProjectile)) : 0,
					chain ? Math.max(0, Math.min(ServerConfig.HARD_MAX_CHAIN_JUMPS, spells.chainMaxJumps)) : 0,
					detonate ? areaRadius : 0.0,
					aftershock ? spells.quakeAftershockDelayTicks : 0,
					aftershock ? spells.quakeAftershockPotency : 0.0,
					bp.isCantrip());
			nodes.add(emitter);
			ShapeNode shape = new ShapeNode("shape", ShapeKind.POINT, areaRadius, 0.0, 0.0, 0.0, 0.0, "aim");
			nodes.add(shape);
			edges.add(new ProgramEdge("main", ProgramPort.SHAPE, "shape"));
			addPrimaryEffect(nodes, edges, "main", ProgramPort.ACTION, bp, true);
			if (aftershock) {
				addAftershock(nodes, edges, bp, spells);
			}
		} else if (WordRegistry.WARD.equals(form)) {
			int duration = Math.max(1, Math.min(1200, spells.wardDurationTicks));
			TimingNode persist = TimingNode.persist("main", duration, Math.max(1, Math.min(duration, 20)));
			nodes.add(persist);
			TriggerNode trigger = new TriggerNode("ward_trigger", TriggerKind.ON_DAMAGE_TAKEN, 1, duration,
					Math.max(0.0, spells.wardAbsorptionHp));
			nodes.add(trigger);
			edges.add(new ProgramEdge("main", ProgramPort.TRIGGER, "ward_trigger"));
			if (bp.effect() != null) {
				EffectNode effect = new EffectNode("effect", bp.effect(), bp.mutation(), 1.0, true);
				nodes.add(effect);
				edges.add(new ProgramEdge("ward_trigger", ProgramPort.ACTION, "effect"));
			}
			if (aftershock) {
				addAftershock(nodes, edges, bp, spells, ProgramPort.NEXT);
			}
		} else if (WordRegistry.BLINK.equals(form)) {
			int[] distances = spells.blinkDistances;
			int index = Math.max(0, Math.min(distances.length - 1, rangeLevel));
			double distance = distances[index];
			EmitterNode emitter = new EmitterNode("main", EmitterKind.TELEPORT,
					0.0, 1, 1, 1.0, distance, 0.0, 0.0, 1, 0.0, 0.0, 0.0, areaRadius, distance,
					0, chain ? Math.max(0, Math.min(ServerConfig.HARD_MAX_CHAIN_JUMPS, spells.chainMaxJumps)) : 0,
					detonate ? areaRadius : 0.0,
					aftershock ? spells.quakeAftershockDelayTicks : 0,
					aftershock ? spells.quakeAftershockPotency : 0.0,
					false);
			nodes.add(emitter);
			ShapeNode shape = new ShapeNode("shape", ShapeKind.SELF, areaRadius, 0.0, 0.0, 0.0, 0.0, "self");
			nodes.add(shape);
			edges.add(new ProgramEdge("main", ProgramPort.SHAPE, "shape"));
			if (bp.effect() != null) {
				TimingNode arrival = TimingNode.delay("arrival", 1);
				nodes.add(arrival);
				edges.add(new ProgramEdge("main", ProgramPort.TIMING, "arrival"));
				EffectNode effect = new EffectNode("effect", bp.effect(), bp.mutation(), 1.0, false);
				nodes.add(effect);
				edges.add(new ProgramEdge("arrival", ProgramPort.NEXT, "effect"));
			}
			if (aftershock) {
				addAftershock(nodes, edges, bp, spells);
			}
		} else if (WordRegistry.BEAM.equals(form)) {
			int[] ranges = spells.beamRanges;
			double range = ranges[Math.max(0, Math.min(ranges.length - 1, rangeLevel))];
			EmitterNode emitter = new EmitterNode("main", EmitterKind.BEAM,
					0.0, 1, pierce ? pierceCap : 1, spells.pierceFalloff, range, spells.beamHitRadius,
					0.0, 1, 0.0, 0.0, 0.0, areaRadius, 0.0,
					0, chain ? Math.max(0, Math.min(ServerConfig.HARD_MAX_CHAIN_JUMPS, spells.chainMaxJumps)) : 0,
					detonate ? areaRadius : 0.0,
					aftershock ? spells.quakeAftershockDelayTicks : 0,
					aftershock ? spells.quakeAftershockPotency : 0.0,
					false);
			nodes.add(emitter);
			ShapeNode shape = new ShapeNode("shape", ShapeKind.LINE, areaRadius, range, 0.0, range,
					spells.beamHitRadius * 2.0, "aim");
			nodes.add(shape);
			edges.add(new ProgramEdge("main", ProgramPort.SHAPE, "shape"));
			addPrimaryEffect(nodes, edges, "main", ProgramPort.ACTION, bp, true);
			if (aftershock) {
				addAftershock(nodes, edges, bp, spells);
			}
		} else if (WordRegistry.CONE.equals(form)) {
			int[] ranges = spells.coneRanges;
			double range = ranges[Math.max(0, Math.min(ranges.length - 1, rangeLevel))];
			double[] angles = spells.coneHalfAnglesDegrees;
			double halfAngle = angles[Math.max(0, Math.min(angles.length - 1, sizeLevel))];
			if (WordRegistry.EMBER.equals(bp.effect()) && MutationRegistry.FLARE.equals(bp.mutation())) {
				halfAngle += spells.flareConeHalfAngleBonusDegrees;
			}
			EmitterNode emitter = new EmitterNode("main", EmitterKind.CONE,
					0.0, 1, coneCap, 1.0, range, 0.0, halfAngle, 1, 0.0, 0.0, 0.0, areaRadius, 0.0,
					0, chain ? Math.max(0, Math.min(ServerConfig.HARD_MAX_CHAIN_JUMPS, spells.chainMaxJumps)) : 0,
					detonate ? areaRadius : 0.0,
					aftershock ? spells.quakeAftershockDelayTicks : 0,
					aftershock ? spells.quakeAftershockPotency : 0.0,
					false);
			nodes.add(emitter);
			ShapeNode shape = new ShapeNode("shape", ShapeKind.CONE, areaRadius, range, halfAngle, range,
					0.0, "aim");
			nodes.add(shape);
			edges.add(new ProgramEdge("main", ProgramPort.SHAPE, "shape"));
			addPrimaryEffect(nodes, edges, "main", ProgramPort.ACTION, bp, true);
			if (aftershock) {
				addAftershock(nodes, edges, bp, spells);
			}
		} else if (WordRegistry.AURA.equals(form) || WordRegistry.ZONE.equals(form)
				|| WordRegistry.SIGIL.equals(form) || WordRegistry.SKYFALL.equals(form)) {
			addPersistentOrVolleyForm(nodes, edges, bp, spells, form, rangeLevel, sizeLevel, areaCap);
			if (aftershock) {
				addAftershock(nodes, edges, bp, spells);
			}
		} else {
			throw new IllegalArgumentException("Unsupported Form: " + form);
		}

		// Explicit root cost nodes mirror the exact legacy cost plan.
		CostPlan plan = ProgramCostRules.legacyPlan(bp, bal, cfg);
		if (plan.aetherCost() > 0) {
			CostNode cost = new CostNode("cost_aether", CostKind.AETHER, plan.aetherCost());
			nodes.add(cost);
			edges.add(new ProgramEdge("main", ProgramPort.COST, cost.id()));
		}
		if (plan.cooldownTicks() > 0) {
			CostNode cost = new CostNode("cost_cooldown", CostKind.COOLDOWN, plan.cooldownTicks());
			nodes.add(cost);
			edges.add(new ProgramEdge("main", ProgramPort.COST, cost.id()));
		}
		return new SpellProgram(SpellProgram.CURRENT_SCHEMA, "main", nodes, edges);
	}

	private static void addPersistentOrVolleyForm(
			List<ProgramNode> nodes,
			List<ProgramEdge> edges,
			Blueprint bp,
			ServerConfig.Spells spells,
			Identifier form,
			int rangeLevel,
			int sizeLevel,
			int areaCap
	) {
		double radius = newFormRadius(bp, spells, sizeLevel);
		boolean chain = bp.modifiers().contains(WordRegistry.CHAIN);
		int chainJumps = chain ? Math.max(0, Math.min(ServerConfig.HARD_MAX_CHAIN_JUMPS, spells.chainMaxJumps)) : 0;
		boolean detonate = bp.modifiers().contains(WordRegistry.DETONATE);
		if (WordRegistry.AURA.equals(form)) {
			EmitterNode emitter = new EmitterNode("main", EmitterKind.AURA,
					0.0, 1, areaCap, 1.0, 0.0, 0.0, 0.0, 1, 0.0, 0.0, 0.0, radius, 0.0,
					0, chainJumps, detonate ? radius : 0.0, 0, 0.0, false);
			nodes.add(emitter);
			ShapeNode shape = new ShapeNode("shape", ShapeKind.SELF, radius, 0.0, 0.0, 0.0, 0.0, "self");
			nodes.add(shape);
			edges.add(new ProgramEdge("main", ProgramPort.SHAPE, "shape"));
			TimingNode persist = TimingNode.persist("persist",
					Math.max(1, Math.min(ServerConfig.HARD_MAX_PROGRAM_DURATION_TICKS, spells.auraDefaultDurationTicks)),
					Math.max(1, Math.min(ServerConfig.HARD_MAX_PROGRAM_INTERVAL_TICKS, spells.auraDefaultIntervalTicks)));
			nodes.add(persist);
			edges.add(new ProgramEdge("main", ProgramPort.TIMING, persist.id()));
			addPrimaryEffect(nodes, edges, "main", ProgramPort.ACTION, bp, true);
		} else if (WordRegistry.ZONE.equals(form)) {
			double placement = Math.max(1.0, spells.zonePlacementRange + rangeLevel);
			EmitterNode emitter = new EmitterNode("main", EmitterKind.ZONE,
					0.0, 1, areaCap, 1.0, placement, 0.0, 0.0, 1, 0.0, 0.0, 0.0, radius, 0.0,
					0, chainJumps, detonate ? radius : 0.0, 0, 0.0, false);
			nodes.add(emitter);
			ShapeNode shape = new ShapeNode("shape", ShapeKind.ZONE, radius, placement, 0.0, 0.0, 0.0, "aim");
			nodes.add(shape);
			edges.add(new ProgramEdge("main", ProgramPort.SHAPE, "shape"));
			TimingNode persist = TimingNode.persist("persist",
					Math.max(1, Math.min(ServerConfig.HARD_MAX_PROGRAM_DURATION_TICKS, spells.zoneDefaultDurationTicks)),
					Math.max(1, Math.min(ServerConfig.HARD_MAX_PROGRAM_INTERVAL_TICKS, spells.zoneDefaultIntervalTicks)));
			nodes.add(persist);
			edges.add(new ProgramEdge("main", ProgramPort.TIMING, persist.id()));
			addPrimaryEffect(nodes, edges, "main", ProgramPort.ACTION, bp, true);
		} else if (WordRegistry.SIGIL.equals(form)) {
			double placement = Math.max(1.0, spells.sigilPlacementRange + rangeLevel);
			EmitterNode emitter = new EmitterNode("main", EmitterKind.SIGIL,
					0.0, 1, areaCap, 1.0, placement, 0.0, 0.0, 1, 0.0, 0.0, 0.0, radius, 0.0,
					0, chainJumps, detonate ? radius : 0.0, 0, 0.0, false);
			nodes.add(emitter);
			ShapeNode shape = new ShapeNode("shape", ShapeKind.ZONE, radius, placement, 0.0, 0.0, 0.0, "aim");
			nodes.add(shape);
			edges.add(new ProgramEdge("main", ProgramPort.SHAPE, "shape"));
			if (spells.sigilArmDelayTicks > 0) {
				TimingNode arm = TimingNode.delay("arm", Math.min(ServerConfig.HARD_MAX_PROGRAM_DELAY_TICKS,
						spells.sigilArmDelayTicks));
				nodes.add(arm);
				edges.add(new ProgramEdge("main", ProgramPort.TIMING, arm.id()));
			}
			TimingNode persist = TimingNode.persist("persist",
					Math.max(1, Math.min(ServerConfig.HARD_MAX_PROGRAM_DURATION_TICKS,
							spells.sigilDefaultDurationTicks)), 10);
			nodes.add(persist);
			edges.add(new ProgramEdge("main", ProgramPort.TIMING, persist.id()));
			TriggerNode entry = new TriggerNode("entry", TriggerKind.ON_ENTER, 1, 0, 0.0);
			nodes.add(entry);
			edges.add(new ProgramEdge("main", ProgramPort.TRIGGER, entry.id()));
			addPrimaryEffect(nodes, edges, entry.id(), ProgramPort.ACTION, bp, true);
		} else {
			int count = Math.max(1, Math.min(64,
					spells.skyfallBaseCount + spells.skyfallSizeCountBonus * Math.max(0, sizeLevel)));
			double spacing = Math.max(1.0, spells.skyfallSpacing + rangeLevel);
			double height = Math.max(1.0, spells.skyfallHeight);
			double aimRange = Math.max(8.0, spells.zonePlacementRange);
			EmitterNode emitter = new EmitterNode("main", EmitterKind.SKYFALL,
					0.0, 1, areaCap, 1.0, aimRange, 0.0, 0.0, count, spacing, height, 0.0, radius, 0.0,
					0, chainJumps, detonate ? radius : 0.0, 0, 0.0, false);
			nodes.add(emitter);
			ShapeNode shape = new ShapeNode("shape", ShapeKind.SPHERE, radius, aimRange, 0.0, 0.0, 0.0, "aim");
			nodes.add(shape);
			edges.add(new ProgramEdge("main", ProgramPort.SHAPE, "shape"));
			addPrimaryEffect(nodes, edges, "main", ProgramPort.ACTION, bp, true);
		}
	}

	private static double newFormRadius(Blueprint bp, ServerConfig.Spells spells, int sizeLevel) {
		if (bp.effect() == null) {
			return 0.0;
		}
		double radius;
		if (WordRegistry.VORTEX.equals(bp.effect())) {
			radius = spells.vortexDefaultRadius + Math.max(0, sizeLevel);
		} else {
			double base = switch (bp.form().getPath()) {
				case "aura" -> spells.auraBaseRadius;
				case "zone" -> spells.zoneBaseRadius;
				case "sigil" -> spells.sigilBaseRadius;
				case "skyfall" -> spells.skyfallBaseRadius;
				default -> 2.0;
			};
			radius = base + Math.max(0, sizeLevel);
		}
		if (WordRegistry.EMBER.equals(bp.effect()) && MutationRegistry.FLARE.equals(bp.mutation())) {
			radius += spells.flareBonusRadius;
		}
		if (WordRegistry.QUAKE.equals(bp.effect())) {
			radius += spells.quakeBaseRadius;
		}
		if (bp.modifiers().contains(WordRegistry.DETONATE)) {
			radius += spells.detonateBonusRadius;
		}
		double cap = Double.isFinite(spells.maxAreaRadius) && spells.maxAreaRadius > 0.0
				? Math.min(ServerConfig.HARD_MAX_AREA_RADIUS_CAP, spells.maxAreaRadius) : 8.0;
		return Math.max(0.0, Math.min(cap, radius));
	}

	private static void addPrimaryEffect(List<ProgramNode> nodes, List<ProgramEdge> edges, String parent,
			ProgramPort port, Blueprint bp, boolean primary) {
		if (bp.effect() == null) {
			return;
		}
		EffectNode effect = new EffectNode("effect", bp.effect(), bp.mutation(), 1.0, primary);
		nodes.add(effect);
		edges.add(new ProgramEdge(parent, port, "effect"));
	}

	private static void addAftershock(List<ProgramNode> nodes, List<ProgramEdge> edges, Blueprint bp,
			ServerConfig.Spells spells) {
		addAftershock(nodes, edges, bp, spells, ProgramPort.TIMING);
	}

	private static void addAftershock(List<ProgramNode> nodes, List<ProgramEdge> edges, Blueprint bp,
			ServerConfig.Spells spells, ProgramPort port) {
		TimingNode delay = TimingNode.delay("aftershock_delay", Math.max(1, spells.quakeAftershockDelayTicks));
		nodes.add(delay);
		edges.add(new ProgramEdge("main", port, delay.id()));
		if (bp.effect() != null) {
			EffectNode echo = new EffectNode("aftershock_effect", bp.effect(), bp.mutation(),
					Math.max(0.01, Math.min(4.0, spells.quakeAftershockPotency)), false);
			nodes.add(echo);
			edges.add(new ProgramEdge(delay.id(), ProgramPort.NEXT, echo.id()));
		}
	}

	private static double legacyAreaRadius(Blueprint bp, ServerConfig config) {
		if (bp.effect() == null) {
			return 0.0;
		}
		ServerConfig.Spells spells = config.spells;
		double radius;
		if (WordRegistry.VORTEX.equals(bp.effect())) {
			radius = spells.vortexDefaultRadius + Math.max(0, bp.sizeLevel());
			if (MutationRegistry.COLLAPSE.equals(bp.mutation())) {
				radius += spells.vortexCollapseRadiusBonus;
			}
		} else {
			int[] radii = spells.sizeRadii;
			int index = Math.max(0, Math.min(radii.length - 1, bp.sizeLevel()));
			radius = radii[index];
			if (MutationRegistry.FLARE.equals(bp.mutation())) {
				radius += spells.flareBonusRadius;
			}
			if (WordRegistry.QUAKE.equals(bp.effect())) {
				radius += spells.quakeBaseRadius;
			}
		}
		if (bp.modifiers().contains(WordRegistry.DETONATE)) {
			radius += spells.detonateBonusRadius;
		}
		double cap = Double.isFinite(spells.maxAreaRadius) && spells.maxAreaRadius > 0.0
				? Math.min(ServerConfig.HARD_MAX_AREA_RADIUS_CAP, spells.maxAreaRadius) : 8.0;
		return Math.max(0.0, Math.min(cap, radius));
	}
}
