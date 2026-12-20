package dev.voicesorcery.recipe;

import java.util.ArrayList;
import java.util.List;

import dev.voicesorcery.program.SpellProgram;
import dev.voicesorcery.program.SpellProgramBuilder;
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
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

/** Pure authoring-only recipe graph builders composed from ordinary typed primitives. */
final class RecipeGraphs {
	private RecipeGraphs() {
	}

	// ---------- Shared selection helpers ----------

	private static Identifier effect(SpellRecipeSelection selection) {
		Identifier effect = selection.effect();
		return effect == null ? WordRegistry.EMBER : effect;
	}

	private static @Nullable Identifier mutation(SpellRecipeSelection selection) {
		return selection.mutation();
	}

	private static int ticks(double seconds) {
		return Math.max(1, (int) Math.round(seconds * 20.0));
	}

	private static void applyToll(SpellProgramBuilder builder, SpellRecipeSelection selection) {
		double toll = selection.number("toll", 0.0);
		if (toll > 0.0) {
			builder.cost(new CostNode("cost_toll", CostKind.HEALTH_TOLL, toll));
		}
	}

	private static TriggerKind triggerKind(String raw, TriggerKind fallback) {
		if (raw == null || raw.isBlank()) {
			return fallback;
		}
		try {
			return TriggerKind.valueOf(raw.trim().toUpperCase(java.util.Locale.ROOT));
		} catch (IllegalArgumentException exception) {
			return fallback;
		}
	}

	// ---------- Form family recipes ----------

	static SpellProgram flick(SpellRecipeSelection selection) {
		SpellProgramBuilder builder = SpellProgramBuilder.program().entryEmitter(EmitterKind.PROJECTILE);
		String entry = builder.entryId();
		int targets = selection.integer("targets", 1);
		int split = selection.integer("split_children", 0);
		int chain = selection.integer("chain_jumps", 0);
		double radius = selection.number("radius", 0.0);
		double speed = selection.number("speed", 1.5);
		int lifetime = ticks(selection.number("lifetime_seconds", 4.0));
		double detonate = selection.number("detonate_radius", 0.0);
		builder.withParam(entry, "speed", speed)
				.withParam(entry, "lifetimeTicks", lifetime)
				.withParam(entry, "maxTargets", targets)
				.withParam(entry, "falloff", targets > 1 ? 0.7 : 1.0)
				.withParam(entry, "radius", radius)
				.withParam(entry, "splitChildren", split)
				.withParam(entry, "chainJumps", chain)
				.withParam(entry, "detonateRadius", detonate);
		boolean seek = selection.bool("seek", false);
		double seekRange = selection.number("seek_range", 24.0);
		ShapeKind shapeKind = seek ? ShapeKind.SEEK : (radius > 0.0 ? ShapeKind.SPHERE : ShapeKind.POINT);
		builder.select(entry).shape(new ShapeNode("shape", shapeKind, radius,
				seek ? seekRange : 0.0, 0.0, 0.0, 0.0, "aim"));
		int charge = selection.integer("charge", 0);
		String effectParent = entry;
		if (charge > 0) {
			builder.select(entry).timing(new TimingNode("charge", TimingKind.CHARGE, charge, 0, 0, 1));
			effectParent = "charge";
		}
		boolean repeat = selection.bool("repeat", false);
		if (repeat) {
			int repeatCount = selection.integer("repeat_count", 2);
			int repeatInterval = Math.max(1, selection.integer("repeat_interval", 20));
			builder.select(entry).timing(new TimingNode("repeat", TimingKind.REPEAT, 0, 0,
					repeatInterval, repeatCount));
		}
		builder.select(effectParent).effect(new EffectNode("effect", effect(selection), mutation(selection), 1.0, true));
		applyToll(builder, selection);
		return builder.build();
	}

	static SpellProgram ward(SpellRecipeSelection selection) {
		int duration = ticks(selection.number("duration_seconds", 5.0));
		int interval = ticks(selection.number("interval_seconds", 1.0));
		TriggerKind kind = triggerKind(selection.string("trigger", "on_damage_taken"), TriggerKind.ON_DAMAGE_TAKEN);
		double absorption = kind == TriggerKind.ON_DAMAGE_TAKEN ? selection.number("absorption_hp", 4.0) : 0.0;
		int maxFires = selection.integer("max_fires", 3);
		SpellProgramBuilder builder = SpellProgramBuilder.program()
				.entryNode(new TimingNode("ward_persist", TimingKind.PERSIST, 0, duration, interval, 1));
		builder.trigger(new TriggerNode("ward_trigger", kind, maxFires, duration, absorption));
		builder.effect(new EffectNode("effect", effect(selection), mutation(selection), 1.0, true));
		applyToll(builder, selection);
		return builder.build();
	}

