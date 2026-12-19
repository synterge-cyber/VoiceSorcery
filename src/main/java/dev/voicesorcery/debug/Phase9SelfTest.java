package dev.voicesorcery.debug;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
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
import dev.voicesorcery.blueprint.BlueprintError;
import dev.voicesorcery.blueprint.BlueprintValidator;
import dev.voicesorcery.blueprint.SpellSignature;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.progression.PlayerProgress;
import dev.voicesorcery.registry.ModAttachments;
import dev.voicesorcery.registry.ModItems;
import dev.voicesorcery.spell.CastService;
import dev.voicesorcery.spell.EffectApplier;
import dev.voicesorcery.spell.FlickProjectile;
import dev.voicesorcery.spell.SpellContext;
import dev.voicesorcery.spell.forms.BeamForm;
import dev.voicesorcery.spell.forms.BlinkForm;
import dev.voicesorcery.spell.forms.ConeForm;
import dev.voicesorcery.spell.forms.WardForm;
import dev.voicesorcery.spell.geometry.QuakePulse;
import dev.voicesorcery.spell.modifiers.SplitModifier;
import dev.voicesorcery.word.WordRegistry;

import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Dedicated-server Phase 9 v0.1.4 world selftest: Beam/Cone geometry, LOS,
 * caps and unloaded-chunk safety; Quake physical outcomes, pulse on every Form,
 * Aftershock implosion/timing/potency/caps/cleanup and Concussion stagger/Weakness; Chain, Pierce,
 * Detonate deterministic ordering, falloff, exclusions and caps; preview
 * metrics/validation/localization; and old v0.1.3 blueprint compatibility.
 */
public final class Phase9SelfTest {
	public static final String LOG_PREFIX = "[phase9-selftest]";
	private static final UUID CASTER_ID = UUID.fromString("00000000-0000-4000-8000-0000000009c1");
	private static final BlockPos MIN_BLOCK = new BlockPos(92, 149, 92);
	private static final BlockPos MAX_BLOCK = new BlockPos(108, 152, 110);
	private static final Vec3 CASTER_BASE = new Vec3(100.5, 150.0, 92.5);
	private static final double EPSILON = 1.0E-6;

	private static volatile String lastStatus = "idle";
	private static volatile Runner running;

