package dev.voicesorcery.program;

import java.util.List;
import java.util.function.Supplier;

import dev.voicesorcery.program.SpellProgramBuilder.Kind;
import dev.voicesorcery.program.SpellProgramBuilder.Timing;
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

/**
 * Non-normative Advanced Forge templates built strictly from ordinary typed
 * nodes. Names/descriptions are UI labels only and never read by validation,
 * compilation, preview, persistence, or runtime. Embedded Trail remains
 * deferred because PERSIST is not a valid PROJECTILE timing composition in
 * the settled grammar (no special case is added to validation).
 */
public final class SpellcraftTemplates {
	public record Template(
			String id,
			String displayName,
			String description,
			boolean starter,
			boolean requiresMasters,
			Supplier<SpellProgram> builder
	) {
		public SpellProgram build() {
			return builder.get();
		}
	}

	private SpellcraftTemplates() {
	}

	public static List<Template> starters() {
		return List.of(
				new Template("starter_fire_dart", "Fire Dart",
						"Simple Flick projectile with Ember.", true, false,
						SpellcraftTemplates::fireDart),
				new Template("starter_gust_cone", "Gust Cone",
						"Short Cone blast with Gale.", true, false,
						SpellcraftTemplates::gustCone)
		);
	}

	public static List<Template> reference() {
		return List.of(
				new Template("meteor_storm", "Meteor Storm",
						"Persistent zone calls deterministic Skyfall volleys with Ember impacts.",
						false, true, SpellcraftTemplates::meteorStorm),
				new Template("charged_beam", "Charged Beam",
						"Charged beam with pierce and Shock.", false, false,
						SpellcraftTemplates::chargedBeam),
				new Template("toll_sanctum", "Toll Sanctum",
						"Owner aura pulses Rime at a bounded health toll.", false, false,
						SpellcraftTemplates::tollSanctum),
				new Template("frost_trap", "Frost Trap",
						"Delayed Sigil trap applies Rime on entry.", false, false,
						SpellcraftTemplates::frostTrap),
				new Template("vortex_crucible", "Vortex Crucible",
						"Persistent zone pulses Vortex and Quake control.", false, false,
						SpellcraftTemplates::vortexCrucible),
				new Template("seeking_arc", "Seeking Arc",
						"Seek-locked projectile with Shock and Chain.", false, false,
						SpellcraftTemplates::seekingArc),
				new Template("thorn_ward", "Thorn Ward",
						"Persistent owner trigger retaliates with a chained Shock projectile.",
						false, false, SpellcraftTemplates::thornWard),
				new Template("cluster_shard", "Cluster Shard",
						"Split Rend projectile with Detonate burst.", false, false,
						SpellcraftTemplates::clusterShard),
				new Template("tempest_cone", "Tempest Cone",
						"Charged Cone blast with Gale; Shout widens the cone with extra cost.",
						false, false, SpellcraftTemplates::tempestCone)
		);
	}

	public static List<Template> all() {
		List<Template> all = new java.util.ArrayList<>(starters());
		all.addAll(reference());
		return List.copyOf(all);
	}

	public static Template find(String id) {
		if (id == null) {
			return null;
		}
		for (Template template : all()) {
			if (template.id().equals(id)) {
				return template;
			}
		}
		return null;
	}

	// ---------- Starter builders ----------

	private static SpellProgram fireDart() {
		return SpellProgramBuilder.program()
				.entryEmitter(Kind.PROJECTILE)
				.shape(ShapeKind.POINT)
				.effect(WordRegistry.EMBER)
				.build();
	}

	private static SpellProgram gustCone() {
		return SpellProgramBuilder.program()
				.entryEmitter(Kind.CONE)
				.shape(ShapeKind.CONE)
				.effect(WordRegistry.GALE)
				.build();
	}

	// ---------- Reference builders (ordinary typed nodes) ----------

