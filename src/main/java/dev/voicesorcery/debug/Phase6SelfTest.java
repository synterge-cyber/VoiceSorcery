package dev.voicesorcery.debug;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.balance.BalanceDefaults;
import dev.voicesorcery.balance.CostModel;
import dev.voicesorcery.balance.SpellPower;
import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.network.ForgeConfirmC2S;
import dev.voicesorcery.network.ForgeDraftC2S;
import dev.voicesorcery.network.ForgePreviewS2C;
import dev.voicesorcery.network.GrimoireSyncS2C;
import dev.voicesorcery.network.PageActionC2S;
import dev.voicesorcery.network.ProgressSyncS2C;
import dev.voicesorcery.network.ResearchC2S;
import dev.voicesorcery.network.TableSyncS2C;
import dev.voicesorcery.progression.GrimoirePage;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.progression.PlayerProgress;
import dev.voicesorcery.progression.ProgressionService;
import dev.voicesorcery.registry.ModAttachments;
import dev.voicesorcery.registry.ModBlocks;
import dev.voicesorcery.registry.ModItems;
import dev.voicesorcery.spell.CastService;
import dev.voicesorcery.spell.CastSource;
import dev.voicesorcery.spell.CastState;
import dev.voicesorcery.spell.CastTuning;
import dev.voicesorcery.spell.FlickProjectile;
import dev.voicesorcery.spell.SpellTargeting;
import dev.voicesorcery.spell.WardManager;
import dev.voicesorcery.spell.effects.EmberEffect;
import dev.voicesorcery.spell.effects.QuakeEffect;
import dev.voicesorcery.spell.effects.RendEffect;
import dev.voicesorcery.spell.effects.RimeEffect;
import dev.voicesorcery.spell.effects.ShockEffect;
import dev.voicesorcery.table.TableRequestHandler;
import dev.voicesorcery.table.TableSessionManager;
import dev.voicesorcery.word.WordRegistry;

import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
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
 * Dedicated-server Phase 6 selftest. Simulates the server side of both input
 * paths (voice CastBegin after a local phrase match, and keyboard CastBegin on
 * right-click channel start; CastCancel on release) and verifies the casting
 * test matrix: every starter Form x Effect combo plus Flick+Split completes in
 * both modes, costs charge once, cooldowns enforce, release/damage/lifecycle
 * events cancel or extend correctly, and no client-only class is required.
 */
public final class Phase6SelfTest {
	public static final String LOG_PREFIX = "[phase6-selftest]";
	private static final BlockPos MIN_BLOCK = new BlockPos(92, 149, 92);
	private static final BlockPos MAX_BLOCK = new BlockPos(108, 152, 128);
	private static final Vec3 CASTER_BASE = new Vec3(100.5, 150.0, 92.5);
	// Original 3-4 block sanity band at galeHorizontal 0.8, expressed per unit
	// of the configured/control-scaled horizontal impulse so defaults and the
	// old playtest config both stay bounded around the same physics.
	private static final double GALE_MIN_PER_HORIZONTAL = 3.75;
	private static final double GALE_MAX_PER_HORIZONTAL = 5.0;

	private static final String[] MODES = { "voice", "keyboard" };

	private static volatile Runner running;
	private static volatile String lastStatus = "idle";

	private Phase6SelfTest() {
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
			source.sendFailure(Component.literal("Phase6 selftest already running: " + lastStatus));
			return 0;
		}
		Runner runner = new Runner(source);
		runner.add(new SetupStep());
		runner.add(new SyncStatsStep());
		runner.add(new VoiceAdvantageStep());
		runner.add(new EffectlessBlinkStep());
		runner.add(new ScalingChecksStep());
		for (String mode : MODES) {
			for (Identifier effect : List.of(WordRegistry.EMBER, WordRegistry.GALE, WordRegistry.RIME,
					WordRegistry.SHOCK, WordRegistry.REND, WordRegistry.QUAKE)) {
				runner.add(new MatrixStep(mode, FormKind.FLICK, effect, false));
			}
			runner.add(new MatrixStep(mode, FormKind.FLICK, WordRegistry.EMBER, true));
			for (Identifier effect : List.of(WordRegistry.EMBER, WordRegistry.GALE, WordRegistry.RIME,
					WordRegistry.SHOCK, WordRegistry.REND, WordRegistry.QUAKE)) {
				runner.add(new MatrixStep(mode, FormKind.WARD, effect, false));
			}
			for (Identifier effect : List.of(WordRegistry.EMBER, WordRegistry.GALE, WordRegistry.RIME,
					WordRegistry.SHOCK, WordRegistry.REND, WordRegistry.QUAKE)) {
				runner.add(new MatrixStep(mode, FormKind.BLINK, effect, false));
			}
		}
		for (String mode : MODES) {
			runner.add(new DamageDelayStep(mode));
			runner.add(new LifecycleStep(mode, LifecycleKind.RELEASE));
			runner.add(new LifecycleStep(mode, LifecycleKind.SLOT));
			runner.add(new LifecycleStep(mode, LifecycleKind.TIER));
			runner.add(new LifecycleStep(mode, LifecycleKind.DEATH));
			runner.add(new LifecycleStep(mode, LifecycleKind.LEAVE));
			runner.add(new LifecycleStep(mode, LifecycleKind.DELETE));
		}
		runner.add(new ProtocolRejectStep("reject-concurrent-cast-attempt"));
		runner.add(new ProtocolRejectStep("reject-insufficient-aether"));
		runner.add(new ProtocolRejectStep("reject-wrong-tier-weight-cap"));
		runner.add(new ProtocolRejectStep("reject-unattuned-page"));
		runner.add(new IdleNoRequestStep());

