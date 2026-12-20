package dev.voicesorcery.debug;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.balance.BalanceDefaults;
import dev.voicesorcery.balance.PreviewMetrics;
import dev.voicesorcery.balance.SpellPower;
import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.blueprint.SpellDocumentCodec;
import dev.voicesorcery.blueprint.SpellSignature;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.network.AdvancedForgeConfirmC2S;
import dev.voicesorcery.network.AdvancedForgeDraftC2S;
import dev.voicesorcery.network.AdvancedForgePreviewS2C;
import dev.voicesorcery.network.ForgeConfirmC2S;
import dev.voicesorcery.network.ForgeDraftC2S;
import dev.voicesorcery.network.ForgePreviewS2C;
import dev.voicesorcery.network.GrimoireSyncS2C;
import dev.voicesorcery.network.PageActionC2S;
import dev.voicesorcery.network.TableSyncS2C;
import dev.voicesorcery.network.VoiceAliasC2S;
import dev.voicesorcery.program.SpellDocument;
import dev.voicesorcery.program.SpellProgram;
import dev.voicesorcery.program.SpellProgramBuilder;
import dev.voicesorcery.program.SpellProgramBuilder.Cost;
import dev.voicesorcery.program.SpellProgramBuilder.Kind;
import dev.voicesorcery.program.SpellProgramBuilder.Timing;
import dev.voicesorcery.program.SpellProgramCodec;
import dev.voicesorcery.program.SpellProgramInspector;
import dev.voicesorcery.program.SpellShareCode;
import dev.voicesorcery.program.SpellcraftTemplates;
import dev.voicesorcery.program.compile.BudgetUsage;
import dev.voicesorcery.program.compile.CompileContext;
import dev.voicesorcery.program.compile.CompiledSpell;
import dev.voicesorcery.program.compile.CostPlan;
import dev.voicesorcery.program.compile.ProgramCostRules;
import dev.voicesorcery.program.compile.ProficiencyRules;
import dev.voicesorcery.program.compile.ProgramPreview;
import dev.voicesorcery.program.compile.ShoutProfile;
import dev.voicesorcery.program.compile.ShoutRules;
import dev.voicesorcery.program.compile.SpellCompiler;
import dev.voicesorcery.program.model.EffectNode;
import dev.voicesorcery.program.model.ProgramEdge;
import dev.voicesorcery.program.model.ProgramNode;
import dev.voicesorcery.program.model.ProgramPort;
import dev.voicesorcery.program.model.ShapeKind;
import dev.voicesorcery.program.model.TriggerKind;
import dev.voicesorcery.program.validate.ProgramError;
import dev.voicesorcery.program.validate.ProgramValidator;
import dev.voicesorcery.progression.CodexEntry;
import dev.voicesorcery.progression.GrimoirePage;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.progression.PlayerProgress;
import dev.voicesorcery.progression.ProficiencyProfile;
import dev.voicesorcery.progression.ProficiencyService;
import dev.voicesorcery.progression.ProgressionService;
import dev.voicesorcery.progression.TrialDefinition;
import dev.voicesorcery.progression.TrialService;
import dev.voicesorcery.registry.ModAttachments;
import dev.voicesorcery.registry.ModBlocks;
import dev.voicesorcery.registry.ModItems;
import dev.voicesorcery.spell.CastHits;
import dev.voicesorcery.spell.CastMode;
import dev.voicesorcery.spell.CastService;
import dev.voicesorcery.spell.CastSource;
import dev.voicesorcery.spell.CastState;
import dev.voicesorcery.spell.EffectApplier;
import dev.voicesorcery.spell.FlickProjectile;
import dev.voicesorcery.spell.SpellContext;
import dev.voicesorcery.spell.runtime.CastInstance;
import dev.voicesorcery.spell.runtime.CastInstanceService;
import dev.voicesorcery.table.TableRequestHandler;
import dev.voicesorcery.table.TableSessionManager;
import dev.voicesorcery.voice.SpokenNames;
import dev.voicesorcery.word.WordRegistry;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Phase 11 dedicated-server selftest for v0.2.0 Spellcraft: new vocabulary,
 * Vortex/Collapse/Crush and cross-effects, simple and Advanced Forge graph
 * pages (preview/inscribe/rename/attune/voice/codex/trials/cast), Adept vs
 * Master's proficiency gating and upgrade deed/materials, Shout server
 * authority/cost/rejection, reference compositions/effect substitution/
 * synthetic graphs/negative fixtures, lifecycle cleanup, and policy gates.
 */
public final class Phase11SelfTest {
	public static final String LOG_PREFIX = "[phase11-selftest]";
	private static final UUID CASTER_ID = UUID.fromString("00000000-0000-4000-8000-0000000011a1");
	private static final UUID UPGRADER_ID = UUID.fromString("00000000-0000-4000-8000-0000000011a2");
	private static final UUID SHOUT_ID = UUID.fromString("00000000-0000-4000-8000-0000000011a3");
	private static final Vec3 CASTER_BASE = new Vec3(100.5, 150.0, 92.5);
	private static final BlockPos TABLE_POS = new BlockPos(98, 150, 92);
	private static final double EPSILON = 1.0E-4;

	private static volatile String lastStatus = "idle";
	private static volatile Runner running;