	static SpellProgram blink(SpellRecipeSelection selection) {
		SpellProgramBuilder builder = SpellProgramBuilder.program().entryEmitter(EmitterKind.TELEPORT);
		String entry = builder.entryId();
		double distance = selection.number("distance", 15.0);
		double radius = selection.number("radius", 0.0);
		int chain = selection.integer("chain_jumps", 0);
		double detonate = selection.number("detonate_radius", 0.0);
		builder.withParam(entry, "radius", radius)
				.withParam(entry, "range", distance)
				.withParam(entry, "distance", distance)
				.withParam(entry, "chainJumps", chain)
				.withParam(entry, "detonateRadius", detonate);
		builder.select(entry).shape(new ShapeNode("shape", ShapeKind.SELF, radius, 0.0, 0.0, 0.0, 0.0, "self"));
		int delay = Math.max(1, selection.integer("delay_ticks", 1));
		builder.select(entry).timing(new TimingNode("arrival", TimingKind.DELAY, delay, 0, 0, 1));
		builder.effect(new EffectNode("effect", effect(selection), mutation(selection), 1.0, true));
		applyToll(builder, selection);
		return builder.build();
	}

	static SpellProgram beam(SpellRecipeSelection selection) {
		SpellProgramBuilder builder = SpellProgramBuilder.program().entryEmitter(EmitterKind.BEAM);
		String entry = builder.entryId();
		double range = selection.number("range", 12.0);
		double hitRadius = selection.number("hit_radius", 0.35);
		int targets = selection.integer("targets", 1);
		int chain = selection.integer("chain_jumps", 0);
		double detonate = selection.number("detonate_radius", 0.0);
		builder.withParam(entry, "maxTargets", targets)
				.withParam(entry, "falloff", targets > 1 ? 0.7 : 1.0)
				.withParam(entry, "range", range)
				.withParam(entry, "hitRadius", hitRadius)
				.withParam(entry, "chainJumps", chain)
				.withParam(entry, "detonateRadius", detonate);
		boolean seek = selection.bool("seek", false);
		double seekRange = selection.number("seek_range", 24.0);
		if (seek) {
			builder.select(entry).shape(new ShapeNode("shape", ShapeKind.SEEK, 0.0, seekRange,
					0.0, 0.0, 0.0, "aim"));
		} else {
			builder.select(entry).shape(new ShapeNode("shape", ShapeKind.LINE, 0.0, range,
					0.0, range, hitRadius * 2.0, "aim"));
		}
		int charge = selection.integer("charge", 0);
		String effectParent = entry;
		if (charge > 0) {
			builder.select(entry).timing(new TimingNode("charge", TimingKind.CHARGE, charge, 0, 0, 1));
			effectParent = "charge";
		}
		builder.select(effectParent).effect(new EffectNode("effect", effect(selection), mutation(selection), 1.0, true));
		applyToll(builder, selection);
		return builder.build();
	}

	static SpellProgram cone(SpellRecipeSelection selection) {
		SpellProgramBuilder builder = SpellProgramBuilder.program().entryEmitter(EmitterKind.CONE);
		String entry = builder.entryId();
		double range = selection.number("range", 4.0);
		double halfAngle = selection.number("half_angle", 30.0);
		int maxTargets = selection.integer("max_targets", 6);
		int chain = selection.integer("chain_jumps", 0);
		builder.withParam(entry, "maxTargets", maxTargets)
				.withParam(entry, "range", range)
				.withParam(entry, "halfAngleDegrees", halfAngle)
				.withParam(entry, "chainJumps", chain);
		builder.select(entry).shape(new ShapeNode("shape", ShapeKind.CONE, 0.0, range,
				halfAngle, range, 0.0, "aim"));
		int charge = selection.integer("charge", 0);
		String effectParent = entry;
		if (charge > 0) {
			builder.select(entry).timing(new TimingNode("charge", TimingKind.CHARGE, charge, 0, 0, 1));
			effectParent = "charge";
		}
		builder.select(effectParent).effect(new EffectNode("effect", effect(selection), mutation(selection), 1.0, true));
		applyToll(builder, selection);
		return builder.build();
	}