		running = runner;
		lastStatus = "starting";
		VoiceSorcery.LOGGER.info("{} START steps={}", LOG_PREFIX, runner.steps.size());
		source.sendSuccess(() -> Component.literal("VoiceSorcery Phase 6 selftest started (" + runner.steps.size() + " steps)"), true);
		return 1;
	}

	public static int status(CommandSourceStack source) {
		source.sendSuccess(() -> Component.literal("Phase6 selftest status: " + lastStatus), false);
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
			return 240;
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
		final List<Entity> spawnedMobs = new ArrayList<>();
		final Map<BlockPos, BlockState> originalBlocks = new LinkedHashMap<>();
		long originalDayTime;
		ChunkPos ticketChunk;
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
			try {
				source.sendSuccess(() -> Component.literal("Phase6 selftest FAIL: " + failure), true);
			} catch (RuntimeException ignored) {
			}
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
			try {
				source.sendSuccess(() -> Component.literal("Phase6 selftest PASS (" + passed + " checks)"), true);
			} catch (RuntimeException ignored) {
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

		void clearScenarioEntities() {
			for (Entity entity : spawnedMobs) {
				if (entity != null && !entity.isRemoved()) {
					entity.discard();
				}
			}
			spawnedMobs.clear();
			if (level != null) {
				AABB arena = new AABB(88, 145, 88, 112, 158, 112);
				List<FlickProjectile> projectiles = level.getEntities(
						EntityTypeTest.forClass(FlickProjectile.class), arena, entity -> true);
				for (FlickProjectile projectile : projectiles) {
					projectile.discard();
				}
			}
			CastService service = VoiceSorcery.castService();
			if (service != null) {
				service.statuses().clear();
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
			caster.getInventory().setSelectedSlot(0);
			caster.setItemSlot(EquipmentSlot.MAINHAND, ModItems.apprenticeWand());
			caster.setAttached(ModAttachments.PLAYER_PROGRESS, new PlayerProgress());
			PlayerProgress data = ProgressionService.progress(caster);
			data.setAether(100);
			data.clearCooldowns();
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
			return "arena-setup";
		}

		@Override
		public void start(Runner runner) {
			ServerLevel level = runner.source.getServer().overworld();
			runner.level = level;
			runner.ticketChunk = new ChunkPos(6, 5);
			level.getChunkSource().addTicketWithRadius(TicketType.PLAYER_LOADING, runner.ticketChunk, 5);
			level.getChunkSource().addTicketWithRadius(TicketType.PLAYER_SIMULATION, runner.ticketChunk, 5);
			CastService service = runner.service();
			if (service == null) {
				throw new IllegalStateException("CastService not initialized");
			}
			service.reset();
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
					UUID.fromString("00000000-0000-4000-8000-0000000006c1"), "[VS P6 Caster]");
			runner.caster.setGameMode(GameType.SURVIVAL);
			runner.resetCaster();
		}

		@Override
		public boolean tick(Runner runner, long now) {
			return true;
		}
	}

	private static final class SyncStatsStep implements Step {
		@Override
		public String name() {
			return "sync-progress-grimoire-stats-for-hud-radial";
		}

		@Override
		public void start(Runner runner) {
			runner.resetCaster();
			GrimoirePage cantrip = runner.createPage(runner.caster, Blueprint.cantrip(), true);
			Blueprint fireDart = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 1, 0);
			GrimoirePage page = runner.createPage(runner.caster, fireDart, true);
			PlayerProgress data = ProgressionService.progress(runner.caster);
			data.setAether(100);
			ProgressSyncS2C progress = ProgressionService.buildProgressSync(runner.caster, data);
			GrimoireSyncS2C grimoire = ProgressionService.buildGrimoireSync(runner.caster, data);
			if (!progress.cantripEnrolled() || !progress.firstAttunementComplete()) {
				throw new IllegalStateException("cantrip flags missing from progress sync");
			}
			ServerConfig serverConfig = VoiceSorcery.serverConfig();
			BalanceDefaults balance = serverConfig.toBalanceDefaults();
			CostModel.Preview cantripPreview = new CostModel(balance).preview(cantrip.effectiveBlueprint());
			CostModel.Preview cantripVoice = CastTuning.effective(cantripPreview, CastSource.VOICE,
					serverConfig.voice.bonusEnabled, serverConfig.voice.channelMultiplier,
					serverConfig.voice.cooldownMultiplier);
			if (progress.cantripWeight() != cantripPreview.weight()
					|| progress.cantripAetherCost() != cantripPreview.aetherCost()
					|| progress.cantripChannelTicks() != cantripPreview.channelTicks()
					|| progress.cantripCooldownTicks() != cantripPreview.cooldownTicks()
					|| progress.cantripVoiceChannelTicks() != cantripVoice.channelTicks()
					|| progress.cantripVoiceCooldownTicks() != cantripVoice.cooldownTicks()) {
				throw new IllegalStateException("cantrip stats in progress sync mismatch");
			}
			int expectedCantripChannel = balance.channelBaseTicks() + balance.channelTicksPerWeight();
			int expectedCantripCooldown = balance.formCooldownBaseTicks(WordRegistry.FLICK)
					+ balance.cooldownTicksPerWeight();
			if (cantripPreview.weight() != 1 || cantripPreview.aetherCost() != 0
					|| cantripPreview.channelTicks() != expectedCantripChannel
					|| cantripPreview.cooldownTicks() != expectedCantripCooldown) {
				throw new IllegalStateException("unexpected canonical cantrip stats " + cantripPreview);
			}
			CostModel.Preview pagePreview = new CostModel(balance).preview(page.effectiveBlueprint());
			CostModel.Preview pageVoice = CastTuning.effective(pagePreview, CastSource.VOICE,
					serverConfig.voice.bonusEnabled, serverConfig.voice.channelMultiplier,
					serverConfig.voice.cooldownMultiplier);
			GrimoireSyncS2C.PageView view = grimoire.pages().stream()
					.filter(candidate -> candidate.id().equals(page.id())).findFirst().orElse(null);
			if (view == null) {
				throw new IllegalStateException("page view missing from grimoire sync");
			}
			if (view.weight() != pagePreview.weight()
					|| view.castAetherCost() != pagePreview.aetherCost()
					|| view.channelTicks() != pagePreview.channelTicks()
					|| view.cooldownTicks() != pagePreview.cooldownTicks()
					|| view.voiceChannelTicks() != pageVoice.channelTicks()
					|| view.voiceCooldownTicks() != pageVoice.cooldownTicks()) {
				throw new IllegalStateException("page stats in grimoire sync mismatch");
			}
			if (!view.attuned() || !view.activeAttuned()) {
				throw new IllegalStateException("attuned page flags missing from grimoire sync");
			}
			TableSyncS2C tableSync = TableRequestHandler.buildSync(runner.caster, data,
					TableSyncS2C.ActionResult.none());
			TableSyncS2C.PageView tablePage = tableSync.pages().stream()
					.filter(candidate -> candidate.id().equals(page.id())).findFirst().orElse(null);
			if (tablePage == null
					|| tablePage.voiceChannelTicks() != pageVoice.channelTicks()
					|| tablePage.voiceCooldownTicks() != pageVoice.cooldownTicks()) {
				throw new IllegalStateException("voice page stats missing from table sync");
			}
		}

		@Override
		public boolean tick(Runner runner, long now) {
			return true;
		}
	}

	private static final class VoiceAdvantageStep implements Step {
		private GrimoirePage page;
		private CostModel.Preview basePreview;
		private CostModel.Preview expectedVoice;
		private long keyboardStartTick;
		private int phase;
		private long voiceStartTick;

		@Override
		public String name() {
			return "voice-source-shorter-channel-and-cooldown";
		}

		@Override
		public void start(Runner runner) {
			runner.resetCaster();
			page = runner.createPage(runner.caster,
					Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 1, 0), true);
			PlayerProgress data = ProgressionService.progress(runner.caster);
			data.setAether(100);
			ServerConfig config = VoiceSorcery.serverConfig();
			BalanceDefaults balance = config.toBalanceDefaults();
			basePreview = new CostModel(balance).preview(page.effectiveBlueprint());
			expectedVoice = CastTuning.effective(basePreview, CastSource.VOICE,
					config.voice.bonusEnabled, config.voice.channelMultiplier, config.voice.cooldownMultiplier);
			if (!config.voice.bonusEnabled
					|| expectedVoice.channelTicks() >= basePreview.channelTicks()
					|| expectedVoice.cooldownTicks() >= basePreview.cooldownTicks()
					|| expectedVoice.weight() != basePreview.weight()
					|| expectedVoice.aetherCost() != basePreview.aetherCost()) {
				throw new IllegalStateException("voice tuning defaults do not shorten cast stats: base="
						+ basePreview + " voice=" + expectedVoice);
			}
			CastService.BeginResult keyboard = runner.service().begin(runner.caster, page.id());
			if (!keyboard.accepted() || keyboard.session() == null
					|| keyboard.session().source() != CastSource.KEYBOARD
					|| !keyboard.session().preview().equals(basePreview)) {
				throw new IllegalStateException("keyboard begin changed base preview: "
						+ (keyboard.session() == null ? keyboard.reason() : keyboard.session().preview()));
			}
			keyboardStartTick = keyboard.session().startGameTick();
			if (keyboard.session().endGameTick() != keyboardStartTick + basePreview.channelTicks()) {
				throw new IllegalStateException("keyboard end tick mismatch");
			}
			phase = 0;
		}

		@Override
		public boolean tick(Runner runner, long now) {
			CastService service = runner.service();
			PlayerProgress data = ProgressionService.progress(runner.caster);
			if (phase == 0) {
				if (service.activeSession(runner.caster).isPresent()) {
					if (now - keyboardStartTick > 140) {
						throw new IllegalStateException("keyboard baseline cast never completed");
					}
					return false;
				}
				var keyboardOutcome = service.lastOutcome(runner.caster);
				if (keyboardOutcome.isEmpty() || keyboardOutcome.get().state() != CastState.COMPLETED
						|| keyboardOutcome.get().channelTicks() != basePreview.channelTicks()
						|| keyboardOutcome.get().cooldownTicks() != basePreview.cooldownTicks()) {
					throw new IllegalStateException("keyboard baseline outcome changed: " + keyboardOutcome);
				}
				if (data.aether() != 100 - basePreview.aetherCost()) {
					throw new IllegalStateException("keyboard Aether charge mismatch: " + data.aether());
				}
				long keyboardCooldownDuration = data.cooldownEnd(page.id()) - keyboardOutcome.get().gameTick();
				if (keyboardCooldownDuration != basePreview.cooldownTicks()) {
					throw new IllegalStateException("keyboard stored cooldown mismatch: " + keyboardCooldownDuration);
				}
				data.clearCooldown(page.id());
				data.setAether(100);
				CastService.BeginResult voice = service.begin(runner.caster, page.id(), CastSource.VOICE);
				if (!voice.accepted() || voice.session() == null
						|| voice.session().source() != CastSource.VOICE
						|| !voice.session().preview().equals(expectedVoice)) {
					throw new IllegalStateException("voice begin rejected or wrong preview: "
							+ (voice.session() == null ? voice.reason() : voice.session().preview()));
				}
				voiceStartTick = voice.session().startGameTick();
				if (voice.session().endGameTick() != voiceStartTick + expectedVoice.channelTicks()
						|| voice.session().endGameTick() - voiceStartTick >= basePreview.channelTicks()) {
					throw new IllegalStateException("voice end tick not shorter: voice="
							+ (voice.session().endGameTick() - voiceStartTick)
							+ " base=" + basePreview.channelTicks());
				}
				phase = 1;
				return false;
			}
			if (service.activeSession(runner.caster).isPresent()) {
				if (now - voiceStartTick > 140) {
					throw new IllegalStateException("voice cast never completed");
				}
				return false;
			}
			var voiceOutcome = service.lastOutcome(runner.caster);
			if (voiceOutcome.isEmpty() || voiceOutcome.get().state() != CastState.COMPLETED
					|| voiceOutcome.get().channelTicks() != expectedVoice.channelTicks()
					|| voiceOutcome.get().cooldownTicks() != expectedVoice.cooldownTicks()
					|| voiceOutcome.get().aetherCost() != basePreview.aetherCost()) {
				throw new IllegalStateException("voice outcome mismatch: " + voiceOutcome);
			}
			if (data.aether() != 100 - basePreview.aetherCost()) {
				throw new IllegalStateException("voice Aether charge mismatch: " + data.aether());
			}
			long voiceCooldownDuration = data.cooldownEnd(page.id()) - voiceOutcome.get().gameTick();
			if (voiceCooldownDuration != expectedVoice.cooldownTicks()
					|| voiceCooldownDuration >= basePreview.cooldownTicks()) {
				throw new IllegalStateException("voice stored cooldown not shorter: " + voiceCooldownDuration
						+ " base=" + basePreview.cooldownTicks());
			}
			return true;
		}
	}

	private static final class EffectlessBlinkStep implements Step {
		// Off the caster's forward ray so the table does not block the Blink raycast.
		private static final BlockPos TABLE_POS = new BlockPos(102, 150, 92);
		private GrimoirePage page;
		private Zombie bystander;
		private Vec3 bystanderStart;
		private Vec3 casterStart;
		private long beginTick;
		private long completedAt = -1L;
		private int aetherBeforeCast;
		private int expectedCost;
		private int expectedCooldown;
		private int expectedVoiceChannel;
		private int expectedVoiceCooldown;

		@Override
		public String name() {
			return "effectless-blink-forge-and-cast";
		}

		@Override
		public void start(Runner runner) {
			runner.clearScenarioEntities();
			runner.resetCaster();
			runner.level.setBlockAndUpdate(TABLE_POS, ModBlocks.ARCANE_TABLE.defaultBlockState());
			TableSyncS2C opened = TableRequestHandler.open(runner.caster, TABLE_POS);
			PlayerProgress data = ProgressionService.progress(runner.caster);
			if (opened == null || !opened.result().success() || !data.firstAttunementComplete()) {
				throw new IllegalStateException("table open/attunement failed for effectless Blink test");
			}

			runner.caster.getInventory().add(new ItemStack(Items.ENDER_PEARL, 1));
			runner.caster.getInventory().add(new ItemStack(Items.PHANTOM_MEMBRANE, 1));
			TableSyncS2C learned = TableRequestHandler.handleResearch(runner.caster,
					new ResearchC2S(WordRegistry.BLINK.toString()));
			if (!learned.result().success() || !data.knowsWord(WordRegistry.BLINK)) {
				throw new IllegalStateException("Blink research through handler failed: " + learned.result().reason());
			}

			runner.caster.getInventory().add(new ItemStack(Items.PAPER, 2));
			Blueprint draft = Blueprint.forged(WordRegistry.BLINK, null, List.of(), 0, 0);
			SpellPower expectedPower = SpellPower.of(
					draft, WandTier.APPRENTICE, VoiceSorcery.serverConfig().toBalanceDefaults());
			ForgePreviewS2C preview = TableRequestHandler.handleForgeDraft(runner.caster,
					new ForgeDraftC2S(1, draft, "Quiet Blink"));
			if (!preview.previewAvailable() || !preview.canInscribe() || preview.weight() != 3
					|| !preview.effectSummary().contains("no Effect on arrival")
					|| preview.voiceChannelTicks() >= preview.channelTicks()
					|| preview.voiceCooldownTicks() >= preview.cooldownTicks()
					|| !WandTier.APPRENTICE.id().equals(preview.powerTier())
					|| preview.damageMultiplier() != expectedPower.damage()
					|| preview.controlMultiplier() != expectedPower.control()
					|| preview.focusPoints() != expectedPower.focusPoints()
					|| preview.errors().stream().anyMatch(error -> "missing_effect".equals(error.code()))) {
				throw new IllegalStateException("effectless Blink preview rejected or missing effect error: "
						+ preview.errors() + " weight=" + preview.weight()
						+ " voice=" + preview.voiceChannelTicks() + "/" + preview.voiceCooldownTicks());
			}
			expectedVoiceChannel = preview.voiceChannelTicks();
			expectedVoiceCooldown = preview.voiceCooldownTicks();
			TableSyncS2C forged = TableRequestHandler.handleForgeConfirm(runner.caster,
					new ForgeConfirmC2S(ForgeConfirmC2S.Mode.FORGE, draft, "", "Quiet Blink"));
			if (!forged.result().success()) {
				throw new IllegalStateException("effectless Blink forge failed: " + forged.result().reason());
			}
			page = data.pages().values().stream()
					.filter(candidate -> "Quiet Blink".equals(candidate.displayName()))
					.findFirst().orElse(null);
			if (page == null || page.blueprint().effect() != null || !page.trials().isEmpty()) {
				throw new IllegalStateException("effectless Blink page missing/effect present/trials assigned");
			}
			TableSyncS2C.PageView pageView = forged.pages().stream()
					.filter(view -> view.id().equals(page.id())).findFirst().orElse(null);
			if (pageView == null || pageView.weight() != 3 || !pageView.mutationOptions().isEmpty()
					|| !pageView.effectSummary().contains("no Effect on arrival")
					|| pageView.voiceChannelTicks() != expectedVoiceChannel
					|| pageView.voiceCooldownTicks() != expectedVoiceCooldown) {
				throw new IllegalStateException("effectless Blink sync view mismatch: " + pageView);
			}
			TableSyncS2C mutationAttempt = TableRequestHandler.handlePageAction(runner.caster,
					new PageActionC2S(PageActionC2S.Action.CHOOSE_MUTATION, page.id(), "", "",
							MutationRegistry.CINDER.toString(), false));
			if (mutationAttempt.result().success()
					|| !("trials_incomplete".equals(mutationAttempt.result().reason())
							|| "invalid_mutation".equals(mutationAttempt.result().reason()))) {
				throw new IllegalStateException("effectless Blink mutation attempt should be rejected: "
						+ mutationAttempt.result().reason());
			}

			TableSyncS2C attuned = TableRequestHandler.handlePageAction(runner.caster,
					new PageActionC2S(PageActionC2S.Action.ATTUNE, page.id(), "", "", "", false));
			if (!attuned.result().success()) {
				throw new IllegalStateException("effectless Blink attune failed: " + attuned.result().reason());
			}

			double blinkDistance = VoiceSorcery.serverConfig().spells.blinkDistances[0];
			casterStart = runner.caster.position();
			bystander = runner.spawnZombie(new Vec3(100.5, 150.0, casterStart.z + blinkDistance - 1.0));
			bystanderStart = bystander.position();
			aetherBeforeCast = data.aether();
			CastService.BeginResult result = runner.service().begin(runner.caster, page.id());
			if (!result.accepted()) {
				throw new IllegalStateException("effectless Blink begin rejected: " + result.reason());
			}
			expectedCost = result.session().preview().aetherCost();
			expectedCooldown = result.session().preview().cooldownTicks();
			beginTick = runner.level.getGameTime();
		}

		@Override
		public boolean tick(Runner runner, long now) {
			CastService service = runner.service();
			PlayerProgress data = ProgressionService.progress(runner.caster);
			if (completedAt < 0L) {
				if (service.activeSession(runner.caster).isPresent()) {
					if (now - beginTick > 140) {
						throw new IllegalStateException("effectless Blink cast never completed");
					}
					return false;
				}
				var outcome = service.lastOutcome(runner.caster);
				if (outcome.isEmpty() || outcome.get().state() != CastState.COMPLETED
						|| outcome.get().gameTick() < beginTick) {
					throw new IllegalStateException("effectless Blink outcome mismatch: " + outcome);
				}
				completedAt = now;
				if (data.aether() != aetherBeforeCast - expectedCost) {
					throw new IllegalStateException("effectless Blink charged wrong Aether: " + data.aether()
							+ " expected " + (aetherBeforeCast - expectedCost));
				}
				if (data.cooldownEnd(page.id()) != outcome.get().gameTick() + expectedCooldown) {
					throw new IllegalStateException("effectless Blink cooldown mismatch");
				}
				return false;
			}

			if (now - completedAt < 5) {
				return false;
			}
			double expectedBlinkDistance = VoiceSorcery.serverConfig().spells.blinkDistances[0];
			Vec3 moved = runner.caster.position();
			if (Math.abs(moved.z - (casterStart.z + expectedBlinkDistance)) > 1.0
					|| Math.abs(moved.y - casterStart.y) > 1.0) {
				throw new IllegalStateException("effectless Blink did not teleport ~" + expectedBlinkDistance
						+ " blocks ahead: start=" + casterStart + " now=" + moved);
			}
			if (service.activeSession(runner.caster).isPresent()) {
				throw new IllegalStateException("effectless Blink left an active session");
			}
			if (bystander.getHealth() < 20.0f || bystander.getRemainingFireTicks() != 0
					|| bystander.getEffect(MobEffects.SLOWNESS) != null
					|| bystander.getTicksFrozen() != 0
					|| bystander.position().distanceToSqr(bystanderStart) > 0.01) {
				throw new IllegalStateException("effectless Blink affected nearby entity: health="
						+ bystander.getHealth() + " fire=" + bystander.getRemainingFireTicks()
						+ " slow=" + bystander.getEffect(MobEffects.SLOWNESS)
						+ " frozen=" + bystander.getTicksFrozen()
						+ " pos=" + bystander.position());
			}
			TableSyncS2C sync = TableRequestHandler.buildSync(runner.caster, data, TableSyncS2C.ActionResult.none());
			TableSyncS2C.PageView view = sync.pages().stream()
					.filter(candidate -> candidate.id().equals(page.id())).findFirst().orElse(null);
			if (view == null || view.weight() != 3 || !view.mutationOptions().isEmpty()
					|| !view.effectSummary().contains("no Effect on arrival")) {
				throw new IllegalStateException("effectless Blink post-cast sync mismatch");
			}
			return true;
		}

		@Override
		public void cleanup(Runner runner) {
			runner.level.setBlockAndUpdate(TABLE_POS, Blocks.AIR.defaultBlockState());
			TableSessionManager.clear(runner.caster);
			runner.clearScenarioEntities();
		}
	}

	/**
	 * Explicit tier/focus checks: flat Ember direct damage with higher
	 * Adept/focus burn control on the same focused page, bounded stronger
	 * Adept/focus Gale displacement, longer Adept/focus Rime slow, and scaled
	 * Ward absorption.
	 */
	private static final class ScalingChecksStep implements Step {
		private static final Vec3 TARGET_POS = new Vec3(100.5, 150.0, 96.5);
		private static final float EMBER_TARGET_HEALTH = 100.0f;
		// Higher-tier/focus Gale spends more time airborne and travels farther
		// than the base band, but must stay inside a finite documented bound.
		private static final double GALE_FOCUS_MAX_DISPLACEMENT = 24.0;
		private final double[] emberDamage = new double[2];
		private Zombie target;
		private GrimoirePage retainedPage;
		private SpellPower power;
		private int index;
		private int phase;
		private long beginTick;
		private long phaseStart;
		private double expectedDamage;
		private double basicEmberControl;
		private int basicEmberFireTicks;
		private double basicRimeDuration;

		@Override
		public String name() {
			return "tier-focus-flat-damage-control-duration-absorption-gale-scaling";
		}

		@Override
		public void start(Runner runner) {
			runner.resetCaster();
			beginCase(runner, 0);
		}

		private void beginCase(Runner runner, int caseIndex) {
			index = caseIndex;
			phase = 0;
			phaseStart = -1L;
			runner.clearScenarioEntities();
			target = runner.spawnZombie(TARGET_POS);
			if (index == 1) {
				// Same page as case 0, now cast with the Adept's Wand.
				runner.caster.setPos(CASTER_BASE.x, CASTER_BASE.y, CASTER_BASE.z);
				runner.caster.setYRot(0.0f);
				runner.caster.setXRot(0.0f);
				runner.caster.setDeltaMovement(Vec3.ZERO);
				runner.caster.setHealth(20.0f);
				runner.caster.removeAllEffects();
				runner.caster.setAbsorptionAmount(0.0f);
				runner.caster.invulnerableTime = 0;
				runner.caster.hurtTime = 0;
				runner.caster.setItemSlot(EquipmentSlot.MAINHAND, ModItems.adeptWand());
			} else {
				runner.resetCaster();
			}
			runner.resetTarget(target, TARGET_POS);
			Blueprint blueprint;
			switch (index) {
				case 0 -> {
					runner.caster.setItemSlot(EquipmentSlot.MAINHAND, ModItems.apprenticeWand());
					blueprint = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 0, 2)
							.withMutation(MutationRegistry.CINDER);
				}
				case 1 -> blueprint = retainedPage.effectiveBlueprint();
				case 2 -> {
					runner.caster.setItemSlot(EquipmentSlot.MAINHAND, ModItems.adeptWand());
					blueprint = Blueprint.forged(WordRegistry.FLICK, WordRegistry.GALE, List.of(), 0, 2);
				}
				case 3 -> {
					runner.caster.setItemSlot(EquipmentSlot.MAINHAND, ModItems.apprenticeWand());
					blueprint = Blueprint.forged(WordRegistry.FLICK, WordRegistry.RIME, List.of(), 0, 0);
				}
				case 4 -> {
					runner.caster.setItemSlot(EquipmentSlot.MAINHAND, ModItems.adeptWand());
					blueprint = Blueprint.forged(WordRegistry.FLICK, WordRegistry.RIME, List.of(), 0, 2)
							.withMutation(MutationRegistry.DEEP_CHILL);
				}
				default -> {
					runner.caster.setItemSlot(EquipmentSlot.MAINHAND, ModItems.adeptWand());
					blueprint = Blueprint.forged(WordRegistry.WARD, WordRegistry.EMBER, List.of(), 0, 2)
							.withMutation(MutationRegistry.CINDER);
				}
			}
			GrimoirePage page;
			if (index == 1) {
				page = retainedPage;
			} else {
				page = runner.createPage(runner.caster, blueprint, true);
				if (index == 0) {
					retainedPage = page;
				}
			}
			runner.resetTarget(target, TARGET_POS);
			if (index <= 1) {
				target.getAttribute(Attributes.MAX_HEALTH).setBaseValue(EMBER_TARGET_HEALTH);
				target.setHealth(EMBER_TARGET_HEALTH);
			}
			PlayerProgress data = ProgressionService.progress(runner.caster);
			data.clearCooldowns();
			data.setAether(100);
			ServerConfig config = VoiceSorcery.serverConfig();
			BalanceDefaults balance = config.toBalanceDefaults();
			WandTier tier = ModItems.tierOf(runner.caster.getMainHandItem()).orElse(WandTier.APPRENTICE);
			power = SpellPower.of(page.effectiveBlueprint(), tier, balance);
			SpellTargeting.Scaling pve = new SpellTargeting.Scaling(1.0, 1.0);
			switch (index) {
				case 0, 1 -> {
					if (power.focusPoints() != 3) {
						throw new IllegalStateException("focused Ember page should have 3 focus points: " + power);
					}
					expectedDamage = EmberEffect.scaled(config.spells, power, pve, true).directDamage();
				}
				case 2 -> {
					if (power.focusPoints() != 2) {
						throw new IllegalStateException("focused Gale page should have 2 focus points: " + power);
					}
				}
				case 3, 4 -> expectedDamage = RimeEffect.scaled(config.spells, power, pve, index == 4, false).damage();
				default -> expectedDamage = 0.0;
			}
			CastService.BeginResult result = runner.service().begin(runner.caster, page.id());
			if (!result.accepted()) {
				throw new IllegalStateException("scaling check " + index + " begin rejected: " + result.reason());
			}
			beginTick = runner.level.getGameTime();
		}

		@Override
		public boolean tick(Runner runner, long now) {
			CastService service = runner.service();
			ServerConfig config = VoiceSorcery.serverConfig();
			SpellTargeting.Scaling pve = new SpellTargeting.Scaling(1.0, 1.0);
			if (phase == 0) {
				if (service.activeSession(runner.caster).isPresent()) {
					if (now - beginTick > 150) {
						throw new IllegalStateException("scaling check " + index + " cast never completed");
					}
					return false;
				}
				var outcome = service.lastOutcome(runner.caster);
				if (outcome.isEmpty() || outcome.get().state() != CastState.COMPLETED
						|| outcome.get().gameTick() < beginTick) {
					throw new IllegalStateException("scaling check " + index + " outcome mismatch: " + outcome);
				}
				phase = 1;
				phaseStart = now;
				return false;
			}
			boolean finished = false;
			switch (index) {
				case 0, 1 -> {
					if (target.getHealth() >= EMBER_TARGET_HEALTH - 0.5f) {
						if (now - phaseStart > 80) {
							throw new IllegalStateException("Ember scaling impact not observed for case " + index);
						}
						return false;
					}
					double dealt = EMBER_TARGET_HEALTH - target.getHealth();
					if (Math.abs(dealt - expectedDamage) > 1.5) {
						throw new IllegalStateException("Ember scaling damage mismatch for case " + index
								+ ": got " + dealt + " expected " + expectedDamage + " power=" + power);
					}
					int expectedFire = EmberEffect.scaled(config.spells, power, pve, true).fireTicks();
					int remaining = target.getRemainingFireTicks();
					if (remaining <= 0 || remaining > expectedFire || remaining < expectedFire - 5) {
						throw new IllegalStateException("Ember scaling fire ticks mismatch for case " + index
								+ ": got " + remaining + " expected ~" + expectedFire);
					}
					emberDamage[index] = dealt;
					if (index == 0) {
						basicEmberControl = power.control();
						basicEmberFireTicks = expectedFire;
					} else if (Math.abs(emberDamage[1] - emberDamage[0]) > 0.05
							|| !(power.control() > basicEmberControl)
							|| !(expectedFire > basicEmberFireTicks)) {
						throw new IllegalStateException("Adept focused Ember should keep flat direct damage "
								+ "while raising control/burn: damage " + emberDamage[1] + " vs " + emberDamage[0]
								+ ", control " + power.control() + " vs " + basicEmberControl
								+ ", fire " + expectedFire + " vs " + basicEmberFireTicks);
					}
					finished = true;
				}
				case 2 -> {
					if (target.getHealth() < 20.0f) {
						throw new IllegalStateException("Gale scaled target took damage");
					}
					Vec3 delta = target.position().subtract(TARGET_POS);
					double horizontal = Math.sqrt(delta.x * delta.x + delta.z * delta.z);
					Vec3 motion = target.getDeltaMovement();
					double speedSq = motion.x * motion.x + motion.z * motion.z;
					if (horizontal < 0.05 || !target.onGround() || speedSq > 0.0025) {
						if (now - phaseStart > 120) {
							throw new IllegalStateException("Adept/focus Gale displacement not observed");
						}
						return false;
					}
					SpellPower apprenticeBasic = SpellPower.of(
							Blueprint.forged(WordRegistry.FLICK, WordRegistry.GALE),
							WandTier.APPRENTICE,
							config.toBalanceDefaults());
					double apprenticeMax = config.spells.galeHorizontal * apprenticeBasic.control()
							* GALE_MAX_PER_HORIZONTAL;
					double minDisplacement = galeMinDisplacement(config, power);
					if (horizontal <= apprenticeMax) {
						throw new IllegalStateException("Adept/focus Gale " + horizontal
								+ " did not exceed Apprentice basic max " + apprenticeMax
								+ " (power control " + power.control() + ")");
					}
					if (horizontal < minDisplacement || horizontal > GALE_FOCUS_MAX_DISPLACEMENT) {
						throw new IllegalStateException("Adept/focus Gale " + horizontal
								+ " outside bounded " + minDisplacement + "-" + GALE_FOCUS_MAX_DISPLACEMENT
								+ " (power control " + power.control() + ")");
					}
					finished = true;
				}
				case 3, 4 -> {
					float maxHealth = 20.0f - (float) expectedDamage + 0.05f;
					MobEffectInstance slow = target.getEffect(MobEffects.SLOWNESS);
					if (slow == null || target.getHealth() > maxHealth || target.getHealth() >= 20.0f) {
						if (now - phaseStart > 60) {
							throw new IllegalStateException("Rime scaling effect not observed for case " + index);
						}
						return false;
					}
					RimeEffect.Scaled scaled = RimeEffect.scaled(
							config.spells, power, pve, index == 4, false);
					int duration = slow.getDuration();
					if (duration > scaled.slowTicks() || duration < scaled.slowTicks() - 5) {
						throw new IllegalStateException("Rime scaling slow mismatch for case " + index
								+ ": got " + duration + " expected ~" + scaled.slowTicks());
					}
					if (index == 3) {
						basicRimeDuration = duration;
					} else if (duration <= basicRimeDuration) {
						throw new IllegalStateException("Adept/focus Rime slow " + duration
								+ " did not exceed Apprentice basic " + basicRimeDuration);
					}
					finished = true;
				}
				default -> {
					MobEffectInstance absorption = runner.caster.getEffect(MobEffects.ABSORPTION);
					if (absorption == null) {
						if (now - phaseStart > 20) {
							throw new IllegalStateException("scaled Ward did not grant absorption effect");
						}
						return false;
					}
					double expectedAbsorption = WardManager.scaledAbsorption(
							config.spells.wardAbsorptionHp, power.control());
					int expectedDuration = WardManager.scaledDurationTicks(
							config.spells.wardDurationTicks, power.control());
					if (Math.abs(runner.caster.getAbsorptionAmount() - expectedAbsorption) > 0.01
							|| absorption.getDuration() > expectedDuration
							|| absorption.getDuration() < expectedDuration - 3) {
						throw new IllegalStateException("scaled Ward absorption/duration mismatch: absorption="
								+ runner.caster.getAbsorptionAmount() + " expected=" + expectedAbsorption
								+ " duration=" + absorption.getDuration() + " expected=" + expectedDuration);
					}
					if (expectedAbsorption <= config.spells.wardAbsorptionHp) {
						throw new IllegalStateException("focused Ward absorption did not scale above base: "
								+ expectedAbsorption);
					}
					runner.service().wards().endWard(runner.caster);
					finished = true;
				}
			}
			if (!finished) {
				return false;
			}
			if (index >= 5) {
				return true;
			}
			beginCase(runner, index + 1);
			return false;
		}

		@Override
		public void cleanup(Runner runner) {
			if (runner.caster != null) {
				runner.service().wards().endWard(runner.caster);
				runner.caster.setItemSlot(EquipmentSlot.MAINHAND, ModItems.apprenticeWand());
			}
			runner.clearScenarioEntities();
		}

		@Override
		public int timeoutTicks() {
			return 520;
		}
	}

	private enum FormKind {
		FLICK,
		WARD,
		BLINK
	}

	private static final class MatrixStep implements Step {
		private final String mode;
		private final FormKind form;
		private final Identifier effect;
		private final boolean split;
		private GrimoirePage page;
		private SpellPower power;
		private Zombie target;
		private Vec3 initialPosition;
		private Vec3 casterStart;
		private long beginTick;
		private long completedAt = -1L;
		private long effectSatisfiedAt = -1L;
		private boolean triggered;
		private int expectedCost;
		private int expectedCooldown;
		private long splitChildrenBefore;

		MatrixStep(String mode, FormKind form, Identifier effect, boolean split) {
			this.mode = mode;
			this.form = form;
			this.effect = effect;
			this.split = split;
		}

		@Override
		public String name() {
			String formName = form == FormKind.FLICK ? "flick" : form == FormKind.WARD ? "ward" : "blink";
			return mode + "-" + formName + "-" + effect.getPath() + (split ? "-split" : "");
		}

		@Override
		public void start(Runner runner) {
			if (runner.service().activeSessionCount() != 0) {
				throw new IllegalStateException("previous cast left an active session");
			}
			runner.clearScenarioEntities();
			runner.resetCaster();
			if (form == FormKind.BLINK && (WordRegistry.SHOCK.equals(effect)
					|| WordRegistry.QUAKE.equals(effect))) {
				// Blink 3 + Shock/Quake 3 + size 1 = 7 Weight, which needs the Adept cap.
				runner.caster.setItemSlot(EquipmentSlot.MAINHAND, ModItems.adeptWand());
			}
			casterStart = runner.caster.position();
			if (form == FormKind.FLICK) {
				target = runner.spawnZombie(new Vec3(100.5, 150.0, 96.5));
			} else if (form == FormKind.WARD) {
				target = runner.spawnZombie(new Vec3(100.5, 150.0, 95.0));
			} else {
				double blinkDistance = VoiceSorcery.serverConfig().spells.blinkDistances[0];
				target = runner.spawnZombie(new Vec3(100.5, 150.0, casterStart.z + blinkDistance - 1.0));
			}
			initialPosition = target.position();
			Blueprint blueprint = switch (form) {
				case FLICK -> Blueprint.forged(WordRegistry.FLICK, effect,
						split ? List.of(WordRegistry.SPLIT) : List.of(), 1, 0);
				case WARD -> Blueprint.forged(WordRegistry.WARD, effect, List.of(), 0, 0);
				case BLINK -> Blueprint.forged(WordRegistry.BLINK, effect, List.of(), 0, 1);
			};
			page = runner.createPage(runner.caster, blueprint, true);
			power = runner.powerFor(runner.caster, page.effectiveBlueprint());
			PlayerProgress data = ProgressionService.progress(runner.caster);
			data.setAether(100);
			splitChildrenBefore = runner.service().stats().splitChildrenSpawned();
			CastSource source = "voice".equals(mode) ? CastSource.VOICE : CastSource.KEYBOARD;
			ServerConfig config = VoiceSorcery.serverConfig();
			CostModel.Preview basePreview = new CostModel(config.toBalanceDefaults()).preview(page.effectiveBlueprint());
			CostModel.Preview expectedPreview = CastTuning.effective(basePreview, source,
					config.voice.bonusEnabled, config.voice.channelMultiplier, config.voice.cooldownMultiplier);
			CastService.BeginResult result = runner.service().begin(runner.caster, page.id(), source);
			if (!result.accepted()) {
				throw new IllegalStateException(mode + " begin rejected: " + result.reason());
			}
			if (result.session().source() != source
					|| !result.session().preview().equals(expectedPreview)
					|| result.session().endGameTick() != result.session().startGameTick()
							+ expectedPreview.channelTicks()) {
				throw new IllegalStateException(mode + " session source/preview mismatch: "
						+ result.session().preview() + " expected=" + expectedPreview);
			}
			expectedCost = result.session().preview().aetherCost();
			expectedCooldown = result.session().preview().cooldownTicks();
			beginTick = runner.level.getGameTime();
			if (data.aether() != 100) {
				throw new IllegalStateException("begin charged Aether before completion");
			}
			if (data.cooldownEnd(page.id()) != 0L) {
				throw new IllegalStateException("begin started cooldown before completion");
			}
		}

		@Override
		public boolean tick(Runner runner, long now) {
			CastService service = runner.service();
			PlayerProgress data = ProgressionService.progress(runner.caster);
			if (completedAt < 0L) {
				if (service.activeSession(runner.caster).isPresent()) {
					if (now - beginTick > 140) {
						throw new IllegalStateException("cast never completed");
					}
					return false;
				}
				var outcome = service.lastOutcome(runner.caster);
				if (outcome.isEmpty() || outcome.get().state() != CastState.COMPLETED
						|| outcome.get().gameTick() < beginTick) {
					throw new IllegalStateException("expected completed outcome, got " + outcome);
				}
				completedAt = now;
				if (data.aether() != 100 - expectedCost) {
					throw new IllegalStateException("completion charged wrong Aether: " + data.aether()
							+ " expected " + (100 - expectedCost));
				}
				if (data.cooldownEnd(page.id()) != outcome.get().gameTick() + expectedCooldown) {
					throw new IllegalStateException("completion cooldown mismatch");
				}
				// Immediate second attempt (other input path / same tick) must be rejected by cooldown, free.
				int beforeRepeat = data.aether();
				CastService.BeginResult repeat = service.begin(runner.caster, page.id());
				if (repeat.accepted() || !"cooldown".equals(repeat.reason())) {
					throw new IllegalStateException("cooldown was not enforced: " + repeat.reason());
				}
				if (data.aether() != beforeRepeat || service.activeSession(runner.caster).isPresent()) {
					throw new IllegalStateException("cooldown rejection mutated cast state");
				}
				return false;
			}

			if (form == FormKind.FLICK) {
				if (!effectSatisfied(runner, target, initialPosition, effect, power, split)) {
					if (now - completedAt > (WordRegistry.GALE.equals(effect) ? 120 : 50)) {
						throw new IllegalStateException("projectile effect not observed for " + effect
								+ ": health=" + target.getHealth() + " fire=" + target.getRemainingFireTicks()
								+ " slow=" + target.getEffect(MobEffects.SLOWNESS)
								+ " frozen=" + target.getTicksFrozen() + " pos=" + target.position());
					}
					return false;
				}
				if (effectSatisfiedAt < 0L) {
					effectSatisfiedAt = now;
				}
				if (split && now - effectSatisfiedAt < 5) {
					return false;
				}
				if (split) {
					long spawned = service.stats().splitChildrenSpawned() - splitChildrenBefore;
					if (spawned != 2L) {
						throw new IllegalStateException("expected exactly 2 split children, got " + spawned);
					}
				}
				if (data.aether() != 100 - expectedCost) {
					throw new IllegalStateException("duplicate charge after completion");
				}
				return true;
			}

			if (form == FormKind.WARD) {
				if (!triggered) {
					if (runner.caster.getAbsorptionAmount() <= 0.0f
							|| runner.caster.getEffect(MobEffects.ABSORPTION) == null) {
						throw new IllegalStateException("ward did not grant absorption");
					}
					runner.resetTarget(target, initialPosition);
					runner.caster.setHealth(20.0f);
					runner.caster.invulnerableTime = 0;
					runner.caster.hurtTime = 0;
					boolean hurt = runner.caster.hurtServer(runner.level,
							runner.level.damageSources().mobAttack(target), 1.0f);
					if (!hurt) {
						throw new IllegalStateException("ward caster test hit was not applied");
					}
					triggered = true;
					return false;
				}
				if (!effectSatisfied(runner, target, initialPosition, effect, power, false)) {
					if (now - completedAt > (WordRegistry.GALE.equals(effect) ? 120 : 35)) {
						throw new IllegalStateException("ward retaliation effect not observed for " + effect);
					}
					return false;
				}
				if (runner.caster.getAbsorptionAmount() != 0.0f
						|| runner.caster.getEffect(MobEffects.ABSORPTION) != null) {
					throw new IllegalStateException("ward did not end after retaliation");
				}
				if (runner.caster.getHealth() < 19.9f) {
					throw new IllegalStateException("ward absorption did not block the hit: health="
							+ runner.caster.getHealth());
				}
				if (data.aether() != 100 - expectedCost) {
					throw new IllegalStateException("duplicate charge after completion");
				}
				return true;
			}

			double expectedBlinkDistance = VoiceSorcery.serverConfig().spells.blinkDistances[0];
			Vec3 moved = runner.caster.position();
			if (Math.abs(moved.z - (casterStart.z + expectedBlinkDistance)) > 1.0
					|| Math.abs(moved.y - casterStart.y) > 1.0) {
				if (now - completedAt > 24) {
					throw new IllegalStateException("blink did not land ~" + expectedBlinkDistance
							+ " blocks ahead: start=" + casterStart + " now=" + moved);
				}
				return false;
			}
			if (!effectSatisfied(runner, target, initialPosition, effect, power, false)) {
				if (now - completedAt > (WordRegistry.GALE.equals(effect) ? 120 : 35)) {
					throw new IllegalStateException("blink arrival effect not observed for " + effect);
				}
				return false;
			}
			if (data.aether() != 100 - expectedCost) {
				throw new IllegalStateException("duplicate charge after completion");
			}
			return true;
		}

		@Override
		public void cleanup(Runner runner) {
			runner.clearScenarioEntities();
		}

		@Override
		public int timeoutTicks() {
			return 260;
		}
	}

	private static double galeMinDisplacement(ServerConfig config, SpellPower power) {
		return config.spells.galeHorizontal * power.control() * GALE_MIN_PER_HORIZONTAL;
	}

	private static double galeMaxDisplacement(ServerConfig config, SpellPower power) {
		return config.spells.galeHorizontal * power.control() * GALE_MAX_PER_HORIZONTAL;
	}

	private static boolean effectSatisfied(
			Runner runner,
			LivingEntity target,
			Vec3 initialPosition,
			Identifier effect,
			SpellPower power,
			boolean stackedBurn
	) {
		ServerConfig config = VoiceSorcery.serverConfig();
		SpellTargeting.Scaling pve = new SpellTargeting.Scaling(1.0, 1.0);
		boolean isGale = WordRegistry.GALE.equals(effect);
		EmberEffect.ScaledOutput ember = WordRegistry.EMBER.equals(effect)
				? EmberEffect.scaled(config.spells, power, pve, false)
				: null;
		RimeEffect.Scaled rime = WordRegistry.RIME.equals(effect)
				? RimeEffect.scaled(config.spells, power, pve, false, false)
				: null;
		ShockEffect.Scaled shock = WordRegistry.SHOCK.equals(effect)
				? ShockEffect.scaled(config.spells, power, pve, false)
				: null;
		double rendDirect = WordRegistry.REND.equals(effect)
				? RendEffect.directDamage(config.spells, power, pve)
				: 0.0;
		double quakeDirect = WordRegistry.QUAKE.equals(effect)
				? QuakeEffect.directDamage(config.spells, power, pve)
				: 0.0;
		if (!isGale) {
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
		if (isGale) {
			if (target.getHealth() < 20.0f) {
				return false;
			}
			double control = power.control();
			double minDisplacement = galeMinDisplacement(config, power);
			double maxDisplacement = galeMaxDisplacement(config, power);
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
						+ " block target: start=" + initialPosition + " now=" + target.position());
			}
		}
		return true;
	}

	private static final class DamageDelayStep implements Step {
		private final String mode;
		private GrimoirePage page;
		private int expectedCost;
		private long beginTick;
		private long baseEndTick;
		private boolean damaged;

		DamageDelayStep(String mode) {
			this.mode = mode;
		}

		@Override
		public String name() {
			return mode + "-damage-extends-channel-single-charge";
		}

		@Override
		public void start(Runner runner) {
			runner.resetCaster();
			runner.caster.setXRot(90.0f);
			page = runner.createPage(runner.caster,
					Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 1, 0), true);
			PlayerProgress data = ProgressionService.progress(runner.caster);
			expectedCost = new CostModel(VoiceSorcery.serverConfig().toBalanceDefaults())
					.preview(page.effectiveBlueprint()).aetherCost();
			data.setAether(expectedCost);
			CastService.BeginResult result = runner.service().begin(runner.caster, page.id(),
					"voice".equals(mode) ? CastSource.VOICE : CastSource.KEYBOARD);
			if (!result.accepted()) {
				throw new IllegalStateException("damage-delay begin rejected: " + result.reason());
			}
			if (result.session().preview().aetherCost() != expectedCost) {
				throw new IllegalStateException("damage-delay cost mismatch: "
						+ result.session().preview().aetherCost() + " expected " + expectedCost);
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
				boolean hurt = runner.caster.hurtServer(runner.level, runner.level.damageSources().generic(), 4.0f);
				if (!hurt) {
					throw new IllegalStateException("test damage was not applied");
				}
				var session = service.activeSession(runner.caster);
				if (session.isEmpty()) {
					throw new IllegalStateException("active session disappeared after damage");
				}
				if (session.get().delayAddedTicks() != 15
						|| session.get().endGameTick() != baseEndTick + 15L
						|| session.get().state() != CastState.DELAYED) {
					throw new IllegalStateException("damage delay mismatch: delay=" + session.get().delayAddedTicks()
							+ " end=" + session.get().endGameTick() + " state=" + session.get().state());
				}
				return false;
			}
			var outcome = service.lastOutcome(runner.caster);
			if (service.activeSession(runner.caster).isPresent() || outcome.isEmpty()) {
				if (now - beginTick > 170) {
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
						+ " expected=0 cost=" + expectedCost);
			}
			if (data.cooldownEnd(page.id()) <= outcome.get().gameTick()) {
				throw new IllegalStateException("paid cast did not set cooldown");
			}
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
			return 220;
		}
	}

	private enum LifecycleKind {
		RELEASE("client_cancel"),
		SLOT("slot_changed"),
		TIER("wand_removed"),
		DEATH("cancelled"),
		LEAVE("cancelled"),
		DELETE("revalidation_failed");

		final String expectedReason;

		LifecycleKind(String expectedReason) {
			this.expectedReason = expectedReason;
		}
	}

	private static final class LifecycleStep implements Step {
		private final String mode;
		private final LifecycleKind kind;
		private GrimoirePage page;
		private UUID sessionId;
		private long beginTick;
		private boolean triggered;

		LifecycleStep(String mode, LifecycleKind kind) {
			this.mode = mode;
			this.kind = kind;
		}

		@Override
		public String name() {
			return mode + "-cancel-" + kind.name().toLowerCase();
		}

		@Override
		public void start(Runner runner) {
			runner.resetCaster();
			if (kind == LifecycleKind.TIER) {
				runner.caster.setItemSlot(EquipmentSlot.MAINHAND, ModItems.adeptWand());
				page = runner.createPage(runner.caster,
						Blueprint.forged(WordRegistry.BLINK, WordRegistry.RIME, List.of(), 2, 2), true);
			} else {
				page = runner.createPage(runner.caster,
						Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 1, 0), true);
			}
			PlayerProgress data = ProgressionService.progress(runner.caster);
			data.setAether(100);
			CastService.BeginResult result = runner.service().begin(runner.caster, page.id(),
					"voice".equals(mode) ? CastSource.VOICE : CastSource.KEYBOARD);
			if (!result.accepted()) {
				throw new IllegalStateException(mode + " lifecycle begin rejected: " + result.reason());
			}
			sessionId = result.session().sessionId();
			beginTick = runner.level.getGameTime();
		}

		@Override
		public boolean tick(Runner runner, long now) {
			if (!triggered) {
				if (now - beginTick < 2) {
					return false;
				}
				triggered = true;
				switch (kind) {
					case RELEASE -> {
						if (!runner.service().cancel(runner.caster, sessionId)) {
							throw new IllegalStateException("CastCancel release was not accepted");
						}
						return false;
					}
					case SLOT -> {
						runner.caster.getInventory().setSelectedSlot(1);
						return false;
					}
					case TIER -> {
						runner.caster.setItemSlot(EquipmentSlot.MAINHAND, ModItems.apprenticeWand());
						return false;
					}
					case DEATH -> {
						// Invoke the same dedicated-server death event the game fires for a dead caster.
						ServerLivingEntityEvents.AFTER_DEATH.invoker().afterDeath(runner.caster,
								runner.level.damageSources().genericKill());
						return false;
					}
					case LEAVE -> {
						ServerPlayerEvents.LEAVE.invoker().onLeave(runner.caster);
						return false;
					}
					case DELETE -> {
						ProgressionService.Result deleted = ProgressionService.deletePage(runner.caster, page.id());
						if (!deleted.success()) {
							throw new IllegalStateException("page deletion failed: " + deleted.reason());
						}
						return false;
					}
				}
			}
			CastService service = runner.service();
			if (service.activeSession(runner.caster).isPresent()) {
				if (now - beginTick > 180) {
					throw new IllegalStateException("cancelled cast did not clear session");
				}
				return false;
			}
			var outcome = service.lastOutcome(runner.caster);
			if (outcome.isEmpty() || outcome.get().state() != CastState.CANCELLED) {
				throw new IllegalStateException("expected CANCELLED outcome, got " + outcome);
			}
			if (!kind.expectedReason.equals(outcome.get().reason())) {
				throw new IllegalStateException("expected cancel reason " + kind.expectedReason
						+ ", got " + outcome.get().reason());
			}
			PlayerProgress data = ProgressionService.progress(runner.caster);
			if (data.aether() != 100) {
				throw new IllegalStateException("cancelled cast spent Aether: " + data.aether());
			}
			if (data.cooldownEnd(page.id()) != 0L) {
				throw new IllegalStateException("cancelled cast started cooldown");
			}
			return true;
		}

		@Override
		public void cleanup(Runner runner) {
			runner.clearScenarioEntities();
			if (runner.caster != null) {
				runner.caster.getInventory().setSelectedSlot(0);
				runner.caster.setItemSlot(EquipmentSlot.MAINHAND, ModItems.apprenticeWand());
				runner.caster.setHealth(20.0f);
			}
		}

		@Override
		public int timeoutTicks() {
			return 220;
		}
	}

	private static final class ProtocolRejectStep implements Step {
		private final String check;

		ProtocolRejectStep(String check) {
			this.check = check;
		}

		@Override
		public String name() {
			return check;
		}

		@Override
		public void start(Runner runner) {
			runner.resetCaster();
			PlayerProgress data = ProgressionService.progress(runner.caster);
			switch (check) {
				case "reject-concurrent-cast-attempt" -> {
					GrimoirePage page = runner.createPage(runner.caster,
							Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 1, 0), true);
					data.setAether(100);
					CastService.BeginResult first = runner.service().begin(runner.caster, page.id());
					if (!first.accepted()) {
						throw new IllegalStateException("first begin rejected: " + first.reason());
					}
					CastService.BeginResult second = runner.service().begin(runner.caster, page.id());
					if (second.accepted() || !"cast_in_progress".equals(second.reason())) {
						throw new IllegalStateException("second concurrent cast was not rejected: " + second.reason());
					}
					if (data.aether() != 100 || data.cooldownEnd(page.id()) != 0L
							|| runner.service().activeSessionCount() != 1) {
						throw new IllegalStateException("concurrent cast rejection mutated state");
					}
					if (!runner.service().cancel(runner.caster, first.session().sessionId())) {
						throw new IllegalStateException("release cancel failed");
					}
					if (!runner.service().activeSession(runner.caster).isEmpty() || data.aether() != 100) {
						throw new IllegalStateException("release cancel mutated state");
					}
				}
				case "reject-insufficient-aether" -> {
					GrimoirePage page = runner.createPage(runner.caster,
							Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 1, 0), true);
					data.setAether(0);
					CastService.BeginResult result = runner.service().begin(runner.caster, page.id());
					if (result.accepted() || !"insufficient_aether".equals(result.reason())) {
						throw new IllegalStateException("expected insufficient_aether, got " + result.reason());
					}
					if (runner.service().activeSession(runner.caster).isPresent()
							|| data.aether() != 0 || data.cooldownEnd(page.id()) != 0L) {
						throw new IllegalStateException("insufficient Aether rejection mutated state");
					}
				}
				case "reject-wrong-tier-weight-cap" -> {
					GrimoirePage page = runner.createPage(runner.caster,
							Blueprint.forged(WordRegistry.BLINK, WordRegistry.RIME, List.of(), 2, 2), true);
					data.setAether(100);
					CastService.BeginResult result = runner.service().begin(runner.caster, page.id());
					if (result.accepted() || !"weight_cap".equals(result.reason())) {
						throw new IllegalStateException("expected weight_cap rejection, got " + result.reason());
					}
					if (runner.service().activeSession(runner.caster).isPresent()
							|| data.aether() != 100 || data.cooldownEnd(page.id()) != 0L) {
						throw new IllegalStateException("wrong tier rejection mutated state");
					}
				}
				case "reject-unattuned-page" -> {
					GrimoirePage page = runner.createPage(runner.caster,
							Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 1, 0), false);
					data.setAether(100);
					CastService.BeginResult result = runner.service().begin(runner.caster, page.id());
					if (result.accepted() || !"page_not_attuned".equals(result.reason())) {
						throw new IllegalStateException("expected page_not_attuned, got " + result.reason());
					}
					if (runner.service().activeSession(runner.caster).isPresent()
							|| data.aether() != 100 || data.cooldownEnd(page.id()) != 0L) {
						throw new IllegalStateException("unattuned rejection mutated state");
					}
				}
				default -> throw new IllegalStateException("unknown protocol check " + check);
			}
		}

		@Override
		public boolean tick(Runner runner, long now) {
			return true;
		}
	}

	private static final class IdleNoRequestStep implements Step {
		private long startTick;
		private int aetherBefore = 100;

		@Override
		public String name() {
			return "voice-no-speech-lowconfidence-ambiguous-no-cast-no-cost";
		}

		@Override
		public void start(Runner runner) {
			runner.resetCaster();
			PlayerProgress data = ProgressionService.progress(runner.caster);
			data.setAether(100);
			aetherBefore = data.aether();
			startTick = runner.level.getGameTime();
		}

		@Override
		public boolean tick(Runner runner, long now) {
			CastService service = runner.service();
			if (service.activeSession(runner.caster).isPresent() || service.activeSessionCount() != 0) {
				throw new IllegalStateException("server created a cast without a CastBegin request");
			}
			if (ProgressionService.progress(runner.caster).aether() != aetherBefore) {
				throw new IllegalStateException("Aether changed without a cast request");
			}
			if (!ProgressionService.progress(runner.caster).cooldownEndTicks().isEmpty()) {
				throw new IllegalStateException("cooldown started without a cast request");
			}
			if (now - startTick < 10) {
				return false;
			}
			return true;
		}
	}
}
