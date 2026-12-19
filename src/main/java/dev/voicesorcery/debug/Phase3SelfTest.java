package dev.voicesorcery.debug;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.balance.BalanceDefaults;
import dev.voicesorcery.balance.CostModel;
import dev.voicesorcery.balance.SpellPower;
import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.progression.GrimoirePage;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.progression.PlayerProgress;
import dev.voicesorcery.progression.ProgressionService;
import dev.voicesorcery.registry.ModAttachments;
import dev.voicesorcery.registry.ModEntities;
import dev.voicesorcery.registry.ModItems;
import dev.voicesorcery.spell.CastService;
import dev.voicesorcery.spell.CastState;
import dev.voicesorcery.spell.EffectApplier;
import dev.voicesorcery.spell.FlickProjectile;
import dev.voicesorcery.spell.SpellContext;
import dev.voicesorcery.spell.SpellTargeting;
import dev.voicesorcery.spell.WardManager;
import dev.voicesorcery.spell.damage.DamageService;
import dev.voicesorcery.spell.effects.EmberEffect;
import dev.voicesorcery.spell.effects.QuakeEffect;
import dev.voicesorcery.spell.effects.RendEffect;
import dev.voicesorcery.spell.effects.RimeEffect;
import dev.voicesorcery.spell.effects.ShockEffect;
import dev.voicesorcery.registry.ModDamageTypes;
import dev.voicesorcery.word.WordRegistry;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.PlayerTeam;

/**
 * Dedicated-server integration script executed by
 * {@code /voicesorcery debug selftest}. It drives the real CastService,
 * projectile entities, Ward damage event, Blink pathing, and the central
 * EffectApplier against spawned mobs and a fake player target, then logs
 * PASS/FAIL lines. No client is required.
 */
public final class Phase3SelfTest {
	public static final String LOG_PREFIX = "[phase3-selftest]";
	private static final BlockPos MIN_BLOCK = new BlockPos(92, 149, 92);
	private static final BlockPos MAX_BLOCK = new BlockPos(108, 152, 120);
	private static final Vec3 CASTER_BASE = new Vec3(100.5, 150.0, 92.5);
	private static final double FACE_Z_ZERO = 0.0;
	// Original 3-4 block sanity band at galeHorizontal 0.8, expressed per unit
	// of the configured/control-scaled horizontal impulse so defaults and the
	// old playtest config both stay bounded around the same physics.
	private static final double GALE_MIN_PER_HORIZONTAL = 3.75;
	private static final double GALE_MAX_PER_HORIZONTAL = 5.0;

	private static volatile Runner running;
	private static volatile String lastStatus = "idle";

