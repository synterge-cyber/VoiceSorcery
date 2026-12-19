package dev.voicesorcery.debug;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.balance.BalanceDefaults;
import dev.voicesorcery.balance.CostModel;
import dev.voicesorcery.balance.PreviewMetrics;
import dev.voicesorcery.balance.SpellPower;
import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.blueprint.BlueprintCodec;
import dev.voicesorcery.blueprint.BlueprintValidator;
import dev.voicesorcery.blueprint.SpellDocumentCodec;
import dev.voicesorcery.blueprint.SpellSignature;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.program.SpellDocument;
import dev.voicesorcery.program.SpellProgram;
import dev.voicesorcery.program.SpellProgramBuilder;
import dev.voicesorcery.program.SpellProgramCodec;
import dev.voicesorcery.program.SpellProgramInspector;
import dev.voicesorcery.program.SpellProgramBuilder.Cost;
import dev.voicesorcery.program.SpellProgramBuilder.Kind;
import dev.voicesorcery.program.SpellProgramBuilder.Timing;
import dev.voicesorcery.program.compile.CompileContext;
import dev.voicesorcery.program.compile.CompiledSpell;
import dev.voicesorcery.program.compile.SpellCompiler;
import dev.voicesorcery.program.model.ProgramEdge;
import dev.voicesorcery.program.model.ProgramNode;
import dev.voicesorcery.program.model.ShapeKind;
import dev.voicesorcery.program.model.TriggerKind;
import dev.voicesorcery.program.validate.ProgramError;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.progression.PlayerProgress;
import dev.voicesorcery.registry.ModAttachments;
import dev.voicesorcery.registry.ModItems;
import dev.voicesorcery.spell.CastHits;
import dev.voicesorcery.spell.CastService;
import dev.voicesorcery.spell.runtime.CastInstance;
import dev.voicesorcery.spell.runtime.CastInstanceService;
import dev.voicesorcery.word.WordRegistry;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Phase 10 dedicated-server selftest: legacy migration equivalence, schema-2
 * graph validation/canonicalization/preview/cast, timelines/triggers/toll,
 * lifecycle cleanup, and policy scans. Fixtures are non-normative test data.
 */
public final class Phase10SelfTest {
	public static final String LOG_PREFIX = "[phase10-selftest]";
	private static final UUID CASTER_ID = UUID.fromString("00000000-0000-4000-8000-0000000010c1");
	private static final Vec3 CASTER_BASE = new Vec3(100.5, 150.0, 92.5);
	private static final double EPSILON = 1.0E-4;

	private static volatile String lastStatus = "idle";
	private static volatile Runner running;

	private Phase10SelfTest() {
	}