	static SpellProgram aura(SpellRecipeSelection selection) {
		SpellProgramBuilder builder = SpellProgramBuilder.program().entryEmitter(EmitterKind.AURA);
		String entry = builder.entryId();
		double radius = selection.number("radius", 3.0);
		int maxTargets = selection.integer("max_targets", 4);
		int chain = selection.integer("chain_jumps", 0);
		double detonate = selection.number("detonate_radius", 0.0);
		builder.withParam(entry, "radius", radius)
				.withParam(entry, "maxTargets", maxTargets)
				.withParam(entry, "chainJumps", chain)
				.withParam(entry, "detonateRadius", detonate);
		builder.select(entry).shape(new ShapeNode("shape", ShapeKind.SELF, radius, 0.0, 0.0, 0.0, 0.0, "self"));
		int duration = ticks(selection.number("duration_seconds", 5.0));
		int interval = ticks(selection.number("interval_seconds", 1.0));
		builder.select(entry).timing(new TimingNode("persist", TimingKind.PERSIST, 0, duration, interval, 1));
		TriggerKind trigger = triggerKind(selection.string("trigger", "each_tick"), TriggerKind.EACH_TICK);
		int maxFires = selection.integer("max_fires", 8);
		builder.select(entry).trigger(new TriggerNode("trigger", trigger, maxFires, 0, 0.0));
		builder.effect(new EffectNode("effect", effect(selection), mutation(selection), 1.0, true));
		applyToll(builder, selection);
		return builder.build();
	}

	static SpellProgram zone(SpellRecipeSelection selection) {
		SpellProgramBuilder builder = SpellProgramBuilder.program().entryEmitter(EmitterKind.ZONE);
		String entry = builder.entryId();
		double radius = selection.number("radius", 3.0);
		double placement = selection.number("placement_range", 16.0);
		int maxTargets = selection.integer("max_targets", 4);
		int chain = selection.integer("chain_jumps", 0);
		double detonate = selection.number("detonate_radius", 0.0);
		builder.withParam(entry, "range", placement)
				.withParam(entry, "radius", radius)
				.withParam(entry, "maxTargets", maxTargets)
				.withParam(entry, "chainJumps", chain)
				.withParam(entry, "detonateRadius", detonate);
		builder.select(entry).shape(new ShapeNode("shape", ShapeKind.ZONE, radius, placement,
				0.0, 0.0, 0.0, "aim"));
		int duration = ticks(selection.number("duration_seconds", 5.0));
		int interval = ticks(selection.number("interval_seconds", 1.0));
		builder.select(entry).timing(new TimingNode("persist", TimingKind.PERSIST, 0, duration, interval, 1));
		TriggerKind trigger = triggerKind(selection.string("trigger", "each_tick"), TriggerKind.EACH_TICK);
		int maxFires = selection.integer("max_fires", 8);
		builder.select(entry).trigger(new TriggerNode("trigger", trigger, maxFires, 0, 0.0));
		builder.effect(new EffectNode("effect", effect(selection), mutation(selection), 1.0, true));
		applyToll(builder, selection);
		return builder.build();
	}

	static SpellProgram sigil(SpellRecipeSelection selection) {
		SpellProgramBuilder builder = SpellProgramBuilder.program().entryEmitter(EmitterKind.SIGIL);
		String entry = builder.entryId();
		double radius = selection.number("radius", 2.5);
		double placement = selection.number("placement_range", 16.0);
		int chain = selection.integer("chain_jumps", 0);
		double detonate = selection.number("detonate_radius", 0.0);
		builder.withParam(entry, "range", placement)
				.withParam(entry, "radius", radius)
				.withParam(entry, "chainJumps", chain)
				.withParam(entry, "detonateRadius", detonate);
		builder.select(entry).shape(new ShapeNode("shape", ShapeKind.ZONE, radius, placement,
				0.0, 0.0, 0.0, "aim"));
		int armDelay = (int) Math.round(selection.number("arm_delay_seconds", 1.0) * 20.0);
		if (armDelay > 0) {
			builder.select(entry).timing(new TimingNode("arm_delay", TimingKind.DELAY,
					Math.max(1, armDelay), 0, 0, 1));
		}
		int duration = ticks(selection.number("duration_seconds", 3.0));
		int interval = ticks(selection.number("interval_seconds", 1.0));
		builder.select(entry).timing(new TimingNode("persist", TimingKind.PERSIST, 0, duration, interval, 1));
		TriggerKind trigger = triggerKind(selection.string("trigger", "on_enter"), TriggerKind.ON_ENTER);
		int maxFires = selection.integer("max_fires", 1);
		builder.select(entry).trigger(new TriggerNode("entry", trigger, maxFires, 0, 0.0));
		builder.effect(new EffectNode("effect", effect(selection), mutation(selection), 1.0, true));
		applyToll(builder, selection);
		return builder.build();
	}

