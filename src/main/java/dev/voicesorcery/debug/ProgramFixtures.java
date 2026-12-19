package dev.voicesorcery.debug;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import dev.voicesorcery.program.SpellDocument;
import dev.voicesorcery.program.SpellProgramBuilder;
import dev.voicesorcery.program.SpellProgramBuilder.Cost;
import dev.voicesorcery.program.SpellProgramBuilder.Kind;
import dev.voicesorcery.program.SpellProgramBuilder.Timing;
import dev.voicesorcery.program.model.ShapeKind;
import dev.voicesorcery.program.model.TriggerKind;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.word.WordRegistry;

/**
 * Non-normative debug/test fixtures constructed purely with the typed builder.
 * The engine never branches on fixture names.
 */
public final class ProgramFixtures {
	public record Fixture(String name, String description, SpellDocument document) {
	}

	private static final Map<String, Fixture> VALID = new LinkedHashMap<>();
	private static final Map<String, Fixture> INVALID = new LinkedHashMap<>();

	static {
		register("flick_ember", "PROJECTILE + POINT + EMBER",
				SpellProgramBuilder.program()
						.entryEmitter(Kind.PROJECTILE)
						.shape(ShapeKind.POINT)
						.effect(WordRegistry.EMBER)
						.build());
		register("beam_pierce", "piercing BEAM LINE + SHOCK",
				SpellProgramBuilder.program()
						.entryEmitter(Kind.BEAM)
						.withParam("beam", "maxTargets", 3)
						.shape(ShapeKind.LINE)
						.effect(WordRegistry.SHOCK)
						.build());
		register("cone_flare", "CONE sector + EMBER Flare",
				SpellProgramBuilder.program()
						.entryEmitter(Kind.CONE)
						.shape(ShapeKind.CONE)
						.effect(WordRegistry.EMBER, MutationRegistry.FLARE)
						.build());
		register("zone_enter", "persistent ZONE with ON_ENTER trigger",
				SpellProgramBuilder.program()
						.entryEmitter(Kind.ZONE)
						.timing(Timing.persist(60, 10))
						.select("zone")
						.trigger(TriggerKind.ON_ENTER, 3)
						.effect(WordRegistry.EMBER)
						.build());
		register("zone_each_tick", "persistent ZONE + SPHERE with EACH_TICK trigger",
				SpellProgramBuilder.program()
						.entryEmitter(Kind.ZONE)
						.shape(ShapeKind.SPHERE)
						.select("zone")
						.timing(Timing.persist(60, 10))
						.select("zone")
						.trigger(TriggerKind.EACH_TICK, 6)
						.effect(WordRegistry.GALE, MutationRegistry.GUST)
						.build());
		register("aura_damage_taken", "owner-bound PERSIST/ON_DAMAGE_TAKEN retaliation with toll",
				SpellProgramBuilder.program()
						.entryTiming(Timing.persist(80, 10))
						.trigger(TriggerKind.ON_DAMAGE_TAKEN, 1, 80, 4.0)
						.effect(WordRegistry.EMBER, MutationRegistry.CINDER)
						.cost(Cost.healthToll(2.0))
						.build());
		register("charge_repeat_beam", "CHARGE + REPEAT BEAM SHOCK with health toll",
				SpellProgramBuilder.program()
						.entryEmitter(Kind.BEAM)
						.timing(Timing.charge(10))
						.timing(Timing.repeat(3, 5))
						.effect(WordRegistry.SHOCK)
						.cost(Cost.healthToll(2.0))
						.build());
		register("skyfall_volley", "SKYFALL SPHERE impact volley",
				SpellProgramBuilder.program()
						.entryEmitter(Kind.SKYFALL)
						.shape(ShapeKind.SPHERE)
						.effect(WordRegistry.REND, MutationRegistry.DEEP_CUT)
						.build());
		register("teleport_arrival", "TELEPORT landing with delayed arrival effect",
				SpellProgramBuilder.program()
						.entryEmitter(Kind.TELEPORT)
						.shape(ShapeKind.SELF)
						.timing(Timing.delay(1))
						.effect(WordRegistry.RIME, MutationRegistry.DEEP_CHILL)
						.build());
		register("zone_expiry", "persistent ZONE with ON_EXPIRY trigger",
				SpellProgramBuilder.program()
						.entryEmitter(Kind.ZONE)
						.timing(Timing.persist(30, 10))
						.select("zone")
						.trigger(TriggerKind.ON_EXPIRY, 1)
						.effect(WordRegistry.QUAKE, MutationRegistry.CONCUSSION)
						.build());
		register("beam_delay_toll", "DELAY BEAM EMBER with explicit Aether and cooldown costs",
				SpellProgramBuilder.program()
						.entryEmitter(Kind.BEAM)
						.timing(Timing.delay(10))
						.effect(WordRegistry.EMBER)
						.cost(Cost.aether(5))
						.cost(Cost.cooldown(10))
						.build());
		register("sigil_exit_vortex", "SIGIL trap with PERSIST expiry and ON_EXIT Vortex",
				SpellProgramBuilder.program()
						.entryEmitter(Kind.SIGIL)
						.shape(ShapeKind.ZONE)
						.select("sigil")
						.timing(Timing.persist(60, 10))
						.select("sigil")
						.trigger(TriggerKind.ON_EXIT, 2)
						.effect(WordRegistry.VORTEX)
						.build());
		register("seeking_flick_shock", "PROJECTILE SEEK lock with chain-jump parameters and Shock",
				SpellProgramBuilder.program()
						.entryEmitter(Kind.PROJECTILE)
						.withParam("projectile", "chainJumps", 2)
						.shape(ShapeKind.SEEK)
						.effect(WordRegistry.SHOCK)
						.build());
		register("aura_toll_rime", "owner AURA PERSIST EACH_TICK Rime with health toll",
				SpellProgramBuilder.program()
						.entryEmitter(Kind.AURA)
						.shape(ShapeKind.SELF)
						.timing(Timing.persist(80, 20))
						.select("aura")
						.trigger(TriggerKind.EACH_TICK, 2)
						.effect(WordRegistry.RIME)
						.cost(Cost.healthToll(1.0))
						.build());

		registerInvalid("invalid_repeat_interval", "REPEAT with zero interval",
				SpellProgramBuilder.program()
						.entryEmitter(Kind.BEAM)
						.timing(Timing.repeat(3, 0))
						.effect(WordRegistry.EMBER)
						.build());
		registerInvalid("invalid_zero_delay", "DELAY with zero ticks",
				SpellProgramBuilder.program()
						.entryEmitter(Kind.BEAM)
						.timing(Timing.delay(0))
						.effect(WordRegistry.EMBER)
						.build());
		registerInvalid("invalid_enter_on_projection", "ON_ENTER on a projectile/beam source",
				SpellProgramBuilder.program()
						.entryEmitter(Kind.BEAM)
						.trigger(TriggerKind.ON_ENTER, 2)
						.effect(WordRegistry.EMBER)
						.build());
		registerInvalid("invalid_expiry_without_lifetime", "ON_EXPIRY on instant effect source",
				SpellProgramBuilder.program()
						.entryEmitter(Kind.BEAM)
						.effect(WordRegistry.EMBER)
						.select("beam")
						.trigger(TriggerKind.ON_EXPIRY, 1)
						.effect(WordRegistry.GALE)
						.build());
		registerInvalid("invalid_toll_floor", "health toll above configured limit",
				SpellProgramBuilder.program()
						.entryEmitter(Kind.BEAM)
						.effect(WordRegistry.EMBER)
						.cost(Cost.healthToll(50.0))
						.build());
		registerInvalid("invalid_enter_on_aura", "ON_ENTER on an Aura source",
				SpellProgramBuilder.program()
						.entryEmitter(Kind.AURA)
						.shape(ShapeKind.SELF)
						.trigger(TriggerKind.ON_ENTER, 1)
						.effect(WordRegistry.RIME)
						.build());
		registerInvalid("invalid_seek_teleport", "SEEK shape on a TELEPORT emitter",
				SpellProgramBuilder.program()
						.entryEmitter(Kind.TELEPORT)
						.shape(ShapeKind.SEEK)
						.effect(WordRegistry.GALE)
						.build());
	}

	private ProgramFixtures() {
	}

	private static void register(String name, String description, SpellDocument document) {
		VALID.put(name, new Fixture(name, description, document));
	}

	private static void registerInvalid(String name, String description, SpellDocument document) {
		INVALID.put(name, new Fixture(name, description, document));
	}

	public static List<String> names() {
		return List.copyOf(VALID.keySet());
	}

	public static List<String> invalidNames() {
		return List.copyOf(INVALID.keySet());
	}

	public static List<Fixture> all() {
		return List.copyOf(VALID.values());
	}

	public static List<Fixture> allInvalid() {
		return List.copyOf(INVALID.values());
	}

	public static Optional<Fixture> find(String name) {
		Fixture valid = VALID.get(name);
		if (valid != null) {
			return Optional.of(valid);
		}
		return Optional.ofNullable(INVALID.get(name));
	}

	public static Optional<Fixture> findValid(String name) {
		return Optional.ofNullable(VALID.get(name));
	}

	public static List<String> allNames() {
		List<String> names = new ArrayList<>(VALID.keySet());
		names.addAll(INVALID.keySet());
		return List.copyOf(names);
	}
}