	private Phase3SelfTest() {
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
			source.sendFailure(Component.literal("Phase3 selftest already running: " + lastStatus));
			return 0;
		}
		Runner runner = new Runner(source);
		runner.add(new SetupStep());
		runner.add(new DamageServiceRulesStep());
		runner.add(new FailedBeginStep());
		runner.add(new CancelStep());
		runner.add(new CompletionAndCooldownStep());
		runner.add(new DamageDelayStep());
		for (var effect : List.of(WordRegistry.EMBER, WordRegistry.GALE, WordRegistry.RIME,
				WordRegistry.SHOCK, WordRegistry.REND, WordRegistry.QUAKE)) {
			runner.add(new FlickScenarioStep(effect, false));
		}
		runner.add(new FlickScenarioStep(WordRegistry.EMBER, true));
		for (var effect : List.of(WordRegistry.EMBER, WordRegistry.GALE, WordRegistry.RIME,
				WordRegistry.SHOCK, WordRegistry.REND, WordRegistry.QUAKE)) {
			runner.add(new WardScenarioStep(effect));
		}
		for (var effect : List.of(WordRegistry.EMBER, WordRegistry.GALE, WordRegistry.RIME,
				WordRegistry.SHOCK, WordRegistry.REND, WordRegistry.QUAKE)) {
			runner.add(new BlinkScenarioStep(effect));
		}
		runner.add(new BlinkRangeTwoStep());
		runner.add(new BlinkFloorAimStep());
		runner.add(new BlinkAimUpLedgeStep());
		runner.add(new BlinkAimDownStep());
		runner.add(new BlinkLedgeStep());
		runner.add(new BlinkWallStep());
		runner.add(new BlinkDistantWallStep());
		runner.add(new TierAndFocusEmberStep());
		runner.add(new PvpAndFriendlyStep());
		runner.add(new BlockChangeCheckStep());
		running = runner;
		lastStatus = "starting";
		VoiceSorcery.LOGGER.info("{} START steps={} level={}", LOG_PREFIX, runner.steps.size(),
				source.getServer().overworld().dimension().identifier());
		source.sendSuccess(() -> Component.literal("VoiceSorcery Phase 3 selftest started (" + runner.steps.size() + " steps)"), true);
		return 1;
	}

	public static int status(CommandSourceStack source) {
		source.sendSuccess(() -> Component.literal("Phase3 selftest status: " + lastStatus), false);
		return 1;
	}

	private interface Step {
		String name();

		default void start(Runner runner) {
		}

		boolean tick(Runner runner, long now);

		default void cleanup(Runner runner) {
		}

		default int timeoutTicks() {
			return 160;
		}
	}

	private static final class Runner {
		final CommandSourceStack source;
		final List<Step> steps = new ArrayList<>();
		int nextIndex;
		Step active;
		long stepStartTick;
		int passed;
		ServerLevel level;
		TestDummyPlayer caster;
		TestDummyPlayer opponent;
		final List<Entity> spawnedMobs = new ArrayList<>();
		final Map<BlockPos, BlockState> originalBlocks = new LinkedHashMap<>();
		final Map<BlockPos, BlockState> spellSnapshot = new LinkedHashMap<>();
		long originalDayTime;
		net.minecraft.world.level.ChunkPos ticketChunk;
		PlayerTeam sharedTeam;
		String failure;
		boolean finished;

		Runner(CommandSourceStack source) {
			this.source = source;
		}

		void add(Step step) {
			steps.add(step);
		}

		void tick(long now) {
			if (finished) {
				return;
			}
			try {
				if (active == null) {
					if (nextIndex >= steps.size()) {
						finishSuccess();
						return;
					}
					active = steps.get(nextIndex++);
					stepStartTick = now;
					lastStatus = "running step=" + active.name() + " passed=" + passed;
					active.start(this);
				}
				boolean done = active.tick(this, now);
				if (done) {
					active.cleanup(this);
					passed++;
					VoiceSorcery.LOGGER.info("{} PASS {}", LOG_PREFIX, active.name());
					active = null;
				} else if (now - stepStartTick > active.timeoutTicks()) {
					fail("timeout in " + active.name());
				}
			} catch (Throwable throwable) {
				String message = throwable.getClass().getSimpleName() + ": " + throwable.getMessage();
				VoiceSorcery.LOGGER.error("{} EXCEPTION {} in {}", LOG_PREFIX, message,
						active == null ? "runner" : active.name(), throwable);
				fail(message);
			}
		}

		void fail(String reason) {
			if (finished) {
				return;
			}
			failure = (active == null ? "runner" : active.name()) + ": " + reason;
			if (active != null) {
				try {
					active.cleanup(this);
				} catch (RuntimeException ignored) {
				}
				active = null;
			}
			finished = true;
			running = null;
			lastStatus = "done FAIL " + failure;
			VoiceSorcery.LOGGER.error("{} RESULT FAIL checks={} {}", LOG_PREFIX, passed, failure);
			cleanupWorld();
			sendSourceMessage("Phase3 selftest FAIL: " + failure);
		}

		void finishSuccess() {
			if (finished) {
				return;
			}
			finished = true;
			running = null;
			lastStatus = "done PASS checks=" + passed;
			VoiceSorcery.LOGGER.info("{} RESULT PASS checks={}", LOG_PREFIX, passed);
			cleanupWorld();
			sendSourceMessage("Phase3 selftest PASS (" + passed + " checks)");
		}

		private void sendSourceMessage(String text) {
			try {
				source.sendSuccess(() -> Component.literal(text), true);
			} catch (RuntimeException ignored) {
			}
		}

		void clearScenarioEntities() {
			for (Entity entity : spawnedMobs) {
				if (entity != null && !entity.isRemoved()) {
					entity.discard();
				}
			}
			spawnedMobs.clear();
			if (level != null) {
				AABB arena = new AABB(88, 145, 88, 112, 158, 128);
				List<FlickProjectile> projectiles = level.getEntities(
						net.minecraft.world.level.entity.EntityTypeTest.forClass(FlickProjectile.class),
						arena,
						entity -> true
				);
				for (FlickProjectile projectile : projectiles) {
					projectile.discard();
				}
				CastService service = VoiceSorcery.castService();
				if (service != null) {
					service.statuses().clear();
				}
			}
		}

		void cleanupWorld() {
			clearScenarioEntities();
			if (level == null) {
				return;
			}
			CastService service = VoiceSorcery.castService();
			if (service != null) {
				service.clearActiveSessionsForTest();
				service.wards().clear();
				service.scheduler().clear();
				service.statuses().clear();
				if (caster != null) {
					caster.removeAttached(ModAttachments.PLAYER_PROGRESS);
				}
				if (opponent != null) {
					opponent.removeAttached(ModAttachments.PLAYER_PROGRESS);
				}
			}
			for (Map.Entry<BlockPos, BlockState> entry : originalBlocks.entrySet()) {
				level.setBlockAndUpdate(entry.getKey(), entry.getValue());
			}
			level.setDayTime(originalDayTime);
			if (ticketChunk != null) {
				level.getChunkSource().removeTicketWithRadius(
						net.minecraft.server.level.TicketType.PLAYER_LOADING,
						ticketChunk,
						5
				);
				level.getChunkSource().removeTicketWithRadius(
						net.minecraft.server.level.TicketType.PLAYER_SIMULATION,
						ticketChunk,
						5
				);
				ticketChunk = null;
			}
		}

		CastService service() {
			return VoiceSorcery.castService();
		}

		SpellPower powerFor(ServerPlayer player, Blueprint blueprint) {
			ServerConfig config = VoiceSorcery.serverConfig();
			WandTier tier = ModItems.tierOf(player.getMainHandItem()).orElse(WandTier.APPRENTICE);
			return SpellPower.of(blueprint.canonical(), tier, config.toBalanceDefaults());
		}

		GrimoirePage createPage(ServerPlayer owner, Blueprint blueprint, boolean attuned) {
			GrimoirePage page = ProgressionService.debugCreatePage(owner, blueprint, attuned, blueprint.isCantrip(), null);
			if (page == null) {
				throw new IllegalStateException("debugCreatePage rejected blueprint " + blueprint);
			}
			return page;
		}

		void resetCaster() {
			caster.setPos(CASTER_BASE.x, CASTER_BASE.y, CASTER_BASE.z);
			caster.setYRot(0.0f);
			caster.setXRot(0.0f);
			caster.setDeltaMovement(Vec3.ZERO);
			caster.setHealth(20.0f);
			caster.removeAllEffects();
			caster.setAbsorptionAmount(0.0f);
			caster.setRemainingFireTicks(0);
			caster.setTicksFrozen(0);
			caster.invulnerableTime = 0;
			caster.hurtTime = 0;
			caster.setTeamOverride(null);
			caster.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, ModItems.apprenticeWand());
			caster.setAttached(ModAttachments.PLAYER_PROGRESS, new PlayerProgress());
			PlayerProgress resetData = ProgressionService.progress(caster);
			resetData.setAether(100);
			resetData.clearCooldowns();
			service().cancel(caster);
		}

		Zombie spawnZombie(Vec3 position) {
			Zombie zombie = new TestZombie(level).disableAiGoals();
			zombie.setPos(position.x, position.y, position.z);
			resetTarget(zombie, position);
			level.addFreshEntity(zombie);
			spawnedMobs.add(zombie);
			return zombie;
		}

		void resetTarget(LivingEntity target, Vec3 position) {
			if (position != null) {
				target.setPos(position.x, position.y, position.z);
			}
			target.setHealth(20.0f);
			target.removeAllEffects();
			target.setRemainingFireTicks(0);
			target.setTicksFrozen(0);
			target.setDeltaMovement(Vec3.ZERO);
			target.resetFallDistance();
			target.invulnerableTime = 0;
			target.hurtTime = 0;
			target.hurtMarked = false;
			if (target.getAttribute(Attributes.ARMOR) != null) {
				target.getAttribute(Attributes.ARMOR).setBaseValue(0.0);
			}
		}
	}

	private static final class SetupStep implements Step {
		@Override
		public String name() {
			return "setup";
		}

		@Override
		public void start(Runner runner) {
			ServerLevel level = runner.source.getServer().overworld();
			runner.level = level;
			// Headless dedicated-server selftest has no real player to keep the
			// test chunks entity-ticking; hold a simulation ticket for the arena.
			runner.ticketChunk = new net.minecraft.world.level.ChunkPos(6, 5);
			level.getChunkSource().addTicketWithRadius(
					net.minecraft.server.level.TicketType.PLAYER_LOADING,
					runner.ticketChunk,
					5
			);
			level.getChunkSource().addTicketWithRadius(
					net.minecraft.server.level.TicketType.PLAYER_SIMULATION,
					runner.ticketChunk,
					5
			);
			CastService service = runner.service();
			service.reset();
			// Capture originals before building the flat test platform high in the air.
			for (int x = MIN_BLOCK.getX(); x <= MAX_BLOCK.getX(); x++) {
				for (int z = MIN_BLOCK.getZ(); z <= MAX_BLOCK.getZ(); z++) {
					for (int y = MIN_BLOCK.getY(); y <= MAX_BLOCK.getY(); y++) {
						BlockPos pos = new BlockPos(x, y, z);
						runner.originalBlocks.put(pos, level.getBlockState(pos));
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
			runner.originalDayTime = level.getDayTime();
			level.setDayTime(18000L);

			runner.caster = new TestDummyPlayer(level,
					UUID.fromString("00000000-0000-4000-8000-000000000c01"), "[VS Caster]");
			runner.caster.setGameMode(GameType.SURVIVAL);
			runner.caster.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, ModItems.apprenticeWand());
			runner.opponent = new TestDummyPlayer(level,
					UUID.fromString("00000000-0000-4000-8000-000000000d02"), "[VS Opponent]");
			runner.opponent.setPos(CASTER_BASE.x, CASTER_BASE.y, CASTER_BASE.z + 1.0);
			runner.opponent.setGameMode(GameType.SURVIVAL);
			runner.sharedTeam = new PlayerTeam(level.getScoreboard(), "vs_test_team");
			runner.resetCaster();

			for (int x = MIN_BLOCK.getX(); x <= MAX_BLOCK.getX(); x++) {
				for (int z = MIN_BLOCK.getZ(); z <= MAX_BLOCK.getZ(); z++) {
					for (int y = MIN_BLOCK.getY(); y <= MAX_BLOCK.getY(); y++) {
						BlockPos pos = new BlockPos(x, y, z);
						runner.spellSnapshot.put(pos, level.getBlockState(pos));
					}
				}
			}
			VoiceSorcery.LOGGER.info("{} platform ready snapshotBlocks={}", LOG_PREFIX, runner.spellSnapshot.size());
		}

		@Override
		public boolean tick(Runner runner, long now) {
			return true;
		}
	}

	private static final class DamageServiceRulesStep implements Step {
		private static final SpellTargeting.Scaling PVE = new SpellTargeting.Scaling(1.0, 1.0);

		@Override
		public String name() {
			return "damage-service-immunity-resistance";
		}

		@Override
		public void start(Runner runner) {
			ServerLevel level = runner.level;
			Vec3 targetPos = CASTER_BASE.add(0.0, 0.0, 6.0);
			TestFireImmuneZombie fireImmune = new TestFireImmuneZombie(level).disableAiGoals();
			fireImmune.setPos(targetPos.x, targetPos.y, targetPos.z);
			runner.resetTarget(fireImmune, targetPos);
			level.addFreshEntity(fireImmune);
			runner.spawnedMobs.add(fireImmune);

			Blueprint ember = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER);
			SpellContext emberContext = contextFor(runner, ember);
			DamageService.DamageOutcome emberOutcome = DamageService.apply(
					emberContext, fireImmune, ModDamageTypes.EMBER, 8.0);
			if (emberOutcome != DamageService.DamageOutcome.IMMUNE) {
				throw new IllegalStateException("fire-immune target should be IMMUNE to Ember, got " + emberOutcome);
			}
			if (Math.abs(fireImmune.getHealth() - 20.0f) > 0.05f) {
				throw new IllegalStateException("Ember immune pre-check must not deal damage: " + fireImmune.getHealth());
			}
			new EmberEffect().apply(emberContext, fireImmune, PVE);
			if (fireImmune.getRemainingFireTicks() > 0) {
				throw new IllegalStateException("fire-immune target must not be set alight by Ember");
			}

			// Cold is not fire-tagged, so a fire-immune target takes normal Rime damage and control.
			runner.resetTarget(fireImmune, targetPos);
			Blueprint rime = Blueprint.forged(WordRegistry.FLICK, WordRegistry.RIME);
			SpellContext rimeContext = contextFor(runner, rime);
			RimeEffect.Scaled rimeScaled = RimeEffect.scaled(rimeContext.config().spells,
					rimeContext.power(), PVE, false, false, false);
			new RimeEffect().apply(rimeContext, fireImmune, PVE);
			double rimeDealt = 20.0 - fireImmune.getHealth();
			if (Math.abs(rimeDealt - rimeScaled.damage()) > 0.1) {
				throw new IllegalStateException("fire-immune target should take Rime cold damage: dealt="
						+ rimeDealt + " expected=" + rimeScaled.damage());
			}
			if (!fireImmune.hasEffect(MobEffects.SLOWNESS) || fireImmune.getTicksFrozen() <= 0) {
				throw new IllegalStateException("Rime cold hit should still slow and freeze a fire-immune target");
			}

			Zombie armored = runner.spawnZombie(targetPos);
			runner.resetTarget(armored, targetPos);
			armored.getAttribute(Attributes.ARMOR).setBaseValue(10.0);
			SpellContext impactContext = contextFor(runner, Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER));
			DamageService.DamageOutcome armoredOutcome = DamageService.apply(
					impactContext, armored, ModDamageTypes.IMPACT, 4.0);
			if (armoredOutcome != DamageService.DamageOutcome.RESISTED) {
				throw new IllegalStateException("armored incoming hit should be RESISTED, got " + armoredOutcome);
			}
			if (armored.getHealth() >= 20.0f || armored.getHealth() <= 16.0f) {
				throw new IllegalStateException("armored hit should land with mitigation: health=" + armored.getHealth());
			}

			// Shock bypasses armor, so an armored target is not reported as resisted by armor.
			runner.resetTarget(armored, targetPos);
			armored.getAttribute(Attributes.ARMOR).setBaseValue(10.0);
			DamageService.DamageOutcome shockOutcome = DamageService.apply(
					impactContext, armored, ModDamageTypes.SHOCK, 4.0);
			if (shockOutcome != DamageService.DamageOutcome.APPLIED) {
				throw new IllegalStateException("Shock should bypass armor and be APPLIED, got " + shockOutcome);
			}
			if (Math.abs(armored.getHealth() - 16.0f) > 0.05f) {
				throw new IllegalStateException("Shock bypass armor should deal full damage: health=" + armored.getHealth());
			}

			// Resistance resists a non-bypassing Shock hit even without armor.
			runner.resetTarget(armored, targetPos);
			armored.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, 200, 0, false, false, true));
			DamageService.DamageOutcome resistanceOutcome = DamageService.apply(
					impactContext, armored, ModDamageTypes.SHOCK, 4.0);
			if (resistanceOutcome != DamageService.DamageOutcome.RESISTED) {
				throw new IllegalStateException("Resistance target should be RESISTED, got " + resistanceOutcome);
			}
			if (armored.getHealth() >= 20.0f || armored.getHealth() <= 16.0f) {
				throw new IllegalStateException("Resistance should mitigate but not negate Shock: health=" + armored.getHealth());
			}
		}

		@Override
		public boolean tick(Runner runner, long now) {
			return true;
		}

		private static SpellContext contextFor(Runner runner, Blueprint blueprint) {
			ServerConfig config = VoiceSorcery.serverConfig();
			BalanceDefaults balance = config.toBalanceDefaults();
			return new SpellContext(
					runner.level,
					runner.caster,
					blueprint.canonical(),
					balance,
					config,
					runner.caster.getEyePosition(),
					runner.caster.getLookAngle(),
					runner.powerFor(runner.caster, blueprint)
			);
		}
	}

	private static final class FailedBeginStep implements Step {
		@Override
		public String name() {
			return "failed-begin-no-aether-no-cooldown";
		}

		@Override
		public boolean tick(Runner runner, long now) {
			runningCastersNoActive(runner);
			runner.resetCaster();
			GrimoirePage page = runner.createPage(runner.caster,
					Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER), true);
			PlayerProgress data = ProgressionService.progress(runner.caster);
			data.setAether(0);
			long beforeCooldown = data.cooldownEnd(page.id());
			CastService.BeginResult result = runner.service().begin(runner.caster, page.id());
			if (result.accepted() || !"insufficient_aether".equals(result.reason())) {
				throw new IllegalStateException("expected insufficient_aether rejection, got accepted="
						+ result.accepted() + " reason=" + result.reason());
			}
			if (data.aether() != 0) {
				throw new IllegalStateException("failed begin changed Aether to " + data.aether());
			}
			if (data.cooldownEnd(page.id()) != beforeCooldown) {
				throw new IllegalStateException("failed begin set cooldown");
			}
			if (runner.service().activeSession(runner.caster).isPresent()) {
				throw new IllegalStateException("failed begin created an active session");
			}
			// Unattuned page must also be rejected without cost.
			data.setAether(100);
			GrimoirePage unattuned = runner.createPage(runner.caster,
					Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER), false);
			CastService.BeginResult unattunedResult = runner.service().begin(runner.caster, unattuned.id());
			if (unattunedResult.accepted() || !"page_not_attuned".equals(unattunedResult.reason())) {
				throw new IllegalStateException("expected page_not_attuned rejection, got " + unattunedResult);
			}
			if (data.aether() != 100) {
				throw new IllegalStateException("unattuned rejection changed Aether");
			}
			return true;
		}
	}

	private static final class CancelStep implements Step {
		@Override
		public String name() {
			return "cancel-no-aether-no-cooldown";
		}

		@Override
		public boolean tick(Runner runner, long now) {
			runningCastersNoActive(runner);
			runner.resetCaster();
			GrimoirePage page = runner.createPage(runner.caster,
					Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 1, 0), true);
			PlayerProgress data = ProgressionService.progress(runner.caster);
			data.setAether(100);
			CastService.BeginResult result = runner.service().begin(runner.caster, page.id());
			if (!result.accepted()) {
				throw new IllegalStateException("begin rejected: " + result.reason());
			}
			boolean cancelled = runner.service().cancel(runner.caster, result.session().sessionId());
			if (!cancelled) {
				throw new IllegalStateException("cancel returned false");
			}
			if (data.aether() != 100) {
				throw new IllegalStateException("cancel charged Aether: " + data.aether());
			}
			if (data.cooldownEnd(page.id()) != 0L) {
				throw new IllegalStateException("cancel started cooldown");
			}
			if (runner.service().activeSession(runner.caster).isPresent()) {
				throw new IllegalStateException("cancel left active session");
			}
			return true;
		}
	}

	private static final class CompletionAndCooldownStep implements Step {
		private int stage;
		private UUID cantripPageId;
		private UUID paidPageId;
		private long beginTick;
		private long paidBeginTick;
		private long paidCompletionTick;
		private int paidInitialAether;
		private int paidAetherCost;
		private int paidCooldownTicks;

		@Override
		public String name() {
			return "completion-charges-once-and-cooldown-enforced";
		}

		@Override
		public void start(Runner runner) {
			runningCastersNoActive(runner);
			runner.resetCaster();
			runner.caster.setXRot(90.0f); // aim at the floor so the test projectile clears quickly
			GrimoirePage cantrip = runner.createPage(runner.caster, Blueprint.cantrip(), true);
			cantripPageId = cantrip.id();
			PlayerProgress data = ProgressionService.progress(runner.caster);
			data.setAether(100);
			CastService.BeginResult result = runner.service().begin(runner.caster, cantripPageId);
			if (!result.accepted()) {
				throw new IllegalStateException("cantrip begin rejected: " + result.reason());
			}
			beginTick = runner.level.getGameTime();
		}

		@Override
		public boolean tick(Runner runner, long now) {
			CastService service = runner.service();
			PlayerProgress data = ProgressionService.progress(runner.caster);
			if (stage == 0) {
				if (service.activeSession(runner.caster).isPresent()) {
					if (now - beginTick > 120) {
						throw new IllegalStateException("cantrip cast did not complete");
					}
					return false;
				}
				var outcome = service.lastOutcome(runner.caster);
				if (outcome.isEmpty() || outcome.get().state() != CastState.COMPLETED || outcome.get().gameTick() < beginTick) {
					throw new IllegalStateException("cantrip outcome mismatch: " + outcome);
				}
				long completionTick = outcome.get().gameTick();
				if (data.cooldownEnd(cantripPageId) <= completionTick) {
					throw new IllegalStateException("cantrip completion did not set cooldown");
				}
				// Immediately attempting the same page must be rejected for cooldown, with no state change.
				data.setAether(100);
				CastService.BeginResult repeat = service.begin(runner.caster, cantripPageId);
				if (repeat.accepted() || !"cooldown".equals(repeat.reason())) {
					throw new IllegalStateException("cooldown was not enforced: " + repeat);
				}
				if (data.aether() != 100) {
					throw new IllegalStateException("cooldown rejection changed Aether");
				}
				if (service.activeSession(runner.caster).isPresent()) {
					throw new IllegalStateException("cooldown rejection created active session");
				}
				// Now cast a paid page and verify exact single charging.
				Blueprint paidBlueprint = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 1, 0);
				CostModel.Preview expectedPaid = new CostModel(VoiceSorcery.serverConfig().toBalanceDefaults())
						.preview(paidBlueprint);
				GrimoirePage paid = runner.createPage(runner.caster, paidBlueprint, true);
				paidPageId = paid.id();
				paidInitialAether = expectedPaid.aetherCost();
				data.setAether(paidInitialAether);
				data.clearCooldown(paidPageId);
				CastService.BeginResult paidBegin = service.begin(runner.caster, paidPageId);
				if (!paidBegin.accepted()) {
					throw new IllegalStateException("paid begin rejected: " + paidBegin.reason());
				}
				paidAetherCost = paidBegin.session().preview().aetherCost();
				paidCooldownTicks = paidBegin.session().preview().cooldownTicks();
				if (paidAetherCost != expectedPaid.aetherCost() || paidCooldownTicks != expectedPaid.cooldownTicks()) {
					throw new IllegalStateException("Fire Dart cost mismatch: aether=" + paidAetherCost
							+ " cooldown=" + paidCooldownTicks + " expected=" + expectedPaid);
				}
				if (data.aether() != paidInitialAether) {
					throw new IllegalStateException("begin charged Aether before completion: " + data.aether());
				}
				paidBeginTick = runner.level.getGameTime();
				stage = 1;
				return false;
			}
			if (stage == 1) {
				if (service.activeSession(runner.caster).isPresent()) {
					if (now - paidBeginTick > 120) {
						throw new IllegalStateException("paid cast did not complete");
					}
					return false;
				}
				var outcome = service.lastOutcome(runner.caster);
				if (outcome.isEmpty() || outcome.get().state() != CastState.COMPLETED || outcome.get().gameTick() < paidBeginTick) {
					throw new IllegalStateException("paid outcome mismatch: " + outcome);
				}
				paidCompletionTick = outcome.get().gameTick();
				if (data.aether() != paidInitialAether - paidAetherCost) {
					throw new IllegalStateException("paid cast did not charge exactly " + paidAetherCost
							+ " Aether: " + data.aether());
				}
				if (data.cooldownEnd(paidPageId) != paidCompletionTick + paidCooldownTicks) {
					throw new IllegalStateException("paid cooldown end mismatch: got " + data.cooldownEnd(paidPageId)
							+ " expected " + (paidCompletionTick + paidCooldownTicks));
				}
				stage = 2;
				return false;
			}
			if (now - paidCompletionTick < 3) {
				return false;
			}
			if (data.aether() != paidInitialAether - paidAetherCost) {
				throw new IllegalStateException("duplicate charge detected after completion: " + data.aether());
			}
			return true;
		}

		@Override
		public int timeoutTicks() {
			return 240;
		}
	}

	private static final class DamageDelayStep implements Step {
		private GrimoirePage page;
		private long beginTick;
		private long baseEndTick;
		private boolean damaged;

		@Override
		public String name() {
			return "damage-extends-channel-and-single-charge";
		}

		@Override
		public void start(Runner runner) {
			runningCastersNoActive(runner);
			runner.resetCaster();
			runner.caster.setXRot(90.0f);
			Blueprint blueprint = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 1, 0);
			page = runner.createPage(runner.caster, blueprint, true);
			PlayerProgress data = ProgressionService.progress(runner.caster);
			data.setAether(new CostModel(VoiceSorcery.serverConfig().toBalanceDefaults())
					.preview(blueprint).aetherCost());
			CastService.BeginResult result = runner.service().begin(runner.caster, page.id());
			if (!result.accepted()) {
				throw new IllegalStateException("damage-delay begin rejected: " + result.reason());
			}
			beginTick = runner.level.getGameTime();
			baseEndTick = result.session().endGameTick();
		}

		@Override
		public boolean tick(Runner runner, long now) {
			CastService service = runner.service();
			if (!damaged) {
				damaged = true;
				runner.caster.setHealth(20.0f);
				runner.caster.invulnerableTime = 0;
				runner.caster.hurtTime = 0;
				DamageSource source = runner.level.damageSources().generic();
				boolean hurt = runner.caster.hurtServer(runner.level, source, 4.0f);
				if (!hurt) {
					throw new IllegalStateException("test damage was not applied");
				}
				var session = service.activeSession(runner.caster);
				if (session.isEmpty()) {
					throw new IllegalStateException("active session disappeared after damage");
				}
				int delay = session.get().delayAddedTicks();
				if (delay != 15) {
					throw new IllegalStateException("4 damage should add 15 ticks, got " + delay);
				}
				if (session.get().endGameTick() != baseEndTick + 15L) {
					throw new IllegalStateException("endTick did not extend by 15");
				}
				if (session.get().state() != CastState.DELAYED) {
					throw new IllegalStateException("session state was not DELAYED");
				}
				return false;
			}
			var outcome = service.lastOutcome(runner.caster);
			if (service.activeSession(runner.caster).isPresent() || outcome.isEmpty()) {
				if (now - beginTick > 160) {
					throw new IllegalStateException("delayed cast did not complete");
				}
				return false;
			}
			if (outcome.get().state() != CastState.COMPLETED || outcome.get().gameTick() < baseEndTick + 15L) {
				throw new IllegalStateException("delayed completion mismatch: " + outcome.get());
			}
			PlayerProgress data = ProgressionService.progress(runner.caster);
			if (data.aether() != 0) {
				throw new IllegalStateException("paid cast charged wrong amount: aether=" + data.aether()
						+ " expected=0 (cost was 20)");
			}
			if (data.cooldownEnd(page.id()) <= outcome.get().gameTick()) {
				throw new IllegalStateException("paid cast did not set cooldown");
			}
			// Wait a couple ticks to ensure no duplicate completion charge; regen delay is 40 ticks.
			if (now - outcome.get().gameTick() < 3) {
				return false;
			}
			if (data.aether() != 0) {
				throw new IllegalStateException("duplicate charge after completion");
			}
			return true;
		}

		@Override
		public int timeoutTicks() {
			return 200;
		}
	}

	private abstract static class EffectVerifier {
		String name;

		EffectVerifier(String name) {
			this.name = name;
		}

		abstract boolean check(Runner runner, LivingEntity target, Vec3 initialPosition, long sinceImpactBase);

		static EffectVerifier forEffect(net.minecraft.resources.Identifier effect, boolean checkDamage, boolean checkSlow, boolean checkMovement, SpellPower power, boolean stackedBurn) {
			return new EffectVerifier("effect") {
				private static final SpellTargeting.Scaling PVE = new SpellTargeting.Scaling(1.0, 1.0);

				@Override
				boolean check(Runner runner, LivingEntity target, Vec3 initialPosition, long base) {
					ServerConfig config = VoiceSorcery.serverConfig();
					EmberEffect.ScaledOutput ember = WordRegistry.EMBER.equals(effect)
							? EmberEffect.scaled(config.spells, power, PVE, false)
							: null;
					RimeEffect.Scaled rime = WordRegistry.RIME.equals(effect)
							? RimeEffect.scaled(config.spells, power, PVE, false, false)
							: null;
					ShockEffect.Scaled shock = WordRegistry.SHOCK.equals(effect)
							? ShockEffect.scaled(config.spells, power, PVE, false)
							: null;
					double rendDirect = WordRegistry.REND.equals(effect)
							? RendEffect.directDamage(config.spells, power, PVE)
							: 0.0;
					double quakeDirect = WordRegistry.QUAKE.equals(effect)
							? QuakeEffect.directDamage(config.spells, power, PVE)
							: 0.0;
					if (checkDamage && !WordRegistry.GALE.equals(effect)) {
						double expectedDirect = ember != null ? ember.directDamage()
								: rime != null ? rime.damage()
								: shock != null ? shock.damage()
								: WordRegistry.QUAKE.equals(effect) ? quakeDirect : rendDirect;
						float maxHealth = Math.max(0.0f, 20.0f - (float) expectedDirect) + 0.05f;
						if (target.getHealth() > maxHealth || target.getHealth() >= 20.0f) {
							return false;
						}
					}
					if (ember != null) {
						int remaining = target.getRemainingFireTicks();
						if (stackedBurn) {
							if (remaining <= 0 || remaining > config.spells.emberMaxFireTicks) {
								return false;
							}
						} else if (remaining <= 0 || remaining > ember.fireTicks() || remaining < ember.fireTicks() - 5) {
							return false;
						}
					}
					if (rime != null) {
						MobEffectInstance slow = target.getEffect(MobEffects.SLOWNESS);
						if (slow == null || slow.getDuration() > rime.slowTicks()
								|| slow.getDuration() < rime.slowTicks() - 5) {
							return false;
						}
						if (target.getTicksFrozen() <= 0
								|| target.getTicksFrozen() > rime.freezeTicks() + 5
								|| target.getTicksFrozen() < rime.freezeTicks() - 5) {
							return false;
						}
					}
					if (shock != null) {
						// Shock is instant and non-fire: no burn, slow, or freeze lingers.
						if (target.getRemainingFireTicks() != 0
								|| target.hasEffect(MobEffects.SLOWNESS)
								|| target.getTicksFrozen() != 0) {
							return false;
						}
					}
					if (WordRegistry.REND.equals(effect)) {
						CastService service = VoiceSorcery.castService();
						if (service != null && !service.statuses().hasBleed(target)) {
							return false;
						}
					}
					if (WordRegistry.GALE.equals(effect)) {
						if (target.getHealth() < 20.0f) {
							return false;
						}
						double control = power.control();
						double impulse = config.spells.galeHorizontal * control;
						double minDisplacement = impulse * GALE_MIN_PER_HORIZONTAL;
						double maxDisplacement = impulse * GALE_MAX_PER_HORIZONTAL;
						Vec3 delta = target.position().subtract(initialPosition);
						double horizontal = Math.sqrt(delta.x * delta.x + delta.z * delta.z);
						Vec3 motion = target.getDeltaMovement();
						double speedSq = motion.x * motion.x + motion.z * motion.z;
						if (horizontal < 0.05) {
							return false;
						}
						if (!target.onGround() || speedSq > 0.0025) {
							return false;
						}
						if (horizontal < minDisplacement || horizontal > maxDisplacement) {
							throw new IllegalStateException("Gale displacement " + horizontal
									+ " outside " + minDisplacement + "-" + maxDisplacement
									+ " (control " + control + ") block target: start=" + initialPosition
									+ " now=" + target.position());
						}
					}
					return true;
				}
			};
		}
	}

	private static final class FlickScenarioStep implements Step {
		private final net.minecraft.resources.Identifier effect;
		private final boolean split;
		private GrimoirePage page;
		private SpellPower power;
		private Zombie target;
		private Vec3 initialPosition;
		private long beginTick;
		private long completedAt = -1L;
		private long effectSatisfiedAt = -1L;
		private long splitChildrenBefore;

		FlickScenarioStep(net.minecraft.resources.Identifier effect, boolean split) {
			this.effect = effect;
			this.split = split;
		}

		@Override
		public String name() {
			return "flick-" + effect.getPath() + (split ? "-split" : "");
		}

		@Override
		public void start(Runner runner) {
			runningCastersNoActive(runner);
			runner.resetCaster();
			Vec3 targetPos = new Vec3(100.5, 150.0, 96.5);
			target = runner.spawnZombie(targetPos);
			initialPosition = target.position();
			page = runner.createPage(runner.caster, Blueprint.forged(
					WordRegistry.FLICK,
					effect,
					split ? List.of(WordRegistry.SPLIT) : List.of(),
					1,
					0
			), true);
			power = runner.powerFor(runner.caster, page.effectiveBlueprint());
			PlayerProgress data = ProgressionService.progress(runner.caster);
			data.setAether(100);
			splitChildrenBefore = runner.service().stats().splitChildrenSpawned();
			CastService.BeginResult result = runner.service().begin(runner.caster, page.id());
			if (!result.accepted()) {
				throw new IllegalStateException("begin rejected: " + result.reason());
			}
			beginTick = runner.level.getGameTime();
		}

		@Override
		public boolean tick(Runner runner, long now) {
			CastService service = runner.service();
			if (completedAt < 0L) {
				var outcome = service.lastOutcome(runner.caster);
				if (service.activeSession(runner.caster).isPresent()) {
					if (now - beginTick > 120) {
						throw new IllegalStateException("cast never completed");
					}
					return false;
				}
				if (outcome.isEmpty() || outcome.get().state() != CastState.COMPLETED || outcome.get().gameTick() < beginTick) {
					throw new IllegalStateException("expected completed outcome, got " + outcome);
				}
				completedAt = now;
			}
			EffectVerifier verifier = EffectVerifier.forEffect(effect, true,
					WordRegistry.RIME.equals(effect), WordRegistry.GALE.equals(effect), power, split);
			if (effectSatisfiedAt < 0L) {
				if (verifier.check(runner, target, initialPosition, completedAt)) {
					effectSatisfiedAt = now;
				} else if (now - completedAt > (WordRegistry.GALE.equals(effect) ? 120 : 40)) {
					throw new IllegalStateException("projectile effect not observed: health=" + target.getHealth()
							+ " fire=" + target.getRemainingFireTicks()
							+ " slow=" + target.getEffect(MobEffects.SLOWNESS)
							+ " frozen=" + target.getTicksFrozen()
							+ " pos=" + target.position());
				} else {
					return false;
				}
			}
			if (split) {
				if (now - effectSatisfiedAt < 5) {
					return false;
				}
				long spawned = service.stats().splitChildrenSpawned() - splitChildrenBefore;
				if (spawned != 2L) {
					throw new IllegalStateException("expected exactly 2 split children, got " + spawned);
				}
			}
			return true;
		}

		@Override
		public void cleanup(Runner runner) {
			runner.clearScenarioEntities();
		}

		@Override
		public int timeoutTicks() {
			return 220;
		}
	}

	private static final class WardScenarioStep implements Step {
		private final net.minecraft.resources.Identifier effect;
		private GrimoirePage page;
		private SpellPower power;
		private Zombie attacker;
		private Vec3 initialPosition;
		private long beginTick;
		private long completedAt = -1L;
		private boolean triggered;

		WardScenarioStep(net.minecraft.resources.Identifier effect) {
			this.effect = effect;
		}

		@Override
		public String name() {
			return "ward-" + effect.getPath();
		}

		@Override
		public void start(Runner runner) {
			runningCastersNoActive(runner);
			runner.resetCaster();
			attacker = runner.spawnZombie(new Vec3(100.5, 150.0, 95.0));
			initialPosition = attacker.position();
			page = runner.createPage(runner.caster, Blueprint.forged(
					WordRegistry.WARD, effect, List.of(), 0, 0), true);
			power = runner.powerFor(runner.caster, page.effectiveBlueprint());
			PlayerProgress data = ProgressionService.progress(runner.caster);
			data.setAether(100);
			CastService.BeginResult result = runner.service().begin(runner.caster, page.id());
			if (!result.accepted()) {
				throw new IllegalStateException("begin rejected: " + result.reason());
			}
			beginTick = runner.level.getGameTime();
		}

		@Override
		public boolean tick(Runner runner, long now) {
			CastService service = runner.service();
			if (!triggered) {
				if (service.activeSession(runner.caster).isPresent()) {
					if (now - beginTick > 120) {
						throw new IllegalStateException("ward cast never completed");
					}
					return false;
				}
				var outcome = service.lastOutcome(runner.caster);
				if (outcome.isEmpty() || outcome.get().state() != CastState.COMPLETED || outcome.get().gameTick() < beginTick) {
					throw new IllegalStateException("ward cast outcome mismatch: " + outcome);
				}
				completedAt = now;
				ServerConfig config = VoiceSorcery.serverConfig();
				double expectedAbsorption = WardManager.scaledAbsorption(
						config.spells.wardAbsorptionHp, power.control());
				int expectedDuration = WardManager.scaledDurationTicks(
						config.spells.wardDurationTicks, power.control());
				MobEffectInstance absorption = runner.caster.getEffect(MobEffects.ABSORPTION);
				if (Math.abs(runner.caster.getAbsorptionAmount() - expectedAbsorption) > 0.01
						|| absorption == null
						|| absorption.getDuration() > expectedDuration
						|| absorption.getDuration() < expectedDuration - 3) {
					throw new IllegalStateException("ward absorption/duration did not use control power "
							+ power.control() + ": absorption=" + runner.caster.getAbsorptionAmount()
							+ " expected=" + expectedAbsorption
							+ " duration=" + (absorption == null ? "none" : absorption.getDuration())
							+ " expected=" + expectedDuration);
				}
				runner.resetTarget(attacker, initialPosition);
				runner.caster.setHealth(20.0f);
				runner.caster.invulnerableTime = 0;
				runner.caster.hurtTime = 0;
				boolean hurt = runner.caster.hurtServer(runner.level,
						runner.level.damageSources().mobAttack(attacker), 1.0f);
				if (!hurt) {
					throw new IllegalStateException("ward caster test hit was not applied");
				}
				triggered = true;
				return false;
			}
			EffectVerifier verifier = EffectVerifier.forEffect(effect, true,
					WordRegistry.RIME.equals(effect), WordRegistry.GALE.equals(effect), power, false);
			if (!verifier.check(runner, attacker, initialPosition, completedAt)) {
				if (now - completedAt > (WordRegistry.GALE.equals(effect) ? 120 : 30)) {
					throw new IllegalStateException("ward retaliation effect not observed: health=" + attacker.getHealth()
							+ " fire=" + attacker.getRemainingFireTicks()
							+ " slow=" + attacker.getEffect(MobEffects.SLOWNESS)
							+ " pos=" + attacker.position());
				}
				return false;
			}
			if (runner.caster.getAbsorptionAmount() != 0.0f || runner.caster.getEffect(MobEffects.ABSORPTION) != null) {
				throw new IllegalStateException("ward did not end after retaliation");
			}
			if (runner.caster.getHealth() < 19.9f) {
				throw new IllegalStateException("ward absorption did not block the 1 damage hit: health=" + runner.caster.getHealth());
			}
			return true;
		}

		@Override
		public void cleanup(Runner runner) {
			runner.clearScenarioEntities();
		}

		@Override
		public int timeoutTicks() {
			return 220;
		}
	}

	private static final class BlinkScenarioStep implements Step {
		private final net.minecraft.resources.Identifier effect;
		private GrimoirePage page;
		private SpellPower power;
		private Zombie target;
		private Vec3 initialPosition;
		private Vec3 casterStart;
		private double expectedDistance;
		private long beginTick;
		private long completedAt = -1L;

		BlinkScenarioStep(net.minecraft.resources.Identifier effect) {
			this.effect = effect;
		}

		@Override
		public String name() {
			return "blink-" + effect.getPath();
		}

		@Override
		public void start(Runner runner) {
			runningCastersNoActive(runner);
			runner.resetCaster();
			if (WordRegistry.SHOCK.equals(effect) || WordRegistry.QUAKE.equals(effect)) {
				// Blink 3 + Shock 3 (or Quake 3 + size area factor 2) + size 1 exceeds
				// the Apprentice cap, so these scenarios use the Adept wand.
				runner.caster.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, ModItems.adeptWand());
			}
			casterStart = runner.caster.position();
			expectedDistance = VoiceSorcery.serverConfig().spells.blinkDistances[0];
			target = runner.spawnZombie(new Vec3(100.5, 150.0, casterStart.z + expectedDistance - 1.0));
			initialPosition = target.position();
			page = runner.createPage(runner.caster, Blueprint.forged(
					WordRegistry.BLINK, effect, List.of(), 0, 1), true);
			power = runner.powerFor(runner.caster, page.effectiveBlueprint());
			PlayerProgress data = ProgressionService.progress(runner.caster);
			data.setAether(100);
			CastService.BeginResult result = runner.service().begin(runner.caster, page.id());
			if (!result.accepted()) {
				throw new IllegalStateException("blink begin rejected: " + result.reason());
			}
			beginTick = runner.level.getGameTime();
		}

		@Override
		public boolean tick(Runner runner, long now) {
			CastService service = runner.service();
			if (completedAt < 0L) {
				if (service.activeSession(runner.caster).isPresent()) {
					if (now - beginTick > 140) {
						throw new IllegalStateException("blink cast never completed");
					}
					return false;
				}
				var outcome = service.lastOutcome(runner.caster);
				if (outcome.isEmpty() || outcome.get().state() != CastState.COMPLETED || outcome.get().gameTick() < beginTick) {
					throw new IllegalStateException("blink outcome mismatch: " + outcome);
				}
				completedAt = now;
			}
			Vec3 moved = runner.caster.position();
			if (Math.abs(moved.z - (casterStart.z + expectedDistance)) > 1.0
					|| Math.abs(moved.y - casterStart.y) > 1.0) {
				if (now - completedAt > 20) {
					throw new IllegalStateException("blink did not land ~" + expectedDistance
							+ " blocks ahead: start=" + casterStart + " now=" + moved);
				}
				return false;
			}
			EffectVerifier verifier = EffectVerifier.forEffect(effect, true,
					WordRegistry.RIME.equals(effect), WordRegistry.GALE.equals(effect), power, false);
			if (!verifier.check(runner, target, initialPosition, completedAt)) {
				if (now - completedAt > (WordRegistry.GALE.equals(effect) ? 120 : 30)) {
					throw new IllegalStateException("blink arrival effect not observed: health=" + target.getHealth()
							+ " fire=" + target.getRemainingFireTicks()
							+ " slow=" + target.getEffect(MobEffects.SLOWNESS)
							+ " frozen=" + target.getTicksFrozen()
							+ " power=" + power
							+ " pos=" + target.position());
				}
				return false;
			}
			return true;
		}

		@Override
		public void cleanup(Runner runner) {
			runner.clearScenarioEntities();
		}

		@Override
		public int timeoutTicks() {
			return 220;
		}
	}

	private abstract static class BlinkTestStep implements Step {
		protected Vec3 casterStart;
		protected long beginTick;
		protected long completedAt = -1L;

		protected void prepare(Runner runner) {
		}

		protected final void beginBlinkCast(Runner runner, int rangeLevel, int sizeLevel) {
			runningCastersNoActive(runner);
			runner.resetCaster();
			prepare(runner);
			casterStart = runner.caster.position();
			GrimoirePage page = runner.createPage(runner.caster, Blueprint.forged(
					WordRegistry.BLINK, WordRegistry.EMBER, List.of(), rangeLevel, sizeLevel), true);
			PlayerProgress data = ProgressionService.progress(runner.caster);
			data.setAether(100);
			CastService.BeginResult result = runner.service().begin(runner.caster, page.id());
			if (!result.accepted()) {
				throw new IllegalStateException(name() + " begin rejected: " + result.reason());
			}
			beginTick = runner.level.getGameTime();
		}

		protected final boolean awaitCompletion(Runner runner, long now) {
			CastService service = runner.service();
			if (completedAt < 0L) {
				if (service.activeSession(runner.caster).isPresent()) {
					if (now - beginTick > 140) {
						throw new IllegalStateException(name() + " cast never completed");
					}
					return false;
				}
				var outcome = service.lastOutcome(runner.caster);
				if (outcome.isEmpty() || outcome.get().state() != CastState.COMPLETED
						|| outcome.get().gameTick() < beginTick) {
					throw new IllegalStateException(name() + " outcome mismatch: " + outcome);
				}
				completedAt = now;
			}
			return true;
		}
	}

	private static final class BlinkRangeTwoStep extends BlinkTestStep {
		@Override
		public String name() {
			return "blink-range-2-lands-farther-than-range-0";
		}

		@Override
		protected void prepare(Runner runner) {
			// Blink range 2 + Ember is Weight 7, which needs the Adept weight cap.
			runner.caster.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, ModItems.adeptWand());
		}

		@Override
		public void start(Runner runner) {
			beginBlinkCast(runner, 2, 0);
		}

		@Override
		public boolean tick(Runner runner, long now) {
			if (!awaitCompletion(runner, now)) {
				return false;
			}
			double expectedRange0 = VoiceSorcery.serverConfig().spells.blinkDistances[0];
			double expectedRange2 = VoiceSorcery.serverConfig().spells.blinkDistances[2];
			if (expectedRange2 <= expectedRange0) {
				throw new IllegalStateException("range 2 distance should exceed range 0: range0="
						+ expectedRange0 + " range2=" + expectedRange2);
			}
			Vec3 moved = runner.caster.position();
			if (Math.abs(moved.z - (casterStart.z + expectedRange2)) <= 1.0
					&& Math.abs(moved.y - casterStart.y) <= 1.0) {
				return true;
			}
			if (now - completedAt > 20) {
				throw new IllegalStateException("blink range 2 did not land ~" + expectedRange2
						+ " blocks ahead: start=" + casterStart + " now=" + moved);
			}
			return false;
		}
	}

	private static final class BlinkFloorAimStep extends BlinkTestStep {
		@Override
		public String name() {
			return "blink-floor-aim-lands-near-target";
		}

		@Override
		public void start(Runner runner) {
			beginBlinkCast(runner, 0, 0);
			runner.caster.setXRot(45.0f);
		}

		@Override
		public boolean tick(Runner runner, long now) {
			if (!awaitCompletion(runner, now)) {
				return false;
			}
			Vec3 moved = runner.caster.position();
			double forward = moved.z - casterStart.z;
			if (forward > 0.5 && forward < 3.0 && Math.abs(moved.y - casterStart.y) <= 0.1) {
				return true;
			}
			if (now - completedAt > 20) {
				throw new IllegalStateException("blink floor aim did not land near aimed point: start="
						+ casterStart + " now=" + moved + " forward=" + forward);
			}
			return false;
		}
	}

	private static final class BlinkAimUpLedgeStep extends BlinkTestStep {
		private final Map<BlockPos, BlockState> original = new LinkedHashMap<>();
		private final BlockPos ledge = new BlockPos(100, 152, 96);

		@Override
		public String name() {
			return "blink-aim-up-lands-on-ledge";
		}

		@Override
		protected void prepare(Runner runner) {
			original.put(ledge, runner.level.getBlockState(ledge));
			runner.level.setBlockAndUpdate(ledge, Blocks.STONE.defaultBlockState());
		}

		@Override
		public void start(Runner runner) {
			beginBlinkCast(runner, 0, 0);
			// Aim slightly upward at the front face of the raised block; Blink
			// should land on top of it instead of staying on the ground.
			runner.caster.setXRot(-12.0f);
		}

		@Override
		public boolean tick(Runner runner, long now) {
			if (!awaitCompletion(runner, now)) {
				return false;
			}
			Vec3 moved = runner.caster.position();
			if (Math.abs(moved.y - 153.0) <= 0.1
					&& Math.abs(moved.x - 100.5) <= 0.1
					&& Math.abs(moved.z - 96.5) <= 0.5) {
				return true;
			}
			if (now - completedAt > 20) {
				throw new IllegalStateException("blink aim-up did not land on raised ledge: start="
						+ casterStart + " now=" + moved);
			}
			return false;
		}

		@Override
		public void cleanup(Runner runner) {
			for (Map.Entry<BlockPos, BlockState> entry : original.entrySet()) {
				runner.level.setBlockAndUpdate(entry.getKey(), entry.getValue());
			}
			original.clear();
			runner.caster.setPos(CASTER_BASE.x, CASTER_BASE.y, CASTER_BASE.z);
			runner.clearScenarioEntities();
		}
	}

	private static final class BlinkAimDownStep extends BlinkTestStep {
		private final Map<BlockPos, BlockState> original = new LinkedHashMap<>();
		private final BlockPos platform = new BlockPos(100, 152, 92);

		@Override
		public String name() {
			return "blink-aim-down-lands-on-lower-ground";
		}

		@Override
		protected void prepare(Runner runner) {
			original.put(platform, runner.level.getBlockState(platform));
			runner.level.setBlockAndUpdate(platform, Blocks.STONE.defaultBlockState());
			runner.caster.setPos(CASTER_BASE.x, CASTER_BASE.y + 3.0, CASTER_BASE.z);
		}

		@Override
		public void start(Runner runner) {
			beginBlinkCast(runner, 0, 0);
			runner.caster.setXRot(25.0f);
		}

		@Override
		public boolean tick(Runner runner, long now) {
			if (!awaitCompletion(runner, now)) {
				return false;
			}
			Vec3 moved = runner.caster.position();
			double forward = moved.z - casterStart.z;
			if (Math.abs(moved.y - 150.0) <= 0.1 && forward > 6.0 && forward < 14.0) {
				return true;
			}
			if (now - completedAt > 20) {
				throw new IllegalStateException("blink aim-down did not land on lower ground: start="
						+ casterStart + " now=" + moved + " forward=" + forward);
			}
			return false;
		}

		@Override
		public void cleanup(Runner runner) {
			for (Map.Entry<BlockPos, BlockState> entry : original.entrySet()) {
				runner.level.setBlockAndUpdate(entry.getKey(), entry.getValue());
			}
			original.clear();
			runner.caster.setPos(CASTER_BASE.x, CASTER_BASE.y, CASTER_BASE.z);
			runner.clearScenarioEntities();
		}
	}

	private static final class BlinkLedgeStep extends BlinkTestStep {
		private final Map<BlockPos, BlockState> original = new LinkedHashMap<>();
		private final BlockPos platform = new BlockPos(100, 150, 92);

		@Override
		public String name() {
			return "blink-ledge-lands-safely-below";
		}

		@Override
		protected void prepare(Runner runner) {
			original.put(platform, runner.level.getBlockState(platform));
			runner.level.setBlockAndUpdate(platform, Blocks.STONE.defaultBlockState());
			runner.caster.setPos(CASTER_BASE.x, CASTER_BASE.y + 1.0, CASTER_BASE.z);
		}

		@Override
		public void start(Runner runner) {
			beginBlinkCast(runner, 0, 0);
		}

		@Override
		public boolean tick(Runner runner, long now) {
			if (!awaitCompletion(runner, now)) {
				return false;
			}
			double expectedRange = VoiceSorcery.serverConfig().spells.blinkDistances[0];
			Vec3 moved = runner.caster.position();
			double forward = moved.z - casterStart.z;
			if (Math.abs(moved.y - (casterStart.y - 1.0)) <= 0.1
					&& forward > 10.0 && forward <= expectedRange + 0.01) {
				return true;
			}
			if (now - completedAt > 20) {
				throw new IllegalStateException("blink ledge did not land safely below: start="
						+ casterStart + " now=" + moved + " forward=" + forward);
			}
			return false;
		}

		@Override
		public void cleanup(Runner runner) {
			for (Map.Entry<BlockPos, BlockState> entry : original.entrySet()) {
				runner.level.setBlockAndUpdate(entry.getKey(), entry.getValue());
			}
			original.clear();
			runner.caster.setPos(CASTER_BASE.x, CASTER_BASE.y, CASTER_BASE.z);
			runner.clearScenarioEntities();
		}
	}

	private static final class BlinkDistantWallStep extends BlinkTestStep {
		private final Map<BlockPos, BlockState> wallOriginal = new LinkedHashMap<>();
		private final Map<BlockPos, BlockState> wallSnapshot = new LinkedHashMap<>();
		private final BlockPos[] wall = {
				new BlockPos(100, 150, 100),
				new BlockPos(100, 151, 100),
				new BlockPos(100, 152, 100)
		};

		@Override
		public String name() {
			return "blink-wall-lands-on-caster-side";
		}

		@Override
		protected void prepare(Runner runner) {
			for (BlockPos pos : wall) {
				wallOriginal.put(pos, runner.level.getBlockState(pos));
				runner.level.setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
			}
			for (BlockPos pos : wall) {
				wallSnapshot.put(pos, runner.level.getBlockState(pos));
			}
		}

		@Override
		public void start(Runner runner) {
			beginBlinkCast(runner, 0, 0);
		}

		@Override
		public boolean tick(Runner runner, long now) {
			if (!awaitCompletion(runner, now)) {
				return false;
			}
			Vec3 moved = runner.caster.position();
			if (Math.abs(moved.z - 99.5) <= 0.25 && Math.abs(moved.y - casterStart.y) <= 0.1) {
				for (Map.Entry<BlockPos, BlockState> entry : wallSnapshot.entrySet()) {
					BlockState current = runner.level.getBlockState(entry.getKey());
					if (!current.equals(entry.getValue())) {
						throw new IllegalStateException("distant wall block at " + entry.getKey()
								+ " changed: " + current + " vs " + entry.getValue());
					}
				}
				return true;
			}
			if (now - completedAt > 20) {
				throw new IllegalStateException("blink distant wall did not land on caster side: start="
						+ casterStart + " now=" + moved);
			}
			return false;
		}

		@Override
		public void cleanup(Runner runner) {
			for (Map.Entry<BlockPos, BlockState> entry : wallOriginal.entrySet()) {
				runner.level.setBlockAndUpdate(entry.getKey(), entry.getValue());
			}
			wallOriginal.clear();
			wallSnapshot.clear();
			runner.clearScenarioEntities();
		}
	}

	private static final class BlinkWallStep implements Step {
		private final Map<BlockPos, BlockState> wallOriginal = new LinkedHashMap<>();
		private final Map<BlockPos, BlockState> wallSnapshot = new LinkedHashMap<>();
		private GrimoirePage page;
		private Vec3 startPosition;
		private long beginTick;

		@Override
		public String name() {
			return "blink-cannot-enter-wall-and-no-block-changes";
		}

		@Override
		public void start(Runner runner) {
			runningCastersNoActive(runner);
			runner.resetCaster();
			startPosition = runner.caster.position();
			BlockPos[] wall = {
					new BlockPos(100, 150, 93),
					new BlockPos(100, 151, 93),
					new BlockPos(100, 152, 93)
			};
			for (BlockPos pos : wall) {
				wallOriginal.put(pos, runner.level.getBlockState(pos));
				runner.level.setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
			}
			for (BlockPos pos : wall) {
				wallSnapshot.put(pos, runner.level.getBlockState(pos));
			}
			if (!runner.level.getBlockState(wall[0]).isSolid()) {
				throw new IllegalStateException("test wall was not placed");
			}
			page = runner.createPage(runner.caster, Blueprint.forged(
					WordRegistry.BLINK, WordRegistry.EMBER, List.of(), 0, 1), true);
			PlayerProgress data = ProgressionService.progress(runner.caster);
			data.setAether(100);
			CastService.BeginResult result = runner.service().begin(runner.caster, page.id());
			if (!result.accepted()) {
				throw new IllegalStateException("blink wall begin rejected: " + result.reason());
			}
			beginTick = runner.level.getGameTime();
		}

		@Override
		public boolean tick(Runner runner, long now) {
			CastService service = runner.service();
			if (service.activeSession(runner.caster).isPresent()) {
				if (now - beginTick > 120) {
					throw new IllegalStateException("blink wall cast never completed");
				}
				return false;
			}
			var outcome = service.lastOutcome(runner.caster);
			if (outcome.isEmpty() || outcome.get().state() != CastState.COMPLETED || outcome.get().gameTick() < beginTick) {
				throw new IllegalStateException("blink wall outcome mismatch: " + outcome);
			}
			Vec3 nowPos = runner.caster.position();
			if (nowPos.distanceToSqr(startPosition) > 1.0E-4) {
				throw new IllegalStateException("blink moved into/through wall: start=" + startPosition + " now=" + nowPos);
			}
			for (Map.Entry<BlockPos, BlockState> entry : wallSnapshot.entrySet()) {
				BlockState current = runner.level.getBlockState(entry.getKey());
				BlockState original = entry.getValue();
				if (!current.equals(original)) {
					throw new IllegalStateException("block at " + entry.getKey() + " changed: " + current + " vs " + original);
				}
			}
			return true;
		}

		@Override
		public void cleanup(Runner runner) {
			for (Map.Entry<BlockPos, BlockState> entry : wallOriginal.entrySet()) {
				runner.level.setBlockAndUpdate(entry.getKey(), entry.getValue());
			}
			wallOriginal.clear();
			wallSnapshot.clear();
			runner.clearScenarioEntities();
		}
	}

	private static final class TierAndFocusEmberStep implements Step {
		private static final Vec3 TARGET_POS = new Vec3(100.5, 150.0, 96.5);
		private static final float TARGET_HEALTH = 100.0f;
		private final double[] observedDamage = new double[3];
		private GrimoirePage basicPage;
		private GrimoirePage focusedPage;
		private Zombie target;
		private int index;
		private int phase;
		private long beginTick;
		private long impactWaitStart;
		private double expectedDamage;
		private SpellPower expectedPower;

		@Override
		public String name() {
			return "tier-and-focus-ember-flat-damage-control";
		}

		@Override
		public void start(Runner runner) {
			runningCastersNoActive(runner);
			runner.resetCaster();
			runner.caster.setXRot(0.0f);
			target = runner.spawnZombie(TARGET_POS);
			target.getAttribute(Attributes.MAX_HEALTH).setBaseValue(TARGET_HEALTH);
			target.setHealth(TARGET_HEALTH);
			basicPage = runner.createPage(runner.caster,
					Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 0, 0), true);
			focusedPage = runner.createPage(runner.caster,
					Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 0, 2)
							.withMutation(MutationRegistry.CINDER),
					true);
			beginCase(runner, 0);
		}

		private void beginCase(Runner runner, int caseIndex) {
			phase = 0;
			index = caseIndex;
			runner.caster.setPos(CASTER_BASE.x, CASTER_BASE.y, CASTER_BASE.z);
			runner.caster.setYRot(0.0f);
			runner.caster.setXRot(0.0f);
			runner.caster.setDeltaMovement(Vec3.ZERO);
			runner.caster.setHealth(20.0f);
			runner.caster.removeAllEffects();
			runner.caster.setAbsorptionAmount(0.0f);
			runner.caster.invulnerableTime = 0;
			runner.caster.hurtTime = 0;
			runner.resetTarget(target, TARGET_POS);
			target.getAttribute(Attributes.MAX_HEALTH).setBaseValue(TARGET_HEALTH);
			target.setHealth(TARGET_HEALTH);
			WandTier tier;
			GrimoirePage page;
			if (index == 1) {
				runner.caster.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, ModItems.adeptWand());
				tier = WandTier.ADEPT;
				page = basicPage;
			} else if (index == 2) {
				runner.caster.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, ModItems.apprenticeWand());
				tier = WandTier.APPRENTICE;
				page = focusedPage;
			} else {
				runner.caster.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, ModItems.apprenticeWand());
				tier = WandTier.APPRENTICE;
				page = basicPage;
			}
			ServerConfig config = VoiceSorcery.serverConfig();
			BalanceDefaults balance = config.toBalanceDefaults();
			Blueprint blueprint = page.effectiveBlueprint();
			expectedPower = SpellPower.of(blueprint, tier, balance);
			boolean cinder = MutationRegistry.CINDER.equals(blueprint.mutation());
			expectedDamage = EmberEffect.scaled(
					config.spells,
					expectedPower,
					new SpellTargeting.Scaling(1.0, 1.0),
					cinder).directDamage();
			if (index == 0 && expectedPower.focusPoints() != 0) {
				throw new IllegalStateException("basic page should have zero focus points");
			}
			if (index == 1 && expectedPower.focusPoints() != 0) {
				throw new IllegalStateException("same-page Adept cast should keep zero focus points");
			}
			if (index == 2 && expectedPower.focusPoints() != 3) {
				throw new IllegalStateException("focused mutation page should have 3 focus points, got "
						+ expectedPower.focusPoints());
			}
			PlayerProgress data = ProgressionService.progress(runner.caster);
			data.clearCooldowns();
			data.setAether(100);
			CastService.BeginResult result = runner.service().begin(runner.caster, page.id());
			if (!result.accepted()) {
				throw new IllegalStateException("tier/focus Ember begin rejected: " + result.reason());
			}
			beginTick = runner.level.getGameTime();
			impactWaitStart = -1L;
		}

		@Override
		public boolean tick(Runner runner, long now) {
			CastService service = runner.service();
			if (phase == 0) {
				if (service.activeSession(runner.caster).isPresent()) {
					if (now - beginTick > 140) {
						throw new IllegalStateException("tier/focus Ember cast never completed");
					}
					return false;
				}
				var outcome = service.lastOutcome(runner.caster);
				if (outcome.isEmpty() || outcome.get().state() != CastState.COMPLETED
						|| outcome.get().gameTick() < beginTick) {
					throw new IllegalStateException("tier/focus Ember outcome mismatch: " + outcome);
				}
				impactWaitStart = now;
				phase = 1;
				return false;
			}
			if (target.getHealth() >= TARGET_HEALTH - 2.0f) {
				if (now - impactWaitStart > 80) {
					throw new IllegalStateException("tier/focus Ember impact not observed for case " + index);
				}
				return false;
			}
			double dealt = TARGET_HEALTH - target.getHealth();
			if (Math.abs(dealt - expectedDamage) > 1.5) {
				throw new IllegalStateException("tier/focus Ember damage mismatch for case " + index
						+ ": got " + dealt + " expected " + expectedDamage
						+ " power=" + expectedPower);
			}
			if (target.getRemainingFireTicks() <= 0) {
				throw new IllegalStateException("tier/focus Ember did not ignite target");
			}
			observedDamage[index] = dealt;
			SpellPower apprenticeBasic = SpellPower.of(
					basicPage.effectiveBlueprint(), WandTier.APPRENTICE,
					VoiceSorcery.serverConfig().toBalanceDefaults());
			if (index == 1 && !(Math.abs(expectedPower.damage() - apprenticeBasic.damage()) < 1.0E-9
					&& expectedPower.control() > apprenticeBasic.control())) {
				throw new IllegalStateException("Adept same-page cast should keep flat damage and raise control");
			}
			if (index == 2 && !(Math.abs(observedDamage[2] - observedDamage[0]) <= 0.05
					&& expectedPower.control() > apprenticeBasic.control())) {
				throw new IllegalStateException("focused mutation Ember should keep flat direct damage "
						+ "while raising control: " + observedDamage[2] + " vs " + observedDamage[0]);
			}
			int next = index + 1;
			if (next >= 3) {
				return true;
			}
			beginCase(runner, next);
			return false;
		}

		@Override
		public void cleanup(Runner runner) {
			runner.clearScenarioEntities();
			if (runner.caster != null) {
				runner.caster.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, ModItems.apprenticeWand());
			}
		}

		@Override
		public int timeoutTicks() {
			return 360;
		}
	}

	private static final class PvpAndFriendlyStep implements Step {
		private net.minecraft.world.entity.animal.cow.Cow mob;

		@Override
		public String name() {
			return "pvp-scaling-mob-full-damage-friendly-fire-disabled";
		}

		@Override
		public void start(Runner runner) {
			runningCastersNoActive(runner);
			runner.resetCaster();
			runner.caster.setXRot(0.0f);
			ServerConfig config = VoiceSorcery.serverConfig();
			BalanceDefaults balance = config.toBalanceDefaults();
			Blueprint blueprint = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 1, 0);
			dev.voicesorcery.balance.SpellPower power = dev.voicesorcery.balance.SpellPower.of(
					blueprint, dev.voicesorcery.balance.WandTier.APPRENTICE, balance);
			SpellContext context = new SpellContext(
					runner.level,
					runner.caster,
					blueprint,
					balance,
					config,
					runner.caster.getEyePosition(),
					new Vec3(0.0, 0.0, 1.0),
					power
			);

			double pvpDamageScale = config.pvp.damageScale;
			double pvpControlScale = config.pvp.controlScale;
			EmberEffect.ScaledOutput mobHit = EmberEffect.scaled(
					config.spells, power, new SpellTargeting.Scaling(1.0, 1.0), false);
			EmberEffect.ScaledOutput pvpHit = EmberEffect.scaled(
					config.spells, power, new SpellTargeting.Scaling(pvpDamageScale, pvpControlScale), false);
			double emberDamage = mobHit.directDamage();
			int expectedPvpFireTicks = pvpHit.fireTicks();

			mob = new net.minecraft.world.entity.animal.cow.Cow(EntityType.COW, runner.level);
			mob.setPos(100.5, 150.0, 96.5);
			mob.setNoAi(true);
			mob.setPersistenceRequired();
			runner.level.addFreshEntity(mob);
			runner.spawnedMobs.add(mob);
			runner.resetTarget(mob, mob.position());
			if (mob.getAttribute(Attributes.MAX_HEALTH) != null) {
				mob.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100.0);
			}
			mob.setHealth(100.0f);
			float mobBefore = mob.getHealth();
			boolean mobApplied = EffectApplier.applyTo(context, mob);
			if (!mobApplied) {
				throw new IllegalStateException("Ember was not applied to mob");
			}
			assertNear("mob Ember damage", (float) (mobBefore - emberDamage), mob.getHealth(), 0.01f);
			if (mob.getRemainingFireTicks() != mobHit.fireTicks()) {
				throw new IllegalStateException("Ember fire ticks did not use control power " + power.control()
						+ ": got " + mob.getRemainingFireTicks() + " expected " + mobHit.fireTicks());
			}

			runner.opponent.setPos(100.5, 150.0, 95.0);
			runner.resetTarget(runner.opponent, runner.opponent.position());
			runner.opponent.setHealth(20.0f);
			runner.opponent.setRemainingFireTicks(0);
			runner.opponent.setTeamOverride(null);
			runner.caster.setTeamOverride(null);
			boolean pvpApplied = EffectApplier.applyTo(context, runner.opponent);
			if (!pvpApplied) {
				throw new IllegalStateException("Ember was not applied to PvP target");
			}
			float expectedPvpHealth = (float) (20.0 - pvpHit.directDamage());
			assertNear("PvP scaled Ember damage", expectedPvpHealth, runner.opponent.getHealth(), 0.01f);
			int pvpFireTicks = runner.opponent.getRemainingFireTicks();
			if (pvpFireTicks <= 0 || Math.abs(pvpFireTicks - expectedPvpFireTicks) > 1) {
				throw new IllegalStateException("PvP fire duration did not scale to ~" + expectedPvpFireTicks
						+ " ticks: " + pvpFireTicks);
			}

			// Same scoreboard team: friendly fire suppressed, no damage/control at all.
			runner.resetTarget(runner.opponent, runner.opponent.position());
			runner.caster.setTeamOverride(runner.sharedTeam);
			runner.opponent.setTeamOverride(runner.sharedTeam);
			boolean friendlyApplied = EffectApplier.applyTo(context, runner.opponent);
			runner.caster.setTeamOverride(null);
			runner.opponent.setTeamOverride(null);
			if (friendlyApplied) {
				throw new IllegalStateException("friendly fire was applied to same-team target");
			}
			assertNear("friendly target health unchanged", 20.0f, runner.opponent.getHealth(), 0.01f);
			if (runner.opponent.getRemainingFireTicks() != 0) {
				throw new IllegalStateException("friendly fire ignited same-team target");
			}

			// PvP disabled flag blocks offensive effects against players but not mobs.
			ServerConfig disabled = config.copy();
			disabled.pvp.enabled = false;
			SpellContext disabledContext = new SpellContext(
					runner.level,
					runner.caster,
					blueprint,
					balance,
					disabled,
					runner.caster.getEyePosition(),
					new Vec3(0.0, 0.0, 1.0),
					power
			);
			runner.resetTarget(runner.opponent, runner.opponent.position());
			boolean disabledApplied = EffectApplier.applyTo(disabledContext, runner.opponent);
			if (disabledApplied) {
				throw new IllegalStateException("effect applied to player while PvP disabled");
			}
			assertNear("PvP-disabled target health unchanged", 20.0f, runner.opponent.getHealth(), 0.01f);
		}

		private static void assertNear(String label, float expected, float actual, float tolerance) {
			if (Math.abs(expected - actual) > tolerance) {
				throw new IllegalStateException(label + ": expected " + expected + ", got " + actual);
			}
		}

		@Override
		public boolean tick(Runner runner, long now) {
			return true;
		}

		@Override
		public void cleanup(Runner runner) {
			runner.opponent.setTeamOverride(null);
			runner.caster.setTeamOverride(null);
			runner.clearScenarioEntities();
		}
	}

	private static final class BlockChangeCheckStep implements Step {
		@Override
		public String name() {
			return "no-block-changes-across-all-spells";
		}

		@Override
		public boolean tick(Runner runner, long now) {
			int compared = 0;
			for (Map.Entry<BlockPos, BlockState> entry : runner.spellSnapshot.entrySet()) {
				compared++;
				BlockState current = runner.level.getBlockState(entry.getKey());
				if (!current.equals(entry.getValue())) {
					throw new IllegalStateException("block changed at " + entry.getKey()
							+ ": before=" + entry.getValue() + " after=" + current);
				}
			}
			if (compared < 100) {
				throw new IllegalStateException("snapshot too small: " + compared);
			}
			return true;
		}
	}

	private static void runningCastersNoActive(Runner runner) {
		if (runner.service().activeSession(runner.caster).isPresent()) {
			runner.service().cancel(runner.caster);
		}
	}
}