	static SpellProgram skyfall(SpellRecipeSelection selection) {
		SpellProgramBuilder builder = SpellProgramBuilder.program().entryEmitter(EmitterKind.SKYFALL);
		String entry = builder.entryId();
		int count = selection.integer("count", 4);
		double radius = selection.number("radius", 2.0);
		double spacing = selection.number("spacing", 2.0);
		double height = selection.number("height", 10.0);
		double aimRange = selection.number("aim_range", 16.0);
		int maxTargets = selection.integer("max_targets", 8);
		int chain = selection.integer("chain_jumps", 0);
		double detonate = selection.number("detonate_radius", 0.0);
		builder.withParam(entry, "count", count)
				.withParam(entry, "radius", radius)
				.withParam(entry, "spacing", spacing)
				.withParam(entry, "height", height)
				.withParam(entry, "range", aimRange)
				.withParam(entry, "maxTargets", maxTargets)
				.withParam(entry, "chainJumps", chain)
				.withParam(entry, "detonateRadius", detonate);
		boolean seek = selection.bool("seek", false);
		double seekRange = selection.number("seek_range", 24.0);
		if (seek) {
			builder.select(entry).shape(new ShapeNode("shape", ShapeKind.SEEK, 0.0, seekRange,
					0.0, 0.0, 0.0, "aim"));
		} else {
			builder.select(entry).shape(new ShapeNode("shape", ShapeKind.SPHERE, radius, aimRange,
					0.0, 0.0, 0.0, "aim"));
		}
		int charge = selection.integer("charge", 0);
		String effectParent = entry;
		if (charge > 0) {
			builder.select(entry).timing(new TimingNode("charge", TimingKind.CHARGE, charge, 0, 0, 1));
			effectParent = "charge";
		}
		builder.select(effectParent).effect(new EffectNode("effect", effect(selection), mutation(selection), 1.0, true));
		applyToll(builder, selection);
		return builder.build();
	}

	// ---------- Reference / starter presets (defaults preserve pinned v0.2.0 outputs) ----------

	static SpellProgram starterFireDart(SpellRecipeSelection selection) {
		int targets = selection.integer("targets", 1);
		int lifetime = ticks(selection.number("lifetime_seconds", 4.0));
		double speed = selection.number("speed", 1.5);
		EmitterNode emitter = new EmitterNode("projectile", EmitterKind.PROJECTILE,
				speed, lifetime, targets, 1.0, 0.0, 0.0, 0.0,
				1, 0.0, 0.0, 0.0, 2.0, 0.0, 0, 0, 0.0, 0, 0.0, false);
		ShapeNode shape = new ShapeNode("shape", ShapeKind.POINT, 0.0, 8.0, 0.0, 8.0, 0.0, "aim");
		EffectNode effect = new EffectNode("effect", effect(selection), mutation(selection), 1.0, true);
		return new SpellProgram(SpellProgram.CURRENT_SCHEMA, "projectile",
				List.of(emitter, shape, effect),
				List.of(new ProgramEdge("projectile", ProgramPort.SHAPE, "shape"),
						new ProgramEdge("shape", ProgramPort.ACTION, "effect")));
	}

	static SpellProgram starterGustCone(SpellRecipeSelection selection) {
		double range = selection.number("range", 4.0);
		double halfAngle = selection.number("half_angle", 30.0);
		int maxTargets = selection.integer("max_targets", 6);
		EmitterNode emitter = new EmitterNode("cone", EmitterKind.CONE,
				0.0, 1, maxTargets, 1.0, range, 0.0, halfAngle,
				1, 0.0, 0.0, 0.0, 2.0, 0.0, 0, 0, 0.0, 0, 0.0, false);
		ShapeNode shape = new ShapeNode("shape", ShapeKind.CONE, 0.0, range,
				halfAngle, range, 0.0, "aim");
		EffectNode effect = new EffectNode("effect", effect(selection), mutation(selection), 1.0, true);
		return new SpellProgram(SpellProgram.CURRENT_SCHEMA, "cone",
				List.of(emitter, shape, effect),
				List.of(new ProgramEdge("cone", ProgramPort.SHAPE, "shape"),
						new ProgramEdge("shape", ProgramPort.ACTION, "effect")));
	}