	private Phase9SelfTest() {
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
			source.sendFailure(Component.literal("Phase9 selftest already running: " + lastStatus));
			return 0;
		}
		Runner runner = new Runner(source);
		running = runner;
		lastStatus = "starting";
		VoiceSorcery.LOGGER.info("{} START", LOG_PREFIX);
		source.sendSuccess(() -> Component.literal("VoiceSorcery Phase 9 selftest started"), true);
		return 1;
	}

	public static int status(CommandSourceStack source) {
		source.sendSuccess(() -> Component.literal("Phase9 selftest status: " + lastStatus), false);
		return 1;
	}

	private static final class Runner {
		final CommandSourceStack source;
		final ServerLevel level;
		final CastService service;
		final Map<BlockPos, BlockState> originalBlocks = new LinkedHashMap<>();
		final List<Zombie> zombiePool = new ArrayList<>();
		final List<TestFireImmuneZombie> fireImmunePool = new ArrayList<>();
		TestDummyPlayer caster;
		ChunkPos ticketChunk;
		int zombieCursor;
		int fireImmuneCursor;
		int passed;
		boolean setupDone;
		boolean arenaPrepared;
		boolean poolSpawned;
		int waitTicks;
		boolean finished;

		Runner(CommandSourceStack source) {
			this.source = source;
			this.level = source.getServer().overworld();
			this.service = VoiceSorcery.castService();
		}

		void tick(long now) {
			if (finished) {
				return;
			}
			try {
				if (!setupDone) {
					setup();
					setupDone = true;
					waitTicks = 0;
					return;
				}
				if (!arenaPrepared) {
					if (!arenaChunksLoaded()) {
						if (++waitTicks > 200) {
							throw new IllegalStateException("timed out waiting for arena chunks to load");
						}
						return;
					}
					prepareArenaBlocks();
					arenaPrepared = true;
					return;
				}
				if (!poolSpawned) {
					spawnPool();
					poolSpawned = true;
					waitTicks = 0;
					return;
				}
				if (!poolReady()) {
					if (++waitTicks > 100) {
						throw new IllegalStateException("timed out waiting for pooled entities to load");
					}
					return;
				}
				runAll();
				finished = true;
				lastStatus = "done PASS checks=" + passed;
				VoiceSorcery.LOGGER.info("{} RESULT PASS checks={}", LOG_PREFIX, passed);
				final int passCount = passed;
				source.sendSuccess(() -> Component.literal("Phase9 selftest PASS (" + passCount + " checks)"), true);
				running = null;
			} catch (Throwable throwable) {
				String message = throwable.getClass().getSimpleName() + ": " + throwable.getMessage();
				finished = true;
				cleanup();
				lastStatus = "done FAIL " + message;
				VoiceSorcery.LOGGER.error("{} RESULT FAIL {}", LOG_PREFIX, message, throwable);
				source.sendFailure(Component.literal("Phase9 selftest FAIL: " + message));
				running = null;
			}
		}

		void runAll() {
			try {
				resetScenario();
				beamGeometryCapsAndLos();
				resetScenario();
				coneGeometryCapsLosAndFlare();
				resetScenario();
				beamAndConeWorkWithAllSixEffects();
				resetScenario();
				modifierCombinationsAndOrdering();
				resetScenario();
				flickPierceProjectile();
				resetScenario();
				flickDetonateBlockImpact();
				resetScenario();
				quakeOutcomesKnockbackAndStagger();
				resetScenario();
				quakePulseOnAllForms();
				resetScenario();
				concussionStaggerWeaknessAndQuakeRadius();
				resetScenario();
				aftershockTimingPotencyCapsAndCleanup();
				resetScenario();
				previewValidationLocalizationAndOldPages();
			} finally {
				cleanup();
			}
		}

		void setup() {
			if (service == null) {
				throw new IllegalStateException("CastService not initialized");
			}
			service.reset();
			service.clearActiveSessionsForTest();
			// Center (5,5) radius 1 keeps chunks 4..6 loaded while chunk (7,5)
			// stays unloaded, so the Beam unloaded-boundary check is meaningful.
			ticketChunk = new ChunkPos(5, 5);
			level.getChunkSource().addTicketWithRadius(TicketType.PLAYER_LOADING, ticketChunk, 1);
			level.getChunkSource().addTicketWithRadius(TicketType.PLAYER_SIMULATION, ticketChunk, 1);
			caster = new TestDummyPlayer(level, CASTER_ID, "[VS P9 Caster]");
			caster.setGameMode(GameType.SURVIVAL);
			caster.setPos(CASTER_BASE.x, CASTER_BASE.y, CASTER_BASE.z);
			caster.setItemSlot(EquipmentSlot.MAINHAND, ModItems.adeptWand());
			caster.setAttached(ModAttachments.PLAYER_PROGRESS, new PlayerProgress());
			PlayerProgress progress = dev.voicesorcery.progression.ProgressionService.progress(caster);
			progress.setFirstAttunementComplete(true);
			progress.setCantripEnrolled(true);
			progress.setAether(160);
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
			for (int x = MIN_BLOCK.getX(); x <= MAX_BLOCK.getX(); x++) {
				for (int z = MIN_BLOCK.getZ(); z <= MAX_BLOCK.getZ(); z++) {
					for (int y = MIN_BLOCK.getY(); y <= MAX_BLOCK.getY(); y++) {
						BlockPos pos = new BlockPos(x, y, z);
						originalBlocks.put(pos, level.getBlockState(pos));
					}
				}
			}
			for (int x = MIN_BLOCK.getX(); x <= MAX_BLOCK.getX(); x++) {
				for (int z = MIN_BLOCK.getZ(); z <= MAX_BLOCK.getZ(); z++) {
					level.setBlockAndUpdate(new BlockPos(x, 149, z), Blocks.STONE.defaultBlockState());
					for (int y = 150; y <= 152; y++) {
						level.setBlockAndUpdate(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState());
					}
				}
			}
		}

		void spawnPool() {
			for (int i = 0; i < 24; i++) {
				Zombie zombie = new TestZombie(level).disableAiGoals();
				Vec3 parking = parkingPosition(i);
				zombie.setPos(parking.x, parking.y, parking.z);
				level.addFreshEntity(zombie);
				zombiePool.add(zombie);
			}
			for (int i = 0; i < 8; i++) {
				TestFireImmuneZombie zombie = new TestFireImmuneZombie(level).disableAiGoals();
				Vec3 parking = new Vec3(93.5 + i * 1.8, 150.0, 106.5);
				zombie.setPos(parking.x, parking.y, parking.z);
				level.addFreshEntity(zombie);
				fireImmunePool.add(zombie);
			}
		}

		Vec3 parkingPosition(int slot) {
			return new Vec3(93.5 + (slot % 8) * 1.8, 150.0, 108.0 + (slot / 8) * 0.8);
		}

		boolean poolReady() {
			for (Zombie zombie : zombiePool) {
				if (!pooledLoaded(zombie)) {
					return false;
				}
			}
			for (TestFireImmuneZombie zombie : fireImmunePool) {
				if (!pooledLoaded(zombie)) {
					return false;
				}
			}
			return true;
		}

		boolean pooledLoaded(LivingEntity living) {
			if (living == null || living.isRemoved()) {
				return false;
			}
			Entity loaded = level.getEntity(living.getId());
			return loaded != null && loaded.getUUID().equals(living.getUUID());
		}

		// ---------- Beam ----------

		void beamGeometryCapsAndLos() {
			ServerConfig config = VoiceSorcery.serverConfig();
			Blueprint ember = Blueprint.forged(WordRegistry.BEAM, WordRegistry.EMBER);
			SpellContext base = context(ember, WandTier.APPRENTICE);
			double emberHit = ember();
			double pierceFalloff = config.spells.pierceFalloff;

			Zombie nearest = hundred(zombieAt(new Vec3(100.5, 150.0, 95.0)));
			Zombie second = hundred(zombieAt(new Vec3(100.5, 150.0, 97.0)));
			Zombie third = hundred(zombieAt(new Vec3(100.5, 150.0, 99.0)));
			new BeamForm().cast(base);
			check("beam-without-pierce-hits-only-first-target-in-ray-order",
					approxDamage(nearest, emberHit) && second.getHealth() == 100.0f && third.getHealth() == 100.0f,
					"nearest=" + nearest.getHealth() + " second=" + second.getHealth() + " third=" + third.getHealth());
			clearMobs();

			nearest = hundred(zombieAt(new Vec3(100.5, 150.0, 95.0)));
			second = hundred(zombieAt(new Vec3(100.5, 150.0, 97.0)));
			third = hundred(zombieAt(new Vec3(100.5, 150.0, 99.0)));
			Blueprint pierce = Blueprint.forged(WordRegistry.BEAM, WordRegistry.EMBER,
					List.of(WordRegistry.PIERCE), 0, 0);
			new BeamForm().cast(context(pierce, WandTier.APPRENTICE));
			check("beam-pierce-hits-ordered-targets-with-falloff",
					approxDamage(nearest, emberHit) && approxDamage(second, emberHit * pierceFalloff)
							&& approxDamage(third, emberHit * pierceFalloff * pierceFalloff),
					"nearest=" + nearest.getHealth() + " second=" + second.getHealth() + " third=" + third.getHealth());
			clearMobs();

			ServerConfig cappedConfig = config.copy();
			cappedConfig.caps.maxPierceTargets = 2;
			nearest = hundred(zombieAt(new Vec3(100.5, 150.0, 95.0)));
			second = hundred(zombieAt(new Vec3(100.5, 150.0, 97.0)));
			third = hundred(zombieAt(new Vec3(100.5, 150.0, 99.0)));
			new BeamForm().cast(context(pierce, WandTier.APPRENTICE, cappedConfig));
			check("beam-pierce-target-cap-bounds-hits",
					approxDamage(nearest, emberHit) && approxDamage(second, emberHit * pierceFalloff)
							&& third.getHealth() == 100.0f);
			clearMobs();

			nearest = hundred(zombieAt(new Vec3(100.5, 150.0, 94.5)));
			second = hundred(zombieAt(new Vec3(100.5, 150.0, 98.0)));
			placeWall(96);
			new BeamForm().cast(context(ember, WandTier.APPRENTICE));
			check("beam-stops-at-solid-block-line-of-sight",
					approxDamage(nearest, emberHit) && second.getHealth() == 100.0f,
					"front=" + nearest.getHealth() + " behindWall=" + second.getHealth());
			clearWall();
			clearMobs();

			boolean chunkUnloadedBefore = level.getChunkSource().getChunkNow(7, 5) == null;
			resetCaster();
			caster.setYRot(-90.0f);
			caster.setXRot(0.0f);
			if (caster.getLookAngle().x < 0.9) {
				caster.setYRot(90.0f);
			}
			new BeamForm().cast(context(ember, WandTier.APPRENTICE));
			boolean chunkUnloadedAfter = level.getChunkSource().getChunkNow(7, 5) == null;
			check("beam-unloaded-chunk-boundary-stops-without-loading-chunk",
					chunkUnloadedBefore && chunkUnloadedAfter);
			check("beam-area-radius-helper-matches-single-target",
					EffectApplier.areaRadius(ember, config) == 0.0);
			resetCaster();
			clearMobs();
		}

		// ---------- Cone ----------

		void coneGeometryCapsLosAndFlare() {
			Blueprint coneEmber = Blueprint.forged(WordRegistry.CONE, WordRegistry.EMBER);
			Blueprint coneShock = Blueprint.forged(WordRegistry.CONE, WordRegistry.SHOCK)
					.withMutation(MutationRegistry.OVERLOAD);
			Zombie nearest = hundred(zombieAt(new Vec3(100.5, 150.0, 95.0)));
			Zombie inside = hundred(zombieAt(new Vec3(101.0, 150.0, 95.5)));
			Zombie outside = hundred(zombieAt(new Vec3(103.5, 150.0, 94.5)));
			new ConeForm().cast(context(coneShock, WandTier.ADEPT));
			double shockHit = effectDamage(WordRegistry.SHOCK, WandTier.ADEPT);
			check("cone-nearest-is-primary-and-targets-are-ordered-by-distance",
					approxDamage(nearest, shockHit
									* VoiceSorcery.serverConfig().spells.overloadDamageMultiplier)
							&& approxDamage(inside, shockHit)
							&& outside.getHealth() == 100.0f,
					"nearest=" + nearest.getHealth() + " inside=" + inside.getHealth()
							+ " outside=" + outside.getHealth());
			clearMobs();

			ServerConfig config = VoiceSorcery.serverConfig();
			ServerConfig capConfig = config.copy();
			capConfig.caps.maxConeTargets = 2;
			Zombie c1 = hundred(zombieAt(new Vec3(100.5, 150.0, 93.8)));
			Zombie c2 = hundred(zombieAt(new Vec3(100.5, 150.0, 94.8)));
			Zombie c3 = hundred(zombieAt(new Vec3(100.5, 150.0, 95.8)));
			Zombie c4 = hundred(zombieAt(new Vec3(100.5, 150.0, 96.8)));
			new ConeForm().cast(context(coneEmber, WandTier.APPRENTICE, capConfig));
			double emberHit = ember();
			check("cone-target-cap-bounds-nearest-targets",
					approxDamage(c1, emberHit) && approxDamage(c2, emberHit)
							&& c3.getHealth() == 100.0f && c4.getHealth() == 100.0f,
					"c1=" + c1.getHealth() + " c2=" + c2.getHealth()
							+ " c3=" + c3.getHealth() + " c4=" + c4.getHealth());
			clearMobs();

			Zombie behindWall = hundred(zombieAt(new Vec3(100.5, 150.0, 98.0)));
			placeWall(96);
			new ConeForm().cast(context(Blueprint.forged(WordRegistry.CONE, WordRegistry.RIME), WandTier.APPRENTICE));
			check("cone-line-of-sight-wall-blocks-hit", behindWall.getHealth() == 100.0f);
			clearWall();
			clearMobs();

			Vec3 edgePosition = new Vec3(102.22, 150.0, 94.96);
			Zombie edge = hundred(zombieAt(edgePosition));
			new ConeForm().cast(context(coneEmber, WandTier.APPRENTICE));
			boolean baseMissed = edge.getHealth() == 100.0f;
			clearMobs();
			edge = hundred(zombieAt(edgePosition));
			new ConeForm().cast(context(coneEmber.withMutation(MutationRegistry.FLARE), WandTier.APPRENTICE));
			check("cone-flare-widens-half-angle",
					baseMissed && approxDamage(edge, emberHit),
					"baseMissed=" + baseMissed + " flareHealth=" + edge.getHealth());
			clearMobs();

			Blueprint coneChain = Blueprint.forged(WordRegistry.CONE, WordRegistry.EMBER,
					List.of(WordRegistry.CHAIN), 0, 0);
			Zombie primary = hundred(zombieAt(new Vec3(100.5, 150.0, 95.0)));
			Zombie coneSecond = hundred(zombieAt(new Vec3(101.0, 150.0, 95.5)));
			Zombie outsideCone = hundred(zombieAt(new Vec3(105.0, 150.0, 95.0)));
			new ConeForm().cast(context(coneChain, WandTier.APPRENTICE));
			check("cone-chain-excludes-cone-hit-targets-and-jumps-to-outside-target",
					approxDamage(primary, emberHit) && approxDamage(coneSecond, emberHit)
							&& approxDamage(outsideCone, emberHit * chainFalloff()),
					"primary=" + primary.getHealth() + " coneSecond=" + coneSecond.getHealth()
							+ " outside=" + outsideCone.getHealth());
			clearMobs();
		}

		// ---------- All Effects on both new Forms ----------

		void beamAndConeWorkWithAllSixEffects() {
			List<Identifier> effects = List.of(WordRegistry.EMBER, WordRegistry.GALE, WordRegistry.RIME,
					WordRegistry.SHOCK, WordRegistry.REND, WordRegistry.QUAKE);
			for (Identifier effect : effects) {
				Zombie target = hundred(zombieAt(new Vec3(100.5, 150.0, 95.0)));
				new BeamForm().cast(context(Blueprint.forged(WordRegistry.BEAM, effect), WandTier.APPRENTICE));
				check("beam-works-with-" + effect.getPath(), wasAffected(effect, target));
				clearMobs();
			}
			for (Identifier effect : effects) {
				Zombie target = hundred(zombieAt(new Vec3(100.5, 150.0, 95.0)));
				new ConeForm().cast(context(Blueprint.forged(WordRegistry.CONE, effect), WandTier.APPRENTICE));
				check("cone-works-with-" + effect.getPath(), wasAffected(effect, target));
				clearMobs();
			}
		}

		boolean wasAffected(Identifier effect, Zombie target) {
			if (target.getHealth() < 99.99f) {
				return true;
			}
			if (WordRegistry.GALE.equals(effect)) {
				return target.getDeltaMovement().lengthSqr() > 1.0E-4;
			}
			if (WordRegistry.RIME.equals(effect)) {
				return target.hasEffect(MobEffects.SLOWNESS) || target.getTicksFrozen() > 0;
			}
			if (WordRegistry.REND.equals(effect)) {
				return service.statuses().hasBleed(target);
			}
			return false;
		}

		// ---------- Modifier combinations / Chain / Detonate ----------

		void modifierCombinationsAndOrdering() {
			ServerConfig config = VoiceSorcery.serverConfig();
			double emberHit = ember();
			double pierceFactor = config.spells.pierceFalloff;
			double chainFactor = chainFalloff();
			Blueprint pierceChain = Blueprint.forged(WordRegistry.BEAM, WordRegistry.EMBER,
					List.of(WordRegistry.PIERCE, WordRegistry.CHAIN), 0, 0);
			Zombie first = hundred(zombieAt(new Vec3(100.5, 150.0, 95.0)));
			Zombie second = hundred(zombieAt(new Vec3(100.5, 150.0, 97.0)));
			Zombie offAxis = hundred(zombieAt(new Vec3(102.5, 150.0, 95.0)));
			new BeamForm().cast(context(pierceChain, WandTier.APPRENTICE));
			check("beam-pierce-chain-composes-without-double-hits",
					approxDamage(first, emberHit) && approxDamage(second, emberHit * pierceFactor)
							&& approxDamage(offAxis, emberHit * chainFactor),
					"first=" + first.getHealth() + " second=" + second.getHealth()
							+ " offAxis=" + offAxis.getHealth());
			clearMobs();

			Blueprint pierceDetonate = Blueprint.forged(WordRegistry.BEAM, WordRegistry.EMBER,
					List.of(WordRegistry.PIERCE, WordRegistry.DETONATE), 0, 0);
			first = hundred(zombieAt(new Vec3(100.5, 150.0, 95.0)));
			second = hundred(zombieAt(new Vec3(100.5, 150.0, 98.0)));
			Zombie area = hundred(zombieAt(new Vec3(101.7, 150.0, 95.0)));
			new BeamForm().cast(context(pierceDetonate, WandTier.APPRENTICE));
			check("beam-pierce-detonate-burst-excludes-pierced-targets",
					approxDamage(first, emberHit) && approxDamage(second, emberHit * pierceFactor)
							&& approxDamage(area, emberHit),
					"first=" + first.getHealth() + " second=" + second.getHealth()
							+ " area=" + area.getHealth());
			double additiveRadius = config.spells.sizeRadii[2] + config.spells.flareBonusRadius
					+ config.spells.detonateBonusRadius;
			double expectedRadius = Math.min(config.spells.maxAreaRadius, additiveRadius);
			check("flare-detonate-radius-additive-capped",
					Math.abs(EffectApplier.areaRadius(Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER,
							List.of(WordRegistry.DETONATE), 0, 2).withMutation(MutationRegistry.FLARE), config)
							- expectedRadius) < EPSILON);
			clearMobs();

			ServerConfig burstCapConfig = config.copy();
			burstCapConfig.caps.maxDetonateTargets = 2;
			Blueprint detonate = Blueprint.forged(WordRegistry.BEAM, WordRegistry.EMBER,
					List.of(WordRegistry.DETONATE), 0, 0);
			Zombie primary = hundred(zombieAt(new Vec3(100.5, 150.0, 95.0)));
			Zombie a1 = hundred(zombieAt(new Vec3(101.3, 150.0, 95.0)));
			Zombie a2 = hundred(zombieAt(new Vec3(99.7, 150.0, 95.0)));
			Zombie a3 = hundred(zombieAt(new Vec3(100.5, 150.0, 96.0)));
			new BeamForm().cast(context(detonate, WandTier.APPRENTICE, burstCapConfig));
			int burstHits = (a1.getHealth() < 99.99f ? 1 : 0)
					+ (a2.getHealth() < 99.99f ? 1 : 0)
					+ (a3.getHealth() < 99.99f ? 1 : 0);
			check("detonate-target-cap-bounds-burst-targets",
					approxDamage(primary, emberHit) && burstHits == 2,
					"burstHits=" + burstHits + " a1=" + a1.getHealth()
							+ " a2=" + a2.getHealth() + " a3=" + a3.getHealth());
			clearMobs();

			primary = hundred(zombieAt(new Vec3(100.5, 150.0, 95.0)));
			Zombie blockedArea = hundred(zombieAt(new Vec3(101.6, 150.0, 95.0)));
			for (int y = 150; y <= 152; y++) {
				level.setBlockAndUpdate(new BlockPos(101, y, 95), Blocks.STONE.defaultBlockState());
			}
			new BeamForm().cast(context(detonate, WandTier.APPRENTICE));
			check("detonate-burst-line-of-sight-blocks-hidden-target",
					approxDamage(primary, emberHit) && blockedArea.getHealth() == 100.0f,
					"primary=" + primary.getHealth() + " blocked=" + blockedArea.getHealth());
			for (int y = 150; y <= 152; y++) {
				level.setBlockAndUpdate(new BlockPos(101, y, 95), Blocks.AIR.defaultBlockState());
			}
			clearMobs();

			Blueprint chain = Blueprint.forged(WordRegistry.BEAM, WordRegistry.EMBER,
					List.of(WordRegistry.CHAIN), 0, 0);
			Zombie origin = hundred(zombieAt(new Vec3(100.5, 150.0, 95.0)));
			Zombie left = hundred(zombieAt(new Vec3(98.5, 150.0, 95.0)));
			Zombie right = hundred(zombieAt(new Vec3(102.5, 150.0, 95.0)));
			UUID leftId = left.getUUID();
			UUID rightId = right.getUUID();
			boolean leftFirst = leftId.compareTo(rightId) < 0;
			new BeamForm().cast(context(chain, WandTier.APPRENTICE));
			Zombie firstHop = leftFirst ? left : right;
			Zombie secondHop = leftFirst ? right : left;
			check("chain-tie-breaks-by-uuid-and-applies-per-hop-falloff",
					approxDamage(origin, emberHit) && approxDamage(firstHop, emberHit * chainFactor)
							&& approxDamage(secondHop, emberHit * chainFactor * chainFactor),
					"origin=" + origin.getHealth() + " firstHop=" + firstHop.getHealth()
							+ " secondHop=" + secondHop.getHealth());
			clearMobs();

			Blueprint chainDetonate = Blueprint.forged(WordRegistry.BEAM, WordRegistry.EMBER,
					List.of(WordRegistry.CHAIN, WordRegistry.DETONATE), 0, 0);
			origin = hundred(zombieAt(new Vec3(100.5, 150.0, 95.0)));
			Zombie burstTarget = hundred(zombieAt(new Vec3(101.5, 150.0, 95.0)));
			Zombie farHop1 = hundred(zombieAt(new Vec3(100.5, 150.0, 100.0)));
			Zombie farHop2 = hundred(zombieAt(new Vec3(100.5, 150.0, 102.0)));
			new BeamForm().cast(context(chainDetonate, WandTier.APPRENTICE));
			check("chain-detonate-excludes-burst-targets-and-stays-bounded",
					approxDamage(origin, emberHit)
							&& approxDamage(burstTarget, emberHit)
							&& approxDamage(farHop1, emberHit * chainFactor)
							&& approxDamage(farHop2, emberHit * chainFactor * chainFactor),
					"origin=" + origin.getHealth() + " burst=" + burstTarget.getHealth()
							+ " hop1=" + farHop1.getHealth() + " hop2=" + farHop2.getHealth());
			clearMobs();
		}

		// ---------- Flick Pierce projectile ----------

		void flickPierceProjectile() {
			Blueprint pierce = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER,
					List.of(WordRegistry.PIERCE), 0, 0);
			Zombie first = hundred(zombieAt(new Vec3(100.5, 150.0, 95.0)));
			Zombie second = hundred(zombieAt(new Vec3(100.5, 150.0, 97.0)));
			placeWall(99);
			BalanceDefaults balance = VoiceSorcery.serverConfig().toBalanceDefaults();
			SpellPower power = SpellPower.of(pierce.canonical(), WandTier.APPRENTICE, balance);
			Vec3 look = caster.getLookAngle().lengthSqr() > 1.0E-8
					? caster.getLookAngle().normalize() : new Vec3(0.0, 0.0, 1.0);
			Vec3 spawnPosition = caster.getEyePosition().add(look.scale(0.6));
			Vec3 velocity = look.scale(VoiceSorcery.serverConfig().spells.flickSpeed);
			FlickProjectile projectile = FlickProjectile.spawn(
					level,
					caster,
					pierce.canonical(),
					power,
					true,
					VoiceSorcery.serverConfig().spells.flickLifetimeTicks,
					spawnPosition,
					velocity);
			if (projectile != null) {
				for (int tick = 0; tick < 25 && !projectile.isRemoved(); tick++) {
					projectile.tick();
				}
				if (!projectile.isRemoved()) {
					projectile.discard();
				}
			}
			check("flick-pierce-projectile-hits-twice-and-finalizes-at-wall",
					projectile != null
							&& approxDamage(first, ember())
							&& approxDamage(second, ember() * VoiceSorcery.serverConfig().spells.pierceFalloff)
							&& service.liveProjectileCount(caster.getUUID()) == 0,
					"first=" + first.getHealth() + " second=" + second.getHealth()
							+ " live=" + service.liveProjectileCount(caster.getUUID()));
			clearWall();
			clearMobs();
		}

		// ---------- Flick Detonate block-adjacent burst ----------

		void flickDetonateBlockImpact() {
			Blueprint detonate = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER,
					List.of(WordRegistry.DETONATE), 0, 0);
			placeWall(96);
			Zombie adjacent = hundred(zombieAt(new Vec3(101.4, 150.0, 96.5)));
			fireFlick(detonate);
			check("flick-detonate-impact-on-block-bursts-adjacent-target",
					approxDamage(adjacent, ember()),
					"health=" + adjacent.getHealth() + " pos=" + adjacent.position());
			clearMobs();

			Blueprint wideDetonate = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER,
					List.of(WordRegistry.DETONATE), 0, 1);
			Zombie behindWall = hundred(zombieAt(new Vec3(100.5, 150.0, 97.4)));
			fireFlick(wideDetonate);
			check("flick-detonate-struck-wall-still-blocks-target-behind-it",
					behindWall.getHealth() == 100.0f,
					"health=" + behindWall.getHealth());
			clearWall();
			clearMobs();
		}

		void fireFlick(Blueprint blueprint) {
			BalanceDefaults balance = VoiceSorcery.serverConfig().toBalanceDefaults();
			SpellPower power = SpellPower.of(blueprint.canonical(), WandTier.APPRENTICE, balance);
			Vec3 look = caster.getLookAngle().lengthSqr() > 1.0E-8
					? caster.getLookAngle().normalize() : new Vec3(0.0, 0.0, 1.0);
			FlickProjectile projectile = FlickProjectile.spawn(
					level,
					caster,
					blueprint.canonical(),
					power,
					true,
					VoiceSorcery.serverConfig().spells.flickLifetimeTicks,
					caster.getEyePosition().add(look.scale(0.6)),
					look.scale(VoiceSorcery.serverConfig().spells.flickSpeed));
			if (projectile == null) {
				return;
			}
			for (int tick = 0; tick < 25 && !projectile.isRemoved(); tick++) {
				projectile.tick();
			}
			if (!projectile.isRemoved()) {
				projectile.discard();
			}
		}

		// ---------- Quake single-target outcomes / stagger / knockback ----------

		void quakeOutcomesKnockbackAndStagger() {
			ServerConfig config = VoiceSorcery.serverConfig();
			double quakeHit = quake();
			Blueprint quake = Blueprint.forged(WordRegistry.BEAM, WordRegistry.QUAKE);
			SpellContext quakeContext = context(quake, WandTier.APPRENTICE);
			TestFireImmuneZombie fireImmune = fireImmuneAt(new Vec3(100.5, 150.0, 96.0));
			if (fireImmune.getAttribute(Attributes.MAX_HEALTH) != null) {
				fireImmune.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100.0);
			}
			fireImmune.setHealth(100.0f);
			float beforeFire = fireImmune.getHealth();
			EffectApplier.applyTo(quakeContext, fireImmune, true);
			check("quake-physical-damage-hits-fire-immune-target",
					Math.abs((beforeFire - fireImmune.getHealth()) - (float) quakeHit) < 0.05f,
					"health=" + fireImmune.getHealth());
			clearMobs();

			Zombie armored = hundred(zombieAt(new Vec3(100.5, 150.0, 96.0)));
			setArmor(armored, 10.0);
			armored.setHealth(100.0f);
			float beforeArmor = armored.getHealth();
			EffectApplier.applyTo(quakeContext, armored, true);
			float armorDamage = beforeArmor - armored.getHealth();
			check("quake-damage-is-reduced-by-armor", armorDamage > 0.0f && armorDamage < (float) quakeHit,
					"armorDamage=" + armorDamage);
			clearMobs();

			Zombie knocked = hundred(zombieAt(new Vec3(100.5, 150.0, 96.0)));
			Vec3 initial = knocked.position();
			EffectApplier.applyTo(quakeContext, knocked, true);
			Vec3 delta = knocked.getDeltaMovement();
			double horizontal = Math.sqrt(delta.x * delta.x + delta.z * delta.z);
			int slowTicks = knocked.getEffect(MobEffects.SLOWNESS) == null
					? 0 : knocked.getEffect(MobEffects.SLOWNESS).getDuration();
			int slowAmp = knocked.getEffect(MobEffects.SLOWNESS) == null
					? -1 : knocked.getEffect(MobEffects.SLOWNESS).getAmplifier();
			double expectedHorizontal = config.spells.quakeKnockbackHorizontal;
			double expectedUpward = config.spells.quakeKnockbackUpward;
			int expectedStagger = config.spells.quakeStaggerTicks;
			check("quake-applies-light-knockback-and-stagger",
					horizontal >= expectedHorizontal - 0.05 && horizontal <= expectedHorizontal + 1.0
							&& delta.y >= expectedUpward - 0.05 && delta.y <= expectedUpward + 0.5
							&& knocked.hurtMarked
							&& slowTicks >= Math.max(0, expectedStagger - 5) && slowTicks <= expectedStagger
							&& slowAmp == 0
							&& knocked.position().distanceToSqr(initial) < EPSILON,
					"delta=" + delta + " slowTicks=" + slowTicks + " amp=" + slowAmp
							+ " hurtMarked=" + knocked.hurtMarked);
			clearMobs();

			Zombie rimeSlow = hundred(zombieAt(new Vec3(100.5, 150.0, 96.0)));
			rimeSlow.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 200, 2, false, true, true));
			EffectApplier.applyTo(quakeContext, rimeSlow, true);
			MobEffectInstance existing = rimeSlow.getEffect(MobEffects.SLOWNESS);
			check("quake-stagger-preserves-stronger-longer-rime-slow",
					existing != null && existing.getDuration() >= 199 && existing.getAmplifier() == 2,
					"slow=" + (existing == null ? "none" : existing.getDuration() + "/" + existing.getAmplifier()));
			clearMobs();
		}

		// ---------- Quake pulse on every Form ----------

		void quakePulseOnAllForms() {
			double quakeHit = quake();
			Zombie primary = hundred(zombieAt(new Vec3(100.5, 150.0, 95.0)));
			Zombie bystander = hundred(zombieAt(new Vec3(102.0, 150.0, 95.0)));
			new BeamForm().cast(context(Blueprint.forged(WordRegistry.BEAM, WordRegistry.QUAKE), WandTier.APPRENTICE));
			check("quake-pulse-on-beam-hits-bystander-primary-once",
					approxDamage(primary, quakeHit) && approxDamage(bystander, quakeHit),
					"primary=" + primary.getHealth() + " bystander=" + bystander.getHealth());
			clearMobs();

			primary = hundred(zombieAt(new Vec3(100.5, 150.0, 96.0)));
			bystander = hundred(zombieAt(new Vec3(100.5, 150.0, 97.8)));
			new ConeForm().cast(context(Blueprint.forged(WordRegistry.CONE, WordRegistry.QUAKE), WandTier.APPRENTICE));
			check("quake-pulse-on-cone-runs-after-cone-delivery",
					approxDamage(primary, quakeHit) && approxDamage(bystander, quakeHit),
					"primary=" + primary.getHealth() + " bystander=" + bystander.getHealth());
			clearMobs();

			Zombie attacker = hundred(zombieAt(new Vec3(100.5, 150.0, 96.0)));
			Zombie wardBystander = hundred(zombieAt(new Vec3(101.5, 150.0, 96.0)));
			SpellContext wardContext = context(Blueprint.forged(WordRegistry.WARD, WordRegistry.QUAKE),
					WandTier.APPRENTICE);
			new WardForm().cast(wardContext);
			boolean triggered = service.wards().tryTrigger(caster, level.damageSources().mobAttack(attacker));
			check("quake-pulse-on-ward-hits-attacker-and-bystander",
					triggered && approxDamage(attacker, quakeHit) && approxDamage(wardBystander, quakeHit),
					"triggered=" + triggered + " attacker=" + attacker.getHealth()
							+ " bystander=" + wardBystander.getHealth());
			service.wards().clear();
			clearMobs();

			resetCaster();
			// Move the parked pool behind the caster so only the arrival target is
			// inside the blink pulse query box and candidate cap.
			for (int i = 0; i < zombiePool.size(); i++) {
				resetPooled(zombiePool.get(i), new Vec3(93.0 + (i % 8) * 1.8, 150.0, 94.0));
			}
			for (int i = 0; i < fireImmunePool.size(); i++) {
				resetPooled(fireImmunePool.get(i), new Vec3(93.0 + (i % 8) * 0.5, 150.0, 95.0));
			}
			Zombie arrivalTarget = hundred(zombieAt(new Vec3(100.5, 150.0, 106.5)));
			SpellContext blinkContext = context(Blueprint.forged(WordRegistry.BLINK, WordRegistry.QUAKE),
					WandTier.APPRENTICE);
			new BlinkForm().cast(blinkContext);
			service.scheduler().tick(level.getGameTime() + 1L);
			Vec3 moved = caster.position();
			check("quake-pulse-on-blink-arrival-replaces-arrival-burst",
					Math.abs(moved.z - (CASTER_BASE.z + VoiceSorcery.serverConfig().spells.blinkDistances[0])) <= 1.0
							&& approxDamage(arrivalTarget, quakeHit),
					"moved=" + moved + " targetHealth=" + arrivalTarget.getHealth());
			resetCaster();
			clearMobs();
		}

		// ---------- Concussion / Detonate radius interaction ----------

		void concussionStaggerWeaknessAndQuakeRadius() {
			ServerConfig config = VoiceSorcery.serverConfig();
			double quakeHit = quake();
			Blueprint concussion = Blueprint.forged(WordRegistry.BEAM, WordRegistry.QUAKE)
					.withMutation(MutationRegistry.CONCUSSION);
			Zombie primary = hundred(zombieAt(new Vec3(100.5, 150.0, 95.0)));
			new BeamForm().cast(context(concussion, WandTier.APPRENTICE));
			MobEffectInstance slow = primary.getEffect(MobEffects.SLOWNESS);
			MobEffectInstance weakness = primary.getEffect(MobEffects.WEAKNESS);
			SpellPower concussionPower = SpellPower.of(concussion, WandTier.APPRENTICE, config.toBalanceDefaults());
			double control = concussionPower.control();
			int baseStagger = dev.voicesorcery.spell.effects.QuakeEffect.scaled(
					config.spells, concussionPower, new dev.voicesorcery.spell.SpellTargeting.Scaling(1.0, 1.0))
					.staggerTicks();
			int expectedStagger = Math.min(dev.voicesorcery.spell.effects.QuakeEffect.MAX_STAGGER_TICKS,
					baseStagger + (int) Math.round(config.spells.quakeConcussionBonusStaggerTicks * control));
			int expectedWeakness = (int) Math.round(config.spells.quakeConcussionWeaknessTicks * control);
			check("concussion-extends-stagger-and-applies-weakness",
					approxDamage(primary, quakeHit)
							&& slow != null && slow.getDuration() >= Math.max(0, expectedStagger - 5)
							&& slow.getDuration() <= expectedStagger
							&& weakness != null && weakness.getDuration() >= Math.max(0, expectedWeakness - 5)
							&& weakness.getDuration() <= expectedWeakness
							&& weakness.getAmplifier() == 0,
					"primary=" + primary.getHealth() + " slow="
							+ (slow == null ? "none" : slow.getDuration() + "/" + slow.getAmplifier())
							+ " weakness="
							+ (weakness == null ? "none" : weakness.getDuration() + "/" + weakness.getAmplifier()));
			clearMobs();

			Zombie existingWeak = hundred(zombieAt(new Vec3(100.5, 150.0, 95.0)));
			existingWeak.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 180, 2, false, true, true));
			new BeamForm().cast(context(concussion, WandTier.APPRENTICE));
			MobEffectInstance mergedWeak = existingWeak.getEffect(MobEffects.WEAKNESS);
			check("concussion-weakness-preserves-stronger-longer-existing-debuff",
					mergedWeak != null && mergedWeak.getDuration() >= 179 && mergedWeak.getAmplifier() == 2,
					"weakness=" + (mergedWeak == null ? "none"
							: mergedWeak.getDuration() + "/" + mergedWeak.getAmplifier()));
			clearMobs();

			Blueprint quakeDetonate = Blueprint.forged(WordRegistry.BEAM, WordRegistry.QUAKE,
					List.of(WordRegistry.DETONATE), 0, 0);
			primary = hundred(zombieAt(new Vec3(100.5, 150.0, 95.0)));
			Zombie farBystander = hundred(zombieAt(new Vec3(103.0, 150.0, 95.0)));
			new BeamForm().cast(context(quakeDetonate, WandTier.APPRENTICE));
			check("detonate-modifier-adds-radius-to-single-quake-pulse",
					approxDamage(primary, quakeHit) && approxDamage(farBystander, quakeHit),
					"primary=" + primary.getHealth() + " far=" + farBystander.getHealth());
			clearMobs();

			primary = hundred(zombieAt(new Vec3(100.5, 150.0, 95.0)));
			Zombie outsideBase = hundred(zombieAt(new Vec3(103.0, 150.0, 95.0)));
			new BeamForm().cast(context(Blueprint.forged(WordRegistry.BEAM, WordRegistry.QUAKE), WandTier.APPRENTICE));
			check("base-quake-radius-does-not-hit-outside-target",
					approxDamage(primary, quakeHit) && outsideBase.getHealth() == 100.0f,
					"primary=" + primary.getHealth() + " outside=" + outsideBase.getHealth());
			clearMobs();

			ServerConfig capped = VoiceSorcery.serverConfig().copy();
			capped.spells.maxAreaRadius = 3.0;
			Blueprint stacked = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER,
					List.of(WordRegistry.DETONATE), 0, 2).withMutation(MutationRegistry.FLARE);
			check("area-radius-global-cap-clamps-combined-flare-detonate",
					Math.abs(EffectApplier.areaRadius(stacked, capped) - 3.0) < EPSILON);
		}

		// ---------- Aftershock lifecycle ----------

		void aftershockTimingPotencyCapsAndCleanup() {
			ServerConfig config = VoiceSorcery.serverConfig();
			Blueprint aftershock = Blueprint.forged(WordRegistry.BEAM, WordRegistry.QUAKE)
					.withMutation(MutationRegistry.AFTERSHOCK);
			Zombie target = hundred(zombieAt(new Vec3(100.5, 150.0, 96.0)));
			SpellContext context = context(aftershock, WandTier.APPRENTICE);
			Vec3 center = EffectApplier.bodyCenter(target);
			Vec3 direction = new Vec3(0.0, 0.0, 1.0);
			Zombie pulled = hundred(zombieAt(center.add(3.0, 0.0, 0.0)));
			pulled.setPos(center.x + 3.0, target.getY(), center.z);
			pulled.setDeltaMovement(Vec3.ZERO);
			resetHurt(pulled);
			long now = level.getGameTime();
			service.pendingPulses().clear();
			EffectApplier.triggerQuakePulseWithResult(context, center, direction);
			float afterImmediate = target.getHealth();
			resetHurt(target);
			int pendingAfterSchedule = service.pendingPulseCount();
			long pullDue = now + config.spells.quakeAftershockDelayTicks;
			long blastDue = pullDue + config.spells.quakeAftershockPullTicks;
			service.pendingPulses().tick(level.getServer(), pullDue - 1);
			int pendingBeforeDue = service.pendingPulseCount();
			float beforeDueHealth = target.getHealth();
			service.pendingPulses().tick(level.getServer(), pullDue);
			Vec3 pullVelocity = pulled.getDeltaMovement();
			boolean pulledInward = pullVelocity.x < -0.05 && pulled.getHealth() == 100.0f;
			float afterPullHealth = target.getHealth();
			service.pendingPulses().tick(level.getServer(), blastDue);
			float afterAftershock = target.getHealth();
			// Compute expected immediate aftershock-page damage with the live config/power.
			double immediateQuake = dev.voicesorcery.spell.effects.QuakeEffect.directDamage(
					config.spells, context.power(), new dev.voicesorcery.spell.SpellTargeting.Scaling(1.0, 1.0));
			check("aftershock-implodes-then-delays-second-pulse-at-potency",
					pendingAfterSchedule == 1
							&& pendingBeforeDue == 1
							&& Math.abs(beforeDueHealth - afterImmediate) < 0.001f
							&& Math.abs(afterPullHealth - afterImmediate) < 0.001f
							&& pulledInward
							&& Math.abs((afterImmediate - afterAftershock)
									- (float) (immediateQuake * config.spells.quakeAftershockPotency)) < 0.1f
							&& service.pendingPulseCount() == 0,
					"pending=" + pendingAfterSchedule + "/" + pendingBeforeDue + "/" + service.pendingPulseCount()
							+ " immediate=" + afterImmediate + " beforeDue=" + beforeDueHealth
							+ " afterPull=" + afterPullHealth + " pullVelocity=" + pullVelocity
							+ " pulledHealth=" + pulled.getHealth() + " after=" + afterAftershock);
			clearMobs();

			ServerConfig capConfig = config.copy();
			capConfig.caps.maxPendingAftershocks = 1;
			SpellContext capped = context(aftershock, WandTier.APPRENTICE, capConfig);
			QuakePulse.Pulse pulse = QuakePulse.forBlueprint(aftershock.canonical(), capConfig,
					Vec3.ZERO, new Vec3(0.0, 0.0, 1.0));
			service.pendingPulses().clear();
			boolean firstScheduled = service.pendingPulses().schedule(capped, pulse, 0.6, 20);
			boolean secondScheduled = service.pendingPulses().schedule(capped, pulse, 0.6, 20);
			boolean delayRejected = !service.pendingPulses().schedule(context, pulse, 0.6, 0);
			check("aftershock-pending-cap-and-delay-bounds",
					firstScheduled && !secondScheduled && delayRejected
							&& service.pendingPulseCount() == 1);
			service.pendingPulses().clear();

			service.pendingPulses().schedule(context, pulse, 0.6, 20);
			service.pendingPulses().cancelOwnedBy(caster.getUUID());
			boolean deathCleared = service.pendingPulseCount() == 0;
			service.pendingPulses().schedule(context, pulse, 0.6, 20);
			ServerLivingEntityEvents.AFTER_DEATH.invoker().afterDeath(caster, level.damageSources().genericKill());
			deathCleared = deathCleared && service.pendingPulseCount() == 0;
			service.pendingPulses().schedule(context, pulse, 0.6, 20);
			ServerPlayerEvents.LEAVE.invoker().onLeave(caster);
			boolean logoutCleared = service.pendingPulseCount() == 0;
			service.pendingPulses().schedule(context, pulse, 0.6, 20);
			ServerEntityEvents.ENTITY_UNLOAD.invoker().onUnload(caster, level);
			boolean unloadCleared = service.pendingPulseCount() == 0;
			service.pendingPulses().schedule(context, pulse, 0.6, 20);
			service.reset();
			boolean resetCleared = service.pendingPulseCount() == 0;
			check("aftershock-pulses-clean-up-on-death-logout-unload-reset",
					deathCleared && logoutCleared && unloadCleared && resetCleared,
					"death=" + deathCleared + " logout=" + logoutCleared
							+ " unload=" + unloadCleared + " reset=" + resetCleared);
		}

		// ---------- Preview / validation / localization / old pages ----------

		void previewValidationLocalizationAndOldPages() {
			ServerConfig config = VoiceSorcery.serverConfig();
			Blueprint ember = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER);
			PreviewMetrics plain = PreviewMetrics.compute(ember, config, WandTier.APPRENTICE);
			check("preview-metrics-plain-flick-ember",
					plain.maxTargets() == 1 && Math.abs(plain.areaBlocks()) < EPSILON
							&& Math.abs(plain.expectedTotalDamage() - ember()) < EPSILON);
			Blueprint pierce = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER,
					List.of(WordRegistry.PIERCE), 0, 0);
			PreviewMetrics pierced = PreviewMetrics.compute(pierce, config, WandTier.APPRENTICE);
			double pierceFalloff = config.spells.pierceFalloff;
			check("preview-metrics-pierce-cap-and-falloff",
					pierced.maxTargets() == 3
							&& Math.abs(pierced.expectedTotalDamage()
									- ember() * (1.0 + pierceFalloff + pierceFalloff * pierceFalloff)) < EPSILON);
			Blueprint quakeAftershock = Blueprint.forged(WordRegistry.FLICK, WordRegistry.QUAKE)
					.withMutation(MutationRegistry.AFTERSHOCK);
			PreviewMetrics aftershockMetrics = PreviewMetrics.compute(quakeAftershock, config, WandTier.APPRENTICE);
			int burstCap = Math.min(Math.max(1, config.caps.maxDetonateTargets),
					ServerConfig.HARD_MAX_DETONATE_TARGETS);
			double quakeHit = quake();
			check("preview-metrics-quake-aftershock-targets-and-damage",
					aftershockMetrics.maxTargets() == 1 + burstCap * 2
							&& Math.abs(aftershockMetrics.areaBlocks()
									- Math.PI * Math.pow(config.spells.quakeBaseRadius, 2.0)) < 1.0E-6
							&& Math.abs(aftershockMetrics.expectedTotalDamage()
									- (quakeHit + burstCap * quakeHit
											+ burstCap * quakeHit * config.spells.quakeAftershockPotency)) < 0.1);

			BlueprintValidator validator = new BlueprintValidator(
					config.toBalanceDefaults(), config.caps.maxModifiersPerBlueprint);
			Blueprint splitConflict = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER,
					List.of(WordRegistry.SPLIT, WordRegistry.PIERCE), 0, 0);
			Blueprint limit = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER,
					List.of(WordRegistry.CHAIN, WordRegistry.PIERCE, WordRegistry.DETONATE), 0, 0);
			Blueprint shockConflict = Blueprint.forged(WordRegistry.FLICK, WordRegistry.SHOCK,
					List.of(WordRegistry.CHAIN), 0, 0).withMutation(MutationRegistry.SHOCK_CHAIN);
			Blueprint incompatible = Blueprint.forged(WordRegistry.CONE, WordRegistry.EMBER,
					List.of(WordRegistry.DETONATE), 0, 0);
			check("validator-modifier-conflict-limit-and-compatibility-errors",
					validator.validate(splitConflict).has(BlueprintError.MODIFIER_CONFLICT)
							&& validator.validate(limit).has(BlueprintError.MODIFIER_LIMIT_EXCEEDED)
							&& validator.validate(shockConflict).has(BlueprintError.MODIFIER_CONFLICT)
							&& validator.validate(incompatible).has(BlueprintError.INCOMPATIBLE_MODIFIER));

			String lang = readResource("/assets/voicesorcery/lang/en_us.json");
			boolean hasKeys = lang.contains("\"voicesorcery.word.beam\"")
					&& lang.contains("\"voicesorcery.word.cone\"")
					&& lang.contains("\"voicesorcery.word.quake\"")
					&& lang.contains("\"voicesorcery.word.chain\"")
					&& lang.contains("\"voicesorcery.word.pierce\"")
					&& lang.contains("\"voicesorcery.word.detonate\"")
					&& lang.contains("\"voicesorcery.mutation.aftershock\"")
					&& lang.contains("\"voicesorcery.mutation.concussion\"")
					&& lang.contains("\"voicesorcery.trial.beam_hostile\"")
					&& lang.contains("\"voicesorcery.trial.cone_hostile\"")
					&& lang.contains("\"voicesorcery.trial.quake_hostile\"")
					&& lang.contains("\"voicesorcery.research.beam\"")
					&& lang.contains("\"voicesorcery.research.cone\"")
					&& lang.contains("\"voicesorcery.research.quake\"")
					&& lang.contains("\"voicesorcery.research.chain\"")
					&& lang.contains("\"voicesorcery.research.pierce\"")
					&& lang.contains("\"voicesorcery.research.detonate\"")
					&& lang.contains("\"voicesorcery.table.preview.metrics\"")
					&& lang.contains("\"death.attack.voicesorcery.quake\"")
					&& lang.contains("\"voicesorcery.blueprint.error.modifier_limit_exceeded\"")
					&& lang.contains("\"voicesorcery.blueprint.error.modifier_conflict\"");
			check("localization-covers-v014-words-mutations-trials-research-preview-errors", hasKeys);

			Blueprint oldFireDart = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 1, 0);
			Blueprint oldSplit = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER,
					List.of(WordRegistry.SPLIT), 0, 0);
			Blueprint oldShockChain = Blueprint.forged(WordRegistry.FLICK, WordRegistry.SHOCK)
					.withMutation(MutationRegistry.SHOCK_CHAIN);
			Blueprint oldFlare = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 0, 2)
					.withMutation(MutationRegistry.FLARE);
			CostModel cost = new CostModel(config.toBalanceDefaults());
			check("old-v013-blueprints-validate-signatures-costs-and-casts-unchanged",
					validator.validate(oldFireDart).valid()
							&& validator.validate(oldSplit).valid()
							&& validator.validate(oldShockChain).valid()
							&& validator.validate(oldFlare).valid()
							&& "9f0d1f322f6bee0182f9fb173ede723329967311d16c9e95ec24d9fafb44ad4d"
									.equals(SpellSignature.of(oldFireDart))
							&& cost.weight(oldFireDart) == 4
							&& cost.weight(oldSplit) == 5
							&& cost.weight(oldShockChain) == 5
							&& SplitModifier.shouldSplit(oldSplit)
							&& !SplitModifier.shouldSplit(Blueprint.forged(WordRegistry.BEAM, WordRegistry.EMBER,
									List.of(WordRegistry.SPLIT), 0, 0))
							&& Math.abs(EffectApplier.areaRadius(oldFlare, config)
									- Math.min(config.spells.maxAreaRadius,
											config.spells.sizeRadii[2] + config.spells.flareBonusRadius)) < EPSILON);

			Zombie primary = hundred(zombieAt(new Vec3(100.5, 150.0, 95.0)));
			Zombie jump = hundred(zombieAt(new Vec3(100.5, 150.0, 96.5)));
			SpellContext oldContext = context(oldShockChain, WandTier.APPRENTICE);
			EffectApplier.applyTo(oldContext, primary, true);
			double oldShockHit = effectDamage(WordRegistry.SHOCK, WandTier.APPRENTICE);
			check("old-v013-shock-chain-mutation-still-jumps-from-primary",
					approxDamage(primary, oldShockHit)
							&& approxDamage(jump, oldShockHit * config.spells.shockChainFalloff),
					"primary=" + primary.getHealth() + " jump=" + jump.getHealth());
			clearMobs();
		}

		String readResource(String path) {
			try (InputStream stream = Phase9SelfTest.class.getResourceAsStream(path)) {
				if (stream == null) {
					return "";
				}
				return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
			} catch (Exception exception) {
				return "";
			}
		}

		// ---------- Helpers ----------

		double ember() {
			return effectDamage(WordRegistry.EMBER, WandTier.APPRENTICE);
		}

		double quake() {
			return effectDamage(WordRegistry.QUAKE, WandTier.APPRENTICE);
		}

		double effectDamage(Identifier effect, WandTier tier) {
			ServerConfig config = VoiceSorcery.serverConfig();
			BalanceDefaults balance = config.toBalanceDefaults();
			double powerDamage = SpellPower.of(
					Blueprint.forged(WordRegistry.FLICK, effect), tier, balance).damage();
			ServerConfig.Spells spells = config.spells;
			if (WordRegistry.EMBER.equals(effect)) {
				return spells.emberDamage * powerDamage;
			}
			if (WordRegistry.SHOCK.equals(effect)) {
				return spells.shockDamage * powerDamage;
			}
			if (WordRegistry.RIME.equals(effect)) {
				return spells.rimeDamage * powerDamage;
			}
			if (WordRegistry.REND.equals(effect)) {
				return spells.rendDamage * powerDamage;
			}
			if (WordRegistry.QUAKE.equals(effect)) {
				return spells.quakeDamage * powerDamage;
			}
			return 0.0;
		}

		double chainFalloff() {
			double value = VoiceSorcery.serverConfig().spells.chainFalloff;
			return Double.isFinite(value) ? Math.max(0.1, Math.min(1.0, value)) : 0.65;
		}

		void resetScenario() {
			resetCaster();
			service.wards().clear();
			service.scheduler().clear();
			service.pendingPulses().clear();
			service.statuses().clear();
			clearBlocks();
			clearMobs();
		}

		void resetCaster() {
			caster.setPos(CASTER_BASE.x, CASTER_BASE.y, CASTER_BASE.z);
			caster.setYRot(0.0f);
			caster.setXRot(0.0f);
			if (caster.getLookAngle().z < 0.9) {
				caster.setYRot(180.0f);
			}
			caster.setDeltaMovement(Vec3.ZERO);
			caster.resetFallDistance();
			caster.setHealth(20.0f);
			caster.removeAllEffects();
			caster.setAbsorptionAmount(0.0f);
			caster.setRemainingFireTicks(0);
			caster.setTicksFrozen(0);
			caster.invulnerableTime = 0;
			caster.hurtTime = 0;
			caster.hurtMarked = false;
		}

		SpellContext context(Blueprint blueprint, WandTier tier) {
			return context(blueprint, tier, VoiceSorcery.serverConfig());
		}

		SpellContext context(Blueprint blueprint, WandTier tier, ServerConfig config) {
			BalanceDefaults balance = config.toBalanceDefaults();
			Blueprint canonical = blueprint.canonical();
			Vec3 look = caster.getLookAngle();
			if (look.lengthSqr() < 1.0E-8) {
				look = new Vec3(0.0, 0.0, 1.0);
			}
			look = look.normalize();
			return new SpellContext(
					level,
					caster,
					canonical,
					balance,
					config,
					caster.getEyePosition(),
					look,
					SpellPower.of(canonical, tier, balance));
		}

		Zombie zombieAt(Vec3 position) {
			for (int attempt = 0; attempt < zombiePool.size(); attempt++) {
				Zombie zombie = zombiePool.get(zombieCursor++ % zombiePool.size());
				if (!zombie.isAlive() || zombie.isRemoved()) {
					continue;
				}
				resetPooled(zombie, position);
				return zombie;
			}
			throw new IllegalStateException("zombie pool exhausted");
		}

		TestFireImmuneZombie fireImmuneAt(Vec3 position) {
			for (int attempt = 0; attempt < fireImmunePool.size(); attempt++) {
				TestFireImmuneZombie zombie = fireImmunePool.get(fireImmuneCursor++ % fireImmunePool.size());
				if (!zombie.isAlive() || zombie.isRemoved()) {
					continue;
				}
				resetPooled(zombie, position);
				return zombie;
			}
			throw new IllegalStateException("fire-immune zombie pool exhausted");
		}

		Zombie hundred(Zombie zombie) {
			if (zombie.getAttribute(Attributes.MAX_HEALTH) != null) {
				zombie.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100.0);
			}
			zombie.setHealth(100.0f);
			return zombie;
		}

		void resetPooled(LivingEntity living, Vec3 position) {
			living.setPos(position.x, position.y, position.z);
			if (living.getAttribute(Attributes.MAX_HEALTH) != null) {
				living.getAttribute(Attributes.MAX_HEALTH).setBaseValue(20.0);
			}
			living.setHealth(20.0f);
			living.removeAllEffects();
			living.setRemainingFireTicks(0);
			living.setTicksFrozen(0);
			living.setDeltaMovement(Vec3.ZERO);
			living.resetFallDistance();
			living.invulnerableTime = 0;
			living.hurtTime = 0;
			living.hurtMarked = false;
			if (living.getAttribute(Attributes.ARMOR) != null) {
				living.getAttribute(Attributes.ARMOR).setBaseValue(0.0);
			}
		}

		void setArmor(LivingEntity living, double armor) {
			if (living.getAttribute(Attributes.ARMOR) != null) {
				living.getAttribute(Attributes.ARMOR).setBaseValue(armor);
			}
		}

		void resetHurt(LivingEntity living) {
			living.invulnerableTime = 0;
			living.hurtTime = 0;
			living.hurtMarked = false;
		}

		void placeWall(int z) {
			for (int y = 150; y <= 152; y++) {
				level.setBlockAndUpdate(new BlockPos(100, y, z), Blocks.STONE.defaultBlockState());
			}
		}

		void clearWall() {
			for (int x = 100; x <= 101; x++) {
				for (int z = 93; z <= 105; z++) {
					for (int y = 150; y <= 152; y++) {
						BlockPos pos = new BlockPos(x, y, z);
						if (level.getBlockState(pos).is(Blocks.STONE)) {
							level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
						}
					}
				}
			}
		}

		void clearBlocks() {
			clearWall();
		}

		boolean approxDamage(LivingEntity target, double expected) {
			return Math.abs((100.0f - target.getHealth()) - (float) expected) < 0.1f;
		}

		void clearMobs() {
			service.statuses().clear();
			if (level != null) {
				AABB arena = new AABB(90, 145, 90, 110, 158, 112);
				List<Entity> debris = new ArrayList<>(level.getEntities((Entity) null, arena, entity -> true));
				for (Entity entity : debris) {
					if (entity == null || entity == caster || zombiePool.contains(entity)
							|| fireImmunePool.contains(entity)) {
						continue;
					}
					if (!entity.isRemoved()) {
						entity.discard();
					}
				}
			}
			for (int i = 0; i < zombiePool.size(); i++) {
				Zombie zombie = zombiePool.get(i);
				if (zombie != null && !zombie.isRemoved() && zombie.isAlive()) {
					resetPooled(zombie, parkingPosition(i));
				}
			}
			for (int i = 0; i < fireImmunePool.size(); i++) {
				TestFireImmuneZombie zombie = fireImmunePool.get(i);
				if (zombie != null && !zombie.isRemoved() && zombie.isAlive()) {
					resetPooled(zombie, new Vec3(93.5 + i * 1.8, 150.0, 106.5));
				}
			}
			zombieCursor = 0;
			fireImmuneCursor = 0;
		}

		void cleanup() {
			try {
				if (service != null) {
					service.statuses().clear();
					service.pendingPulses().clear();
				}
				for (Zombie zombie : zombiePool) {
					if (zombie != null && !zombie.isRemoved()) {
						zombie.discard();
					}
				}
				for (TestFireImmuneZombie zombie : fireImmunePool) {
					if (zombie != null && !zombie.isRemoved()) {
						zombie.discard();
					}
				}
				zombiePool.clear();
				fireImmunePool.clear();
				if (level != null) {
					AABB arena = new AABB(90, 145, 90, 112, 158, 114);
					for (Entity entity : new ArrayList<>(level.getEntities((Entity) null, arena, requested -> true))) {
						if (entity instanceof FlickProjectile && !entity.isRemoved()) {
							entity.discard();
						}
					}
				}
				if (service != null) {
					service.reset();
					service.clearActiveSessionsForTest();
					service.wards().clear();
					service.scheduler().clear();
				}
				if (caster != null) {
					caster.removeAttached(ModAttachments.PLAYER_PROGRESS);
				}
				for (Map.Entry<BlockPos, BlockState> entry : originalBlocks.entrySet()) {
					level.setBlockAndUpdate(entry.getKey(), entry.getValue());
				}
				if (ticketChunk != null) {
					level.getChunkSource().removeTicketWithRadius(TicketType.PLAYER_LOADING, ticketChunk, 1);
					level.getChunkSource().removeTicketWithRadius(TicketType.PLAYER_SIMULATION, ticketChunk, 1);
					ticketChunk = null;
				}
			} catch (RuntimeException exception) {
				VoiceSorcery.LOGGER.warn("{} cleanup issue: {}", LOG_PREFIX, exception.getMessage());
			}
		}

		void check(String name, boolean condition) {
			check(name, condition, "");
		}

		void check(String name, boolean condition, String failureDetail) {
			if (!condition) {
				throw new IllegalStateException("check failed: " + name
						+ (failureDetail == null || failureDetail.isEmpty() ? "" : " (" + failureDetail + ")"));
			}
			passed++;
			VoiceSorcery.LOGGER.info("{} PASS {}", LOG_PREFIX, name);
		}
	}
}
