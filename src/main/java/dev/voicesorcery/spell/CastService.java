package dev.voicesorcery.spell;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.balance.BalanceDefaults;
import dev.voicesorcery.balance.CostModel;
import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.blueprint.BlueprintError;
import dev.voicesorcery.blueprint.BlueprintValidator;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.network.CastSyncS2C;
import dev.voicesorcery.program.ProgramCanonicalizer;
import dev.voicesorcery.program.SpellProgram;
import dev.voicesorcery.program.compile.CompileContext;
import dev.voicesorcery.program.compile.CompileResult;
import dev.voicesorcery.program.compile.CompiledSpell;
import dev.voicesorcery.program.compile.ShoutProfile;
import dev.voicesorcery.program.compile.ShoutRules;
import dev.voicesorcery.program.compile.SpellCompiler;
import dev.voicesorcery.program.validate.ProgramError;
import dev.voicesorcery.program.validate.ProgramValidator;
import dev.voicesorcery.progression.ProficiencyProfile;
import dev.voicesorcery.progression.ProficiencyService;
import dev.voicesorcery.progression.GrimoirePage;
import dev.voicesorcery.progression.PlayerProgress;
import dev.voicesorcery.progression.ProgressionService;
import dev.voicesorcery.progression.TrialService;
import dev.voicesorcery.registry.ModItems;
import dev.voicesorcery.spell.status.CombatStatusService;
import dev.voicesorcery.spell.runtime.CastInstanceService;

import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerWorldEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;

/**
 * Server-authoritative cast lifecycle. Validation, channeling, damage delay,
 * completion charging, cancellation, cooldowns and Aether live here; clients
 * only send CastBegin/CastCancel and receive sync snapshots. Persistent state
 * comes from the player's {@link PlayerProgress} attachment.
 */
public final class CastService {
	public record BeginResult(boolean accepted, CastSession session, String reason) {
	}

	public record Outcome(
			UUID pageId,
			CastState state,
			String reason,
			long gameTick,
			long endGameTick,
			int delayTicks,
			int channelTicks,
			int aetherCost,
			int cooldownTicks
	) {
	}

	public record Stats(long projectilesSpawned, long splitChildrenSpawned, long castsCompleted, long castsCancelled, long castsRejected) {
	}

	private final EffectScheduler scheduler = new EffectScheduler();
	private final WardManager wards = new WardManager();
	private final CombatStatusService statuses = new CombatStatusService();
	private final PendingPulseService pendingPulses = new PendingPulseService();
	private final CastInstanceService instances = new CastInstanceService(this);
	private final SpellExecutor executor = new SpellExecutor(this);
	private final Map<UUID, CastSession> activeSessions = new HashMap<>();
	private final Map<UUID, Integer> liveProjectiles = new HashMap<>();
	private final Map<UUID, Outcome> lastOutcomes = new HashMap<>();
	private final Map<UUID, Long> lastRegenSyncTick = new HashMap<>();
	private long projectilesSpawned;
	private long splitChildrenSpawned;
	private long castsCompleted;
	private long castsCancelled;
	private long castsRejected;

	public EffectScheduler scheduler() {
		return scheduler;
	}

	public WardManager wards() {
		return wards;
	}

	public CombatStatusService statuses() {
		return statuses;
	}

	public PendingPulseService pendingPulses() {
		return pendingPulses;
	}

	public CastInstanceService instances() {
		return instances;
	}

	public int activeCastInstanceCount() {
		return instances.activeCastInstanceCount();
	}

	public int activePersistentEmitterCount() {
		return instances.activePersistentEmitterCount();
	}

	public int activeTriggerCount() {
		return instances.activeTriggerCount();
	}

	public int pendingProgramTaskCount() {
		return instances.pendingProgramTaskCount();
	}

	public int pendingPulseCount() {
		return pendingPulses.pendingCount();
	}

	public Stats stats() {
		return new Stats(projectilesSpawned, splitChildrenSpawned, castsCompleted, castsCancelled, castsRejected);
	}