	static SpellProgram meteorStorm(SpellRecipeSelection selection) {
		double zoneRadius = selection.number("radius", 3.0);
		int duration = ticks(selection.number("duration_seconds", 1.0));
		int volleyCount = selection.integer("skyfall_count", 3);
		double skyfallRadius = selection.number("skyfall_radius", 2.0);
		double skyfallSpacing = selection.number("spacing", 2.0);
		Identifier fx = effect(selection);
		Identifier mut = mutation(selection);
		EmitterNode zone = emitter("zone", EmitterKind.ZONE, 0.0, 1, 8, 1.0, 8.0, 0.0, 0.0,
				1, 0.0, 0.0, 0.0, zoneRadius, 0.0, 0, 0, 0.0, 0, 0.0, false);
		ShapeNode zoneShape = new ShapeNode("zone_shape", ShapeKind.POINT, zoneRadius, 8.0, 0.0, 0.0, 0.0, "aim");
		TimingNode persist = new TimingNode("persist", TimingKind.PERSIST, 0, duration, 20, 1);
		TriggerNode periodic = new TriggerNode("volley_tick", TriggerKind.EACH_TICK, 2, 0, 0.0);
		TimingNode repeat = new TimingNode("volley_repeat", TimingKind.REPEAT, 0, 0, 10, 1);
		EmitterNode skyfall = emitter("skyfall", EmitterKind.SKYFALL, 0.0, 1, 2, 1.0, 12.0, 0.0, 0.0,
				volleyCount, skyfallSpacing, 10.0, 0.0, skyfallRadius, 0.0, 0, 0, 0.0, 0, 0.0, false);
		ShapeNode impactShape = new ShapeNode("impact_shape", ShapeKind.POINT, skyfallRadius, 0.0,
				0.0, 0.0, 0.0, "aim");
		EffectNode ember = new EffectNode("ember", fx, mut, 1.0, true);
		CostNode toll = new CostNode("cost_aether", CostKind.AETHER, 4.0);
		List<ProgramNode> nodes = List.of(zone, zoneShape, persist, periodic, repeat, skyfall, impactShape, ember, toll);
		List<ProgramEdge> edges = List.of(
				new ProgramEdge("zone", ProgramPort.SHAPE, "zone_shape"),
				new ProgramEdge("zone", ProgramPort.TIMING, "persist"),
				new ProgramEdge("zone", ProgramPort.TRIGGER, "volley_tick"),
				new ProgramEdge("volley_tick", ProgramPort.ACTION, "volley_repeat"),
				new ProgramEdge("volley_repeat", ProgramPort.NEXT, "skyfall"),
				new ProgramEdge("skyfall", ProgramPort.SHAPE, "impact_shape"),
				new ProgramEdge("skyfall", ProgramPort.ACTION, "ember"),
				new ProgramEdge("zone", ProgramPort.COST, "cost_aether"));
		return new SpellProgram(SpellProgram.CURRENT_SCHEMA, "zone", nodes, edges);
	}

	static SpellProgram chargedBeam(SpellRecipeSelection selection) {
		int targets = selection.integer("targets", 3);
		int chargeTicks = selection.integer("charge", 20);
		double range = selection.number("range", 16.0);
		Identifier fx = effect(selection);
		Identifier mut = mutation(selection);
		EmitterNode beam = emitter("beam", EmitterKind.BEAM, 0.0, 1, targets, 0.7, range, 0.35, 0.0,
				1, 0.0, 0.0, 0.0, 3.0, 0.0, 0, 0, 0.0, 0, 0.0, false);
		ShapeNode line = new ShapeNode("line", ShapeKind.LINE, 0.0, range, 0.0, range, 0.7, "aim");
		if (chargeTicks > 0) {
			TimingNode charge = new TimingNode("charge", TimingKind.CHARGE, chargeTicks, 0, 0, 1);
			EffectNode effect = new EffectNode("shock", fx, mut, 1.0, true);
			return new SpellProgram(SpellProgram.CURRENT_SCHEMA, "beam", List.of(beam, line, charge, effect), List.of(
					new ProgramEdge("beam", ProgramPort.SHAPE, "line"),
					new ProgramEdge("beam", ProgramPort.TIMING, "charge"),
					new ProgramEdge("charge", ProgramPort.NEXT, "shock")));
		}
		EffectNode effect = new EffectNode("shock", fx, mut, 1.0, true);
		return new SpellProgram(SpellProgram.CURRENT_SCHEMA, "beam", List.of(beam, line, effect), List.of(
				new ProgramEdge("beam", ProgramPort.SHAPE, "line"),
				new ProgramEdge("beam", ProgramPort.ACTION, "shock")));
	}