	private static SpellProgram meteorStorm() {
		EmitterNode zone = emitter("zone", EmitterKind.ZONE, 0.0, 1, 8, 1.0, 8.0, 0.0, 0.0,
				1, 0.0, 0.0, 0.0, 3.0, 0.0, 0, 0, 0.0, 0, 0.0, false);
		ShapeNode zoneShape = new ShapeNode("zone_shape", ShapeKind.ZONE, 3.0, 8.0, 0.0, 0.0, 0.0, "aim");
		TimingNode persist = new TimingNode("persist", TimingKind.PERSIST, 0, 60, 20, 1);
		TriggerNode periodic = new TriggerNode("volley_tick", TriggerKind.EACH_TICK, 2, 0, 0.0);
		TimingNode repeat = new TimingNode("volley_repeat", TimingKind.REPEAT, 0, 0, 10, 1);
		EmitterNode skyfall = emitter("skyfall", EmitterKind.SKYFALL, 0.0, 1, 2, 1.0, 12.0, 0.0, 0.0,
				3, 2.0, 10.0, 0.0, 2.0, 0.0, 0, 0, 0.0, 0, 0.0, false);
		ShapeNode impactShape = new ShapeNode("impact_shape", ShapeKind.SPHERE, 2.0, 0.0, 0.0, 0.0, 0.0, "aim");
		EffectNode ember = new EffectNode("ember", WordRegistry.EMBER, null, 1.0, true);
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

	private static SpellProgram chargedBeam() {
		EmitterNode beam = emitter("beam", EmitterKind.BEAM, 0.0, 1, 3, 0.7, 16.0, 0.35, 0.0,
				1, 0.0, 0.0, 0.0, 3.0, 0.0, 0, 0, 0.0, 0, 0.0, false);
		ShapeNode line = new ShapeNode("line", ShapeKind.LINE, 0.0, 16.0, 0.0, 16.0, 0.7, "aim");
		TimingNode charge = new TimingNode("charge", TimingKind.CHARGE, 20, 0, 0, 1);
		EffectNode shock = new EffectNode("shock", WordRegistry.SHOCK, null, 1.0, true);
		return new SpellProgram(SpellProgram.CURRENT_SCHEMA, "beam", List.of(beam, line, charge, shock), List.of(
				new ProgramEdge("beam", ProgramPort.SHAPE, "line"),
				new ProgramEdge("beam", ProgramPort.TIMING, "charge"),
				new ProgramEdge("charge", ProgramPort.NEXT, "shock")));
	}

	private static SpellProgram tollSanctum() {
		EmitterNode aura = emitter("aura", EmitterKind.AURA, 0.0, 1, 4, 1.0, 0.0, 0.0, 0.0,
				1, 0.0, 0.0, 0.0, 3.0, 0.0, 0, 0, 0.0, 0, 0.0, false);
		ShapeNode self = new ShapeNode("self", ShapeKind.SELF, 3.0, 0.0, 0.0, 0.0, 0.0, "self");
		TimingNode persist = new TimingNode("persist", TimingKind.PERSIST, 0, 100, 20, 1);
		TriggerNode tick = new TriggerNode("sanctum_tick", TriggerKind.EACH_TICK, 3, 0, 0.0);
		EffectNode rime = new EffectNode("rime", WordRegistry.RIME, null, 1.0, true);
		CostNode toll = new CostNode("health_toll", CostKind.HEALTH_TOLL, 2.0);
		return new SpellProgram(SpellProgram.CURRENT_SCHEMA, "aura",
				List.of(aura, self, persist, tick, rime, toll), List.of(
				new ProgramEdge("aura", ProgramPort.SHAPE, "self"),
				new ProgramEdge("aura", ProgramPort.TIMING, "persist"),
				new ProgramEdge("aura", ProgramPort.TRIGGER, "sanctum_tick"),
				new ProgramEdge("sanctum_tick", ProgramPort.ACTION, "rime"),
				new ProgramEdge("aura", ProgramPort.COST, "health_toll")));
	}

	private static SpellProgram frostTrap() {
		EmitterNode sigil = emitter("sigil", EmitterKind.SIGIL, 0.0, 1, 2, 1.0, 16.0, 0.0, 0.0,
				1, 0.0, 0.0, 0.0, 2.5, 0.0, 0, 0, 0.0, 0, 0.0, false);
		ShapeNode zone = new ShapeNode("zone", ShapeKind.ZONE, 2.5, 16.0, 0.0, 0.0, 0.0, "aim");
		TimingNode arm = new TimingNode("arm_delay", TimingKind.DELAY, 20, 0, 0, 1);
		TimingNode persist = new TimingNode("persist", TimingKind.PERSIST, 0, 60, 20, 1);
		TriggerNode entry = new TriggerNode("entry", TriggerKind.ON_ENTER, 1, 0, 0.0);
		EffectNode rime = new EffectNode("rime", WordRegistry.RIME, null, 1.0, true);
		return new SpellProgram(SpellProgram.CURRENT_SCHEMA, "sigil",
				List.of(sigil, zone, arm, persist, entry, rime), List.of(
				new ProgramEdge("sigil", ProgramPort.SHAPE, "zone"),
				new ProgramEdge("sigil", ProgramPort.TIMING, "arm_delay"),
				new ProgramEdge("sigil", ProgramPort.TIMING, "persist"),
				new ProgramEdge("sigil", ProgramPort.TRIGGER, "entry"),
				new ProgramEdge("entry", ProgramPort.ACTION, "rime")));
	}

	private static SpellProgram vortexCrucible() {
		EmitterNode zone = emitter("zone", EmitterKind.ZONE, 0.0, 1, 2, 1.0, 8.0, 0.0, 0.0,
				1, 0.0, 0.0, 0.0, 3.5, 0.0, 0, 0, 0.0, 0, 0.0, false);
		ShapeNode shape = new ShapeNode("zone_shape", ShapeKind.ZONE, 3.5, 8.0, 0.0, 0.0, 0.0, "aim");
		TimingNode persist = new TimingNode("persist", TimingKind.PERSIST, 0, 40, 20, 1);
		TimingNode repeat = new TimingNode("pulse_repeat", TimingKind.REPEAT, 0, 0, 20, 1);
		TriggerNode tick = new TriggerNode("crucible_tick", TriggerKind.EACH_TICK, 2, 0, 0.0);
		EffectNode vortex = new EffectNode("vortex", WordRegistry.VORTEX, MutationRegistry.CRUSH, 1.0, true);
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

	private static SpellProgram seekingArc() {
		EmitterNode flick = emitter("flick", EmitterKind.PROJECTILE, 1.5, 80, 1, 1.0, 0.0, 0.0, 0.0,
				1, 0.0, 0.0, 0.0, 0.0, 0.0, 0, 2, 0.0, 0, 0.0, false);
		ShapeNode seek = new ShapeNode("seek", ShapeKind.SEEK, 0.0, 24.0, 0.0, 0.0, 0.0, "aim");
		EffectNode shock = new EffectNode("shock", WordRegistry.SHOCK, null, 1.0, true);
		return new SpellProgram(SpellProgram.CURRENT_SCHEMA, "flick", List.of(flick, seek, shock), List.of(
				new ProgramEdge("flick", ProgramPort.SHAPE, "seek"),
				new ProgramEdge("flick", ProgramPort.ACTION, "shock")));
	}

	private static SpellProgram thornWard() {
		TimingNode persist = new TimingNode("ward_persist", TimingKind.PERSIST, 0, 100, 20, 1);
		TriggerNode damaged = new TriggerNode("damage_taken", TriggerKind.ON_DAMAGE_TAKEN, 3, 100, 0.0);
		EmitterNode retaliate = emitter("retaliate", EmitterKind.PROJECTILE, 1.5, 60, 1, 1.0, 0.0, 0.0, 0.0,
				1, 0.0, 0.0, 0.0, 0.0, 0.0, 0, 2, 0.0, 0, 0.0, false);
		ShapeNode point = new ShapeNode("point", ShapeKind.POINT, 0.0, 0.0, 0.0, 0.0, 0.0, "aim");
		EffectNode shock = new EffectNode("shock", WordRegistry.SHOCK, null, 1.0, true);
		return new SpellProgram(SpellProgram.CURRENT_SCHEMA, "ward_persist",
				List.of(persist, damaged, retaliate, point, shock), List.of(
				new ProgramEdge("ward_persist", ProgramPort.TRIGGER, "damage_taken"),
				new ProgramEdge("damage_taken", ProgramPort.ACTION, "retaliate"),
				new ProgramEdge("retaliate", ProgramPort.SHAPE, "point"),
				new ProgramEdge("retaliate", ProgramPort.ACTION, "shock")));
	}

	private static SpellProgram clusterShard() {
		EmitterNode flick = emitter("flick", EmitterKind.PROJECTILE, 1.5, 80, 1, 1.0, 0.0, 0.0, 0.0,
				1, 0.0, 0.0, 0.0, 2.0, 0.0, 2, 0, 2.0, 0, 0.0, false);
		ShapeNode shape = new ShapeNode("shape", ShapeKind.SPHERE, 2.0, 0.0, 0.0, 0.0, 0.0, "aim");
		EffectNode rend = new EffectNode("rend", WordRegistry.REND, null, 1.0, true);
		return new SpellProgram(SpellProgram.CURRENT_SCHEMA, "flick", List.of(flick, shape, rend), List.of(
				new ProgramEdge("flick", ProgramPort.SHAPE, "shape"),
				new ProgramEdge("flick", ProgramPort.ACTION, "rend")));
	}

	private static SpellProgram tempestCone() {
		EmitterNode cone = emitter("cone", EmitterKind.CONE, 0.0, 1, 6, 1.0, 6.0, 0.0, 40.0,
				1, 0.0, 0.0, 0.0, 0.0, 0.0, 0, 0, 0.0, 0, 0.0, false);
		ShapeNode shape = new ShapeNode("shape", ShapeKind.CONE, 0.0, 6.0, 40.0, 6.0, 0.0, "aim");
		TimingNode charge = new TimingNode("charge", TimingKind.CHARGE, 20, 0, 0, 1);
		EffectNode gale = new EffectNode("gale", WordRegistry.GALE, null, 1.0, true);
		return new SpellProgram(SpellProgram.CURRENT_SCHEMA, "cone", List.of(cone, shape, charge, gale), List.of(
				new ProgramEdge("cone", ProgramPort.SHAPE, "shape"),
				new ProgramEdge("cone", ProgramPort.TIMING, "charge"),
				new ProgramEdge("charge", ProgramPort.NEXT, "gale")));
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