	public void reset() {
		activeSessions.clear();
		scheduler.clear();
		wards.clear();
		statuses.clear();
		pendingPulses.clear();
		instances.reset();
		liveProjectiles.clear();
		lastOutcomes.clear();
		lastRegenSyncTick.clear();
		TrialService.clearRuntimeState();
		projectilesSpawned = 0;
		splitChildrenSpawned = 0;
		castsCompleted = 0;
		castsCancelled = 0;
		castsRejected = 0;
	}

	public static void registerEvents() {
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			CastService service = VoiceSorcery.castService();
			if (service != null) {
				service.tick(server);
			}
		});
		ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, baseDamageTaken, damageTaken, blocked) -> {
			CastService service = VoiceSorcery.castService();
			if (service == null || !(entity instanceof ServerPlayer player)) {
				return;
			}
			service.onPlayerDamaged(player, baseDamageTaken, damageTaken, blocked);
			service.wards.tryTrigger(player, source);
			service.instances.onDamageTaken(player, source);
		});
		ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
			CastService service = VoiceSorcery.castService();
			if (service == null) {
				return;
			}
			service.statuses.onDeath(entity);
			service.pendingPulses.cancelOwnedBy(entity.getUUID());
			service.instances.onOwnerRemoved(entity.getUUID());
			if (entity instanceof ServerPlayer player) {
				service.cancel(player);
				service.wards.onDeath(player);
			}
		});
		ServerPlayerEvents.LEAVE.register(player -> {
			CastService service = VoiceSorcery.castService();
			if (service != null) {
				service.cancel(player);
				service.wards.onDeath(player);
				service.statuses.onPlayerLeave(player);
				service.pendingPulses.cancelOwnedBy(player.getUUID());
				service.instances.onOwnerRemoved(player.getUUID());
			}
		});
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
			CastService service = VoiceSorcery.castService();
			if (service != null) {
				service.instances.onOwnerRemoved(handler.getPlayer().getUUID());
			}
		});
		ServerEntityEvents.ENTITY_LOAD.register((entity, world) -> {
			CastService service = VoiceSorcery.castService();
			if (service != null) {
				service.statuses.onEntityLoad(entity);
			}
		});
		ServerEntityEvents.ENTITY_UNLOAD.register((entity, world) -> {
			CastService service = VoiceSorcery.castService();
			if (service != null) {
				service.statuses.onUnload(entity);
				service.pendingPulses.cancelOwnedBy(entity.getUUID());
				service.instances.onEntityUnload(entity);
			}
		});
		ServerWorldEvents.UNLOAD.register((server, world) -> {
			CastService service = VoiceSorcery.castService();
			if (service != null) {
				service.instances.onWorldUnload(world.dimension());
			}
		});
		ServerLifecycleEvents.SERVER_STARTING.register(server -> VoiceSorcery.reloadServerConfig());
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
			CastService service = VoiceSorcery.castService();
			if (service != null) {
				service.reset();
			}
		});
	}

	public BeginResult begin(ServerPlayer player, UUID pageId) {
		return begin(player, pageId, CastSource.KEYBOARD);
	}

	public BeginResult begin(ServerPlayer player, UUID pageId, CastSource source) {
		return begin(player, pageId, source, CastMode.NORMAL);
	}

	public BeginResult begin(ServerPlayer player, UUID pageId, CastSource source, CastMode requestedMode) {
		CastSource castSource = CastSource.fromNullable(source);
		CastMode castMode = CastMode.fromNullable(requestedMode);
		ServerConfig config = VoiceSorcery.serverConfig();
		BalanceDefaults balance = config.toBalanceDefaults();
		PlayerProgress progress = ProgressionService.progress(player);
		long now = gameTime(player);
		String rejectReason = null;

		if (player.isRemoved() || !player.isAlive() || player.isSpectator()) {
			rejectReason = "caster_invalid";
		}
		if (rejectReason == null && progress.isBlocked()) {
			rejectReason = "progress_unavailable";
		}
		WandTier tier = ModItems.tierOf(player.getMainHandItem()).orElse(null);
		if (rejectReason == null && tier == null) {
			rejectReason = "wand_required";
		}
		boolean cantrip = PlayerProgress.CANTRIP_PAGE_ID.equals(pageId);
		GrimoirePage page = rejectReason == null ? progress.resolveCastablePage(pageId) : null;
		if (rejectReason == null && page == null) {
			rejectReason = "page_not_found";
		}
		if (rejectReason == null && !cantrip && !progress.isAttunedActive(pageId, balance.caps(tier).attunedPages())) {
			rejectReason = "page_not_attuned";
		}
		if (rejectReason == null && cantrip && !progress.cantripEnrolled()) {
			rejectReason = "page_not_attuned";
		}
		Blueprint blueprint = null;
		SpellProgram program = null;
		CostModel.Preview preview = null;
		CompiledSpell compiled = null;
		ShoutProfile shoutProfile = null;
		if (rejectReason == null) {
			if (page.isLegacyBlueprint()) {
				BlueprintValidator validator = new BlueprintValidator(balance, config.caps.maxModifiersPerBlueprint);
				BlueprintValidator.Result result = cantrip
						? validator.validateCantrip(page.effectiveBlueprint())
						: validator.validate(page.effectiveBlueprint(), BlueprintValidator.ValidationContext.allWords(tier));
				if (!result.valid()) {
					if (result.has(BlueprintError.WEIGHT_CAP_EXCEEDED)) {
						rejectReason = "weight_cap";
					} else {
						rejectReason = "invalid_blueprint";
					}
				} else {
					blueprint = result.canonical();
					CompileResult compiledResult = SpellCompiler.compile(blueprint,
							new CompileContext(balance, config, null));
					if (!compiledResult.success()) {
						rejectReason = "invalid_blueprint";
					} else {
						compiled = compiledResult.orThrow();
					}
				}
			} else if (!page.isPlayerGraph()) {
				rejectReason = "rules_unavailable";
			} else if (!(page.effectiveSource() instanceof SpellProgram graphSource)) {
				rejectReason = "invalid_program";
			} else {
				try {
					program = ProgramCanonicalizer.canonicalize(graphSource);
				} catch (RuntimeException exception) {
					rejectReason = "invalid_program";
				}
				if (rejectReason == null) {
					ProficiencyProfile profile = ProficiencyService.profile(player, tier, progress, config);
					ProgramValidator.ValidationContext validationContext =
							new ProgramValidator.ValidationContext(balance, config,
									(double) player.getMaxHealth(), (double) player.getHealth())
									.withBudget(profile, progress.knownWords());
					CompileResult compiledResult = SpellCompiler.compile(program,
							new CompileContext(balance, config, validationContext));
					if (!compiledResult.success()) {
						rejectReason = mapProgramReject(compiledResult.errors());
					} else {
						compiled = compiledResult.orThrow();
						if (compiled.costPlan().weight() > balance.caps(tier).weightCap()) {
							rejectReason = "weight_cap";
						}
					}
				}
			}
			if (rejectReason == null && compiled != null) {
				if (castMode == CastMode.SHOUT) {
					shoutProfile = ShoutRules.profile(compiled, config, tier);
					if (!shoutProfile.supported()) {
						rejectReason = "shout_unsupported";
					}
				}
				if (rejectReason == null) {
					CostModel.Preview basePreview = blueprint != null
							? new CostModel(balance).preview(blueprint)
							: new CostModel(balance).preview(compiled, config);
					if (castMode == CastMode.SHOUT && shoutProfile != null) {
						basePreview = new CostModel.Preview(basePreview.weight(), shoutProfile.shoutAetherCost(),
								shoutProfile.shoutChannelTicks(), shoutProfile.shoutCooldownTicks(),
								basePreview.effectSummary());
					}
					int recognitionLatencyMs = castSource == CastSource.VOICE && VoiceSorcery.voiceService() != null
							? VoiceSorcery.voiceService().consumeRecognitionLatencyMs(player.getUUID())
							: 0;
					preview = CastTuning.effective(
							basePreview,
							castSource,
							config.voice.bonusEnabled,
							config.voice.channelMultiplier,
							config.voice.cooldownMultiplier,
							recognitionLatencyMs,
							config.voice.latencyCompensationEnabled,
							config.voice.latencyCompensationRatio,
							config.voice.minVoiceChannelTicks
					);
					if (preview.weight() > balance.caps(tier).weightCap()) {
						rejectReason = "weight_cap";
					}
				}
			}
		}
		if (rejectReason == null && activeSessions.containsKey(player.getUUID())) {
			rejectReason = "cast_in_progress";
		}
		if (rejectReason == null && tier != null) {
			progress.clampAether(balance.caps(tier).maxAether());
		}
		if (rejectReason == null && now < progress.cooldownEnd(pageId)) {
			rejectReason = "cooldown";
		}
		if (rejectReason == null && progress.aether() < preview.aetherCost()) {
			rejectReason = castMode == CastMode.SHOUT ? "shout_cost_unavailable" : "insufficient_aether";
		}
		if (rejectReason != null) {
			castsRejected++;
			int rejectedChannel = preview == null ? 0 : preview.channelTicks();
			int rejectedAether = preview == null ? 0 : preview.aetherCost();
			int rejectedCooldown = preview == null ? 0 : preview.cooldownTicks();
			lastOutcomes.put(player.getUUID(), new Outcome(
					pageId, CastState.REJECTED, rejectReason, now, now, 0,
					rejectedChannel, rejectedAether, rejectedCooldown
			));
			sendSync(player, null, pageId, CastState.REJECTED, now, now, rejectedChannel, 0, rejectReason);
			return new BeginResult(false, null, rejectReason);
		}

		CastSession session = new CastSession(
				UUID.randomUUID(),
				player,
				pageId,
				blueprint,
				program,
				compiled,
				preview,
				castSource,
				castMode,
				shoutProfile,
				now,
				player.getInventory().getSelectedSlot(),
				tier
		);
		// Only completion refreshes the Aether regen delay; regen keeps running
		// during the channel and cooldown gap after a cast begins.
		activeSessions.put(player.getUUID(), session);
		lastOutcomes.remove(player.getUUID());
		sendSync(player, session, CastState.CHANNELING, null);
		return new BeginResult(true, session, "");
	}

	public boolean cancel(ServerPlayer player, UUID sessionId) {
		if (player == null) {
			return false;
		}
		CastSession session = activeSessions.get(player.getUUID());
		if (session == null || sessionId == null || !session.sessionId().equals(sessionId)) {
			return false;
		}
		return cancelInternal(session, "client_cancel");
	}

	public boolean cancel(ServerPlayer player) {
		if (player == null) {
			return false;
		}
		CastSession session = activeSessions.get(player.getUUID());
		boolean cancelledSession = session != null && cancelInternal(session, "cancelled");
		boolean cancelledInstances = instances.activeCastInstanceCountFor(player.getUUID()) > 0
				|| instances.activePersistentEmitterCountFor(player.getUUID()) > 0;
		if (cancelledInstances) {
			instances.onOwnerRemoved(player.getUUID());
		}
		return cancelledSession || cancelledInstances;
	}

	private boolean cancelInternal(CastSession session, String reason) {
		if (!activeSessions.remove(session.playerId(), session)) {
			return false;
		}
		castsCancelled++;
		long now = gameTime(session.caster());
		lastOutcomes.put(session.playerId(), new Outcome(
				session.pageId(),
				CastState.CANCELLED,
				reason,
				now,
				session.endGameTick(),
				session.delayAddedTicks(),
				session.preview().channelTicks(),
				session.preview().aetherCost(),
				session.preview().cooldownTicks()
		));
		sendSync(session.caster(), session, CastState.CANCELLED, reason);
		return true;
	}

	private void complete(CastSession session, ServerPlayer player, long now, ServerConfig config, BalanceDefaults balance) {
		if (!activeSessions.remove(session.playerId(), session)) {
			return;
		}
		WandTier tier = ModItems.tierOf(player.getMainHandItem()).orElse(null);
		PlayerProgress progress = ProgressionService.progress(player);
		boolean cantrip = PlayerProgress.CANTRIP_PAGE_ID.equals(session.pageId());
		GrimoirePage page = progress.resolveCastablePage(session.pageId());
		boolean attuned = cantrip
				? progress.cantripEnrolled()
				: page != null && tier != null
						&& progress.isAttunedActive(session.pageId(), balance.caps(tier).attunedPages());
		boolean baseValid = !player.isRemoved()
				&& player.isAlive()
				&& !player.isSpectator()
				&& !progress.isBlocked()
				&& tier != null
				&& canHoldSession(session, tier, balance)
				&& page != null
				&& attuned;
		boolean structuralValid = false;
		if (baseValid) {
			if (session.program() != null) {
				boolean pageMatches = !page.isLegacyBlueprint() && page.isPlayerGraph()
						&& page.effectiveSource() instanceof SpellProgram pageProgram
						&& ProgramCanonicalizer.canonicalize(pageProgram).equals(session.program());
				if (pageMatches) {
					ProficiencyProfile profile = ProficiencyService.profile(player, tier, progress, config);
					ProgramValidator.ValidationContext validationContext =
							new ProgramValidator.ValidationContext(balance, config,
									(double) player.getMaxHealth(), (double) player.getHealth())
									.withBudget(profile, progress.knownWords());
					CompileResult revalidated = SpellCompiler.compile(session.program(),
							new CompileContext(balance, config, validationContext));
					structuralValid = revalidated.success()
							&& revalidated.orThrow().costPlan().weight() <= balance.caps(tier).weightCap();
				}
			} else {
				structuralValid = session.blueprint() != null && page.isLegacyBlueprint()
						&& page.effectiveBlueprint() != null
						&& page.effectiveBlueprint().canonical().equals(session.blueprint());
			}
		}
		if (structuralValid && progress.aether() < session.preview().aetherCost()) {
			String aetherReason = session.mode() == CastMode.SHOUT
					? "shout_cost_unavailable" : "insufficient_aether";
			castsCancelled++;
			lastOutcomes.put(session.playerId(), new Outcome(
					session.pageId(), CastState.CANCELLED, aetherReason, now, session.endGameTick(),
					session.delayAddedTicks(), session.preview().channelTicks(),
					session.preview().aetherCost(), session.preview().cooldownTicks()));
			sendSync(player, session, CastState.CANCELLED, aetherReason);
			return;
		}
		boolean valid = structuralValid;
		if (!valid) {
			castsCancelled++;
			lastOutcomes.put(session.playerId(), new Outcome(
					session.pageId(),
					CastState.CANCELLED,
					"revalidation_failed",
					now,
					session.endGameTick(),
					session.delayAddedTicks(),
					session.preview().channelTicks(),
					session.preview().aetherCost(),
					session.preview().cooldownTicks()
			));
			sendSync(player, session, CastState.CANCELLED, "revalidation_failed");
			return;
		}

		CompiledSpell toExecute = session.compiledSpell();
		ShoutProfile executionShout = session.shoutProfile();
		if (session.mode() == CastMode.SHOUT) {
			if (toExecute == null) {
				cancelWithRevalidationFailure(session, player, now);
				return;
			}
			var resolution = ShoutRules.resolve(toExecute, config, session.startWandTier());
			if (!resolution.profile().supported() || resolution.resolved() == null) {
				cancelWithRevalidationFailure(session, player, now);
				return;
			}
			executionShout = resolution.profile();
			toExecute = resolution.resolved();
		}

		// Charge exactly once, at completion. The session was already removed
		// from the active map so no tick or retry can charge it again.
		progress.spendAether(session.preview().aetherCost());
		progress.setCooldown(session.pageId(), now + session.preview().cooldownTicks());
		progress.markCastActivity(now);
		progress.recordCompletedCast(session.pageId(), session.preview().channelTicks());
		castsCompleted++;
		lastOutcomes.put(session.playerId(), new Outcome(
				session.pageId(),
				CastState.COMPLETED,
				"",
				now,
				session.endGameTick(),
				session.delayAddedTicks(),
				session.preview().channelTicks(),
				session.preview().aetherCost(),
				session.preview().cooldownTicks()
		));
		sendSync(player, session, CastState.COMPLETED, null);
		ProgressionService.sync(player);
		TrialService.recordCastCompleted(player, session.pageId(), now);
		try {
			if (toExecute != null) {
				executor.executeCompiled(player, toExecute, session.startWandTier(), session.pageId(),
						session.sessionId(), session.mode(), executionShout);
			} else if (session.blueprint() != null) {
				executor.execute(player, session.blueprint(), session.startWandTier(), session.pageId(),
						session.sessionId());
			}
		} catch (RuntimeException exception) {
			VoiceSorcery.LOGGER.warn("Spell execution failed for {}: {}",
					session.blueprint() == null ? "graph" : session.blueprint().form(), exception.toString());
		}
	}

	private static String mapProgramReject(List<dev.voicesorcery.program.validate.ProgramValidationError> errors) {
		for (var error : errors) {
			if (error.code() == ProgramError.WORD_NOT_KNOWN) {
				return "word_not_owned";
			}
			if (error.code() == ProgramError.COMPLEXITY_BUDGET_EXCEEDED
					|| error.code() == ProgramError.POWER_BUDGET_EXCEEDED) {
				return "budget_exceeded";
			}
			if (error.code() == ProgramError.SHOUT_UNSUPPORTED) {
				return "shout_unsupported";
			}
			if (error.code() == ProgramError.SHOUT_COST_UNAVAILABLE) {
				return "shout_cost_unavailable";
			}
		}
		return "invalid_program";
	}

	private boolean canHoldSession(CastSession session, WandTier tier, BalanceDefaults balance) {
		if (session.compiledSpell() != null) {
			return session.compiledSpell().costPlan().weight() <= balance.caps(tier).weightCap();
		}
		return session.blueprint() != null && canHold(session.blueprint(), tier, balance);
	}

	private void cancelWithRevalidationFailure(CastSession session, ServerPlayer player, long now) {
		castsCancelled++;
		lastOutcomes.put(session.playerId(), new Outcome(
				session.pageId(), CastState.CANCELLED, "revalidation_failed", now, session.endGameTick(),
				session.delayAddedTicks(), session.preview().channelTicks(),
				session.preview().aetherCost(), session.preview().cooldownTicks()));
		sendSync(player, session, CastState.CANCELLED, "revalidation_failed");
	}

	/** Server-authoritative mid-channel mode change; returns false and leaves state unchanged on rejection. */
	public boolean changeMode(ServerPlayer player, UUID sessionId, CastMode requested) {
		if (player == null || sessionId == null) {
			return false;
		}
		CastSession session = activeSessions.get(player.getUUID());
		if (session == null || !session.sessionId().equals(sessionId)
				|| session.state() == CastState.CANCELLED || session.state() == CastState.COMPLETED) {
			return false;
		}
		CastMode target = CastMode.fromNullable(requested);
		if (target == session.mode()) {
			return true;
		}
		if (session.compiledSpell() == null) {
			return false;
		}
		ServerConfig config = VoiceSorcery.serverConfig();
		BalanceDefaults balance = config.toBalanceDefaults();
		PlayerProgress progress = ProgressionService.progress(player);
		ShoutProfile profile = null;
		CostModel.Preview base = session.compiledSpell() != null
				? new CostModel(balance).preview(session.compiledSpell())
				: new CostModel(balance).preview(session.blueprint());
		if (target == CastMode.SHOUT) {
			profile = ShoutRules.profile(session.compiledSpell(), config, session.startWandTier());
			if (!profile.supported()) {
				return false;
			}
			base = new CostModel.Preview(base.weight(), profile.shoutAetherCost(),
					profile.shoutChannelTicks(), profile.shoutCooldownTicks(), base.effectSummary());
		}
		CostModel.Preview effective = CastTuning.effective(base, session.source(),
				config.voice.bonusEnabled, config.voice.channelMultiplier, config.voice.cooldownMultiplier);
		if (progress.aether() < effective.aetherCost()) {
			return false;
		}
		int previousChannel = session.preview().channelTicks();
		session.setMode(target);
		session.setShoutProfile(profile);
		session.setPreview(effective);
		int delta = effective.channelTicks() - previousChannel;
		if (delta != 0) {
			session.extendEndTick(delta);
			if (session.endGameTick() < session.startGameTick()) {
				session.extendEndTick((int) (session.startGameTick() - session.endGameTick()));
			}
		}
		sendSync(player, session, session.state(), null);
		return true;
	}

	private void onPlayerDamaged(ServerPlayer player, float baseDamageTaken, float damageTaken, boolean blocked) {
		CastSession session = activeSessions.get(player.getUUID());
		if (session == null || blocked) {
			return;
		}
		float amount = Math.max(baseDamageTaken, damageTaken);
		if (amount <= 0.0f) {
			return;
		}
		ServerConfig config = VoiceSorcery.serverConfig();
		long now = gameTime(player);
		long last = session.lastDelayGameTick();
		int internalCooldown = config.spells.damageDelayInternalCooldownTicks;
		if (last != CastSession.NO_TICK && now - last < internalCooldown) {
			return;
		}
		int headroom = config.spells.damageDelayCapTicks - session.delayAddedTicks();
		if (headroom <= 0) {
			return;
		}
		int calculated = (int) Math.floor(config.spells.damageDelayBaseTicks + amount * config.spells.damageDelayPerDamage);
		int delay = Math.min(Math.max(0, calculated), headroom);
		if (delay <= 0) {
			return;
		}
		session.setDelayAddedTicks(session.delayAddedTicks() + delay);
		session.extendEndTick(delay);
		session.setLastDelayGameTick(now);
		session.setState(CastState.DELAYED);
		sendSync(player, session, CastState.DELAYED, "damage_delay");
	}

	public void tick(MinecraftServer server) {
		long now = server.overworld().getGameTime();
		instances.tick(server, now);
		scheduler.tick(now);
		wards.tick(server, now);
		statuses.tick(server, now);
		pendingPulses.tick(server, now);
		ServerConfig config = VoiceSorcery.serverConfig();
		BalanceDefaults balance = config.toBalanceDefaults();

		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			PlayerProgress data = ProgressionService.progressIfPresent(player);
			if (data == null || data.isBlocked()) {
				continue;
			}
			WandTier tier = ModItems.tierOf(player.getMainHandItem()).orElse(null);
			if (tier != null) {
				int maxAether = balance.caps(tier).maxAether();
				data.clampAether(maxAether);
				int beforeAether = data.aether();
				data.tickRegen(now, maxAether, config.spells.aetherRegenDelayTicks, config.spells.aetherRegenPerSecond);
				if (data.aether() != beforeAether) {
					long lastSync = lastRegenSyncTick.getOrDefault(player.getUUID(), Long.MIN_VALUE / 4);
					if (now - lastSync >= 20L) {
						lastRegenSyncTick.put(player.getUUID(), now);
						ProgressionService.sync(player);
					}
				}
			}
		}

		List<CastSession> snapshot = new ArrayList<>(activeSessions.values());
		for (CastSession session : snapshot) {
			if (activeSessions.get(session.playerId()) != session) {
				continue;
			}
			ServerPlayer player = session.caster();
			if (player.isRemoved() || !player.isAlive() || player.isSpectator()) {
				cancelInternal(session, "caster_invalid");
				continue;
			}
			if (player.getInventory().getSelectedSlot() != session.startHotbarSlot()) {
				cancelInternal(session, "slot_changed");
				continue;
			}
			WandTier tier = ModItems.tierOf(player.getMainHandItem()).orElse(null);
			if (tier == null || !canHoldSession(session, tier, balance)) {
				cancelInternal(session, "wand_removed");
				continue;
			}
			if (tier != session.startWandTier()) {
				cancelInternal(session, "tier_changed");
				continue;
			}
			if (now >= session.endGameTick()) {
				complete(session, player, now, config, balance);
			}
		}
	}

	private boolean canHold(Blueprint blueprint, WandTier tier, BalanceDefaults balance) {
		try {
			int weight = new CostModel(balance).weight(blueprint);
			return weight <= balance.caps(tier).weightCap();
		} catch (RuntimeException exception) {
			return false;
		}
	}

	private long gameTime(ServerPlayer player) {
		return player.level().getGameTime();
	}

	private void sendSync(
			ServerPlayer player,
			CastSession session,
			CastState state,
			String reason
	) {
		UUID sessionId = session == null ? new UUID(0L, 0L) : session.sessionId();
		UUID pageId = session == null ? null : session.pageId();
		long start = session == null ? gameTime(player) : session.startGameTick();
		long end = session == null ? start : session.endGameTick();
		int channel = session == null ? 0 : session.preview().channelTicks();
		int delay = session == null ? 0 : session.delayAddedTicks();
		sendSync(player, sessionId, pageId, state, start, end, channel, delay, reason);
	}

	private void sendSync(
			ServerPlayer player,
			UUID sessionId,
			UUID pageId,
			CastState state,
			long startGameTick,
			long endGameTick,
			int channelTicks,
			int delayTicks,
			String reason
	) {
		CastSession active = activeSessions.get(player.getUUID());
		CastMode mode = active == null ? CastMode.NORMAL : active.mode();
		int aetherCost = 0;
		int cooldownTicks = 0;
		boolean shoutAvailable = false;
		String shoutReason = "";
		if (active != null) {
			aetherCost = active.preview().aetherCost();
			cooldownTicks = active.preview().cooldownTicks();
			if (active.compiledSpell() != null) {
				ShoutProfile profile = ShoutRules.profile(active.compiledSpell(),
						VoiceSorcery.serverConfig(), active.startWandTier());
				shoutAvailable = profile.supported();
				shoutReason = profile.reason();
			}
		}
		try {
			ServerPlayNetworking.send(player, new CastSyncS2C(
					sessionId == null ? new UUID(0L, 0L) : sessionId,
					pageId == null ? new UUID(0L, 0L) : pageId,
					state,
					startGameTick,
					endGameTick,
					channelTicks,
					delayTicks,
					reason == null ? "" : reason,
					mode,
					aetherCost,
					cooldownTicks,
					shoutAvailable,
					shoutReason
			));
		} catch (RuntimeException exception) {
			VoiceSorcery.LOGGER.debug("Could not send cast sync to {}: {}", player.getUUID(), exception.getMessage());
		}
	}

	public Optional<CastSession> activeSession(ServerPlayer player) {
		return Optional.ofNullable(player == null ? null : activeSessions.get(player.getUUID()));
	}

	public Optional<Outcome> lastOutcome(ServerPlayer player) {
		return Optional.ofNullable(player == null ? null : lastOutcomes.get(player.getUUID()));
	}

	public int activeSessionCount() {
		return activeSessions.size();
	}

	public boolean tryRegisterProjectile(UUID ownerId) {
		int cap = VoiceSorcery.serverConfig().caps.maxProjectilesPerCaster;
		int current = liveProjectiles.getOrDefault(ownerId, 0);
		if (current >= cap) {
			return false;
		}
		liveProjectiles.put(ownerId, current + 1);
		return true;
	}

	public void releaseProjectile(UUID ownerId) {
		if (ownerId == null) {
			return;
		}
		Integer current = liveProjectiles.get(ownerId);
		if (current == null) {
			return;
		}
		if (current <= 1) {
			liveProjectiles.remove(ownerId);
		} else {
			liveProjectiles.put(ownerId, current - 1);
		}
	}

	public int liveProjectileCount(UUID ownerId) {
		return liveProjectiles.getOrDefault(ownerId, 0);
	}

	public void recordProjectileSpawned() {
		projectilesSpawned++;
	}

	public void recordSplitChildSpawned() {
		splitChildrenSpawned++;
	}

	/** Test helper: clear one player's active session without network sync noise. */
	public void clearActiveSessionsForTest() {
		Iterator<CastSession> iterator = activeSessions.values().iterator();
		while (iterator.hasNext()) {
			iterator.next();
			iterator.remove();
		}
	}
}