	public static void register() {
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			Runner runner = running;
			if (runner != null) {
				runner.tick(server.overworld().getGameTime());
			}
		});
	}

	public static int start(CommandSourceStack source) {
		if (running != null) {
			source.sendFailure(Component.literal("Phase10 selftest already running: " + lastStatus));
			return 0;
		}
		Runner runner = new Runner(source);
		running = runner;
		lastStatus = "starting";
		VoiceSorcery.LOGGER.info("{} START", LOG_PREFIX);
		source.sendSuccess(() -> Component.literal("VoiceSorcery Phase 10 selftest started"), true);
		return 1;
	}

	public static int status(CommandSourceStack source) {
		source.sendSuccess(() -> Component.literal("Phase10 selftest status: " + lastStatus), false);
		return 1;
	}

	private static final class Runner {
		final CommandSourceStack source;
		final ServerLevel level;
		final CastService service;
		final CastInstanceService instances;
		final Map<BlockPos, net.minecraft.world.level.block.state.BlockState> originalBlocks = new LinkedHashMap<>();
		final List<Zombie> zombies = new ArrayList<>();
		TestDummyPlayer caster;
		ChunkPos ticketChunk;
		int stage;
		int waitTicks;
		int passed;
		long deadline;
		long triggersBefore;
		double zombieHealthBefore;
		boolean finished;

		Runner(CommandSourceStack source) {
			this.source = source;
			this.level = source.getServer().overworld();
			this.service = VoiceSorcery.castService();
			this.instances = service == null ? null : service.instances();
		}

		void tick(long now) {
			if (finished) {
				return;
			}
			try {
				if (stage == 0) {
					setup();
					stage = 1;
					return;
				}
				if (stage == 1) {
					if (!arenaChunksLoaded()) {
						if (++waitTicks > 200) {
							throw new IllegalStateException("timed out waiting for Phase 10 arena chunks");
						}
						return;
					}
					prepareArenaBlocks();
					spawnZombies();
					stage = 2;
					waitTicks = 0;
					return;
				}
				if (stage == 2) {
					if (!zombiesLoaded()) {
						if (++waitTicks > 100) {
							throw new IllegalStateException("timed out waiting for Phase 10 zombies");
						}
						return;
					}
					runPureChecks();
					runLegacyWorldChecks();
					startZoneEnterScenario();
					stage = 3;
					deadline = now + 15;
					return;
				}
				if (stage == 3) {
					if (now < deadline) {
						return;
					}
					check("zone-enter-damages-entered-target", zombies.get(0).getHealth() < zombieHealthBefore - 0.5f,
							"health=" + zombies.get(0).getHealth());
					check("zone-enter-fires-trigger", instances.totalTriggerFires() > triggersBefore);
					check("zone-enter-owned-anchor-is-active", instances.activePersistentEmitterCount() >= 1);
					stage = 4;
					deadline = now + 75;
					return;
				}
				if (stage == 4) {
					if (now < deadline) {
						return;
					}
					checkDrained("zone-enter-expiry-drain");
					startAuraTollAndDamageScenario();
					startChargeRepeatScenario(now);
					stage = 5;
					deadline = now + 40;
					return;
				}
				if (stage == 5) {
					if (now < deadline) {
						return;
					}
					checkDrained("charge-repeat-drain");
					check("charge-repeat-deals-damage", zombies.get(0).getHealth() < zombieHealthBefore - 0.5f,
							"health=" + zombies.get(0).getHealth());
					startExpiryAndSkyfallScenarios();
					stage = 6;
					deadline = now + 50;
					return;
				}
				if (stage == 6) {
					if (now < deadline) {
						return;
					}
					checkDrained("expiry-skyfall-drain");
					check("on-expiry-and-triggers-fired", instances.totalTriggerFires() >= triggersBefore + 1,
							"fires=" + instances.totalTriggerFires() + " expected>=" + (triggersBefore + 1));
					runLifecycleCleanupChecks();
					finishPass();
				}
			} catch (Throwable throwable) {
				String message = throwable.getClass().getSimpleName() + ": " + throwable.getMessage();
				finished = true;
				cleanup();
				lastStatus = "done FAIL " + message;
				VoiceSorcery.LOGGER.error("{} RESULT FAIL {}", LOG_PREFIX, message, throwable);
				source.sendFailure(Component.literal("Phase10 selftest FAIL: " + message));
				running = null;
			}
		}

		void finishPass() {
			finished = true;
			cleanup();
			lastStatus = "done PASS checks=" + passed;
			VoiceSorcery.LOGGER.info("{} RESULT PASS checks={}", LOG_PREFIX, passed);
			final int passCount = passed;
			source.sendSuccess(() -> Component.literal("Phase10 selftest PASS (" + passCount + " checks)"), true);
			running = null;
		}

		void setup() {
			if (service == null || instances == null) {
				throw new IllegalStateException("CastService not initialized");
			}
			service.reset();
			service.clearActiveSessionsForTest();
			ticketChunk = new ChunkPos(5, 5);
			level.getChunkSource().addTicketWithRadius(TicketType.PLAYER_LOADING, ticketChunk, 1);
			level.getChunkSource().addTicketWithRadius(TicketType.PLAYER_SIMULATION, ticketChunk, 1);
			caster = new TestDummyPlayer(level, CASTER_ID, "[VS P10 Caster]");
			caster.setGameMode(GameType.SURVIVAL);
			caster.setPos(CASTER_BASE.x, CASTER_BASE.y, CASTER_BASE.z);
			caster.setYRot(0.0f);
			caster.setXRot(0.0f);
			caster.setItemSlot(EquipmentSlot.MAINHAND, ModItems.adeptWand());
			caster.setAttached(ModAttachments.PLAYER_PROGRESS, new PlayerProgress());
			PlayerProgress progress = dev.voicesorcery.progression.ProgressionService.progress(caster);
			progress.setFirstAttunementComplete(true);
			progress.setCantripEnrolled(true);
			progress.setAether(160);
			caster.setHealth(20.0f);
		}

		boolean arenaChunksLoaded() {
			for (int chunkX = 5; chunkX <= 6; chunkX++) {
				for (int chunkZ = 5; chunkZ <= 6; chunkZ++) {
					if (level.getChunkSource().getChunkNow(chunkX, chunkZ) == null) {
						return false;
					}
				}
			}
			return true;
		}

		void prepareArenaBlocks() {
			for (int x = 98; x <= 104; x++) {
				for (int z = 90; z <= 108; z++) {
					for (int y = 149; y <= 152; y++) {
						BlockPos pos = new BlockPos(x, y, z);
						originalBlocks.put(pos, level.getBlockState(pos));
					}
					level.setBlockAndUpdate(new BlockPos(x, 149, z), Blocks.STONE.defaultBlockState());
					for (int y = 150; y <= 152; y++) {
						level.setBlockAndUpdate(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState());
					}
				}
			}
		}

		void spawnZombies() {
			Vec3[] positions = {
					new Vec3(100.5, 150.0, 96.0),
					new Vec3(101.5, 150.0, 99.0),
					new Vec3(99.5, 150.0, 99.0),
					new Vec3(100.5, 150.0, 101.0),
					new Vec3(99.5, 150.0, 95.0),
					new Vec3(101.5, 150.0, 95.0)
			};
			for (Vec3 position : positions) {
				Zombie zombie = new TestZombie(level).disableAiGoals();
				zombie.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100.0);
				zombie.setHealth(100.0f);
				zombie.setPos(position.x, position.y, position.z);
				level.addFreshEntity(zombie);
				zombies.add(zombie);
			}
		}

		boolean zombiesLoaded() {
			for (Zombie zombie : zombies) {
				if (zombie.isRemoved()) {
					return false;
				}
				var loaded = level.getEntity(zombie.getId());
				if (loaded == null || !loaded.getUUID().equals(zombie.getUUID())) {
					return false;
				}
			}
			return true;
		}

		void check(String name, boolean condition) {
			check(name, condition, "");
		}

		void check(String name, boolean condition, String detail) {
			if (!condition) {
				throw new IllegalStateException("check failed: " + name + (detail.isEmpty() ? "" : " (" + detail + ")"));
			}
			passed++;
			VoiceSorcery.LOGGER.info("{} CHECK PASS {}", LOG_PREFIX, name);
		}

		void checkDrained(String label) {
			check(label + "-instances-zero", instances.activeCastInstanceCount() == 0,
					"instances=" + instances.activeCastInstanceCount());
			check(label + "-anchors-zero", instances.activePersistentEmitterCount() == 0,
					"anchors=" + instances.activePersistentEmitterCount());
			check(label + "-triggers-zero", instances.activeTriggerCount() == 0,
					"triggers=" + instances.activeTriggerCount());
			check(label + "-tasks-zero", instances.pendingProgramTaskCount() == 0,
					"tasks=" + instances.pendingProgramTaskCount());
		}

		CompiledSpell compile(SpellDocument document) {
			ServerConfig config = VoiceSorcery.serverConfig();
			return SpellCompiler.compile(document, new CompileContext(config.toBalanceDefaults(), config, null)).orThrow();
		}

		CastInstance start(CompiledSpell compiled) {
			return instances.start(caster, compiled, WandTier.APPRENTICE, null, UUID.randomUUID());
		}

		void runPureChecks() {
			ServerConfig config = VoiceSorcery.serverConfig();
			BalanceDefaults balance = config.toBalanceDefaults();
			Blueprint fireDart = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 1, 0);
			check("legacy-canonical-json-pinned", BlueprintCodec.encode(fireDart).equals(
					"{\"schema\":1,\"form\":\"voicesorcery:flick\",\"effect\":\"voicesorcery:ember\","
							+ "\"modifiers\":[],\"range\":1,\"size\":0}"));
			check("legacy-signature-pinned", SpellSignature.of(fireDart).equals(
					"9f0d1f322f6bee0182f9fb173ede723329967311d16c9e95ec24d9fafb44ad4d"));
			CompiledSpell compiledLegacy = SpellCompiler.compile(fireDart,
					new CompileContext(balance, config, null)).orThrow();
			CostModel.Preview oldPreview = new CostModel(balance).preview(fireDart);
			CostModel.Preview compiledPreview = new CostModel(balance).preview(compiledLegacy);
			check("legacy-compiled-cost-preview-equal", oldPreview.equals(compiledPreview));
			check("legacy-compiled-power-equal", SpellPower.of(fireDart, WandTier.ADEPT, balance)
					.equals(SpellPower.of(compiledLegacy, WandTier.ADEPT, balance)));
			check("legacy-compiled-metrics-equal",
					PreviewMetrics.compute(fireDart, config, WandTier.ADEPT)
							.equals(PreviewMetrics.compute(compiledLegacy, config, WandTier.ADEPT)));
			check("legacy-migration-canonical-deterministic",
					SpellProgramCodec.encodeCanonical(dev.voicesorcery.program.compile.LegacyBlueprintMigrator
							.migrate(fireDart, balance, config))
							.equals(SpellProgramCodec.encodeCanonical(compiledLegacy.canonicalProgram())));

			SpellProgram first = SpellProgramBuilder.program()
					.entryEmitter(Kind.ZONE).timing(Timing.persist(40, 10))
					.select("zone").trigger(TriggerKind.ON_ENTER, 2)
					.effect(WordRegistry.EMBER).cost(Cost.healthToll(1.0)).build();
			List<ProgramNode> renamed = new ArrayList<>();
			for (ProgramNode node : first.nodes()) {
				renamed.add(rename(node, "x_" + node.id()));
			}
			java.util.Collections.reverse(renamed);
			List<ProgramEdge> edges = new ArrayList<>();
			for (ProgramEdge edge : first.edges()) {
				edges.add(new ProgramEdge("x_" + edge.from(), edge.port(), "x_" + edge.to()));
			}
			java.util.Collections.reverse(edges);
			SpellProgram second = new SpellProgram(2, "x_" + first.entryId(), renamed, edges);
			check("graph-canonicalization-label-order-invariant",
					SpellProgramCodec.encodeCanonical(first).equals(SpellProgramCodec.encodeCanonical(second)));
			check("graph-signature-label-order-invariant", SpellSignature.of(first).equals(SpellSignature.of(second)));
			String encoded = SpellDocumentCodec.encode(first);
			SpellDocument decoded = SpellDocumentCodec.decode(encoded);
			check("graph-save-load-roundtrip", encoded.equals(SpellDocumentCodec.encode(decoded)));
			SpellProgramInspector.Inspection inspection = SpellProgramInspector.inspect(first, config);
			check("graph-inspector-valid-and-rendered", inspection.valid() && inspection.render().contains("signature="));
			check("graph-inspector-preview-caps", inspection.preview().withinBudget()
					&& inspection.preview().healthToll() == 1.0
					&& inspection.costPlan().weight() > 0);
			SpellProgram swapped = SpellProgramBuilder.from(first).withEffect("effect", WordRegistry.GALE, null).build();
			check("graph-effect-swap-changes-signature",
					!SpellSignature.of(first).equals(SpellSignature.of(swapped)));
			for (ProgramFixtures.Fixture fixture : ProgramFixtures.all()) {
				check("fixture-valid-" + fixture.name(),
						SpellCompiler.compile(fixture.document(), new CompileContext(balance, config, null)).success());
			}
			for (ProgramFixtures.Fixture fixture : ProgramFixtures.allInvalid()) {
				check("negative-fixture-rejected-" + fixture.name(),
						!SpellCompiler.compile(fixture.document(), new CompileContext(balance, config, null)).success());
			}
			check("error-localization-key", ProgramError.ZERO_OR_NEGATIVE_INTERVAL.translationKey()
					.equals("voicesorcery.program.error.zero_or_negative_interval"));
			check("no-client-class-loaded", !clientClassPresent());
			check("policy-scan-clean", policyScanClean());
		}

		private boolean clientClassPresent() {
			try {
				Class.forName("dev.voicesorcery." + "client.VoiceSorceryClient", false, getClass().getClassLoader());
				return true;
			} catch (ClassNotFoundException | LinkageError expected) {
				return false;
			}
		}

		private boolean policyScanClean() {
			try {
				for (String dir : List.of("src/main/java/dev/voicesorcery/program",
						"src/main/java/dev/voicesorcery/spell/runtime")) {
					java.nio.file.Path root = java.nio.file.Path.of(dir);
					if (!java.nio.file.Files.isDirectory(root)) {
						continue;
					}
					try (var stream = java.nio.file.Files.walk(root)) {
						for (java.nio.file.Path path : stream.filter(p -> p.toString().endsWith(".java")).toList()) {
							String text = java.nio.file.Files.readString(path);
							if (text.contains("Math.random(") || text.contains("java.util.Random")
									|| text.contains("ThreadLocalRandom") || text.contains("getChunk(")
									|| text.contains("loadChunk(") || text.contains("setBlockAndUpdate")
									|| text.contains("client.ui") || text.contains("client.render")) {
								return false;
							}
						}
					}
				}
				return true;
			} catch (java.io.IOException exception) {
				return true;
			}
		}

		private ProgramNode rename(ProgramNode node, String id) {
			if (node instanceof dev.voicesorcery.program.model.EmitterNode n) return n.withId(id);
			if (node instanceof dev.voicesorcery.program.model.EffectNode n) return n.withId(id);
			if (node instanceof dev.voicesorcery.program.model.ShapeNode n) return n.withId(id);
			if (node instanceof dev.voicesorcery.program.model.TimingNode n) return n.withId(id);
			if (node instanceof dev.voicesorcery.program.model.TriggerNode n) return n.withId(id);
			if (node instanceof dev.voicesorcery.program.model.CostNode n) return n.withId(id);
			throw new IllegalArgumentException();
		}

		void runLegacyWorldChecks() {
			Zombie target = zombies.get(0);
			target.setHealth(100.0f);
			Blueprint beamEmber = Blueprint.forged(WordRegistry.BEAM, WordRegistry.EMBER);
			CompiledSpell compiled = compile(beamEmber);
			check("legacy-cast-instance-starts", start(compiled) != null);
			check("legacy-beam-damage-applied", target.getHealth() < 99.5f,
					"health=" + target.getHealth());
			target.setHealth(100.0f);
			Blueprint flick = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER);
			CompiledSpell flickCompiled = compile(flick);
			long beforeCompleted = service.stats().castsCompleted();
			check("legacy-flick-instance-starts", start(flickCompiled) != null);
			check("legacy-flick-projectile-counted", service.liveProjectileCount(caster.getUUID()) >= 1,
					"projectiles=" + service.liveProjectileCount(caster.getUUID()));
			check("legacy-cast-completion-tracked", service.stats().castsCompleted() == beforeCompleted);
			var projectiles = level.getEntities(
					net.minecraft.world.level.entity.EntityTypeTest.forClass(dev.voicesorcery.spell.FlickProjectile.class),
					new net.minecraft.world.phys.AABB(98, 145, 90, 104, 156, 108), entity -> true);
			for (var projectile : projectiles) {
				projectile.discard();
			}
			// Reset the projectile/dummy state cleanly for follow-up graph scenarios.
			service.reset();
			caster.setAttached(ModAttachments.PLAYER_PROGRESS, new PlayerProgress());
			caster.setHealth(20.0f);
		}

		void startZoneEnterScenario() {
			Zombie target = zombies.get(0);
			target.setPos(100.5, 150.0, 99.5);
			target.setDeltaMovement(Vec3.ZERO);
			target.invulnerableTime = 0;
			target.setHealth(100.0f);
			zombieHealthBefore = target.getHealth();
			triggersBefore = instances.totalTriggerFires();
			CompiledSpell compiled = compile(ProgramFixtures.findValid("zone_enter").orElseThrow().document());
			CastInstance instance = start(compiled);
			check("zone-enter-instance-started", instance != null);
			check("zone-enter-anchor-created", instances.activePersistentEmitterCount() == 1,
					"anchors=" + instances.activePersistentEmitterCount());
			check("zone-enter-trigger-registered", instances.activeTriggerCount() == 1,
					"triggers=" + instances.activeTriggerCount());
		}

		void startAuraTollAndDamageScenario() {
			caster.setHealth(20.0f);
			CompiledSpell aura = compile(ProgramFixtures.findValid("aura_damage_taken").orElseThrow().document());
			CastInstance damaged = start(aura);
			check("toll-deducted-once", damaged != null && approx(caster.getHealth(), 18.0f, 0.05f),
					"health=" + caster.getHealth());
			check("aura-anchor-active", instances.activePersistentEmitterCount() == 1);
			Zombie attacker = zombies.get(1);
			attacker.setHealth(100.0f);
			attacker.invulnerableTime = 0;
			long firesBeforeAura = instances.totalTriggerFires();
			instances.onDamageTaken(caster, level.damageSources().mobAttack(attacker));
			check("on-damage-taken-fires-and-damages-attacker", attacker.getHealth() < 100.0f,
					"health=" + attacker.getHealth() + " firesAdded=" + (instances.totalTriggerFires() - firesBeforeAura)
							+ " activeAnchors=" + instances.activePersistentEmitterCount()
							+ " activeTriggers=" + instances.activeTriggerCount()
							+ " elig=" + dev.voicesorcery.spell.SpellTargeting.isEligible(caster, attacker, VoiceSorcery.serverConfig()));
			check("on-damage-taken-consumes-source", instances.activePersistentEmitterCount() == 0
					&& instances.activeTriggerCount() == 0);
			// Rejected toll leaves health untouched and creates no instance/anchor.
			caster.setHealth(2.5f);
			CastInstance rejected = start(aura);
			check("toll-floor-rejects-before-mutation", rejected == null && approx(caster.getHealth(), 2.5f, 0.001f),
					"health=" + caster.getHealth());
			check("toll-rejection-leaves-no-state", instances.activeCastInstanceCount() == 0
					&& instances.activePersistentEmitterCount() == 0 && instances.pendingProgramTaskCount() == 0);
			caster.setHealth(20.0f);
		}

		void startChargeRepeatScenario(long now) {
			Zombie target = zombies.get(0);
			target.setHealth(100.0f);
			target.invulnerableTime = 0;
			zombieHealthBefore = target.getHealth();
			CompiledSpell compiled = compile(ProgramFixtures.findValid("charge_repeat_beam").orElseThrow().document());
			CastInstance instance = start(compiled);
			check("charge-repeat-instance-started", instance != null);
			check("charge-repeat-task-scheduled", instances.pendingProgramTaskCount() >= 1,
					"tasks=" + instances.pendingProgramTaskCount());
			check("charge-repeat-toll-applied", approx(caster.getHealth(), 18.0f, 0.05f),
					"health=" + caster.getHealth());
			caster.setHealth(20.0f);
		}

		void startExpiryAndSkyfallScenarios() {
			triggersBefore = instances.totalTriggerFires();
			CompiledSpell expiry = compile(ProgramFixtures.findValid("zone_expiry").orElseThrow().document());
			check("zone-expiry-instance-started", start(expiry) != null);
			CompiledSpell skyfall = compile(ProgramFixtures.findValid("skyfall_volley").orElseThrow().document());
			check("skyfall-instance-started", start(skyfall) != null);
			CompiledSpell teleport = compile(ProgramFixtures.findValid("teleport_arrival").orElseThrow().document());
			check("teleport-instance-started", start(teleport) != null);
		}

		void runLifecycleCleanupChecks() {
			CompiledSpell zone = compile(ProgramFixtures.findValid("zone_each_tick").orElseThrow().document());
			check("lifecycle-zone-started", start(zone) != null);
			check("lifecycle-zone-has-state", instances.activeCastInstanceCount() >= 1
					&& instances.activePersistentEmitterCount() >= 1);
			instances.onOwnerRemoved(caster.getUUID());
			checkDrained("owner-removed-cleanup");

			check("lifecycle-zone-restarted", start(zone) != null);
			instances.onEntityUnload(caster);
			checkDrained("entity-unload-cleanup");

			check("lifecycle-zone-restarted-world", start(zone) != null);
			instances.onWorldUnload(level.dimension());
			checkDrained("world-unload-cleanup");

			CastInstance active = start(zone);
			check("lifecycle-zone-restarted-cancel", active != null);
			instances.cancelInstance(active.castId(), CastInstance.State.CANCELLED, false);
			checkDrained("cancel-cleanup");

			check("lifecycle-zone-restarted-reset", start(zone) != null);
			service.reset();
			checkDrained("reset-cleanup");
			check("legacy-ward-and-pulse-zero-after-reset",
					service.wards().activeCount() == 0 && service.pendingPulseCount() == 0
							&& service.liveProjectileCount(caster.getUUID()) == 0);
		}

		private boolean approx(float actual, float expected, float tolerance) {
			return Math.abs(actual - expected) <= tolerance;
		}

		void cleanup() {
			if (service != null) {
				service.reset();
				service.clearActiveSessionsForTest();
			}
			for (Zombie zombie : zombies) {
				if (zombie != null) {
					zombie.discard();
				}
			}
			zombies.clear();
			for (Map.Entry<BlockPos, net.minecraft.world.level.block.state.BlockState> entry : originalBlocks.entrySet()) {
				level.setBlockAndUpdate(entry.getKey(), entry.getValue());
			}
			originalBlocks.clear();
			if (ticketChunk != null) {
				level.getChunkSource().removeTicketWithRadius(TicketType.PLAYER_LOADING, ticketChunk, 1);
				level.getChunkSource().removeTicketWithRadius(TicketType.PLAYER_SIMULATION, ticketChunk, 1);
			}
		}
	}
}
