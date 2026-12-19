package dev.voicesorcery.debug;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.program.SpellProgram;
import dev.voicesorcery.program.SpellProgramBuilder;
import dev.voicesorcery.program.SpellcraftTemplates;
import dev.voicesorcery.program.model.ShapeKind;
import dev.voicesorcery.program.model.TriggerKind;
import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.program.SpellDocument;
import dev.voicesorcery.program.compile.CompileContext;
import dev.voicesorcery.program.compile.CompiledSpell;
import dev.voicesorcery.program.compile.SpellCompiler;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.progression.GrimoirePage;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.progression.PlayerProgress;
import dev.voicesorcery.progression.ProgressionService;
import dev.voicesorcery.registry.ModAttachments;
import dev.voicesorcery.registry.ModItems;
import dev.voicesorcery.spell.CastMode;
import dev.voicesorcery.spell.CastService;
import dev.voicesorcery.spell.CastSource;
import dev.voicesorcery.spell.FlickProjectile;
import dev.voicesorcery.word.WordRegistry;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Scripted concurrent-caster stress command for Phase 7 (operator-only).
 * Spawns up to 16 synthetic casters around the selftest arena, keeps them
 * cycling attuned spells with cooldowns/Aether refilled so casts overlap
 * continuously, and records tick-duration, live-session, projectile-entity
 * and mob bounds. At the end it drains active casts/projectiles and fails if
 * any session or projectile leaks or if tick cost grows monotonically from the
 * early to the late half of the run. Run with {@code /voicesorcery debug
 * stress [seconds] [casters]}; defaults are 30 seconds and 8 casters, while
 * the full soak uses {@code stress 900 8}.
 */
public final class CastStressTest {
	public static final String LOG_PREFIX = "[phase7-stress]";
	private static final BlockPos MIN_BLOCK = new BlockPos(92, 149, 92);
	private static final BlockPos MAX_BLOCK = new BlockPos(108, 152, 108);
	private static final Vec3 CENTER = new Vec3(100.5, 150.0, 100.5);
	private static final int MOB_COUNT = 4;
	// Drain long enough for the longest default status (200-tick bleed) to expire.
	private static final int DRAIN_TICKS = 260;

	private static volatile Runner running;
	private static volatile String lastStatus = "idle";

	private CastStressTest() {
	}