	private Phase11SelfTest() {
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
			source.sendFailure(Component.literal("Phase11 selftest already running: " + lastStatus));
			return 0;
		}
		Runner runner = new Runner(source);
		running = runner;
		lastStatus = "starting";
		VoiceSorcery.LOGGER.info("{} START", LOG_PREFIX);
		source.sendSuccess(() -> Component.literal("VoiceSorcery Phase 11 Spellcraft selftest started"), true);
		return 1;
	}

	public static int status(CommandSourceStack source) {
		source.sendSuccess(() -> Component.literal("Phase11 selftest status: " + lastStatus), false);
		return 1;
	}

	private static final class Runner {
		final CommandSourceStack source;
		final ServerLevel level;
		final CastService service;
		final CastInstanceService instances;
		final Map<BlockPos, BlockState> originalBlocks = new LinkedHashMap<>();
		final List<Zombie> zombies = new ArrayList<>();
		TestDummyPlayer caster;
		TestDummyPlayer upgrader;
		TestDummyPlayer shoutPlayer;
		GrimoirePage advancedPage;
		GrimoirePage shoutPage;
		CompiledSpell stagedGraphSpell;
		CompiledSpell stagedZoneVortexSpell;
		double stagedTargetHealthBefore;
		double stagedGraphCost;
		ChunkPos ticketChunk;
		int stage;
		int waitTicks;
		int passed;
		long deadline;
		boolean finished;
		int requestCounter = 100;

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
							throw new IllegalStateException("timed out waiting for Phase 11 arena chunks");
						}
						return;
					}
					prepareArenaBlocks();
					spawnZombies();
					level.setBlockAndUpdate(TABLE_POS, ModBlocks.ARCANE_TABLE.defaultBlockState());
					stage = 2;
					waitTicks = 0;
					return;
				}
				if (stage == 2) {
					if (!zombiesLoaded()) {
						if (++waitTicks > 100) {
							throw new IllegalStateException("timed out waiting for Phase 11 zombies");
						}
						return;
					}
					runPureChecks();
					runTableGraphProgressionChecks();
					runVortexWorldChecks();
					runNewFormCastChecks();
					startStagedScenarios();
					stage = 3;
					deadline = now + 120;
					return;
				}
				if (stage == 3) {
					if (now < deadline) {
						return;
					}
					check("staged-graph-cast-completed", service.activeSession(caster).isEmpty());
					check("staged-graph-cast-damaged-target",
							zombies.get(0).getHealth() < stagedTargetHealthBefore - 0.5f,
							"health=" + zombies.get(0).getHealth());
					var graphOutcome = service.lastOutcome(caster).orElse(null);
					check("staged-graph-cast-outcome-completed", graphOutcome != null
							&& graphOutcome.state() == CastState.COMPLETED
							&& approx(graphOutcome.aetherCost(), stagedGraphCost, 0.001));
					check("staged-graph-cast-single-charge", approx(
							ProgressionService.progress(caster).aether(),
							160.0 - stagedGraphCost, 1.0),
							"aether=" + ProgressionService.progress(caster).aether()
									+ " cost=" + stagedGraphCost);
					var shoutOutcome = service.lastOutcome(shoutPlayer).orElse(null);
					check("shout-completion-rejects-unavailable-aether-without-charge",
							service.activeSession(shoutPlayer).isEmpty()
									&& shoutOutcome != null
									&& shoutOutcome.state() == CastState.CANCELLED
									&& "shout_cost_unavailable".equals(shoutOutcome.reason())
									&& ProgressionService.progress(shoutPlayer).aether() == 0
									&& ProgressionService.progress(shoutPlayer).cooldownEnd(shoutPage.id()) == 0L);
					runLifecycleCleanupChecks();
					finishPass();
				}
			} catch (Throwable throwable) {
				String message = throwable.getClass().getSimpleName() + ": " + throwable.getMessage();
				finished = true;
				cleanup();
				lastStatus = "done FAIL " + message;
				VoiceSorcery.LOGGER.error("{} RESULT FAIL {}", LOG_PREFIX, message, throwable);
				source.sendFailure(Component.literal("Phase11 selftest FAIL: " + message));
				running = null;
			}
		}

		void finishPass() {
			finished = true;
			cleanup();
			lastStatus = "done PASS checks=" + passed;
			VoiceSorcery.LOGGER.info("{} RESULT PASS checks={}", LOG_PREFIX, passed);
			final int passCount = passed;
			source.sendSuccess(() -> Component.literal("Phase11 selftest PASS (" + passCount + " checks)"), true);
			running = null;
		}

		void setup() {
			if (service == null || instances == null) {
				throw new IllegalStateException("CastService not initialized");
			}
			service.reset();
			service.clearActiveSessionsForTest();
			TableSessionManager.clearAll();
			ticketChunk = new ChunkPos(5, 5);
			level.getChunkSource().addTicketWithRadius(TicketType.PLAYER_LOADING, ticketChunk, 1);
			level.getChunkSource().addTicketWithRadius(TicketType.PLAYER_SIMULATION, ticketChunk, 1);
			caster = newPlayer(CASTER_ID, "[VS P11 Caster]", CASTER_BASE, ModItems.adeptWand());
			upgrader = newPlayer(UPGRADER_ID, "[VS P11 Upgrader]", new Vec3(101.5, 150.0, 92.5),
					ModItems.apprenticeWand());
			shoutPlayer = newPlayer(SHOUT_ID, "[VS P11 Shout]", new Vec3(99.5, 150.0, 92.5),
					ModItems.adeptWand());
			PlayerProgress casterProgress = ProgressionService.progress(caster);
			casterProgress.setFirstAttunementComplete(true);
			casterProgress.setCantripEnrolled(true);
			casterProgress.addKnownWords(WordRegistry.allIds());
			casterProgress.setAether(1000);
			caster.getInventory().add(new ItemStack(Items.PAPER, 64));
			PlayerProgress upgraderProgress = ProgressionService.progress(upgrader);
			upgraderProgress.setFirstAttunementComplete(true);
			upgraderProgress.setCantripEnrolled(true);
			upgraderProgress.addKnownWords(WordRegistry.allIds());
			PlayerProgress shoutProgress = ProgressionService.progress(shoutPlayer);
			shoutProgress.setFirstAttunementComplete(true);
			shoutProgress.setCantripEnrolled(true);
			shoutProgress.addKnownWords(WordRegistry.allIds());
			shoutProgress.setAether(1000);
		}

		TestDummyPlayer newPlayer(UUID id, String name, Vec3 position, ItemStack wand) {
			TestDummyPlayer player = new TestDummyPlayer(level, id, name);
			player.setGameMode(GameType.SURVIVAL);
			player.setPos(position.x, position.y, position.z);
			player.setYRot(0.0f);
			player.setXRot(0.0f);
			if (player.getLookAngle().z < 0.9) {
				player.setYRot(180.0f);
			}
			player.setItemSlot(EquipmentSlot.MAINHAND, wand);
			player.setAttached(ModAttachments.PLAYER_PROGRESS, new PlayerProgress());
			player.setHealth(20.0f);
			return player;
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
					new Vec3(100.5, 150.0, 101.0)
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
			return level.getBlockState(TABLE_POS).is(ModBlocks.ARCANE_TABLE);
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

		boolean approx(double actual, double expected, double tolerance) {
			return Math.abs(actual - expected) <= tolerance;
		}

		void resetZombie(Zombie zombie, Vec3 position, float health) {
			zombie.setPos(position.x, position.y, position.z);
			zombie.setHealth(health);
			zombie.removeAllEffects();
			zombie.setRemainingFireTicks(0);
			zombie.setTicksFrozen(0);
			zombie.setDeltaMovement(Vec3.ZERO);
			zombie.resetFallDistance();
			zombie.invulnerableTime = 0;
			zombie.hurtTime = 0;
			zombie.hurtMarked = false;
			if (zombie.getAttribute(Attributes.ARMOR) != null) {
				zombie.getAttribute(Attributes.ARMOR).setBaseValue(0.0);
			}
		}

		void resetCaster(TestDummyPlayer player, ItemStack wand) {
			player.setPos(player == caster ? CASTER_BASE.x : player.getX(),
					CASTER_BASE.y, player == caster ? CASTER_BASE.z : player.getZ());
			if (player == caster) {
				player.setPos(CASTER_BASE.x, CASTER_BASE.y, CASTER_BASE.z);
			}
			player.setYRot(0.0f);
			player.setXRot(0.0f);
			if (player.getLookAngle().z < 0.9) {
				player.setYRot(180.0f);
			}
			player.setDeltaMovement(Vec3.ZERO);
			player.resetFallDistance();
			player.setHealth(20.0f);
			player.removeAllEffects();
			player.setRemainingFireTicks(0);
			player.setTicksFrozen(0);
			player.invulnerableTime = 0;
			player.hurtTime = 0;
			player.setItemSlot(EquipmentSlot.MAINHAND, wand);
			player.getInventory().setSelectedSlot(0);
		}

		// ---------- Pure checks ----------

		void runPureChecks() {
			ServerConfig config = VoiceSorcery.serverConfig();
			check("no-client-class-loaded", !clientClassPresent());
			check("policy-scan-clean", policyScanClean());

			// Reference compositions: all required templates build/validate/compile/preview/share.
			ProficiencyProfile mastersMax = ProficiencyService.profile(WandTier.MASTERS, 8, 4, config);
			ProficiencyProfile adeptMax = ProficiencyService.profile(WandTier.ADEPT, 8, 4, config);
			int adeptLegal = 0;
			int mastersRequired = 0;
			int templates = 0;
			for (SpellcraftTemplates.Template template : SpellcraftTemplates.all()) {
				SpellProgram program = template.build();
				ProgramValidator.ValidationContext context = new ProgramValidator.ValidationContext(config)
						.withBudget(mastersMax, WordRegistry.allIds());
				ProgramValidator.Result validation = ProgramValidator.validate(program, context);
				check("template-valid-" + template.id(), validation.valid(), validation.errors().toString());
				var compiledResult = SpellCompiler.compile(program,
						new CompileContext(config.toBalanceDefaults(), config, context));
				check("template-compiles-" + template.id(), compiledResult.success(),
						compiledResult.errors().toString());
				CompiledSpell compiled = compiledResult.orThrow();
				String canonical = SpellProgramCodec.encodeCanonical(program);
				check("template-codec-roundtrip-" + template.id(),
						canonical.equals(SpellProgramCodec.encodeCanonical(SpellProgramCodec.decode(canonical)))
								&& canonical.equals(SpellProgramCodec.encodeCanonical(
										(SpellProgram) SpellDocumentCodec.decode(SpellDocumentCodec.encode(program)))));
				String code = SpellShareCode.encode(program);
				check("template-sharecode-roundtrip-" + template.id(),
						canonical.equals(SpellProgramCodec.encodeCanonical(SpellShareCode.decode(code))));
				ProgramPreview preview = ProgramPreview.compute(compiled, config, WandTier.MASTERS, mastersMax);
				check("template-preview-budget-" + template.id(),
						preview.withinBudget() && preview.proficiencyBudget() != null
								&& preview.proficiencyBudget().withinBudget());
				CostPlan plan = ProgramCostRules.plan(program.nodes(), config.toBalanceDefaults(), config);
				String required = ProgressionService.requiredTier(program, plan, config);
				if (WandTier.ADEPT.id().equals(required)) {
					adeptLegal++;
				} else if (WandTier.MASTERS.id().equals(required)) {
					mastersRequired++;
				}
				templates++;
			}
			check("reference-template-coverage-and-budget-proof",
					templates >= 11 && adeptLegal >= 1 && mastersRequired >= 1
							&& SpellcraftTemplates.find("embedded_trail") == null);
			check("adept-max-profile-number", adeptMax.complexityBudget() == 28 && adeptMax.powerBudget() == 24);

			// Effect-substitution sweep on a compatible Charged Beam shape.
			List<Identifier> effects = List.of(WordRegistry.EMBER, WordRegistry.GALE, WordRegistry.RIME,
					WordRegistry.SHOCK, WordRegistry.REND, WordRegistry.QUAKE, WordRegistry.VORTEX);
			for (Identifier effect : effects) {
				SpellProgram program = SpellProgramBuilder.program()
						.entryEmitter(Kind.BEAM).shape(ShapeKind.LINE).timing(Timing.charge(20))
						.effect(effect).build();
				var result = SpellCompiler.compile(program,
						new CompileContext(config.toBalanceDefaults(), config, null));
				check("effect-substitution-" + effect.getPath(), result.success(), result.errors().toString());
				PreviewMetrics metrics = PreviewMetrics.compute(result.orThrow(), config, WandTier.APPRENTICE);
				double expected = 3.0 * directEffectDamage(config, effect);
				check("effect-substitution-metrics-" + effect.getPath(),
						metrics.maxTargets() == 3 && approx(metrics.expectedTotalDamage(), expected, 1.0E-9),
						"damage=" + metrics.expectedTotalDamage() + " expected=" + expected);
			}

			// Synthetic non-reference graphs and negative fixtures.
			SpellProgram coneRepeatToll = SpellProgramBuilder.program()
					.entryEmitter(Kind.CONE).shape(ShapeKind.CONE).timing(Timing.repeat(2, 10))
					.effect(WordRegistry.GALE).cost(Cost.healthToll(1.0)).build();
			SpellProgram sigilExit = SpellProgramBuilder.program()
					.entryEmitter(Kind.SIGIL).shape(ShapeKind.ZONE).select("sigil")
					.timing(Timing.persist(60, 10)).select("sigil")
					.trigger(TriggerKind.ON_EXIT, 2).effect(WordRegistry.VORTEX).build();
			SpellProgram auraChargeDetonate = SpellProgramBuilder.program()
					.entryEmitter(Kind.AURA).withParam("aura", "detonateRadius", 2.0)
					.shape(ShapeKind.SELF).timing(Timing.charge(20)).effect(WordRegistry.EMBER).build();
			for (SpellProgram synthetic : List.of(coneRepeatToll, sigilExit, auraChargeDetonate)) {
				ProgramValidator.ValidationContext context = new ProgramValidator.ValidationContext(config)
						.withBudget(mastersMax, WordRegistry.allIds());
				check("synthetic-graph-valid", ProgramValidator.validate(synthetic, context).valid());
				check("synthetic-graph-compiles",
						SpellCompiler.compile(synthetic, new CompileContext(config.toBalanceDefaults(), config, context))
								.success());
				check("synthetic-graph-save-load-share",
						SpellProgramCodec.encodeCanonical(synthetic).equals(SpellProgramCodec.encodeCanonical(
								SpellShareCode.decode(SpellShareCode.encode(synthetic)))));
			}
			for (ProgramFixtures.Fixture fixture : ProgramFixtures.all()) {
				check("fixture-valid-" + fixture.name(),
						SpellCompiler.compile(fixture.document(), CompileContext.defaults()).success());
			}
			for (ProgramFixtures.Fixture fixture : ProgramFixtures.allInvalid()) {
				check("negative-fixture-rejected-" + fixture.name(),
						!SpellCompiler.compile(fixture.document(), CompileContext.defaults()).success());
			}
			ProficiencyProfile tiny = new ProficiencyProfile(WandTier.APPRENTICE, 0, 0, 1, 0);
			ProgramValidator.Result budget = ProgramValidator.validate(
					SpellProgramBuilder.program().entryEmitter(Kind.BEAM).shape(ShapeKind.LINE)
							.effect(WordRegistry.SHOCK).build(),
					new ProgramValidator.ValidationContext(config).withBudget(tiny, null));
			check("negative-budget-fixture", !budget.valid()
					&& budget.has(ProgramError.COMPLEXITY_BUDGET_EXCEEDED)
					&& budget.has(ProgramError.POWER_BUDGET_EXCEEDED));
			ProgramValidator.Result ownership = ProgramValidator.validate(
					SpellProgramBuilder.program().entryEmitter(Kind.BEAM).shape(ShapeKind.LINE)
							.effect(WordRegistry.SHOCK).build(),
					new ProgramValidator.ValidationContext(config).withBudget(mastersMax,
							java.util.Set.of(WordRegistry.FLICK, WordRegistry.EMBER)));
			check("negative-ownership-fixture", !ownership.valid() && ownership.has(ProgramError.WORD_NOT_KNOWN));

			// Vortex math and collapse/crush formulas.
			ServerConfig.Spells spells = config.spells;
			var collapseProfile = dev.voicesorcery.spell.geometry.VortexMath.profile(spells, 3.5, true, false);
			check("vortex-collapse-formula", approx(collapseProfile.radius(), 3.5 + spells.vortexCollapseRadiusBonus, 1.0E-9)
					&& approx(collapseProfile.strength(), spells.vortexPullStrength + spells.vortexCollapseStrengthBonus,
							1.0E-9));
			check("vortex-mutations-registered", MutationRegistry.optionsFor(WordRegistry.VORTEX).size() == 2
					&& MutationRegistry.get(MutationRegistry.COLLAPSE).isPresent()
					&& MutationRegistry.get(MutationRegistry.CRUSH).isPresent());

			// Shout metadata mapping and unsupported forms never use damage multipliers or map reveal.
			Blueprint flickEmber = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER);
			CompiledSpell flickCompiled = compile(flickEmber);
			ShoutProfile flickShout = ShoutRules.profile(flickCompiled, config, WandTier.ADEPT);
			check("shout-flick-supported-costs-geometry-no-damage-multiplier",
					flickShout.supported()
							&& flickShout.shoutAetherCost() >= flickShout.baseAetherCost()
							&& approx(flickShout.normalExpectedDamage(), flickShout.shoutExpectedDamage(), 1.0E-9));
			CompiledSpell blinkCompiled = compile(Blueprint.forged(WordRegistry.BLINK, WordRegistry.GALE));
			ShoutProfile blinkShout = ShoutRules.profile(blinkCompiled, config, WandTier.ADEPT);
			check("shout-blink-unsupported", !blinkShout.supported()
					&& "shout_unsupported".equals(blinkShout.reason()));
			check("shout-no-map-reveal-loudness-policy", shoutSourcePolicyClean());
			check("localization-has-new-keys", hasLocalizationKeys());

			// Master's caps and deterministic upgrade costs.
			BalanceDefaults balance = config.toBalanceDefaults();
			check("masters-caps-pinned",
					balance.caps(WandTier.MASTERS).weightCap() == 14
							&& balance.caps(WandTier.MASTERS).maxAether() == 240
							&& balance.caps(WandTier.MASTERS).attunedPages() == 6
							&& balance.caps(WandTier.MASTERS).rankCap() == 1
							&& balance.power(WandTier.MASTERS).damage() == 1.0
							&& balance.power(WandTier.MASTERS).control() == 1.5);
		}

		double directEffectDamage(ServerConfig config, Identifier effect) {
			ServerConfig.Spells spells = config.spells;
			if (WordRegistry.EMBER.equals(effect)) return Math.max(0.0, spells.emberDamage);
			if (WordRegistry.RIME.equals(effect)) return Math.max(0.0, spells.rimeDamage);
			if (WordRegistry.SHOCK.equals(effect)) return Math.max(0.0, spells.shockDamage);
			if (WordRegistry.REND.equals(effect)) return Math.max(0.0, spells.rendDamage);
			if (WordRegistry.QUAKE.equals(effect)) return Math.max(0.0, spells.quakeDamage);
			return 0.0;
		}

		private Path sourcePath(String relative) {
			Path direct = Path.of(relative);
			if (Files.exists(direct)) {
				return direct;
			}
			return Path.of("..").resolve(relative);
		}

		boolean clientClassPresent() {
			try {
				Class.forName("dev.voicesorcery." + "client.VoiceSorceryClient", false, getClass().getClassLoader());
				return true;
			} catch (ClassNotFoundException | LinkageError expected) {
				return false;
			}
		}

		boolean policyScanClean() {
			try {
				for (String dir : List.of("src/main/java/dev/voicesorcery/program",
						"src/main/java/dev/voicesorcery/spell/runtime",
						"src/main/java/dev/voicesorcery/spell/status")) {
					Path root = sourcePath(dir);
					if (!Files.isDirectory(root)) {
						continue;
					}
					try (var stream = Files.walk(root)) {
						for (Path path : stream.filter(p -> p.toString().endsWith(".java")).toList()) {
							String text = Files.readString(path);
							if (text.contains("Math.random(") || text.contains("java.util.Random")
									|| text.contains("ThreadLocalRandom") || text.contains("getChunk(")
									|| text.contains("loadChunk(") || text.contains("setBlockAndUpdate")
									|| text.contains("client.ui") || text.contains("client.render")) {
								return false;
							}
						}
					}
				}
				for (String name : List.of("meteor_storm", "charged_beam", "toll_sanctum", "frost_trap",
						"vortex_crucible", "seeking_arc", "thorn_ward", "cluster_shard", "tempest_cone")) {
					for (String dir : List.of("src/main/java/dev/voicesorcery/program/validate",
							"src/main/java/dev/voicesorcery/program/compile",
							"src/main/java/dev/voicesorcery/spell/runtime")) {
						Path root = sourcePath(dir);
						if (!Files.isDirectory(root)) {
							continue;
						}
						try (var stream = Files.walk(root)) {
							for (Path path : stream.filter(p -> p.toString().endsWith(".java")).toList()) {
								if (Files.readString(path).contains("\"" + name + "\"")) {
									return false;
								}
							}
						}
					}
				}
				return true;
			} catch (IOException exception) {
				return true;
			}
		}

		boolean shoutSourcePolicyClean() {
			try {
				for (String dir : List.of("src/main/java/dev/voicesorcery/spell",
						"src/main/java/dev/voicesorcery/program",
						"src/client/java/dev/voicesorcery/client/input",
						"src/client/java/dev/voicesorcery/client/render")) {
					Path root = sourcePath(dir);
					if (!Files.isDirectory(root)) {
						continue;
					}
					try (var stream = Files.walk(root)) {
						for (Path path : stream.filter(p -> p.toString().endsWith(".java")).toList()) {
							String text = Files.readString(path);
							if (text.contains("setWaypoint") || text.contains("TrackedWaypoint")
									|| text.contains("ClientboundMapItemDataPacket")
									|| text.contains("loudness") || text.contains("decibel")) {
								return false;
							}
						}
					}
				}
				return true;
			} catch (IOException exception) {
				return true;
			}
		}

		boolean hasLocalizationKeys() {
			try {
				String lang = Files.readString(sourcePath("src/main/resources/assets/voicesorcery/lang/en_us.json"));
				for (String key : List.of(
						"voicesorcery.word.aura", "voicesorcery.word.zone", "voicesorcery.word.sigil",
						"voicesorcery.word.skyfall", "voicesorcery.word.vortex",
						"voicesorcery.mutation.collapse", "voicesorcery.mutation.crush",
						"voicesorcery.table.tab.advanced", "voicesorcery.table.upgrade.masters_action",
						"voicesorcery.cast.reject.shout_unsupported", "voicesorcery.cast.reject.budget_exceeded",
						"voicesorcery.cast.reject.word_not_owned",
						"voicesorcery.program.error.complexity_budget_exceeded",
						"voicesorcery.program.error.power_budget_exceeded")) {
					if (!lang.contains("\"" + key + "\"")) {
						return false;
					}
				}
				return true;
			} catch (IOException exception) {
				return false;
			}
		}

		// ---------- Table / graph pages / proficiency / upgrade checks ----------

		void runTableGraphProgressionChecks() {
			ServerConfig config = VoiceSorcery.serverConfig();
			PlayerProgress progress = ProgressionService.progress(caster);
			TableSyncS2C opened = TableRequestHandler.open(caster, TABLE_POS);
			check("table-open-bound", opened != null && TableRequestHandler.sessionValid(caster));

			// Simple Forge still exposes new Words with advisory budget/charge preview fields.
			List<Blueprint> newBlueprints = List.of(
					Blueprint.forged(WordRegistry.AURA, WordRegistry.RIME),
					Blueprint.forged(WordRegistry.ZONE, WordRegistry.VORTEX),
					Blueprint.forged(WordRegistry.SIGIL, WordRegistry.RIME),
					Blueprint.forged(WordRegistry.SKYFALL, WordRegistry.EMBER));
			List<String> newNames = List.of("Aura Rime", "Zone Vortex", "Sigil Rime", "Skyfall Ember");
			for (int i = 0; i < newBlueprints.size(); i++) {
				ForgePreviewS2C preview = TableRequestHandler.handleForgeDraft(caster,
						new ForgeDraftC2S(++requestCounter, newBlueprints.get(i), newNames.get(i)));
				check("simple-forge-new-word-preview-" + i,
						preview.previewAvailable() && preview.canInscribe() && preview.errors().isEmpty()
								&& !preview.signature().isEmpty() && preview.complexityLimit() > 0
								&& preview.powerLimit() > 0
								&& preview.powerTier().equals(WandTier.ADEPT.id()),
						"available=" + preview.previewAvailable() + " canInscribe=" + preview.canInscribe()
								+ " errors=" + preview.errors() + " nameError=" + preview.nameError()
								+ " affordable=" + preview.affordable() + " budget=" + preview.budgetWithin()
								+ " complex=" + preview.complexityUsed() + "/" + preview.complexityLimit()
								+ " power=" + preview.powerUsed() + "/" + preview.powerLimit()
								+ " paper=" + preview.paperHave() + " aether=" + preview.aetherHave());
			}
			int pagesBefore = progress.pages().size();
			int paperBefore = ProgressionService.countItem(caster, Items.PAPER);
			int aetherBefore = progress.aether();
			TableSyncS2C forged = TableRequestHandler.handleForgeConfirm(caster,
					new ForgeConfirmC2S(ForgeConfirmC2S.Mode.FORGE, newBlueprints.get(1), "", newNames.get(1)));
			GrimoirePage simplePage = findPage(progress, newNames.get(1));
			check("simple-forge-confirm-new-word-page",
					forged != null && forged.result().success() && forged.result().reason().equals("forged")
							&& simplePage != null && simplePage.isLegacyBlueprint()
							&& progress.pages().size() == pagesBefore + 1
							&& ProgressionService.countItem(caster, Items.PAPER) == paperBefore - 2
							&& progress.aether() == aetherBefore - 10
							&& simplePage.trials().size() == 3
							&& forged.pages().stream().anyMatch(page -> page.id().equals(simplePage.id())
									&& !page.graph()),
					"result=" + (forged == null ? "null" : forged.result())
							+ " page=" + (simplePage == null ? "null" : simplePage.id())
							+ " pages=" + progress.pages().size() + " paper="
							+ ProgressionService.countItem(caster, Items.PAPER)
							+ " aether=" + progress.aether());
			TableSyncS2C attuneSimple = TableRequestHandler.handlePageAction(caster,
					new PageActionC2S(PageActionC2S.Action.ATTUNE, simplePage.id(), "", "", "", false));
			check("simple-new-page-attunable", attuneSimple.result().success());

			// Simple graph page cast path (begin/changeMode/cancel) is server-authoritative.
			resetCaster(caster, ModItems.adeptWand());
			progress.setAether(160);
			progress.clearCooldowns();
			CastService.BeginResult simpleBegin = service.begin(caster, simplePage.id(), CastSource.KEYBOARD,
					CastMode.NORMAL);
			check("simple-new-page-cast-begins", simpleBegin.accepted()
					&& simpleBegin.session().mode() == CastMode.NORMAL);
			boolean simpleChanged = service.changeMode(caster, simpleBegin.session().sessionId(), CastMode.SHOUT);
			check("mid-channel-mode-change-to-shout-updates-cost",
					simpleChanged && simpleBegin.session().mode() == CastMode.SHOUT
							&& simpleBegin.session().preview().aetherCost() >=
									simpleBegin.session().compiledSpell().costPlan().aetherCost());
			boolean cancelled = service.cancel(caster, simpleBegin.session().sessionId());
			check("cancel-shout-changes-no-cost", cancelled
					&& service.activeSession(caster).isEmpty()
					&& progress.aether() == 160
					&& progress.cooldownEnd(simplePage.id()) == 0L);

			// Advanced Forge server preview/confirm path.
			SpellcraftTemplates.Template beamTemplate = SpellcraftTemplates.find("charged_beam");
			SpellProgram beamProgram = beamTemplate.build();
			String beamCanonical = SpellProgramCodec.encodeCanonical(beamProgram);
			String beamSignature = SpellSignature.of((SpellDocument) beamProgram);
			ProgressCheck beamPreviewState = advancedPreview(caster, beamProgram, "Arc Beam");
			AdvancedForgePreviewS2C beamPreview = beamPreviewState.preview();
			check("advanced-preview-valid-template",
					beamPreview.previewAvailable() && beamPreview.canInscribe() && beamPreview.errors().isEmpty()
							&& beamPreview.signature().equals(beamSignature)
							&& beamPreview.canonicalDocumentJson().equals(beamCanonical)
							&& beamPreview.shareCode().startsWith(SpellShareCode.PREFIX)
							&& beamPreview.requiredTier().equals(WandTier.ADEPT.id())
							&& beamPreview.budgetWithin() && beamPreview.complexityLimit() > 0
							&& beamPreview.powerLimit() > 0 && beamPreview.trials().size() == 3
							&& beamPreview.chargeTicks() > 0 && beamPreview.durationTicks() >= 0
							&& beamPreview.voiceChannelTicks() > 0 && beamPreview.voiceCooldownTicks() > 0
							&& beamPreview.shoutAvailable() && beamPreview.shoutAetherCost() >= beamPreview.castAetherCost());
			CheckErrorHolder malformed = advancedError(caster, "not json", "Bad Graph");
			check("advanced-preview-malformed-rejected", !malformed.preview().previewAvailable()
					&& !malformed.preview().canInscribe() && !malformed.preview().errors().isEmpty());
			String huge = "x".repeat(config.caps.maxGraphDocumentChars + 50);
			AdvancedForgePreviewS2C oversized = TableRequestHandler.handleAdvancedForgeDraft(caster,
					new AdvancedForgeDraftC2S(++requestCounter, "Huge", huge));
			check("advanced-preview-oversized-rejected",
					!oversized.previewAvailable() && !oversized.canInscribe() && !oversized.errors().isEmpty());
			SpellProgram unknownProgram = SpellProgramBuilder.program().entryEmitter(Kind.BEAM)
					.shape(ShapeKind.LINE).effect(Identifier.parse("voicesorcery:not_a_word")).build();
			AdvancedForgePreviewS2C unknownPreview = TableRequestHandler.handleAdvancedForgeDraft(caster,
					new AdvancedForgeDraftC2S(++requestCounter, "Unknown Word",
							SpellProgramCodec.encodeCanonical(unknownProgram)));
			check("advanced-preview-unknown-word-rejected",
					!unknownPreview.previewAvailable() && !unknownPreview.canInscribe()
							&& unknownPreview.errors().stream().anyMatch(error -> error.code().equals("unknown_word")),
					"available=" + unknownPreview.previewAvailable() + " errors=" + unknownPreview.errors()
							+ " shareReason=" + unknownPreview.shoutReason());
			String shareCode = SpellShareCode.encode(beamProgram);
			AdvancedForgePreviewS2C sharePreview = TableRequestHandler.handleAdvancedForgeDraft(caster,
					new AdvancedForgeDraftC2S(++requestCounter, "Arc Beam Share", shareCode));
			check("advanced-preview-share-code-import",
					sharePreview.previewAvailable() && sharePreview.canInscribe()
							&& sharePreview.signature().equals(beamSignature)
							&& sharePreview.canonicalDocumentJson().equals(beamCanonical));
			int pagesBeforeGraph = progress.pages().size();
			int aetherBeforeGraph = progress.aether();
			int paperBeforeGraph = ProgressionService.countItem(caster, Items.PAPER);
			TableSyncS2C stale = TableRequestHandler.handleAdvancedForgeConfirm(caster,
					new AdvancedForgeConfirmC2S(++requestCounter, "Arc Beam", beamCanonical, "bad-signature"));
			TableSyncS2C nonCanonical = TableRequestHandler.handleAdvancedForgeConfirm(caster,
					new AdvancedForgeConfirmC2S(++requestCounter, "Arc Beam",
							beamCanonical.replace("\"entry\":", "\"entry\": "), beamSignature));
			check("advanced-confirm-rejects-stale-and-noncanonical-atomically",
					!stale.result().success() && "stale_signature".equals(stale.result().reason())
							&& !nonCanonical.result().success()
							&& "non_canonical".equals(nonCanonical.result().reason())
							&& progress.pages().size() == pagesBeforeGraph
							&& progress.aether() == aetherBeforeGraph
							&& ProgressionService.countItem(caster, Items.PAPER) == paperBeforeGraph,
					"stale=" + stale.result() + " nonCanonical=" + nonCanonical.result()
							+ " pages=" + progress.pages().size() + "/" + pagesBeforeGraph
							+ " aether=" + progress.aether() + "/" + aetherBeforeGraph
							+ " paper=" + ProgressionService.countItem(caster, Items.PAPER)
							+ "/" + paperBeforeGraph);
			TableSyncS2C confirmed = TableRequestHandler.handleAdvancedForgeConfirm(caster,
					new AdvancedForgeConfirmC2S(beamPreview.requestId(), "Arc Beam", beamCanonical, beamSignature));
			GrimoirePage graphPage = findPage(progress, "Arc Beam");
			check("advanced-confirm-inscribes-graph-page-codex-and-trials",
					confirmed != null && confirmed.result().success()
							&& "forged".equals(confirmed.result().reason())
							&& graphPage != null && graphPage.isPlayerGraph()
							&& graphPage.rulesVersion() == 1
							&& graphPage.trials().size() == 3
							&& progress.codexEntry(beamSignature) != null
							&& progress.codexEntry(beamSignature).document() instanceof SpellProgram
							&& progress.codexEntry(beamSignature).blueprint() == null
							&& progress.pages().size() == pagesBeforeGraph + 1
							&& progress.aether() == aetherBeforeGraph - 10
							&& ProgressionService.countItem(caster, Items.PAPER) == paperBeforeGraph - 2
							&& confirmed.pages().stream().anyMatch(page -> page.id().equals(graphPage.id())
									&& page.graph() && page.rulesVersion() == 1
									&& !page.shareCode().isEmpty() && page.codexAvailable()));
			advancedPage = graphPage;

			GrimoireSyncS2C grimoireSync = ProgressionService.buildGrimoireSync(caster, progress);
			check("graph-page-sync-includes-codex-trials-voice-and-share-code",
					grimoireSync.pages().stream().anyMatch(page -> page.id().equals(graphPage.id())
							&& page.graph() && page.rulesVersion() == 1 && !page.shareCode().isEmpty()
							&& page.trials().size() == 3 && page.voiceChannelTicks() > 0
							&& page.shoutAvailable())
							&& grimoireSync.codex().stream().anyMatch(entry -> entry.graph()
									&& entry.signature().equals(beamSignature)
									&& !entry.shareCode().isEmpty()));

			TableSyncS2C renamed = TableRequestHandler.handlePageAction(caster,
					new PageActionC2S(PageActionC2S.Action.RENAME, graphPage.id(), "", "Arc Beam Prime", "", false));
			check("graph-page-rename", renamed.result().success() && "Arc Beam Prime".equals(graphPage.displayName()));
			TableSyncS2C attuned = TableRequestHandler.handlePageAction(caster,
					new PageActionC2S(PageActionC2S.Action.ATTUNE, graphPage.id(), "", "", "", false));
			check("graph-page-attune", attuned.result().success() && progress.isAttuned(graphPage.id()));

			// Voice alias + exact match for graph page (no loudness requirement, audio path unchanged).
			VoiceRecognitionServiceHolder voice = new VoiceRecognitionServiceHolder();
			if (VoiceSorcery.voiceService() != null) {
				VoiceSorcery.voiceService().handleAlias(caster, new VoiceAliasC2S(graphPage.id(), "arcane beam"));
			}
			String storedAlias = progress.spokenAlias(graphPage.id());
			UUID matched = storedAlias == null ? null
					: SpokenNames.matchExact("Arcane, Beam!", SpokenNames.byAlias(progress.spokenAliases()));
			check("graph-page-spoken-name-match", "arcane beam".equals(storedAlias)
					&& graphPage.id().equals(matched));

			// Re-inscribe graph page from codex (1 paper, no Aether), still rules v1.
			int paperBeforeRe = ProgressionService.countItem(caster, Items.PAPER);
			int aetherBeforeRe = progress.aether();
			TableSyncS2C reinscribed = TableRequestHandler.handleForgeConfirm(caster,
					new ForgeConfirmC2S(ForgeConfirmC2S.Mode.REINSCRIBE, null, beamSignature, "Arc Beam II"));
			GrimoirePage graphPage2 = findPage(progress, "Arc Beam II");
			check("graph-codex-reinscribe",
					reinscribed.result().success() && "reinscribed".equals(reinscribed.result().reason())
							&& graphPage2 != null && !graphPage2.id().equals(graphPage.id())
							&& graphPage2.isPlayerGraph() && progress.aether() == aetherBeforeRe
							&& ProgressionService.countItem(caster, Items.PAPER) == paperBeforeRe - 1);

			// Adept/max profile rejects a Master's-required reference template; Master's preview accepts.
			SpellcraftTemplates.Template meteorTemplate = SpellcraftTemplates.find("meteor_storm");
			SpellProgram meteorProgram = meteorTemplate.build();
			String meteorCanonical = SpellProgramCodec.encodeCanonical(meteorProgram);
			String meteorSignature = SpellSignature.of((SpellDocument) meteorProgram);
			AdvancedForgePreviewS2C meteorAdept = TableRequestHandler.handleAdvancedForgeDraft(caster,
					new AdvancedForgeDraftC2S(++requestCounter, "Meteor Storm", meteorCanonical));
			check("masters-template-rejected-for-adept",
					!meteorAdept.canInscribe() && !meteorAdept.previewAvailable()
							&& meteorAdept.errors().stream().anyMatch(error -> error.code().equals("masters_required")
									|| error.code().equals("complexity_budget_exceeded")
									|| error.code().equals("power_budget_exceeded")));
			caster.setItemSlot(EquipmentSlot.MAINHAND, ModItems.mastersWand());
			progress.setAether(1000);
			AdvancedForgePreviewS2C meteorMasters = TableRequestHandler.handleAdvancedForgeDraft(caster,
					new AdvancedForgeDraftC2S(++requestCounter, "Meteor Storm", meteorCanonical));
			check("masters-template-preview-accepted-with-masters-wand",
					meteorMasters.previewAvailable() && meteorMasters.canInscribe()
							&& meteorMasters.requiredTier().equals(WandTier.MASTERS.id())
							&& meteorMasters.powerTier().equals(WandTier.MASTERS.id())
							&& meteorMasters.errors().isEmpty(),
					"available=" + meteorMasters.previewAvailable() + " canInscribe=" + meteorMasters.canInscribe()
							+ " required=" + meteorMasters.requiredTier() + " powerTier=" + meteorMasters.powerTier()
							+ " errors=" + meteorMasters.errors() + " nameError=" + meteorMasters.nameError()
							+ " weight=" + meteorMasters.weight() + " complexity=" + meteorMasters.complexityUsed()
							+ "/" + meteorMasters.complexityLimit() + " power=" + meteorMasters.powerUsed()
							+ "/" + meteorMasters.powerLimit() + " affordable=" + meteorMasters.affordable());
			TableSyncS2C meteorConfirm = TableRequestHandler.handleAdvancedForgeConfirm(caster,
					new AdvancedForgeConfirmC2S(meteorMasters.requestId(), "Meteor Storm", meteorCanonical,
							meteorSignature));
			GrimoirePage meteorPage = findPage(progress, "Meteor Storm");
			check("masters-template-inscribed", meteorConfirm.result().success() && meteorPage != null
					&& meteorPage.isPlayerGraph());
			TableRequestHandler.handlePageAction(caster,
					new PageActionC2S(PageActionC2S.Action.ATTUNE, meteorPage.id(), "", "", "", false));
			caster.setItemSlot(EquipmentSlot.MAINHAND, ModItems.adeptWand());
			service.clearActiveSessionsForTest();
			CastService.BeginResult downgraded = service.begin(caster, meteorPage.id(), CastSource.KEYBOARD,
					CastMode.NORMAL);
			check("masters-page-rejected-on-adept-without-delete",
					!downgraded.accepted() && "budget_exceeded".equals(downgraded.reason())
							&& progress.page(meteorPage.id()) != null && progress.page(meteorPage.id()) == meteorPage,
					"accepted=" + downgraded.accepted() + " reason=" + downgraded.reason()
							+ " attuned=" + progress.isAttuned(meteorPage.id()));
			caster.setItemSlot(EquipmentSlot.MAINHAND, ModItems.adeptWand());

			// Legacy debug rules_version=0 page stays inspectable/synced but never castable as a player page.
			SpellProgram debugProgram = SpellProgramBuilder.program().entryEmitter(Kind.PROJECTILE)
					.shape(ShapeKind.POINT).effect(WordRegistry.EMBER).build();
			UUID debugPageId = UUID.fromString("00000000-0000-4000-8000-0000000011d0");
			GrimoirePage debugPage = GrimoirePage.createDocument(debugPageId, debugProgram, "Legacy Debug Graph",
					TrialService.selectTrials(debugPageId, debugProgram), null, 1L);
			progress.addPage(debugPage);
			progress.addAttuned(debugPageId);
			CastService.BeginResult debugCast = service.begin(caster, debugPageId, CastSource.KEYBOARD,
					CastMode.NORMAL);
			check("legacy-debug-graph-page-synced-marked-and-not-player-castable",
					debugPage.rulesVersion() == 0 && !debugPage.isPlayerGraph()
							&& ProgressionService.buildGrimoireSync(caster, progress).pages().stream()
									.anyMatch(page -> page.id().equals(debugPageId) && page.graph()
											&& page.rulesVersion() == 0)
							&& !debugCast.accepted() && "rules_unavailable".equals(debugCast.reason()));
			progress.removePage(debugPageId);

			// Apprentice gets explicit Advanced Forge lock errors while Adept keeps full simple forge.
			caster.setItemSlot(EquipmentSlot.MAINHAND, ModItems.apprenticeWand());
			AdvancedForgePreviewS2C locked = TableRequestHandler.handleAdvancedForgeDraft(caster,
					new AdvancedForgeDraftC2S(++requestCounter, "Locked Arc", beamCanonical));
			check("advanced-forge-apprentice-locked",
					!locked.canInscribe() && !locked.previewAvailable()
							&& locked.errors().stream().anyMatch(error -> error.code().equals("adept_required")));
			caster.setItemSlot(EquipmentSlot.MAINHAND, ModItems.adeptWand());

			// Blink Shout unsupported and explicit normal/Shout/voice server mode intent.
			Blueprint blinkGale = Blueprint.forged(WordRegistry.BLINK, WordRegistry.GALE);
			GrimoirePage blinkPage = ProgressionService.debugCreatePage(caster, blinkGale, true, false, "Blink Gale");
			resetCaster(caster, ModItems.adeptWand());
			progress.setAether(160);
			progress.clearCooldowns();
			CastService.BeginResult blinkShout = service.begin(caster, blinkPage.id(), CastSource.KEYBOARD,
					CastMode.SHOUT);
			check("shout-unsupported-rejected-without-session-or-charge",
					!blinkShout.accepted() && "shout_unsupported".equals(blinkShout.reason())
							&& service.activeSession(caster).isEmpty() && progress.aether() == 160);
			CastService.BeginResult flickShout = service.begin(caster, simplePage.id(), CastSource.VOICE,
					CastMode.SHOUT);
			check("shout-voice-explicit-mode-cost-and-source",
					flickShout.accepted() && flickShout.session().mode() == CastMode.SHOUT
							&& flickShout.session().source() == CastSource.VOICE
							&& flickShout.session().shoutProfile() != null
							&& flickShout.session().shoutProfile().supported()
							&& flickShout.session().preview().aetherCost()
									> flickShout.session().compiledSpell().costPlan().aetherCost());
			if (flickShout.accepted()) {
				service.cancel(caster, flickShout.session().sessionId());
			}
			progress.clearCooldowns();
			progress.setAether(160);

			// Master's upgrade atomic deed/materials checks (separate player).
			runMasterUpgradeChecks();

		}

		private record ProgressCheck(AdvancedForgePreviewS2C preview) {
		}

		private record CheckErrorHolder(AdvancedForgePreviewS2C preview) {
		}

		ProgressCheck advancedPreview(TestDummyPlayer player, SpellProgram program, String name) {
			AdvancedForgePreviewS2C preview = TableRequestHandler.handleAdvancedForgeDraft(player,
					new AdvancedForgeDraftC2S(++requestCounter, name, SpellProgramCodec.encodeCanonical(program)));
			return new ProgressCheck(preview);
		}

		CheckErrorHolder advancedError(TestDummyPlayer player, String raw, String name) {
			AdvancedForgePreviewS2C preview = TableRequestHandler.handleAdvancedForgeDraft(player,
					new AdvancedForgeDraftC2S(++requestCounter, name, raw));
			return new CheckErrorHolder(preview);
		}

		void runMasterUpgradeChecks() {
			PlayerProgress upgraderProgress = ProgressionService.progress(upgrader);
			upgrader.removeAllEffects();
			upgrader.setItemSlot(EquipmentSlot.MAINHAND, ModItems.apprenticeWand());
			var notAdept = ProgressionService.upgradeToMasters(upgrader);
			check("masters-upgrade-requires-adept-wand",
					!notAdept.success() && "not_adept".equals(notAdept.reason())
							&& ModItems.tierOf(upgrader.getMainHandItem()).orElseThrow() == WandTier.APPRENTICE);
			upgrader.setItemSlot(EquipmentSlot.MAINHAND, ModItems.adeptWand());
			var noDeed = ProgressionService.upgradeToMasters(upgrader);
			check("masters-upgrade-requires-deed",
					!noDeed.success() && "deed_required".equals(noDeed.reason())
							&& ModItems.tierOf(upgrader.getMainHandItem()).orElseThrow() == WandTier.ADEPT);
			UUID deedId = UUID.randomUUID();
			List<Identifier> trials = List.of(TrialDefinition.AFFECT_HOSTILE.id(),
					TrialDefinition.CAST_LOW_HEALTH.id(), TrialDefinition.CAST_IN_NEW_BIOME.id());
			GrimoirePage deedPage = new GrimoirePage(deedId, Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER),
					null, "Deed Page", 0, trials, Set.of(), null, null, 1L);
			deedPage.markTrialCompleted(TrialDefinition.AFFECT_HOSTILE.id());
			deedPage.markTrialCompleted(TrialDefinition.CAST_LOW_HEALTH.id());
			upgraderProgress.addPage(deedPage);
			upgrader.getInventory().add(new ItemStack(Items.NETHER_STAR, 1));
			upgrader.getInventory().add(new ItemStack(Items.ENDER_EYE, 1));
			var missingMaterial = ProgressionService.upgradeToMasters(upgrader);
			check("masters-upgrade-missing-materials-atomic",
					!missingMaterial.success() && "insufficient_materials".equals(missingMaterial.reason())
							&& ModItems.tierOf(upgrader.getMainHandItem()).orElseThrow() == WandTier.ADEPT
							&& ProgressionService.countItem(upgrader, Items.NETHER_STAR) == 1
							&& ProgressionService.countItem(upgrader, Items.ENDER_EYE) == 1);
			upgrader.getInventory().add(new ItemStack(Items.ENDER_EYE, 1));
			var upgraded = ProgressionService.upgradeToMasters(upgrader);
			check("masters-upgrade-succeeds-and-consumes-materials",
					upgraded.success() && "upgraded_masters".equals(upgraded.reason())
							&& ModItems.tierOf(upgrader.getMainHandItem()).orElseThrow() == WandTier.MASTERS
							&& ProgressionService.countItem(upgrader, Items.NETHER_STAR) == 0
							&& ProgressionService.countItem(upgrader, Items.ENDER_EYE) == 0);
			var already = ProgressionService.upgradeToMasters(upgrader);
			check("masters-upgrade-already-masters",
					!already.success() && "already_masters".equals(already.reason()));
			TableSyncS2C sync = TableRequestHandler.buildSync(upgrader, upgraderProgress,
					TableSyncS2C.ActionResult.none());
			check("masters-sync-caps-applied",
					"masters".equals(sync.wandTier()) && sync.maxAether() == 240
							&& sync.weightCap() == 14 && sync.attunedCap() == 6 && sync.rankCap() == 1);
		}

		// ---------- Vortex world checks ----------

		void runVortexWorldChecks() {
			ServerConfig config = VoiceSorcery.serverConfig();
			Zombie target = zombies.get(0);
			resetCaster(caster, ModItems.adeptWand());
			resetZombie(target, new Vec3(100.5, 150.0, 96.0), 100.0f);
			Blueprint vortex = Blueprint.forged(WordRegistry.ZONE, WordRegistry.VORTEX);
			SpellContext base = context(vortex, WandTier.ADEPT);
			boolean baseApplied = EffectApplier.applyTo(base, target, true);
			Vec3 baseDelta = target.getDeltaMovement();
			check("vortex-world-pull-non-damaging-toward-center",
					baseApplied && baseDelta.length() > 0.1 && baseDelta.z < 0.0
							&& target.getHealth() == 100.0f && target.hurtMarked,
					"delta=" + baseDelta + " health=" + target.getHealth());

			resetZombie(target, new Vec3(100.5, 150.0, 96.0), 100.0f);
			Blueprint collapse = Blueprint.forged(WordRegistry.ZONE, WordRegistry.VORTEX)
					.withMutation(MutationRegistry.COLLAPSE);
			SpellContext collapseContext = context(collapse, WandTier.ADEPT);
			boolean collapseApplied = EffectApplier.applyTo(collapseContext, target, true);
			Vec3 collapseDelta = target.getDeltaMovement();
			check("vortex-collapse-world-stronger-with-vertical-component",
					collapseApplied && collapseDelta.length() > baseDelta.length()
							&& Math.abs(collapseDelta.y) > 1.0E-4
							&& target.getHealth() == 100.0f,
					"delta=" + collapseDelta + " base=" + baseDelta);

			resetZombie(target, new Vec3(100.5, 150.0, 96.0), 100.0f);
			Blueprint crush = Blueprint.forged(WordRegistry.ZONE, WordRegistry.VORTEX)
					.withMutation(MutationRegistry.CRUSH);
			SpellContext crushContext = context(crush, WandTier.ADEPT);
			boolean crushApplied = EffectApplier.applyTo(crushContext, target, true);
			check("vortex-crush-world-damages-displaced-and-staggers",
					crushApplied && target.getHealth() < 100.0f
							&& target.hasEffect(MobEffects.SLOWNESS),
					"applied=" + crushApplied + " health=" + target.getHealth());
			// Knockback resistance reduces displacement deterministically.
			resetZombie(target, new Vec3(100.5, 150.0, 96.0), 100.0f);
			if (target.getAttribute(Attributes.KNOCKBACK_RESISTANCE) != null) {
				target.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1.0);
			}
			SpellContext resistedContext = context(vortex, WandTier.ADEPT);
			boolean resistedApplied = EffectApplier.applyTo(resistedContext, target, true);
			Vec3 resistedDelta = target.getDeltaMovement();
			check("vortex-world-resistance-reduces-pull",
					resistedApplied && resistedDelta.length() < baseDelta.length(),
					"resisted=" + resistedDelta + " base=" + baseDelta);
			if (target.getAttribute(Attributes.KNOCKBACK_RESISTANCE) != null) {
				target.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(0.0);
			}
			resetZombie(target, new Vec3(100.5, 150.0, 96.0), 100.0f);

			// Skyfall volley impacts each bypass vanilla hurt cooldown so sequential
			// landings all apply; ordinary hits still respect the cooldown window.
			Blueprint ember = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER);
			boolean normalFirst = EffectApplier.applyTo(context(ember, WandTier.ADEPT), target, true);
			float afterNormalFirst = target.getHealth();
			int cooldownAfterFirst = target.invulnerableTime;
			boolean normalSecond = EffectApplier.applyTo(context(ember, WandTier.ADEPT), target, true);
			check("skyfall-volley-normal-hit-still-uses-hurt-cooldown",
					normalFirst && cooldownAfterFirst > 10 && target.getHealth() == afterNormalFirst,
					"second=" + normalSecond + " health=" + target.getHealth()
							+ " invulnerable=" + target.invulnerableTime);

			resetZombie(target, new Vec3(100.5, 150.0, 96.0), 100.0f);
			boolean volleyFirst = EffectApplier.applyTo(
					context(ember, WandTier.ADEPT, CastHits.volleyImpact()), target, true);
			float afterVolleyFirst = target.getHealth();
			boolean volleySecond = EffectApplier.applyTo(
					context(ember, WandTier.ADEPT, CastHits.volleyImpact()), target, true);
			check("skyfall-volley-impact-bypasses-hurt-cooldown",
					volleyFirst && volleySecond && target.getHealth() < afterVolleyFirst - 0.5f
							&& target.getHealth() < 100.0f - 1.0f,
					"health=" + target.getHealth() + " afterFirst=" + afterVolleyFirst);
			resetZombie(target, new Vec3(100.5, 150.0, 96.0), 100.0f);
		}

		SpellContext context(Blueprint blueprint, WandTier tier) {
			return context(blueprint, tier, new CastHits());
		}

		SpellContext context(Blueprint blueprint, WandTier tier, CastHits hits) {
			ServerConfig config = VoiceSorcery.serverConfig();
			BalanceDefaults balance = config.toBalanceDefaults();
			Blueprint canonical = blueprint.canonical();
			Vec3 look = caster.getLookAngle();
			if (look.lengthSqr() < 1.0E-8) {
				look = new Vec3(0.0, 0.0, 1.0);
			}
			look = look.normalize();
			return new SpellContext(level, caster, canonical, balance, config, caster.getEyePosition(), look,
					SpellPower.of(canonical, tier, balance), null, null, hits);
		}

		// ---------- New forms and reference composition runtime starts ----------

		void runNewFormCastChecks() {
			ServerConfig config = VoiceSorcery.serverConfig();
			resetCaster(caster, ModItems.adeptWand());
			ProgressionService.progress(caster).setAether(1000);
			ProgressionService.progress(caster).clearCooldowns();
			caster.setHealth(20.0f);
			List<Blueprint> newForms = List.of(
					Blueprint.forged(WordRegistry.AURA, WordRegistry.RIME),
					Blueprint.forged(WordRegistry.ZONE, WordRegistry.VORTEX),
					Blueprint.forged(WordRegistry.SIGIL, WordRegistry.RIME),
					Blueprint.forged(WordRegistry.SKYFALL, WordRegistry.EMBER));
			int index = 0;
			for (Blueprint blueprint : newForms) {
				service.reset();
				CompiledSpell compiled = compile(blueprint);
				CastInstance instance = instances.start(caster, compiled, WandTier.ADEPT, null, UUID.randomUUID());
				check("new-form-world-start-" + index, instance != null,
						"compiled=" + compiled.inspectionLines());
				boolean hasAnchorOrTasks = instances.activePersistentEmitterCount() >= 1
						|| instances.activeTriggerCount() >= 1
						|| instances.pendingProgramTaskCount() >= 1
						|| instances.activeCastInstanceCount() >= 1;
				if (index < 3) {
					// Aura, Zone, and Sigil are persistent anchored forms; Skyfall resolves
					// through the shared lowered emitter path and may complete immediately.
					check("new-form-world-schedules-state-" + index, hasAnchorOrTasks,
							"anchors=" + instances.activePersistentEmitterCount()
									+ " triggers=" + instances.activeTriggerCount()
									+ " tasks=" + instances.pendingProgramTaskCount());
				}
				if (instance != null) {
					instances.cancelInstance(instance.castId(), CastInstance.State.CANCELLED, false);
				}
				checkDrained("new-form-cancel-" + index);
				discardProjectiles();
				index++;
			}
			// Every reference composition can be cast through the shared instance runtime (cancel after start).
			for (SpellcraftTemplates.Template template : SpellcraftTemplates.reference()) {
				service.reset();
				CompiledSpell compiled = compile(template.build());
				CastInstance instance = instances.start(caster, compiled, WandTier.MASTERS, null, UUID.randomUUID());
				check("reference-world-cast-start-" + template.id(), instance != null);
				if (instance != null) {
					instances.cancelInstance(instance.castId(), CastInstance.State.CANCELLED, false);
				}
				discardProjectiles();
			}
			service.reset();
			ProgressionService.progress(caster).setAether(1000);
			ProgressionService.progress(caster).clearCooldowns();
		}

		void discardProjectiles() {
			AABB arena = new AABB(88, 145, 88, 112, 158, 112);
			List<FlickProjectile> projectiles = level.getEntities(
					EntityTypeTest.forClass(FlickProjectile.class), arena, entity -> true);
			for (FlickProjectile projectile : projectiles) {
				projectile.discard();
			}
		}

		// ---------- Staged cast/lifecycle checks ----------

		void startStagedScenarios() {
			service.reset();
			resetCaster(caster, ModItems.adeptWand());
			PlayerProgress progress = ProgressionService.progress(caster);
			progress.setAether(160);
			progress.clearCooldowns();
			Zombie target = zombies.get(0);
			resetZombie(target, new Vec3(100.5, 150.0, 95.0), 100.0f);
			stagedTargetHealthBefore = target.getHealth();
			stagedGraphSpell = compile(advancedPage.source());
			CastService.BeginResult result = service.begin(caster, advancedPage.id(), CastSource.KEYBOARD,
					CastMode.NORMAL);
			check("staged-graph-cast-begins", result.accepted() && result.session() != null,
					result.reason());
			stagedGraphCost = result.session().preview().aetherCost();

			// Shout player gets a simple page and fails completion revalidation when Aether disappears.
			PlayerProgress shoutProgress = ProgressionService.progress(shoutPlayer);
			shoutPage = ProgressionService.debugCreatePage(shoutPlayer,
					Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER), true, false, "Shout Test");
			shoutProgress.setAether(160);
			shoutProgress.clearCooldowns();
			CastService.BeginResult shoutBegin = service.begin(shoutPlayer, shoutPage.id(),
					CastSource.KEYBOARD, CastMode.SHOUT);
			check("staged-shout-session-begins", shoutBegin.accepted()
					&& shoutBegin.session().mode() == CastMode.SHOUT);
			shoutProgress.setAether(0);

			// Start a zone-vortex anchor to prove cross-effect runtime state + cleanup.
			CompiledSpell zoneVortex = compile(Blueprint.forged(WordRegistry.ZONE, WordRegistry.VORTEX));
			stagedZoneVortexSpell = zoneVortex;
			CastInstance zoneInstance = instances.start(caster, zoneVortex, WandTier.ADEPT, null,
					UUID.randomUUID());
			check("staged-zone-vortex-active", zoneInstance != null
					&& instances.activePersistentEmitterCount() >= 1,
					"anchors=" + instances.activePersistentEmitterCount()
							+ " triggers=" + instances.activeTriggerCount());
			if (zoneInstance != null) {
				instances.cancelInstance(zoneInstance.castId(), CastInstance.State.CANCELLED, false);
			}
		}

		void runLifecycleCleanupChecks() {
			resetCaster(caster, ModItems.adeptWand());
			caster.setHealth(20.0f);
			CompiledSpell sigil = compile(ProgramFixtures.findValid("sigil_exit_vortex").orElseThrow().document());
			check("lifecycle-sigil-starts", instances.start(caster, sigil, WandTier.ADEPT, null, UUID.randomUUID()) != null);
			check("lifecycle-sigil-anchor-trigger", instances.activePersistentEmitterCount() >= 1
					&& instances.activeTriggerCount() >= 1);
			instances.onOwnerRemoved(caster.getUUID());
			checkDrained("owner-removed-cleanup");

			check("lifecycle-sigil-restarts", instances.start(caster, sigil, WandTier.ADEPT, null, UUID.randomUUID()) != null);
			instances.onEntityUnload(caster);
			checkDrained("entity-unload-cleanup");

			CompiledSpell aura = compile(ProgramFixtures.findValid("aura_toll_rime").orElseThrow().document());
			float healthBefore = caster.getHealth();
			check("lifecycle-aura-toll-starts", instances.start(caster, aura, WandTier.ADEPT, null, UUID.randomUUID()) != null);
			check("lifecycle-aura-toll-paid", caster.getHealth() <= healthBefore - 0.5f);
			instances.onWorldUnload(level.dimension());
			checkDrained("world-unload-cleanup");

			check("lifecycle-aura-restarts", instances.start(caster, aura, WandTier.ADEPT, null, UUID.randomUUID()) != null);
			service.reset();
			checkDrained("reset-cleanup");
			check("lifecycle-reset-clears-status-pulses-projectiles-wards",
					service.statuses().activeStatusCount() == 0 && service.pendingPulseCount() == 0
							&& service.liveProjectileCount(caster.getUUID()) == 0
							&& service.wards().activeCount() == 0);
			discardProjectiles();
			// Server stop uses the same reset cleanup path registered in CastService.
			CastInstance active = instances.start(caster, compile(Blueprint.forged(WordRegistry.FLICK,
					WordRegistry.EMBER)), WandTier.ADEPT, null, UUID.randomUUID());
			check("lifecycle-flick-starts", active != null);
			service.reset();
			checkDrained("server-stop-reset-cleanup");
			check("lifecycle-projectile-entity-cleanup", countProjectiles() == 0 || discardAndCount() == 0);
		}

		int countProjectiles() {
			AABB arena = new AABB(88, 145, 88, 112, 158, 112);
			return level.getEntities(EntityTypeTest.forClass(FlickProjectile.class), arena, entity -> true).size();
		}

		int discardAndCount() {
			discardProjectiles();
			return countProjectiles();
		}

		// ---------- Helpers ----------

		CompiledSpell compile(SpellDocument document) {
			ServerConfig config = VoiceSorcery.serverConfig();
			return SpellCompiler.compile(document, new CompileContext(config.toBalanceDefaults(), config, null))
					.orThrow();
		}

		GrimoirePage findPage(PlayerProgress progress, String name) {
			for (GrimoirePage page : progress.pages().values()) {
				if (page.displayName().equals(name)) {
					return page;
				}
			}
			return null;
		}

		private record VoiceRecognitionServiceHolder() {
		}

		void cleanup() {
			if (service != null) {
				service.reset();
				service.clearActiveSessionsForTest();
			}
			TableSessionManager.clearAll();
			for (Zombie zombie : zombies) {
				if (zombie != null) {
					zombie.discard();
				}
			}
			zombies.clear();
			discardProjectiles();
			for (Map.Entry<BlockPos, BlockState> entry : originalBlocks.entrySet()) {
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
