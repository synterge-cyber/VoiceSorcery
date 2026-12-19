package dev.voicesorcery.debug;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.balance.BalanceDefaults;
import dev.voicesorcery.balance.SpellPower;
import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.progression.PlayerProgress;
import dev.voicesorcery.registry.ModAttachments;
import dev.voicesorcery.registry.ModDamageTypes;
import dev.voicesorcery.registry.ModItems;
import dev.voicesorcery.spell.CastService;
import dev.voicesorcery.spell.EffectApplier;
import dev.voicesorcery.spell.SpellContext;
import dev.voicesorcery.spell.SpellTargeting;
import dev.voicesorcery.spell.damage.DamageService;
import dev.voicesorcery.spell.effects.RendEffect;
import dev.voicesorcery.spell.effects.RimeEffect;
import dev.voicesorcery.spell.effects.ShockEffect;
import dev.voicesorcery.spell.status.CombatStatusService;
import dev.voicesorcery.spell.status.StatusMath;
import dev.voicesorcery.word.WordRegistry;

import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Dedicated-server Phase 8 damage-diversity selftest:
 * fire-immune/armored/boss behavior, Rime Deep Chill vs Frostbite, Shock
 * Overload/Chain bounds, Rend bleed stacks/expiry/Deep Cut/Sunder modifier
 * restore, status caps/cleanup hooks, no chunk loading, and immunity/
 * resistance feedback keys.
 */
public final class Phase8SelfTest {
	public static final String LOG_PREFIX = "[phase8-selftest]";
	private static final UUID CASTER_ID = UUID.fromString("00000000-0000-4000-8000-0000000008c1");
	private static final BlockPos MIN_BLOCK = new BlockPos(92, 149, 92);
	private static final BlockPos MAX_BLOCK = new BlockPos(108, 152, 112);
	private static final Vec3 CASTER_BASE = new Vec3(100.5, 150.0, 92.5);

	private static volatile String lastStatus = "idle";
	private static volatile Runner running;