	static SpellProgram tollSanctum(SpellRecipeSelection selection) {
		double radius = selection.number("radius", 3.0);
		int duration = ticks(selection.number("duration_seconds", 5.0));
		int interval = ticks(selection.number("interval_seconds", 1.0));
		int maxFires = selection.integer("max_fires", 3);
		TriggerKind triggerKind = triggerKind(selection.string("trigger", "each_tick"), TriggerKind.EACH_TICK);
		double tollAmount = selection.number("toll", 2.0);
		Identifier fx = effect(selection);
		Identifier mut = mutation(selection);
		EmitterNode aura = emitter("aura", EmitterKind.AURA, 0.0, 1, 4, 1.0, 0.0, 0.0, 0.0,
				1, 0.0, 0.0, 0.0, radius, 0.0, 0, 0, 0.0, 0, 0.0, false);
		ShapeNode self = new ShapeNode("self", ShapeKind.SELF, radius, 0.0, 0.0, 0.0, 0.0, "self");
		TimingNode persist = new TimingNode("persist", TimingKind.PERSIST, 0, duration, interval, 1);
		TriggerNode tick = new TriggerNode("sanctum_tick", triggerKind, maxFires, 0, 0.0);
		EffectNode rime = new EffectNode("rime", fx, mut, 1.0, true);
		if (tollAmount > 0.0) {
			CostNode toll = new CostNode("health_toll", CostKind.HEALTH_TOLL, tollAmount);
			return new SpellProgram(SpellProgram.CURRENT_SCHEMA, "aura",
					List.of(aura, self, persist, tick, rime, toll), List.of(
							new ProgramEdge("aura", ProgramPort.SHAPE, "self"),
							new ProgramEdge("aura", ProgramPort.TIMING, "persist"),
							new ProgramEdge("aura", ProgramPort.TRIGGER, "sanctum_tick"),
							new ProgramEdge("sanctum_tick", ProgramPort.ACTION, "rime"),
							new ProgramEdge("aura", ProgramPort.COST, "health_toll")));
		}
		return new SpellProgram(SpellProgram.CURRENT_SCHEMA, "aura",
				List.of(aura, self, persist, tick, rime), List.of(
						new ProgramEdge("aura", ProgramPort.SHAPE, "self"),
						new ProgramEdge("aura", ProgramPort.TIMING, "persist"),
						new ProgramEdge("aura", ProgramPort.TRIGGER, "sanctum_tick"),
						new ProgramEdge("sanctum_tick", ProgramPort.ACTION, "rime")));
	}

	static SpellProgram frostTrap(SpellRecipeSelection selection) {
		double radius = selection.number("radius", 2.5);
		int armTicks = (int) Math.round(selection.number("arm_delay_seconds", 1.0) * 20.0);
		int duration = ticks(selection.number("duration_seconds", 3.0));
		int maxFires = selection.integer("max_fires", 1);
		TriggerKind triggerKind = triggerKind(selection.string("trigger", "on_enter"), TriggerKind.ON_ENTER);
		Identifier fx = effect(selection);
		Identifier mut = mutation(selection);
		EmitterNode sigil = emitter("sigil", EmitterKind.SIGIL, 0.0, 1, 2, 1.0, 16.0, 0.0, 0.0,
				1, 0.0, 0.0, 0.0, radius, 0.0, 0, 0, 0.0, 0, 0.0, false);
		ShapeNode zone = new ShapeNode("zone", ShapeKind.POINT, radius, 16.0, 0.0, 0.0, 0.0, "aim");
		TimingNode persist = new TimingNode("persist", TimingKind.PERSIST, 0, duration, 20, 1);
		TriggerNode entry = new TriggerNode("entry", triggerKind, maxFires, 0, 0.0);
		EffectNode rime = new EffectNode("rime", fx, mut, 1.0, true);
		if (armTicks > 0) {
			TimingNode arm = new TimingNode("arm_delay", TimingKind.DELAY, armTicks, 0, 0, 1);
			return new SpellProgram(SpellProgram.CURRENT_SCHEMA, "sigil",
					List.of(sigil, zone, arm, persist, entry, rime), List.of(
							new ProgramEdge("sigil", ProgramPort.SHAPE, "zone"),
							new ProgramEdge("sigil", ProgramPort.TIMING, "arm_delay"),
							new ProgramEdge("sigil", ProgramPort.TIMING, "persist"),
							new ProgramEdge("sigil", ProgramPort.TRIGGER, "entry"),
							new ProgramEdge("entry", ProgramPort.ACTION, "rime")));
		}
		return new SpellProgram(SpellProgram.CURRENT_SCHEMA, "sigil",
				List.of(sigil, zone, persist, entry, rime), List.of(
						new ProgramEdge("sigil", ProgramPort.SHAPE, "zone"),
						new ProgramEdge("sigil", ProgramPort.TIMING, "persist"),
						new ProgramEdge("sigil", ProgramPort.TRIGGER, "entry"),
						new ProgramEdge("entry", ProgramPort.ACTION, "rime")));
	}