	public static void register() {
		ServerTickEvents.START_SERVER_TICK.register(server -> {
			Runner runner = running;
			if (runner != null) {
				runner.tickStartNanos = System.nanoTime();
			}
		});
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			Runner runner = running;
			if (runner != null) {
				runner.tick(server, System.nanoTime());
			}
		});
	}

	public static int start(CommandSourceStack source, int seconds, int casterCount) {
		return start(source, seconds, casterCount, "mixed");
	}

	public static int start(CommandSourceStack source, int seconds, int casterCount, String scenario) {
		if (running != null) {
			source.sendFailure(Component.literal("Cast stress test already running: " + lastStatus));
			return 0;
		}
		if (seconds < 5 || seconds > 900) {
			source.sendFailure(Component.literal("seconds must be between 5 and 900"));
			return 0;
		}
		if (casterCount < 1 || casterCount > 16) {
			source.sendFailure(Component.literal("casters must be between 1 and 16"));
			return 0;
		}
		String resolvedScenario = scenario == null ? "mixed" : scenario.toLowerCase(Locale.ROOT);
		if (!List.of("mixed", "multi_zone", "beam_heavy", "trigger_heavy").contains(resolvedScenario)) {
			source.sendFailure(Component.literal(
					"scenario must be one of mixed, multi_zone, beam_heavy, trigger_heavy"));
			return 0;
		}
		Runner runner = new Runner(source, seconds, casterCount, resolvedScenario);
		running = runner;
		lastStatus = "running scenario=" + resolvedScenario + " casters=" + casterCount + " seconds=" + seconds;
		VoiceSorcery.LOGGER.info("{} START scenario={} casters={} seconds={}",
				LOG_PREFIX, resolvedScenario, casterCount, seconds);
		try {
			runner.setup();
		} catch (Throwable throwable) {
			running = null;
			runner.cleanup();
			String message = throwable.getClass().getSimpleName() + ": " + throwable.getMessage();
			lastStatus = "done FAIL setup: " + message;
			VoiceSorcery.LOGGER.error("{} RESULT FAIL setup {}", LOG_PREFIX, message, throwable);
			source.sendFailure(Component.literal("Cast stress test setup FAIL: " + message));
			return 0;
		}
		try {
			source.sendSuccess(() -> Component.literal("VoiceSorcery cast stress test started ("
					+ casterCount + " casters, " + seconds + " seconds)"), true);
		} catch (RuntimeException ignored) {
		}
		return 1;
	}

	public static int status(CommandSourceStack source) {
		source.sendSuccess(() -> Component.literal("Cast stress status: " + lastStatus), false);
		return 1;
	}

	private static final class CasterState {
		final int index;
		final TestDummyPlayer player;
		final Vec3 home;
		final float yaw;
		final List<GrimoirePage> pages = new ArrayList<>();
		final List<CompiledSpell> graphPages = new ArrayList<>();
		final List<CompiledSpell> shoutGraphPages = new ArrayList<>();
		int cursor;
		int graphCursor;
		int shoutGraphCursor;
		int shoutCursor;

		CasterState(int index, TestDummyPlayer player, Vec3 home, float yaw) {
			this.index = index;
			this.player = player;
			this.home = home;
			this.yaw = yaw;
		}
	}

	private static final class TargetState {
		final Vec3 home;
		Zombie zombie;
		int respawns;

		TargetState(Vec3 home) {
			this.home = home;
		}
	}

	private static final class Runner {
		final CommandSourceStack source;
		final int seconds;
		final int casterCount;
		final String scenario;
		final int activeTicksTarget;
		final int totalCaster;
		final List<CasterState> casters = new ArrayList<>();
		final List<TargetState> targets = new ArrayList<>();
		final Map<BlockPos, BlockState> originalBlocks = new LinkedHashMap<>();
		final double[] tickSamples;

		ServerLevel level;
		ChunkPos ticketChunk;
		long originalDayTime;
		long tickStartNanos;
		int activeTicks;
		int drainTicks;
		boolean draining;
		boolean finished;

		int maxSessions;
		int maxTrackedProjectiles;
		int maxActualProjectiles;
		int maxMobs;
		int maxActiveStatuses;
		int maxPendingPulses;
		int maxCastInstances;
		int maxPersistentEmitters;
		int maxActiveTriggers;
		int maxProgramTasks;
		int graphCasts;
		int shoutCasts;
		int entityScanCounter;
		boolean negativeAetherSeen;

		Runner(CommandSourceStack source, int seconds, int casterCount, String scenario) {
			this.source = source;
			this.seconds = seconds;
			this.casterCount = casterCount;
			this.scenario = scenario;
			this.activeTicksTarget = seconds * 20;
			this.totalCaster = seconds * 20;
			this.tickSamples = new double[activeTicksTarget];
		}

		void setup() {
			MinecraftServer server = source.getServer();
			ServerLevel serverLevel = server.overworld();
			this.level = serverLevel;
			this.ticketChunk = new ChunkPos(6, 5);
			serverLevel.getChunkSource().addTicketWithRadius(TicketType.PLAYER_LOADING, ticketChunk, 5);
			serverLevel.getChunkSource().addTicketWithRadius(TicketType.PLAYER_SIMULATION, ticketChunk, 5);
			CastService service = VoiceSorcery.castService();
			if (service == null) {
				throw new IllegalStateException("CastService not initialized");
			}
			service.reset();

			for (int x = MIN_BLOCK.getX(); x <= MAX_BLOCK.getX(); x++) {
				for (int z = MIN_BLOCK.getZ(); z <= MAX_BLOCK.getZ(); z++) {
					for (int y = MIN_BLOCK.getY(); y <= MAX_BLOCK.getY(); y++) {
						BlockPos pos = new BlockPos(x, y, z);
						originalBlocks.put(pos, serverLevel.getBlockState(pos));
					}
				}
			}
			for (int x = MIN_BLOCK.getX(); x <= MAX_BLOCK.getX(); x++) {
				for (int z = MIN_BLOCK.getZ(); z <= MAX_BLOCK.getZ(); z++) {
					boolean wall = x == MIN_BLOCK.getX() || x == MAX_BLOCK.getX()
							|| z == MIN_BLOCK.getZ() || z == MAX_BLOCK.getZ();
					serverLevel.setBlockAndUpdate(new BlockPos(x, 149, z), Blocks.STONE.defaultBlockState());
					for (int y = 150; y <= 152; y++) {
						serverLevel.setBlockAndUpdate(new BlockPos(x, y, z),
								wall ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState());
					}
				}
			}
			originalDayTime = serverLevel.getDayTime();
			serverLevel.setDayTime(18000L);

			List<Blueprint> blueprints = stressBlueprints(scenario);
			ServerConfig stressConfig = VoiceSorcery.serverConfig();
			List<CompiledSpell> graphPrograms = new ArrayList<>();
			List<CompiledSpell> shoutGraphPrograms = new ArrayList<>();
			for (String fixtureName : stressFixtureNames(scenario)) {
				ProgramFixtures.Fixture fixture = ProgramFixtures.findValid(fixtureName).orElse(null);
				if (fixture != null) {
					var result = SpellCompiler.compile(fixture.document(),
							new CompileContext(stressConfig.toBalanceDefaults(), stressConfig, null));
					if (result.success()) {
						addGraphProgram(result.orThrow(), stressConfig, graphPrograms, shoutGraphPrograms);
					}
				}
			}
			for (String templateId : stressTemplateNames(scenario)) {
				SpellcraftTemplates.Template template = SpellcraftTemplates.find(templateId);
				if (template == null) {
					continue;
				}
				var result = SpellCompiler.compile(template.build(),
						new CompileContext(stressConfig.toBalanceDefaults(), stressConfig, null));
				if (result.success()) {
					addGraphProgram(result.orThrow(), stressConfig, graphPrograms, shoutGraphPrograms);
				}
			}
			for (int i = 0; i < casterCount; i++) {
				double angle = (Math.PI * 2.0 * i) / casterCount;
				Vec3 home = new Vec3(
						CENTER.x + Math.cos(angle) * 5.5,
						CENTER.y,
						CENTER.z + Math.sin(angle) * 5.5
				);
				double dx = CENTER.x - home.x;
				double dz = CENTER.z - home.z;
				float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
				UUID id = UUID.fromString(String.format("00000000-0000-4000-8000-00000000%04x", 0x7000 + i));
				TestDummyPlayer player = new TestDummyPlayer(serverLevel, id, "[VS P7 Caster " + i + "]");
				player.setGameMode(GameType.SURVIVAL);
				player.setItemSlot(EquipmentSlot.MAINHAND, ModItems.adeptWand());
				player.setAttached(ModAttachments.PLAYER_PROGRESS, new PlayerProgress());
				CasterState state = new CasterState(i, player, home, yaw);
				state.graphPages.addAll(graphPrograms);
				state.shoutGraphPages.addAll(shoutGraphPrograms);
				for (int p = 0; p < 4; p++) {
					Blueprint blueprint = blueprints.get((i * 4 + p) % blueprints.size());
					GrimoirePage page = ProgressionService.debugCreatePage(
							player, blueprint, true, false, "Stress " + i + " P" + p);
					if (page == null) {
						throw new IllegalStateException("debugCreatePage rejected stress blueprint " + blueprint);
					}
					state.pages.add(page);
				}
				PlayerProgress data = ProgressionService.progress(player);
				data.setFirstAttunementComplete(true);
				data.setCantripEnrolled(true);
				data.setAether(160);
				data.clearCooldowns();
				resetCaster(state);
				casters.add(state);
			}

			double[][] mobOffsets = {
					{ -1.5, -1.5 }, { 1.5, -1.5 }, { -1.5, 1.5 }, { 1.5, 1.5 }
			};
			for (double[] offset : mobOffsets) {
				TargetState target = new TargetState(new Vec3(CENTER.x + offset[0], CENTER.y, CENTER.z + offset[1]));
				spawnTarget(target);
				targets.add(target);
			}
			maxMobs = MOB_COUNT;
		}

		private void addGraphProgram(CompiledSpell compiled, ServerConfig config,
				List<CompiledSpell> graphPrograms, List<CompiledSpell> shoutGraphPrograms) {
			graphPrograms.add(compiled);
			if (dev.voicesorcery.program.compile.ShoutRules.profile(compiled, config, WandTier.ADEPT).supported()) {
				shoutGraphPrograms.add(compiled);
			}
		}

		private List<String> stressFixtureNames(String scenario) {
			return switch (scenario) {
				case "multi_zone" -> List.of("zone_each_tick", "zone_enter", "aura_damage_taken",
						"aura_toll_rime", "sigil_exit_vortex", "skyfall_volley");
				case "beam_heavy" -> List.of("charge_repeat_beam", "beam_delay_toll",
						"seeking_flick_shock", "seeking_flick_shock");
				case "trigger_heavy" -> List.of("zone_enter", "zone_each_tick", "aura_damage_taken",
						"sigil_exit_vortex", "aura_toll_rime");
				default -> List.of("zone_each_tick", "charge_repeat_beam", "aura_damage_taken",
						"skyfall_volley", "zone_enter", "sigil_exit_vortex", "seeking_flick_shock",
						"aura_toll_rime", "beam_delay_toll");
			};
		}

		private List<String> stressTemplateNames(String scenario) {
			return switch (scenario) {
				case "multi_zone" -> List.of("vortex_crucible", "frost_trap", "meteor_storm");
				case "beam_heavy" -> List.of("charged_beam", "seeking_arc", "tempest_cone");
				case "trigger_heavy" -> List.of("thorn_ward", "frost_trap", "vortex_crucible");
				default -> List.of("charged_beam", "tempest_cone", "vortex_crucible", "frost_trap",
						"seeking_arc", "thorn_ward");
			};
		}

		private List<Blueprint> stressBlueprints(String scenario) {
			List<Blueprint> legacy = List.of(
					Blueprint.forged(WordRegistry.FLICK, WordRegistry.SHOCK, List.of(), 0, 1)
							.withMutation(MutationRegistry.OVERLOAD),
					Blueprint.forged(WordRegistry.FLICK, WordRegistry.REND, List.of(), 0, 1)
							.withMutation(MutationRegistry.DEEP_CUT),
					Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 1, 1),
					Blueprint.forged(WordRegistry.FLICK, WordRegistry.GALE, List.of(), 0, 2),
					Blueprint.forged(WordRegistry.FLICK, WordRegistry.RIME, List.of(), 2, 1),
					Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(WordRegistry.SPLIT), 0, 0),
					Blueprint.forged(WordRegistry.WARD, WordRegistry.RIME, List.of(), 0, 0),
					Blueprint.forged(WordRegistry.BLINK, WordRegistry.GALE, List.of(), 1, 0),
					Blueprint.forged(WordRegistry.FLICK, WordRegistry.RIME, List.of(), 1, 2),
					Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 2, 2),
					Blueprint.forged(WordRegistry.FLICK, WordRegistry.SHOCK, List.of(), 0, 0)
							.withMutation(MutationRegistry.SHOCK_CHAIN),
					Blueprint.forged(WordRegistry.FLICK, WordRegistry.REND, List.of(), 0, 0)
							.withMutation(MutationRegistry.SUNDER),
					Blueprint.forged(WordRegistry.BEAM, WordRegistry.QUAKE)
							.withMutation(MutationRegistry.AFTERSHOCK),
					Blueprint.forged(WordRegistry.CONE, WordRegistry.EMBER, List.of(WordRegistry.CHAIN), 0, 0),
					Blueprint.forged(WordRegistry.BEAM, WordRegistry.EMBER,
							List.of(WordRegistry.PIERCE, WordRegistry.DETONATE), 0, 0),
					Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER,
							List.of(WordRegistry.PIERCE, WordRegistry.CHAIN), 0, 0),
					Blueprint.forged(WordRegistry.BEAM, WordRegistry.REND, List.of(WordRegistry.CHAIN), 0, 0),
					Blueprint.forged(WordRegistry.CONE, WordRegistry.QUAKE)
							.withMutation(MutationRegistry.CONCUSSION),
					Blueprint.forged(WordRegistry.BEAM, WordRegistry.QUAKE, List.of(WordRegistry.PIERCE), 0, 0)
			);
			List<Blueprint> newForms = List.of(
					Blueprint.forged(WordRegistry.AURA, WordRegistry.RIME),
					Blueprint.forged(WordRegistry.AURA, WordRegistry.VORTEX, List.of(), 0, 1)
							.withMutation(MutationRegistry.COLLAPSE),
					Blueprint.forged(WordRegistry.ZONE, WordRegistry.VORTEX)
							.withMutation(MutationRegistry.CRUSH),
					Blueprint.forged(WordRegistry.ZONE, WordRegistry.QUAKE),
					Blueprint.forged(WordRegistry.SIGIL, WordRegistry.RIME),
					Blueprint.forged(WordRegistry.SIGIL, WordRegistry.EMBER),
					Blueprint.forged(WordRegistry.SKYFALL, WordRegistry.EMBER),
					Blueprint.forged(WordRegistry.SKYFALL, WordRegistry.REND)
			);
			List<Blueprint> beam = List.of(
					Blueprint.forged(WordRegistry.BEAM, WordRegistry.SHOCK),
					Blueprint.forged(WordRegistry.BEAM, WordRegistry.EMBER,
							List.of(WordRegistry.PIERCE), 0, 1),
					Blueprint.forged(WordRegistry.CONE, WordRegistry.GALE, List.of(), 0, 1),
					Blueprint.forged(WordRegistry.CONE, WordRegistry.RIME, List.of(), 0, 0),
					Blueprint.forged(WordRegistry.BEAM, WordRegistry.VORTEX),
					Blueprint.forged(WordRegistry.BEAM, WordRegistry.QUAKE,
							List.of(WordRegistry.PIERCE), 0, 0)
			);
			List<Blueprint> trigger = List.of(
					Blueprint.forged(WordRegistry.SIGIL, WordRegistry.RIME),
					Blueprint.forged(WordRegistry.SIGIL, WordRegistry.VORTEX),
					Blueprint.forged(WordRegistry.AURA, WordRegistry.RIME),
					Blueprint.forged(WordRegistry.AURA, WordRegistry.GALE),
					Blueprint.forged(WordRegistry.ZONE, WordRegistry.EMBER),
					Blueprint.forged(WordRegistry.ZONE, WordRegistry.VORTEX),
					Blueprint.forged(WordRegistry.SKYFALL, WordRegistry.SHOCK),
					Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER),
					Blueprint.forged(WordRegistry.WARD, WordRegistry.RIME),
					Blueprint.forged(WordRegistry.FLICK, WordRegistry.SHOCK)
			);
			return switch (scenario) {
				case "multi_zone" -> {
					List<Blueprint> combined = new ArrayList<>(newForms);
					combined.addAll(legacy);
					yield List.copyOf(combined);
				}
				case "beam_heavy" -> {
					List<Blueprint> combined = new ArrayList<>(beam);
					combined.addAll(legacy);
					yield List.copyOf(combined);
				}
				case "trigger_heavy" -> {
					List<Blueprint> combined = new ArrayList<>(trigger);
					combined.addAll(new ArrayList<>(newForms));
					yield List.copyOf(combined);
				}
				default -> {
					List<Blueprint> combined = new ArrayList<>(legacy);
					combined.addAll(newForms);
					yield List.copyOf(combined);
				}
			};
		}
		void spawnTarget(TargetState target) {
			Zombie zombie = new TestZombie(level).disableAiGoals();
			zombie.setPos(target.home.x, target.home.y, target.home.z);
			resetLiving(zombie, target.home);
			level.addFreshEntity(zombie);
			target.zombie = zombie;
		}

		void resetLiving(LivingEntity living, Vec3 position) {
			living.setPos(position.x, position.y, position.z);
			living.setHealth(living.getMaxHealth());
			living.removeAllEffects();
			living.setAbsorptionAmount(0.0f);
			living.setRemainingFireTicks(0);
			living.setTicksFrozen(0);
			living.setDeltaMovement(Vec3.ZERO);
			living.resetFallDistance();
			living.invulnerableTime = 0;
			living.hurtTime = 0;
			living.hurtMarked = false;
		}

		void resetCaster(CasterState state) {
			TestDummyPlayer player = state.player;
			player.setPos(state.home.x, state.home.y, state.home.z);
			player.setYRot(state.yaw);
			player.setXRot(0.0f);
			player.setDeltaMovement(Vec3.ZERO);
			player.resetFallDistance();
			player.setHealth(20.0f);
			player.setRemainingFireTicks(0);
			player.setTicksFrozen(0);
			player.invulnerableTime = 0;
			player.hurtTime = 0;
			player.setItemSlot(EquipmentSlot.MAINHAND, ModItems.adeptWand());
			player.getInventory().setSelectedSlot(0);
		}

		void tick(MinecraftServer server, long nowNanos) {
			if (finished) {
				return;
			}
			try {
				if (!draining) {
					runActiveTick(nowNanos);
				} else {
					runDrainTick();
				}
			} catch (Throwable throwable) {
				String message = throwable.getClass().getSimpleName() + ": " + throwable.getMessage();
				VoiceSorcery.LOGGER.error("{} EXCEPTION {}", LOG_PREFIX, message, throwable);
				fail(message);
			}
		}

		void runActiveTick(long nowNanos) {
			if (activeTicks < activeTicksTarget && tickStartNanos != 0L) {
				double durationMs = Math.max(0.0, (nowNanos - tickStartNanos) / 1_000_000.0);
				tickSamples[activeTicks] = durationMs;
			}
			activeTicks++;
			CastService service = VoiceSorcery.castService();
			for (TargetState target : targets) {
				if (target.zombie == null || target.zombie.isRemoved() || !target.zombie.isAlive()) {
					if (target.zombie != null && !target.zombie.isRemoved()) {
						target.zombie.discard();
					}
					target.respawns++;
					spawnTarget(target);
				} else {
					resetLiving(target.zombie, target.home);
				}
			}
			for (CasterState state : casters) {
				TestDummyPlayer player = state.player;
				resetCaster(state);
				PlayerProgress data = ProgressionService.progress(player);
				data.setAether(160);
				data.clearCooldowns();
				if (service.activeSession(player).isEmpty() && ((activeTicks + state.index) % 2 == 0)) {
					boolean shoutIntent = ((activeTicks + state.index) % 12 == 0);
					if (shoutIntent && !state.pages.isEmpty()) {
						GrimoirePage shoutPage = state.pages.get(state.shoutCursor % state.pages.size());
						state.shoutCursor++;
						CastService.BeginResult shoutResult = service.begin(player, shoutPage.id(),
								CastSource.KEYBOARD, CastMode.SHOUT);
						if (shoutResult.accepted() && shoutResult.session().mode() == CastMode.SHOUT) {
							shoutCasts++;
						}
					} else {
						GrimoirePage page = state.pages.get(state.cursor % state.pages.size());
						state.cursor++;
						service.begin(player, page.id());
					}
				}
				int graphCadence = "beam_heavy".equals(scenario) || "trigger_heavy".equals(scenario) ? 3 : 5;
				if (!state.graphPages.isEmpty() && ((activeTicks + state.index) % graphCadence == 0)) {
					boolean shoutGraph = ((activeTicks + state.index) % (graphCadence * 3) == 0)
							&& !state.shoutGraphPages.isEmpty();
					CompiledSpell graph;
					CastMode graphMode = shoutGraph ? CastMode.SHOUT : CastMode.NORMAL;
					if (shoutGraph) {
						graph = state.shoutGraphPages.get(state.shoutGraphCursor % state.shoutGraphPages.size());
						state.shoutGraphCursor++;
					} else {
						graph = state.graphPages.get(state.graphCursor % state.graphPages.size());
						state.graphCursor++;
					}
					if (service.instances().start(player, graph, WandTier.ADEPT, null, UUID.randomUUID(),
							graphMode, null) != null) {
						graphCasts++;
						if (shoutGraph) {
							shoutCasts++;
						}
					}
				}
				if (data.aether() < 0) {
					negativeAetherSeen = true;
				}
			}
			int sessions = service.activeSessionCount();
			maxSessions = Math.max(maxSessions, sessions);
			maxActiveStatuses = Math.max(maxActiveStatuses, service.statuses().activeStatusCount());
			maxPendingPulses = Math.max(maxPendingPulses, service.pendingPulseCount());
			maxCastInstances = Math.max(maxCastInstances, service.activeCastInstanceCount());
			maxPersistentEmitters = Math.max(maxPersistentEmitters, service.activePersistentEmitterCount());
			maxActiveTriggers = Math.max(maxActiveTriggers, service.activeTriggerCount());
			maxProgramTasks = Math.max(maxProgramTasks, service.pendingProgramTaskCount());
			int tracked = 0;
			for (CasterState state : casters) {
				tracked += service.liveProjectileCount(state.player.getUUID());
			}
			maxTrackedProjectiles = Math.max(maxTrackedProjectiles, tracked);
			if (++entityScanCounter >= 5) {
				entityScanCounter = 0;
				int actual = countProjectileEntities();
				maxActualProjectiles = Math.max(maxActualProjectiles, actual);
			}
			if (activeTicks >= activeTicksTarget) {
				draining = true;
				drainTicks = 0;
			}
		}

		void runDrainTick() {
			CastService service = VoiceSorcery.castService();
			for (TargetState target : targets) {
				if (target.zombie != null && !target.zombie.isRemoved() && target.zombie.isAlive()) {
					resetLiving(target.zombie, target.home);
				}
			}
			for (CasterState state : casters) {
				resetCaster(state);
			}
			int sessions = service.activeSessionCount();
			maxSessions = Math.max(maxSessions, sessions);
			maxActiveStatuses = Math.max(maxActiveStatuses, service.statuses().activeStatusCount());
			maxPendingPulses = Math.max(maxPendingPulses, service.pendingPulseCount());
			maxCastInstances = Math.max(maxCastInstances, service.activeCastInstanceCount());
			maxPersistentEmitters = Math.max(maxPersistentEmitters, service.activePersistentEmitterCount());
			maxActiveTriggers = Math.max(maxActiveTriggers, service.activeTriggerCount());
			maxProgramTasks = Math.max(maxProgramTasks, service.pendingProgramTaskCount());
			int tracked = 0;
			for (CasterState state : casters) {
				tracked += service.liveProjectileCount(state.player.getUUID());
			}
			maxTrackedProjectiles = Math.max(maxTrackedProjectiles, tracked);
			drainTicks++;
			if (drainTicks >= DRAIN_TICKS) {
				finish();
			}
		}

		int countProjectileEntities() {
			AABB arena = new AABB(88, 145, 88, 112, 158, 112);
			List<FlickProjectile> projectiles = level.getEntities(
					EntityTypeTest.forClass(FlickProjectile.class), arena, entity -> true);
			return projectiles.size();
		}

		void finish() {
			if (finished) {
				return;
			}
			finished = true;
			CastService service = VoiceSorcery.castService();
			ServerConfig config = VoiceSorcery.serverConfig();
			List<String> failures = new ArrayList<>();
			int checks = 0;

			int activeSessions = service.activeSessionCount();
			int trackedLeft = 0;
			for (CasterState state : casters) {
				trackedLeft += service.liveProjectileCount(state.player.getUUID());
			}
			int actualLeft = countProjectileEntities();
			if (activeSessions == 0) {
				checks++;
			} else {
				failures.add("active sessions leaked=" + activeSessions);
			}
			if (trackedLeft == 0) {
				checks++;
			} else {
				failures.add("tracked projectiles leaked=" + trackedLeft);
			}
			if (actualLeft == 0) {
				checks++;
			} else {
				failures.add("projectile entities leaked=" + actualLeft);
			}
			int activeStatuses = service.statuses().activeStatusCount();
			if (activeStatuses == 0) {
				checks++;
			} else {
				failures.add("active statuses leaked=" + activeStatuses);
			}
			if (maxActiveStatuses <= config.caps.maxActiveStatuses) {
				checks++;
			} else {
				failures.add("max active statuses " + maxActiveStatuses + " exceeded cap "
						+ config.caps.maxActiveStatuses);
			}
			int pendingPulsesLeft = service.pendingPulseCount();
			if (pendingPulsesLeft == 0) {
				checks++;
			} else {
				failures.add("pending pulses leaked=" + pendingPulsesLeft);
			}
			if (maxPendingPulses <= config.caps.maxPendingAftershocks) {
				checks++;
			} else {
				failures.add("max pending pulses " + maxPendingPulses + " exceeded cap "
						+ config.caps.maxPendingAftershocks);
			}
			int projectileCap = config.caps.maxProjectilesPerCaster;
			if (maxSessions <= casterCount) {
				checks++;
			} else {
				failures.add("max sessions " + maxSessions + " exceeded casters " + casterCount);
			}
			if (maxTrackedProjectiles <= casterCount * projectileCap) {
				checks++;
			} else {
				failures.add("max tracked projectiles " + maxTrackedProjectiles + " exceeded cap "
						+ (casterCount * projectileCap));
			}
			if (maxActualProjectiles <= casterCount * projectileCap) {
				checks++;
			} else {
				failures.add("max projectile entities " + maxActualProjectiles + " exceeded cap "
						+ (casterCount * projectileCap));
			}
			if (!negativeAetherSeen) {
				checks++;
			} else {
				failures.add("negative Aether observed during stress");
			}
			double earlyAvg = average(0, tickSamples.length / 2);
			double lateAvg = average(tickSamples.length / 2, tickSamples.length);
			double maxTick = 0.0;
			for (double sample : tickSamples) {
				maxTick = Math.max(maxTick, sample);
			}
			double avgTick = average(0, tickSamples.length);
			if (lateAvg <= earlyAvg * 2.0 + 3.0) {
				checks++;
			} else {
				failures.add(String.format(Locale.ROOT, "tick time grew: early=%.2fms late=%.2fms",
						earlyAvg, lateAvg));
			}
			if (service.activeCastInstanceCount() == 0) {
				checks++;
			} else {
				failures.add("cast instances leaked=" + service.activeCastInstanceCount());
			}
			if (service.activePersistentEmitterCount() == 0) {
				checks++;
			} else {
				failures.add("persistent emitters leaked=" + service.activePersistentEmitterCount());
			}
			if (service.activeTriggerCount() == 0) {
				checks++;
			} else {
				failures.add("active triggers leaked=" + service.activeTriggerCount());
			}
			if (service.pendingProgramTaskCount() == 0) {
				checks++;
			} else {
				failures.add("program tasks leaked=" + service.pendingProgramTaskCount());
			}
			if (maxCastInstances <= Math.min(config.caps.maxCastInstancesTotal,
					casterCount * config.caps.maxCastInstancesPerCaster)) {
				checks++;
			} else {
				failures.add("max cast instances " + maxCastInstances + " exceeded cap");
			}
			if (maxPersistentEmitters <= Math.min(config.caps.maxPersistentEmittersTotal,
					casterCount * config.caps.maxPersistentEmittersPerCaster)) {
				checks++;
			} else {
				failures.add("max persistent emitters " + maxPersistentEmitters + " exceeded cap");
			}
			if (maxActiveTriggers <= config.caps.maxActiveTriggersTotal) {
				checks++;
			} else {
				failures.add("max active triggers " + maxActiveTriggers + " exceeded cap");
			}
			if (maxProgramTasks <= config.caps.maxScheduledProgramTasks) {
				checks++;
			} else {
				failures.add("max program tasks " + maxProgramTasks + " exceeded cap");
			}
			if (graphCasts > 0) {
				checks++;
			} else {
				failures.add("stress did not exercise schema-2 graph casts");
			}
			if (shoutCasts > 0) {
				checks++;
			} else {
				failures.add("stress did not exercise Shout casts");
			}
			CastService.Stats stats = service.stats();
			if (stats.castsCompleted() > 0 && stats.projectilesSpawned() > 0) {
				checks++;
			} else {
				failures.add("stress did not exercise casts/projectiles: completed=" + stats.castsCompleted()
						+ " projectiles=" + stats.projectilesSpawned());
			}

			String metrics = String.format(Locale.ROOT,
					"scenario=%s casters=%d seconds=%d castsCompleted=%d castsCancelled=%d castsRejected=%d "
							+ "projectilesSpawned=%d splitChildren=%d maxSessions=%d maxTrackedProjectiles=%d "
							+ "maxActualProjectiles=%d maxMobs=%d maxActiveStatuses=%d maxPendingPulses=%d mobRespawns=%d "
							+ "graphCasts=%d maxCastInstances=%d maxPersistentEmitters=%d maxActiveTriggers=%d "
							+ "maxProgramTasks=%d shoutCasts=%d avgTickMs=%.2f earlyAvgMs=%.2f lateAvgMs=%.2f maxTickMs=%.2f",
					scenario, casterCount, seconds, stats.castsCompleted(), stats.castsCancelled(), stats.castsRejected(),
					stats.projectilesSpawned(), stats.splitChildrenSpawned(), maxSessions, maxTrackedProjectiles,
					maxActualProjectiles, maxMobs, maxActiveStatuses, maxPendingPulses, totalMobRespawns(),
					graphCasts, maxCastInstances, maxPersistentEmitters, maxActiveTriggers, maxProgramTasks,
					shoutCasts, avgTick, earlyAvg, lateAvg, maxTick);
			cleanup();
			if (!failures.isEmpty()) {
				String reason = String.join("; ", failures);
				lastStatus = "done FAIL " + reason;
				VoiceSorcery.LOGGER.error("{} RESULT FAIL checks={} {} {}", LOG_PREFIX, checks, reason, metrics);
				try {
					source.sendFailure(Component.literal("Cast stress FAIL: " + reason));
				} catch (RuntimeException ignored) {
				}
				running = null;
				return;
			}
			final int passCount = checks;
			lastStatus = "done PASS checks=" + passCount + " " + metrics;
			VoiceSorcery.LOGGER.info("{} RESULT PASS checks={} {}", LOG_PREFIX, passCount, metrics);
			try {
				source.sendSuccess(() -> Component.literal("Cast stress PASS (" + passCount + " checks)"), true);
			} catch (RuntimeException ignored) {
			}
			running = null;
		}

		int totalMobRespawns() {
			int total = 0;
			for (TargetState target : targets) {
				total += target.respawns;
			}
			return total;
		}

		double average(int from, int to) {
			if (to <= from) {
				return 0.0;
			}
			double sum = 0.0;
			for (int i = from; i < to; i++) {
				sum += tickSamples[i];
			}
			return sum / (to - from);
		}

		void fail(String message) {
			if (finished) {
				return;
			}
			finished = true;
			lastStatus = "done FAIL " + message;
			cleanup();
			running = null;
			VoiceSorcery.LOGGER.error("{} RESULT FAIL {}", LOG_PREFIX, message);
			try {
				source.sendFailure(Component.literal("Cast stress FAIL: " + message));
			} catch (RuntimeException ignored) {
			}
		}

		void cleanup() {
			if (level == null) {
				return;
			}
			CastService service = VoiceSorcery.castService();
			AABB arena = new AABB(88, 145, 88, 112, 158, 112);
			List<FlickProjectile> projectiles = level.getEntities(
					EntityTypeTest.forClass(FlickProjectile.class), arena, entity -> true);
			for (FlickProjectile projectile : projectiles) {
				projectile.discard();
			}
			for (TargetState target : targets) {
				if (target.zombie != null && !target.zombie.isRemoved()) {
					target.zombie.discard();
				}
			}
			if (service != null) {
				service.clearActiveSessionsForTest();
				service.wards().clear();
				service.scheduler().clear();
				service.statuses().clear();
				service.pendingPulses().clear();
			}
			for (CasterState state : casters) {
				if (state.player != null) {
					state.player.removeAttached(ModAttachments.PLAYER_PROGRESS);
				}
			}
			for (Map.Entry<BlockPos, BlockState> entry : originalBlocks.entrySet()) {
				level.setBlockAndUpdate(entry.getKey(), entry.getValue());
			}
			level.setDayTime(originalDayTime);
			if (ticketChunk != null) {
				level.getChunkSource().removeTicketWithRadius(TicketType.PLAYER_LOADING, ticketChunk, 5);
				level.getChunkSource().removeTicketWithRadius(TicketType.PLAYER_SIMULATION, ticketChunk, 5);
				ticketChunk = null;
			}
		}
	}
}