	private Phase8SelfTest() {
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
			source.sendFailure(Component.literal("Phase8 selftest already running: " + lastStatus));
			return 0;
		}
		Runner runner = new Runner(source);
		running = runner;
		lastStatus = "starting";
		VoiceSorcery.LOGGER.info("{} START", LOG_PREFIX);
		source.sendSuccess(() -> Component.literal("VoiceSorcery Phase 8 selftest started"), true);
		return 1;
	}

	public static int status(CommandSourceStack source) {
		source.sendSuccess(() -> Component.literal("Phase8 selftest status: " + lastStatus), false);
		return 1;
	}

	private static final class Runner {
		private static final double EPSILON = 1.0E-6;
		private static final SpellTargeting.Scaling PVE = new SpellTargeting.Scaling(1.0, 1.0);
		private static final Vec3 HIT_POS = new Vec3(100.5, 150.0, 96.5);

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
		int waitTicks;
		boolean arenaPrepared;
		boolean poolSpawned;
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
				source.sendSuccess(() -> Component.literal("Phase8 selftest PASS (" + passCount + " checks)"), true);
				running = null;
			} catch (Throwable throwable) {
				String message = throwable.getClass().getSimpleName() + ": " + throwable.getMessage();
				finished = true;
				cleanup();
				lastStatus = "done FAIL " + message;
				VoiceSorcery.LOGGER.error("{} RESULT FAIL {}", LOG_PREFIX, message, throwable);
				source.sendFailure(Component.literal("Phase8 selftest FAIL: " + message));
				running = null;
			}
		}

		void runAll() {
			try {
				clearMobs();
				fireImmuneAndProfiles();
				rimeDeepChillAndFrostbite();
				shockOverloadAndChain();
				rendBleedAndSunder();
				immunityAndResistanceFeedback();
				statusCapsAndCleanup();
			} finally {
				cleanup();
			}
		}

		void spawnPool() {
			for (int i = 0; i < 12; i++) {
				Zombie zombie = new TestZombie(level).disableAiGoals();
				spawnPooled(zombie, i);
				zombiePool.add(zombie);
			}
			for (int i = 0; i < 8; i++) {
				TestFireImmuneZombie zombie = new TestFireImmuneZombie(level).disableAiGoals();
				spawnPooled(zombie, i);
				fireImmunePool.add(zombie);
			}
		}

		void spawnPooled(LivingEntity living, int slot) {
			Vec3 parking = parkingPosition(slot);
			living.setPos(parking.x, parking.y, parking.z);
			living.setHealth(living.getMaxHealth());
			living.setDeltaMovement(Vec3.ZERO);
			level.addFreshEntity(living);
		}

		Vec3 parkingPosition(int slot) {
			double x = 93.5 + (slot % 8) * 1.8;
			double z = 104.5 + (slot / 8) * 1.5;
			return new Vec3(x, 150.0, z);
		}

		void setup() {
			if (service == null) {
				throw new IllegalStateException("CastService not initialized");
			}
			service.reset();
			service.clearActiveSessionsForTest();
			ticketChunk = new ChunkPos(6, 5);
			level.getChunkSource().addTicketWithRadius(TicketType.PLAYER_LOADING, ticketChunk, 5);
			level.getChunkSource().addTicketWithRadius(TicketType.PLAYER_SIMULATION, ticketChunk, 5);
			caster = new TestDummyPlayer(level, CASTER_ID, "[VS P8 Caster]");
			caster.setGameMode(GameType.SURVIVAL);
			caster.setPos(CASTER_BASE.x, CASTER_BASE.y, CASTER_BASE.z);
			caster.setItemSlot(EquipmentSlot.MAINHAND, ModItems.apprenticeWand());
			caster.setAttached(ModAttachments.PLAYER_PROGRESS, new PlayerProgress());
			service.statuses().clear();
		}

		boolean arenaChunksLoaded() {
			for (int chunkX = 5; chunkX <= 6; chunkX++) {
				for (int chunkZ = 5; chunkZ <= 7; chunkZ++) {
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

		boolean poolReady() {
			for (Zombie zombie : zombiePool) {
				if (!pooledEntityLoaded(zombie)) {
					return false;
				}
			}
			for (TestFireImmuneZombie zombie : fireImmunePool) {
				if (!pooledEntityLoaded(zombie)) {
					return false;
				}
			}
			return true;
		}

		boolean pooledEntityLoaded(LivingEntity living) {
			if (living == null || living.isRemoved()) {
				return false;
			}
			Entity loaded = level.getEntity(living.getId());
			return loaded != null && loaded.getUUID().equals(living.getUUID());
		}

		void fireImmuneAndProfiles() {
			ServerConfig config = VoiceSorcery.serverConfig();
			BalanceDefaults balance = config.toBalanceDefaults();
			Blueprint ember = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER);
			SpellContext emberContext = context(ember, WandTier.APPRENTICE);

			TestFireImmuneZombie emberTarget = fireImmuneAt(HIT_POS);
			DamageService.DamageOutcome emberOutcome = DamageService.apply(
					emberContext, emberTarget, ModDamageTypes.EMBER, 8.0);
			check("fire-immune-ember-precheck-immune-zero-damage",
					emberOutcome == DamageService.DamageOutcome.IMMUNE
							&& Math.abs(emberTarget.getHealth() - 20.0f) < 0.01f);
			applyEffect(emberContext, emberTarget, true);
			check("fire-immune-ember-full-application-zero-damage-no-burn",
					Math.abs(emberTarget.getHealth() - 20.0f) < 0.01f
							&& emberTarget.getRemainingFireTicks() == 0
							&& !service.statuses().hasBleed(emberTarget));

			TestFireImmuneZombie shockTarget = fireImmuneAt(HIT_POS);
			SpellContext shockContext = context(Blueprint.forged(WordRegistry.FLICK, WordRegistry.SHOCK),
					WandTier.APPRENTICE);
			int shockHits = 0;
			while (shockTarget.isAlive() && shockHits < 40) {
				applyEffect(shockContext, shockTarget, true);
				shockHits++;
			}
			check("fire-immune-dies-to-shock", !shockTarget.isAlive() && shockHits <= 20);

			TestFireImmuneZombie rimeTarget = fireImmuneAt(HIT_POS);
			SpellContext rimeContext = context(Blueprint.forged(WordRegistry.FLICK, WordRegistry.RIME),
					WandTier.APPRENTICE);
			int rimeHits = 0;
			while (rimeTarget.isAlive() && rimeHits < 200) {
				applyEffect(rimeContext, rimeTarget, true);
				rimeHits++;
				if (rimeHits == 1) {
					check("rime-slows-and-freezes-fire-immune-target",
							rimeTarget.hasEffect(MobEffects.SLOWNESS) && rimeTarget.getTicksFrozen() > 0);
				}
			}
			check("fire-immune-dies-to-rime-cold-damage", !rimeTarget.isAlive(),
					"health=" + rimeTarget.getHealth() + " hits=" + rimeHits
							+ " fireTicks=" + rimeTarget.getRemainingFireTicks()
							+ " frozen=" + rimeTarget.getTicksFrozen());

			TestFireImmuneZombie rendTarget = fireImmuneAt(HIT_POS);
			setMaxHealth(rendTarget, 100.0);
			rendTarget.setHealth(100.0f);
			SpellContext rendContext = context(Blueprint.forged(WordRegistry.FLICK, WordRegistry.REND),
					WandTier.APPRENTICE);
			double rendDirect = RendEffect.directDamage(config.spells, SpellPower.of(
					rendContext.blueprint(), WandTier.APPRENTICE, balance), PVE);
			for (int i = 0; i < 4; i++) {
				applyEffect(rendContext, rendTarget, true);
			}
			float afterDirect = rendTarget.getHealth();
			tickStatuses(rendTarget.level().getGameTime() + 20L);
			check("fire-immune-takes-rend-impact-and-bleed",
					Math.abs((100.0f - afterDirect) - (float) (4 * rendDirect)) < 0.05f
							&& rendTarget.getHealth() < afterDirect,
					"afterDirect=" + afterDirect
							+ " afterPulse=" + rendTarget.getHealth()
							+ " expectedDirect=" + rendDirect
							+ " bleed=" + service.statuses().bleedState(rendTarget));

			// Armored and boss/high-health profiles: Shock bypasses armor; boss has high health.
			Zombie armored = zombieAt(HIT_POS);
			setMaxHealth(armored, 100.0);
			setArmor(armored, 10.0);
			armored.setHealth(100.0f);
			SpellContext overloadedShock = context(
					Blueprint.forged(WordRegistry.FLICK, WordRegistry.SHOCK).withMutation(MutationRegistry.OVERLOAD),
					WandTier.APPRENTICE);
			double overloadDamage = ShockEffect.scaled(config.spells,
					overloadedShock.power(), PVE, true).damage();
			applyEffect(overloadedShock, armored, true);
			check("shock-bypasses-armor-and-overload-boosts-primary",
					Math.abs((100.0f - armored.getHealth()) - (float) overloadDamage) < 0.05f
							&& overloadDamage > ShockEffect.scaled(config.spells,
									overloadedShock.power(), PVE, false).damage());

			Zombie boss = zombieAt(HIT_POS);
			setMaxHealth(boss, 80.0);
			setArmor(boss, 6.0);
			boss.setHealth(80.0f);
			DamageService.DamageOutcome armoredImpact = DamageService.apply(
					context(ember, WandTier.APPRENTICE), boss, ModDamageTypes.IMPACT, 4.0);
			check("armored-boss-impact-resisted-with-positive-damage",
					armoredImpact == DamageService.DamageOutcome.RESISTED
							&& boss.getHealth() < 80.0f && boss.getHealth() > 76.0f);
			clearMobs();

			// v0.1.4 Quake profile: physical damage hurts fire-immune targets and is armor-respectful.
			TestFireImmuneZombie quakeTarget = fireImmuneAt(HIT_POS);
			setMaxHealth(quakeTarget, 100.0);
			quakeTarget.setHealth(100.0f);
			SpellContext quakeContext = context(Blueprint.forged(WordRegistry.BEAM, WordRegistry.QUAKE),
					WandTier.APPRENTICE);
			applyEffect(quakeContext, quakeTarget, true);
			check("fire-immune-takes-quake-physical-damage",
					Math.abs((100.0f - quakeTarget.getHealth())
							- (float) dev.voicesorcery.spell.effects.QuakeEffect.directDamage(
									config.spells, quakeContext.power(), PVE)) < 0.05f,
					"health=" + quakeTarget.getHealth());
			Zombie quakeBoss = zombieAt(HIT_POS);
			setMaxHealth(quakeBoss, 80.0);
			setArmor(quakeBoss, 6.0);
			quakeBoss.setHealth(80.0f);
			float beforeQuakeBoss = quakeBoss.getHealth();
			applyEffect(quakeContext, quakeBoss, true);
			float quakeBossDamage = beforeQuakeBoss - quakeBoss.getHealth();
			check("armored-boss-quake-resisted-with-positive-damage",
					quakeBossDamage > 0.0f && quakeBossDamage < 6.0f,
					"damage=" + quakeBossDamage);
			clearMobs();
		}

		void rimeDeepChillAndFrostbite() {
			ServerConfig config = VoiceSorcery.serverConfig();
			BalanceDefaults balance = config.toBalanceDefaults();
			Blueprint rime = Blueprint.forged(WordRegistry.FLICK, WordRegistry.RIME);
			SpellContext baseContext = context(rime, WandTier.APPRENTICE);
			Zombie baseTarget = zombieAt(HIT_POS);
			setMaxHealth(baseTarget, 100.0);
			baseTarget.setHealth(100.0f);
			applyEffect(baseContext, baseTarget, true);
			int baseSlow = baseTarget.getEffect(MobEffects.SLOWNESS) == null
					? 0 : baseTarget.getEffect(MobEffects.SLOWNESS).getDuration();
			int baseFreeze = baseTarget.getTicksFrozen();
			RimeEffect.Scaled expectedBase = RimeEffect.scaled(config.spells,
					SpellPower.of(rime.canonical(), WandTier.APPRENTICE, balance), PVE, false, false, false);
			check("rime-base-slow-and-freeze-scaled",
					Math.abs(baseSlow - expectedBase.slowTicks()) <= 5
							&& Math.abs(baseFreeze - expectedBase.freezeTicks()) <= 5);

			Blueprint deepChill = rime.withMutation(MutationRegistry.DEEP_CHILL);
			SpellContext deepContext = context(deepChill, WandTier.APPRENTICE);
			Zombie deepTarget = zombieAt(HIT_POS);
			setMaxHealth(deepTarget, 100.0);
			deepTarget.setHealth(100.0f);
			applyEffect(deepContext, deepTarget, true);
			int deepSlow = deepTarget.getEffect(MobEffects.SLOWNESS) == null
					? 0 : deepTarget.getEffect(MobEffects.SLOWNESS).getDuration();
			int deepFreeze = deepTarget.getTicksFrozen();
			RimeEffect.Scaled expectedDeep = RimeEffect.scaled(config.spells,
					SpellPower.of(deepChill.canonical(), WandTier.APPRENTICE, balance), PVE, true, false, false);
			check("rime-deep-chill-extends-slow-and-freeze",
					deepSlow > baseSlow && deepFreeze > baseFreeze
							&& Math.abs(deepSlow - expectedDeep.slowTicks()) <= 5
							&& Math.abs(deepFreeze - expectedDeep.freezeTicks()) <= 5);

			Blueprint frostbite = rime.withMutation(MutationRegistry.FROSTBITE);
			SpellContext frostContext = context(frostbite, WandTier.APPRENTICE);
			double frostPowerDamage = frostContext.power().damage();
			Zombie frostTarget = zombieAt(HIT_POS);
			setMaxHealth(frostTarget, 100.0);
			frostTarget.setHealth(100.0f);
			applyEffect(frostContext, frostTarget, true);
			double uncontrolledDamage = 100.0 - frostTarget.getHealth();
			frostTarget.setHealth(100.0f);
			applyEffect(frostContext, frostTarget, true);
			double controlledDamage = 100.0 - frostTarget.getHealth();
			double expectedBonus = config.spells.frostbiteBonusDamage * frostPowerDamage;
			check("rime-frostbite-only-shatters-already-controlled-targets",
					frostTarget.hasEffect(MobEffects.SLOWNESS)
							&& Math.abs((controlledDamage - uncontrolledDamage) - expectedBonus) < 0.05
							&& controlledDamage > uncontrolledDamage);
			clearMobs();
		}

		void shockOverloadAndChain() {
			ServerConfig config = VoiceSorcery.serverConfig();
			BalanceDefaults balance = config.toBalanceDefaults();
			Blueprint overload = Blueprint.forged(WordRegistry.FLICK, WordRegistry.SHOCK)
					.withMutation(MutationRegistry.OVERLOAD);
			SpellContext overloadContext = context(overload, WandTier.APPRENTICE);
			SpellPower overloadPower = SpellPower.of(overload.canonical(), WandTier.APPRENTICE, balance);
			Zombie overloadPrimary = zombieAt(HIT_POS);
			setMaxHealth(overloadPrimary, 100.0);
			overloadPrimary.setHealth(100.0f);
			Zombie overloadSecondary = zombieAt(HIT_POS.add(1.0, 0.0, 0.0));
			setMaxHealth(overloadSecondary, 100.0);
			overloadSecondary.setHealth(100.0f);
			applyEffect(overloadContext, overloadPrimary, true);
			double overloadBase = ShockEffect.scaled(config.spells, overloadPower, PVE, false).baseDamage();
			double overloadPrimaryExpected = ShockEffect.scaled(config.spells, overloadPower, PVE, true).damage();
			check("shock-overload-primary-boost-only",
					Math.abs((100.0f - overloadPrimary.getHealth()) - (float) overloadPrimaryExpected) < 0.05f
							&& Math.abs(overloadPrimaryExpected - overloadBase * config.spells.overloadDamageMultiplier) < EPSILON
							&& Math.abs(overloadSecondary.getHealth() - 100.0f) < 0.01f,
					"Overload must not jump to nearby targets");
			Vec3 areaCenter = overloadPrimary.position().add(0.0, 1.0, 0.0);
			int nearby = level.getEntities(overloadPrimary, new net.minecraft.world.phys.AABB(areaCenter, areaCenter)
					.inflate(2.0), entity -> true).size();
			int areaApplied = EffectApplier.applyArea(
					overloadContext, areaCenter, 2.0,
					overloadPrimary, false);
			check("shock-overload-area-secondary-uses-base-damage",
					Math.abs((100.0f - overloadSecondary.getHealth()) - (float) overloadBase) < 0.05f,
					"applied=" + areaApplied + " secondaryHealth=" + overloadSecondary.getHealth()
							+ " primaryPos=" + overloadPrimary.position()
							+ " secondaryPos=" + overloadSecondary.position()
							+ " nearby=" + nearby + " expectedBase=" + overloadBase);
			clearMobs();

			Blueprint chain = Blueprint.forged(WordRegistry.FLICK, WordRegistry.SHOCK)
					.withMutation(MutationRegistry.SHOCK_CHAIN);
			SpellContext chainContext = context(chain, WandTier.APPRENTICE);
			SpellPower chainPower = SpellPower.of(chain.canonical(), WandTier.APPRENTICE, balance);
			Zombie primary = zombieAt(HIT_POS);
			setMaxHealth(primary, 100.0);
			primary.setHealth(100.0f);
			Zombie near1 = zombieAt(HIT_POS.add(0.0, 0.0, 1.0));
			Zombie near2 = zombieAt(HIT_POS.add(0.0, 0.0, 2.0));
			Zombie beyondCap = zombieAt(HIT_POS.add(2.0, 0.0, 2.0));
			for (Zombie target : List.of(near1, near2, beyondCap)) {
				setMaxHealth(target, 100.0);
				target.setHealth(100.0f);
			}
			applyEffect(chainContext, primary, true);
			double chainBase = ShockEffect.scaled(config.spells, chainPower, PVE, false).damage();
			double hop1 = ShockEffect.chainHopDamage(config.spells, chainPower, PVE, 1);
			double hop2 = ShockEffect.chainHopDamage(config.spells, chainPower, PVE, 2);
			check("shock-chain-jumps-twice-with-falloff-and-stops-at-cap",
					Math.abs((100.0f - primary.getHealth()) - (float) chainBase) < 0.05f
							&& Math.abs((100.0f - near1.getHealth()) - (float) hop1) < 0.05f
							&& Math.abs((100.0f - near2.getHealth()) - (float) hop2) < 0.05f
							&& near1.getHealth() < near2.getHealth()
							&& Math.abs(beyondCap.getHealth() - 100.0f) < 0.01f,
					"primary=" + primary.getHealth() + " near1=" + near1.getHealth()
							+ " near2=" + near2.getHealth() + " beyond=" + beyondCap.getHealth()
							+ " chainBase=" + chainBase + " hop1=" + hop1 + " hop2=" + hop2
							+ " power=" + chainPower);
			// Split/area secondary calls are non-primary and never chain.
			TestFireImmuneZombie areaTarget = fireImmuneAt(HIT_POS);
			setMaxHealth(areaTarget, 100.0);
			areaTarget.setHealth(100.0f);
			applyEffect(chainContext, areaTarget, false);
			check("shock-chain-does-not-trigger-from-non-primary-area",
					Math.abs((100.0f - areaTarget.getHealth()) - (float) chainBase) < 0.05f);
			clearMobs();
		}

		void rendBleedAndSunder() {
			ServerConfig config = VoiceSorcery.serverConfig();
			BalanceDefaults balance = config.toBalanceDefaults();
			Blueprint rend = Blueprint.forged(WordRegistry.FLICK, WordRegistry.REND);
			SpellContext rendContext = context(rend, WandTier.APPRENTICE);
			SpellPower power = SpellPower.of(rend.canonical(), WandTier.APPRENTICE, balance);
			double direct = RendEffect.directDamage(config.spells, power, PVE);
			double perStack = RendEffect.bleedDamagePerStack(config.spells, power, PVE, false);
			long base = level.getGameTime();
			Zombie target = zombieAt(HIT_POS);
			setMaxHealth(target, 100.0);
			target.setHealth(100.0f);
			for (int i = 0; i < 3; i++) {
				applyEffect(rendContext, target, true);
			}
			StatusMath.BleedState state = service.statuses().bleedState(target);
			check("rend-applies-three-bleed-stacks-and-direct-impact",
					service.statuses().hasBleed(target)
							&& service.statuses().bleedStacks(target) == 3
							&& state != null && state.stacks() == 3
							&& Math.abs(state.perStackDamage() - perStack) < EPSILON
							&& Math.abs(state.expiryTick() - (base + 200L)) <= 1L
							&& state.nextPulseTick() == base + 20L
							&& Math.abs((100.0f - target.getHealth()) - (float) (3 * direct)) < 0.05f);
			float beforePulse = target.getHealth();
			tickStatuses(base + 20L);
			float afterFirstPulse = target.getHealth();
			check("rend-bleed-pulses-bypass-armor-stacks-and-bypass-feedback-spam",
					Math.abs((beforePulse - afterFirstPulse) - (float) (3 * perStack)) < 0.05f
							&& service.statuses().bleedState(target) != null
							&& service.statuses().bleedState(target).nextPulseTick() == base + 40L);
			tickStatuses(base + 40L);
			check("rend-bleed-second-pulse-cadence",
					Math.abs((afterFirstPulse - target.getHealth()) - (float) (3 * perStack)) < 0.05f);
			float beforeExpiry = target.getHealth();
			tickStatuses(base + 201L);
			check("rend-bleed-expires-without-extra-pulse",
					!service.statuses().hasBleed(target)
							&& Math.abs(target.getHealth() - beforeExpiry) < 0.001f);
			long afterExpiry = base + 221L;
			tickStatuses(afterExpiry);
			check("rend-bleed-stays-removed-after-expiry",
					!service.statuses().hasBleed(target)
							&& Math.abs(target.getHealth() - beforeExpiry) < 0.001f);

			// Stack cap is enforced per-target at application time.
			ServerConfig capped = config.copy();
			capped.caps.maxBleedStacksPerTarget = 2;
			SpellContext cappedContext = context(rend, WandTier.APPRENTICE, capped);
			Zombie cappedTarget = zombieAt(HIT_POS.add(0.0, 0.0, 1.0));
			setMaxHealth(cappedTarget, 100.0);
			cappedTarget.setHealth(100.0f);
			for (int i = 0; i < 4; i++) {
				applyEffect(cappedContext, cappedTarget, true);
			}
			check("rend-bleed-stack-cap-clamps-and-still-refreshes",
					service.statuses().bleedStacks(cappedTarget) == 2);

			// Deep Cut multiplies bleed per-stack damage and extends duration.
			Blueprint deepCut = rend.withMutation(MutationRegistry.DEEP_CUT);
			SpellContext deepContext = context(deepCut, WandTier.APPRENTICE);
			SpellPower deepPower = SpellPower.of(deepCut.canonical(), WandTier.APPRENTICE, balance);
			double expectedDeepPerStack = RendEffect.bleedDamagePerStack(config.spells, deepPower, PVE, true);
			long deepBase = level.getGameTime();
			Zombie deepTarget = zombieAt(HIT_POS.add(1.0, 0.0, 0.0));
			setMaxHealth(deepTarget, 100.0);
			deepTarget.setHealth(100.0f);
			applyEffect(deepContext, deepTarget, true);
			StatusMath.BleedState deepState = service.statuses().bleedState(deepTarget);
			float deepBefore = deepTarget.getHealth();
			tickStatuses(deepBase + 20L);
			float deepAfter = deepTarget.getHealth();
			check("rend-deep-cut-strengthens-bleed-and-extends-duration",
					deepState != null
							&& Math.abs(deepState.perStackDamage() - expectedDeepPerStack) < EPSILON
							&& expectedDeepPerStack > perStack
							&& deepState.expiryTick() == deepBase + 120L
							&& Math.abs((deepBefore - deepAfter) - (float) expectedDeepPerStack) < 0.05f);

			// Sunder applies a transient fixed-id armor modifier and cleanup restores armor.
			Blueprint sunder = rend.withMutation(MutationRegistry.SUNDER);
			SpellContext sunderContext = context(sunder, WandTier.APPRENTICE);
			Zombie armored = zombieAt(HIT_POS.add(-1.0, 0.0, 1.0));
			setMaxHealth(armored, 100.0);
			setArmor(armored, 10.0);
			armored.setHealth(100.0f);
			long sunderBase = level.getGameTime();
			applyEffect(sunderContext, armored, true);
			AttributeInstance armorAttr = armored.getAttribute(Attributes.ARMOR);
			double reducedArmor = armorAttr == null ? 0.0 : armorAttr.getValue();
			boolean modifierApplied = service.statuses().hasSunder(armored)
					&& service.statuses().hasSunderModifier(armored)
					&& armorAttr != null
					&& armorAttr.getModifier(StatusMath.SUNDER_MODIFIER_ID) != null
					&& armorAttr.getModifier(StatusMath.SUNDER_MODIFIER_ID).operation()
							== net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL
					&& Math.abs(reducedArmor - 7.5) < 0.01;
			tickStatuses(sunderBase + 121L);
			double restoredArmor = armorAttr == null ? 0.0 : armorAttr.getValue();
			check("rend-sunder-breaks-armor-and-expiry-restores-modifier",
					modifierApplied
							&& !service.statuses().hasSunder(armored)
							&& !service.statuses().hasSunderModifier(armored)
							&& armorAttr != null
							&& armorAttr.getModifier(StatusMath.SUNDER_MODIFIER_ID) == null
							&& Math.abs(restoredArmor - 10.0) < 0.01);
			clearMobs();
		}

		void immunityAndResistanceFeedback() {
			check("combat-feedback-keys-stable",
					"voicesorcery.combat.immune".equals(DamageService.ACTION_BAR_IMMUNE)
							&& "voicesorcery.combat.resisted".equals(DamageService.ACTION_BAR_RESISTED)
							&& "damage_immune".equals(DamageService.CUE_IMMUNE)
							&& "damage_resisted".equals(DamageService.CUE_RESISTED));
			Zombie armored = zombieAt(HIT_POS);
			setArmor(armored, 10.0);
			armored.setHealth(20.0f);
			SpellContext ember = context(Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER),
					WandTier.APPRENTICE);
			DamageService.DamageOutcome impact = DamageService.apply(
					ember, armored, ModDamageTypes.IMPACT, 4.0);
			armored.setHealth(20.0f);
			resetHurt(armored);
			DamageService.DamageOutcome shock = DamageService.apply(
					ember, armored, ModDamageTypes.SHOCK, 4.0);
			armored.setHealth(20.0f);
			resetHurt(armored);
			armored.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, 200, 0, false, false, true));
			DamageService.DamageOutcome resistedShock = DamageService.apply(
					ember, armored, ModDamageTypes.SHOCK, 4.0);
			check("damage-service-resisted-and-bypass-outcomes",
					impact == DamageService.DamageOutcome.RESISTED
							&& shock == DamageService.DamageOutcome.APPLIED
							&& resistedShock == DamageService.DamageOutcome.RESISTED);
			clearMobs();
		}

		void statusCapsAndCleanup() {
			ServerConfig config = VoiceSorcery.serverConfig();
			Blueprint rend = Blueprint.forged(WordRegistry.FLICK, WordRegistry.REND);
			blueprintSunder = rend.withMutation(MutationRegistry.SUNDER);

			// Status count cap rejects new statuses while allowing existing-target refresh.
			ServerConfig capConfig = config.copy();
			capConfig.caps.maxActiveStatuses = 1;
			SpellContext cappedContext = context(rend, WandTier.APPRENTICE, capConfig);
			Zombie first = zombieAt(HIT_POS);
			setMaxHealth(first, 100.0);
			first.setHealth(100.0f);
			Zombie second = zombieAt(HIT_POS.add(0.0, 0.0, 1.0));
			setMaxHealth(second, 100.0);
			second.setHealth(100.0f);
			applyEffect(cappedContext, first, true);
			applyEffect(cappedContext, second, true);
			check("active-status-count-cap-blocks-new-target-status",
					service.statuses().hasBleed(first)
							&& !service.statuses().hasBleed(second)
							&& service.statuses().activeStatusCount() == 1);
			service.statuses().clear();
			clearMobs();

			// Death cleanup removes statuses and restores Sunder modifier.
			Zombie deathTarget = armoredZombie(HIT_POS);
			applySunderRend(deathTarget);
			boolean presentBeforeDeath = service.statuses().hasBleed(deathTarget)
					&& service.statuses().hasSunder(deathTarget)
					&& service.statuses().hasSunderModifier(deathTarget);
			ServerLivingEntityEvents.AFTER_DEATH.invoker().afterDeath(deathTarget,
					level.damageSources().genericKill());
			check("status-cleanup-on-target-death-restores-armor",
					presentBeforeDeath
							&& !service.statuses().hasBleed(deathTarget)
							&& !service.statuses().hasSunder(deathTarget)
							&& !service.statuses().hasSunderModifier(deathTarget)
							&& Math.abs(deathTarget.getAttribute(Attributes.ARMOR).getValue() - 10.0) < 0.01);
			service.statuses().clear();
			clearMobs();

			// Unload cleanup removes statuses and transient modifier.
			Zombie unloadTarget = armoredZombie(HIT_POS);
			applySunderRend(unloadTarget);
			boolean presentBeforeUnload = service.statuses().hasBleed(unloadTarget)
					&& service.statuses().hasSunderModifier(unloadTarget);
			ServerEntityEvents.ENTITY_UNLOAD.invoker().onUnload(unloadTarget, level);
			check("status-cleanup-on-entity-unload-restores-armor",
					presentBeforeUnload
							&& !service.statuses().hasBleed(unloadTarget)
							&& !service.statuses().hasSunder(unloadTarget)
							&& !service.statuses().hasSunderModifier(unloadTarget)
							&& Math.abs(unloadTarget.getAttribute(Attributes.ARMOR).getValue() - 10.0) < 0.01);
			service.statuses().clear();
			clearMobs();

			// Target/caster load strips any stray persistent Sunder modifier.
			Zombie strayTarget = armoredZombie(HIT_POS);
			strayTarget.getAttribute(Attributes.ARMOR).addTransientModifier(StatusMath.sunderModifier(0.25));
			boolean strayApplied = service.statuses().hasSunderModifier(strayTarget);
			ServerEntityEvents.ENTITY_LOAD.invoker().onLoad(strayTarget, level);
			check("entity-load-guard-strips-stray-sunder-modifier",
					strayApplied && !service.statuses().hasSunderModifier(strayTarget)
							&& Math.abs(strayTarget.getAttribute(Attributes.ARMOR).getValue() - 10.0) < 0.01);
			service.statuses().clear();
			clearMobs();

			// Caster logout drops owned statuses and restores modifiers on targets.
			Zombie logoutTarget = armoredZombie(HIT_POS);
			applySunderRend(logoutTarget);
			boolean presentBeforeLeave = service.statuses().hasBleed(logoutTarget)
					&& service.statuses().hasSunderModifier(logoutTarget);
			ServerPlayerEvents.LEAVE.invoker().onLeave(caster);
			check("status-cleanup-on-caster-logout-restores-armor",
					presentBeforeLeave
							&& service.statuses().activeStatusCount() == 0
							&& !service.statuses().hasSunderModifier(logoutTarget)
							&& Math.abs(logoutTarget.getAttribute(Attributes.ARMOR).getValue() - 10.0) < 0.01);
			service.statuses().clear();
			clearMobs();

			// Caster death drops owned statuses and restores modifiers on targets.
			Zombie casterDeathTarget = armoredZombie(HIT_POS);
			applySunderRend(casterDeathTarget);
			boolean presentBeforeCasterDeath = service.statuses().hasBleed(casterDeathTarget)
					&& service.statuses().hasSunderModifier(casterDeathTarget);
			ServerLivingEntityEvents.AFTER_DEATH.invoker().afterDeath(caster,
					level.damageSources().genericKill());
			check("status-cleanup-on-caster-death-restores-armor",
					presentBeforeCasterDeath
							&& service.statuses().activeStatusCount() == 0
							&& !service.statuses().hasSunderModifier(casterDeathTarget)
							&& Math.abs(casterDeathTarget.getAttribute(Attributes.ARMOR).getValue() - 10.0) < 0.01);
			service.statuses().clear();
			clearMobs();

			// Service reset clears statuses and restores transient Sunder modifiers.
			Zombie resetTarget = armoredZombie(HIT_POS);
			applySunderRend(resetTarget);
			boolean presentBeforeReset = service.statuses().hasBleed(resetTarget)
					&& service.statuses().hasSunderModifier(resetTarget);
			service.reset();
			check("status-cleanup-on-service-reset-restores-armor",
					presentBeforeReset
							&& service.statuses().activeStatusCount() == 0
							&& !service.statuses().hasSunderModifier(resetTarget)
							&& Math.abs(resetTarget.getAttribute(Attributes.ARMOR).getValue() - 10.0) < 0.01);
			clearMobs();

			// Unloaded/orphan target statuses are dropped without loading chunks.
			int farChunkX = 200;
			int farChunkZ = 200;
			boolean farUnloadedBefore = level.getChunkSource().getChunkNow(farChunkX, farChunkZ) == null;
			long now = level.getGameTime();
			boolean tracked = service.statuses().trackOrphanBleedForTest(
					level.dimension(), 987654321, UUID.randomUUID(), 1.0, 1, now + 100L, now + 20L);
			service.statuses().tick(level.getServer(), now + 20L);
			boolean farUnloadedAfter = level.getChunkSource().getChunkNow(farChunkX, farChunkZ) == null;
			check("orphan-status-tick-drops-without-chunk-load",
					farUnloadedBefore && tracked && farUnloadedAfter
							&& service.statuses().activeStatusCount() == 0
							&& service.statuses().bleedStatusCount() == 0);
		}

		private Blueprint blueprintSunder;

		private SpellContext context(Blueprint blueprint, WandTier tier) {
			return context(blueprint, tier, VoiceSorcery.serverConfig());
		}

		private SpellContext context(Blueprint blueprint, WandTier tier, ServerConfig config) {
			BalanceDefaults balance = config.toBalanceDefaults();
			Blueprint canonical = blueprint.canonical();
			return new SpellContext(
					level,
					caster,
					canonical,
					balance,
					config,
					caster.getEyePosition(),
					new Vec3(0.0, 0.0, 1.0),
					SpellPower.of(canonical, tier, balance));
		}

		private void applySunderRend(LivingEntity target) {
			SpellContext context = context(blueprintSunder, WandTier.APPRENTICE);
			applyEffect(context, target, true);
		}

		private boolean applyEffect(SpellContext context, LivingEntity target, boolean primary) {
			resetHurt(target);
			return EffectApplier.applyTo(context, target, primary);
		}

		private void resetHurt(LivingEntity target) {
			target.invulnerableTime = 0;
			target.hurtTime = 0;
			target.hurtMarked = false;
		}

		private void tickStatuses(long now) {
			// Synthetic time jump: clear vanilla hurt i-frames that would have decayed.
			for (Zombie zombie : zombiePool) {
				if (zombie != null && zombie.isAlive()) {
					resetHurt(zombie);
				}
			}
			for (TestFireImmuneZombie zombie : fireImmunePool) {
				if (zombie != null && zombie.isAlive()) {
					resetHurt(zombie);
				}
			}
			service.statuses().tick(level.getServer(), now);
		}

		private Zombie zombieAt(Vec3 position) {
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

		private TestFireImmuneZombie fireImmuneAt(Vec3 position) {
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

		private void resetPooled(LivingEntity living, Vec3 position) {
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
				living.getAttribute(Attributes.ARMOR).removeModifier(StatusMath.SUNDER_MODIFIER_ID);
				living.getAttribute(Attributes.ARMOR).setBaseValue(0.0);
			}
		}

		private Zombie armoredZombie(Vec3 position) {
			Zombie zombie = zombieAt(position);
			setMaxHealth(zombie, 100.0);
			setArmor(zombie, 10.0);
			zombie.setHealth(100.0f);
			return zombie;
		}

		private void setMaxHealth(LivingEntity living, double health) {
			if (living.getAttribute(Attributes.MAX_HEALTH) != null) {
				living.getAttribute(Attributes.MAX_HEALTH).setBaseValue(health);
			}
			living.setHealth((float) health);
		}

		private void setArmor(LivingEntity living, double armor) {
			if (living.getAttribute(Attributes.ARMOR) != null) {
				living.getAttribute(Attributes.ARMOR).setBaseValue(armor);
			}
		}

		private void clearMobs() {
			service.statuses().clear();
			if (level != null) {
				AABB arena = new AABB(90, 145, 90, 110, 158, 130);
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
					resetPooled(zombie, parkingPosition(i));
				}
			}
			zombieCursor = 0;
			fireImmuneCursor = 0;
		}

		private void cleanup() {
			try {
				if (service != null) {
					service.statuses().clear();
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
					level.getChunkSource().removeTicketWithRadius(TicketType.PLAYER_LOADING, ticketChunk, 5);
					level.getChunkSource().removeTicketWithRadius(TicketType.PLAYER_SIMULATION, ticketChunk, 5);
					ticketChunk = null;
				}
			} catch (RuntimeException exception) {
				VoiceSorcery.LOGGER.warn("{} cleanup issue: {}", LOG_PREFIX, exception.getMessage());
			}
		}

		void check(String name, boolean condition) {
			if (!condition) {
				throw new IllegalStateException("check failed: " + name);
			}
			passed++;
			VoiceSorcery.LOGGER.info("{} PASS {}", LOG_PREFIX, name);
		}

		void check(String name, boolean condition, String failureDetail) {
			if (!condition) {
				throw new IllegalStateException("check failed: " + name + " (" + failureDetail + ")");
			}
			passed++;
			VoiceSorcery.LOGGER.info("{} PASS {}", LOG_PREFIX, name);
		}
	}
}