	static SpellProgram vortexCrucible(SpellRecipeSelection selection) {
		double radius = selection.number("radius", 3.5);
		int duration = ticks(selection.number("duration_seconds", 1.0));
		int maxFires = selection.integer("max_fires", 2);
		Identifier fx = effect(selection);
		Identifier mut = mutation(selection);
		EmitterNode zone = emitter("zone", EmitterKind.ZONE, 0.0, 1, 2, 1.0, 8.0, 0.0, 0.0,
				1, 0.0, 0.0, 0.0, radius, 0.0, 0, 0, 0.0, 0, 0.0, false);
		ShapeNode shape = new ShapeNode("zone_shape", ShapeKind.POINT, radius, 8.0, 0.0, 0.0, 0.0, "aim");
		TimingNode persist = new TimingNode("persist", TimingKind.PERSIST, 0, duration, 20, 1);
		TimingNode repeat = new TimingNode("pulse_repeat", TimingKind.REPEAT, 0, 0, 20, 1);
		TriggerNode tick = new TriggerNode("crucible_tick", TriggerKind.EACH_TICK, maxFires, 0, 0.0);
		EffectNode vortex = new EffectNode("vortex", fx, mut, 1.0, true);
		EffectNode quake = new EffectNode("quake", WordRegistry.QUAKE, null, 0.6, false);
		return new SpellProgram(SpellProgram.CURRENT_SCHEMA, "zone",
				List.of(zone, shape, persist, repeat, tick, vortex, quake), List.of(
						new ProgramEdge("zone", ProgramPort.SHAPE, "zone_shape"),
						new ProgramEdge("zone", ProgramPort.TIMING, "persist"),
						new ProgramEdge("zone", ProgramPort.TIMING, "pulse_repeat"),
						new ProgramEdge("zone", ProgramPort.TRIGGER, "crucible_tick"),
						new ProgramEdge("crucible_tick", ProgramPort.ACTION, "vortex"),
						new ProgramEdge("vortex", ProgramPort.ACTION, "quake")));
	}

	static SpellProgram seekingArc(SpellRecipeSelection selection) {
		boolean seek = selection.bool("seek", true);
		double seekRange = selection.number("seek_range", 24.0);
		int chainJumps = selection.integer("chain_jumps", 2);
		Identifier fx = effect(selection);
		Identifier mut = mutation(selection);
		EmitterNode flick = emitter("flick", EmitterKind.PROJECTILE, 1.5, 80, 1, 1.0, 0.0, 0.0, 0.0,
				1, 0.0, 0.0, 0.0, 0.0, 0.0, 0, chainJumps, 0.0, 0, 0.0, false);
		ShapeNode shape = seek
				? new ShapeNode("seek", ShapeKind.SEEK, 0.0, seekRange, 0.0, 0.0, 0.0, "aim")
				: new ShapeNode("seek", ShapeKind.POINT, 0.0, 0.0, 0.0, 0.0, 0.0, "aim");
		EffectNode shock = new EffectNode("shock", fx, mut, 1.0, true);
		return new SpellProgram(SpellProgram.CURRENT_SCHEMA, "flick", List.of(flick, shape, shock), List.of(
				new ProgramEdge("flick", ProgramPort.SHAPE, "seek"),
				new ProgramEdge("flick", ProgramPort.ACTION, "shock")));
	}

	static SpellProgram thornWard(SpellRecipeSelection selection) {
		int duration = ticks(selection.number("duration_seconds", 5.0));
		int maxFires = selection.integer("max_fires", 3);
		int chainJumps = selection.integer("chain_jumps", 2);
		Identifier fx = effect(selection);
		Identifier mut = mutation(selection);
		TimingNode persist = new TimingNode("ward_persist", TimingKind.PERSIST, 0, duration, 20, 1);
		TriggerNode damaged = new TriggerNode("damage_taken", TriggerKind.ON_DAMAGE_TAKEN,
				maxFires, duration, 0.0);
		EmitterNode retaliate = emitter("retaliate", EmitterKind.PROJECTILE, 1.5, 60, 1, 1.0, 0.0, 0.0, 0.0,
				1, 0.0, 0.0, 0.0, 0.0, 0.0, 0, chainJumps, 0.0, 0, 0.0, false);
		ShapeNode point = new ShapeNode("point", ShapeKind.POINT, 0.0, 0.0, 0.0, 0.0, 0.0, "aim");
		EffectNode shock = new EffectNode("shock", fx, mut, 1.0, true);
		return new SpellProgram(SpellProgram.CURRENT_SCHEMA, "ward_persist",
				List.of(persist, damaged, retaliate, point, shock), List.of(
						new ProgramEdge("ward_persist", ProgramPort.TRIGGER, "damage_taken"),
						new ProgramEdge("damage_taken", ProgramPort.ACTION, "retaliate"),
						new ProgramEdge("retaliate", ProgramPort.SHAPE, "point"),
						new ProgramEdge("retaliate", ProgramPort.ACTION, "shock")));
	}

	static SpellProgram clusterShard(SpellRecipeSelection selection) {
		double radius = selection.number("radius", 2.0);
		int splitChildren = selection.integer("split_children", 2);
		double detonateRadius = selection.number("detonate_radius", 2.0);
		Identifier fx = effect(selection);
		Identifier mut = mutation(selection);
		EmitterNode flick = emitter("flick", EmitterKind.PROJECTILE, 1.5, 80, 1, 1.0, 0.0, 0.0, 0.0,
				1, 0.0, 0.0, 0.0, radius, 0.0, splitChildren, 0, detonateRadius, 0, 0.0, false);
		ShapeNode shape = new ShapeNode("shape", ShapeKind.SPHERE, radius, 0.0, 0.0, 0.0, 0.0, "aim");
		EffectNode rend = new EffectNode("rend", fx, mut, 1.0, true);
		return new SpellProgram(SpellProgram.CURRENT_SCHEMA, "flick", List.of(flick, shape, rend), List.of(
				new ProgramEdge("flick", ProgramPort.SHAPE, "shape"),
				new ProgramEdge("flick", ProgramPort.ACTION, "rend")));
	}

	static SpellProgram tempestCone(SpellRecipeSelection selection) {
		double range = selection.number("range", 6.0);
		double halfAngle = selection.number("half_angle", 40.0);
		int maxTargets = selection.integer("max_targets", 6);
		int chargeTicks = selection.integer("charge", 20);
		Identifier fx = effect(selection);
		Identifier mut = mutation(selection);
		EmitterNode cone = emitter("cone", EmitterKind.CONE, 0.0, 1, maxTargets, 1.0, range, 0.0, halfAngle,
				1, 0.0, 0.0, 0.0, 0.0, 0.0, 0, 0, 0.0, 0, 0.0, false);
		ShapeNode shape = new ShapeNode("shape", ShapeKind.CONE, 0.0, range, halfAngle, range, 0.0, "aim");
		if (chargeTicks > 0) {
			TimingNode charge = new TimingNode("charge", TimingKind.CHARGE, chargeTicks, 0, 0, 1);
			EffectNode gale = new EffectNode("gale", fx, mut, 1.0, true);
			return new SpellProgram(SpellProgram.CURRENT_SCHEMA, "cone", List.of(cone, shape, charge, gale), List.of(
					new ProgramEdge("cone", ProgramPort.SHAPE, "shape"),
					new ProgramEdge("cone", ProgramPort.TIMING, "charge"),
					new ProgramEdge("charge", ProgramPort.NEXT, "gale")));
		}
		EffectNode gale = new EffectNode("gale", fx, mut, 1.0, true);
		return new SpellProgram(SpellProgram.CURRENT_SCHEMA, "cone", List.of(cone, shape, gale), List.of(
				new ProgramEdge("cone", ProgramPort.SHAPE, "shape"),
				new ProgramEdge("cone", ProgramPort.ACTION, "gale")));
	}

	private static EmitterNode emitter(String id, EmitterKind kind, double speed, int lifetime, int maxTargets,
			double falloff, double range, double hitRadius, double halfAngle, int count, double spacing,
			double height, double width, double radius, double distance, int splitChildren, int chainJumps,
			double detonateRadius, int aftershockDelay, double aftershockPotency, boolean cantrip) {
		return new EmitterNode(id, kind, speed, lifetime, maxTargets, falloff, range, hitRadius, halfAngle,
				count, spacing, height, width, radius, distance, splitChildren, chainJumps, detonateRadius,
				aftershockDelay, aftershockPotency, cantrip);
	}
}
