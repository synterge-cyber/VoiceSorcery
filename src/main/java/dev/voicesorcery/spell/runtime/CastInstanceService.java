package dev.voicesorcery.spell.runtime;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.balance.BalanceDefaults;
import dev.voicesorcery.balance.SpellPower;
import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.network.FormVisualS2C;
import dev.voicesorcery.program.SpellDocument;
import dev.voicesorcery.program.compile.CompiledOp;
import dev.voicesorcery.program.compile.CompiledSpell;
import dev.voicesorcery.program.compile.CompileContext;
import dev.voicesorcery.program.compile.SpellCompiler;
import dev.voicesorcery.program.model.EffectNode;
import dev.voicesorcery.program.model.EmitterKind;
import dev.voicesorcery.program.model.EmitterNode;
import dev.voicesorcery.program.model.ProgramPort;
import dev.voicesorcery.program.model.ShapeKind;
import dev.voicesorcery.program.model.ShapeNode;
import dev.voicesorcery.program.model.TimingKind;
import dev.voicesorcery.program.model.TimingNode;
import dev.voicesorcery.program.model.TriggerKind;
import dev.voicesorcery.program.model.TriggerNode;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.progression.TrialService;
import dev.voicesorcery.spell.CastHits;
import dev.voicesorcery.spell.CastService;
import dev.voicesorcery.spell.EffectApplier;
import dev.voicesorcery.spell.FlickProjectile;
import dev.voicesorcery.spell.FormVisualEvents;
import dev.voicesorcery.spell.SeekTargeting;
import dev.voicesorcery.spell.SpellContext;
import dev.voicesorcery.spell.SpellFeedback;
import dev.voicesorcery.spell.SpellTargeting;
import dev.voicesorcery.spell.geometry.VortexMath;
import dev.voicesorcery.spell.forms.BeamForm;
import dev.voicesorcery.spell.forms.BlinkForm;
import dev.voicesorcery.spell.forms.ConeForm;
import dev.voicesorcery.spell.forms.FlickForm;
import dev.voicesorcery.spell.forms.WardForm;
import dev.voicesorcery.spell.geometry.BeamGeometry;
import dev.voicesorcery.spell.geometry.ConeGeometry;
import dev.voicesorcery.spell.geometry.SkyfallGeometry;
import dev.voicesorcery.spell.modifiers.DetonateModifier;
import dev.voicesorcery.spell.modifiers.PierceModifier;
import dev.voicesorcery.spell.plan.EffectiveValueNote;
import dev.voicesorcery.spell.plan.PlanResolver;
import dev.voicesorcery.spell.plan.ResolvedCastPlan;
import dev.voicesorcery.spell.plan.ResolvedOperation;
import dev.voicesorcery.spell.plan.SpellLimits;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Bounded cast-instance service owning deterministic scheduled work,
 * persistent anchors, trigger states, toll state, and lifecycle cleanup.
 * All work runs on the server thread with loaded-only entity queries.
 */
public final class CastInstanceService {
	private final CastService castService;
	private final ProgramScheduler scheduler = new ProgramScheduler();
	private final Map<UUID, CastInstance> instances = new LinkedHashMap<>();
	private final Map<Long, PersistentEmitter> anchors = new LinkedHashMap<>();
	private final Map<UUID, Map<String, TriggerState>> instanceTriggerStates = new HashMap<>();
	private @Nullable MinecraftServer lastServer;
	private long nextAnchorId = 1L;
	private long instancesStarted;
	private long instancesCompleted;
	private long instancesCancelled;
	private long totalTriggerFires;
	private long totalTasksExecuted;
	private int maxInstancesObserved;
	private int maxAnchorsObserved;
	private int maxTriggersObserved;
	private int maxTasksObserved;

	public CastInstanceService(CastService castService) {
		this.castService = castService;
	}

	public ProgramScheduler scheduler() {
		return scheduler;
	}

	public CastService castService() {
		return castService;
	}

	// ---------- Start / cast entry ----------

	public @Nullable CastInstance start(ServerPlayer caster, CompiledSpell compiled, WandTier tier,
			@Nullable UUID pageId, @Nullable UUID castId) {
		return start(caster, compiled, tier, pageId, castId, dev.voicesorcery.spell.CastMode.NORMAL, null);
	}

	public @Nullable CastInstance start(ServerPlayer caster, CompiledSpell compiled, WandTier tier,
			@Nullable UUID pageId, @Nullable UUID castId, dev.voicesorcery.spell.CastMode mode,
			@Nullable dev.voicesorcery.program.compile.ShoutProfile shoutProfile) {
		if (caster == null || compiled == null) {
			return null;
		}
		CompiledSpell executionSpell = compiled;
		if (dev.voicesorcery.spell.CastMode.fromNullable(mode) == dev.voicesorcery.spell.CastMode.SHOUT
				&& shoutProfile == null) {
			ServerConfig activeConfig = VoiceSorcery.serverConfig();
			var resolution = dev.voicesorcery.program.compile.ShoutRules.resolve(compiled,
					activeConfig == null ? new ServerConfig() : activeConfig, tier);
			if (!resolution.profile().supported() || resolution.resolved() == null) {
				return null;
			}
			shoutProfile = resolution.profile();
			executionSpell = resolution.resolved();
		}
		ServerConfig config = VoiceSorcery.serverConfig();
		if (config == null) {
			config = new ServerConfig();
		}
		scheduler.setMaxPending(config.caps.maxScheduledProgramTasks);
		if (caster.isRemoved() || !caster.isAlive() || caster.isSpectator()) {
			return null;
		}
		if (!(caster.level() instanceof ServerLevel level)) {
			return null;
		}
		lastServer = level.getServer();
		UUID ownerId = caster.getUUID();
		int perCaster = countInstancesForCaster(ownerId);
		int activePlanLimit = Math.min(config.caps.maxCastInstancesTotal, config.limits.maxActivePlans);
		if (instances.size() >= activePlanLimit
				|| perCaster >= config.caps.maxCastInstancesPerCaster) {
			VoiceSorcery.LOGGER.debug("Cast instance cap reached for {}; rejecting start", ownerId);
			return null;
		}
		double toll = executionSpell.costPlan().healthToll();
		if (toll > 0.0) {
			double floor = config.spells.programMinHealthAfterToll;
			double current = caster.getHealth();
			if (!Double.isFinite(toll) || current - toll < floor) {
				VoiceSorcery.LOGGER.debug("Health toll rejected for {}: health={} toll={} floor={}",
						ownerId, current, toll, floor);
				return null;
			}
			caster.setHealth((float) Math.max(floor, current - toll));
		}
		BalanceDefaults balance = config.toBalanceDefaults();
		SpellPower power;
		try {
			power = SpellPower.of(executionSpell, tier == null ? WandTier.APPRENTICE : tier, balance);
		} catch (RuntimeException exception) {
			return null;
		}
		UUID actualCastId = castId == null ? UUID.randomUUID() : castId;
		if (instances.containsKey(actualCastId)) {
			return null;
		}
		Vec3 direction = caster.getLookAngle();
		if (direction.lengthSqr() < 1.0E-8) {
			direction = new Vec3(0.0, 0.0, 1.0);
		}
		direction = direction.normalize();
		CastInstance instance = new CastInstance(
				actualCastId,
				ownerId,
				level.dimension(),
				executionSpell,
				power,
				caster.getEyePosition(),
				direction,
				pageId,
				level.getGameTime());
		instance.setCasterRef(caster);
		instance.setTollPaid(toll);
		instance.applyShoutProfile(shoutProfile,
				dev.voicesorcery.spell.CastMode.fromNullable(mode));
		ResolvedCastPlan resolvedPlan = PlanResolver.resolve(executionSpell, config);
		instance.setResolvedPlan(resolvedPlan);
		if (resolvedPlan.hasNotes() && caster != null) {
			for (EffectiveValueNote note : resolvedPlan.notes()) {
				VoiceSorcery.LOGGER.debug("Technical limit applied for {}: {}", actualCastId, note.describe());
			}
			SpellFeedback.actionBar(caster, "voicesorcery.cast.notice.technical_limit");
		}
		instances.put(actualCastId, instance);
		instancesStarted++;
		updateMaxima();
		ProgramRuntimeContext context = new ProgramRuntimeContext(
				level, caster, instance, config, balance,
				instance.origin(), instance.direction(), power, new CastHits(), 0, null, null);
		try {
			if (executionSpell.isLegacyBlueprint()) {
				executeLegacy(instance, context);
				completeIfIdle(instance);
			} else {
				CompiledOpExecutor.execute(this, context, executionSpell.entryOp());
				completeIfIdle(instance);
			}
		} catch (RuntimeException exception) {
			VoiceSorcery.LOGGER.warn("Cast instance {} failed: {}", actualCastId, exception.toString());
			failInstance(instance, CastInstance.State.FAILED);
		}
		updateMaxima();
		return instance;
	}

	public @Nullable CastInstance startDocument(ServerPlayer caster, SpellDocument document, WandTier tier,
			@Nullable UUID pageId, @Nullable UUID castId) {
		ServerConfig config = VoiceSorcery.serverConfig();
		CompileResultHolder holder = compile(document, config);
		if (holder.compiled() == null) {
			VoiceSorcery.LOGGER.debug("Debug graph cast rejected by validation: {}", holder.errors());
			return null;
		}
		return start(caster, holder.compiled(), tier, pageId, castId);
	}

	private record CompileResultHolder(@Nullable CompiledSpell compiled, String errors) {
	}

	private static CompileResultHolder compile(SpellDocument document, ServerConfig config) {
		ServerConfig cfg = config == null ? new ServerConfig() : config;
		var result = SpellCompiler.compile(document, new CompileContext(cfg.toBalanceDefaults(), cfg, null));
		return new CompileResultHolder(result.compiled(), result.errors().toString());
	}

	private void executeLegacy(CastInstance instance, ProgramRuntimeContext context) {
		CompiledSpell compiled = instance.compiledSpell();
		Blueprint blueprint = compiled.legacyBlueprint();
		if (blueprint == null) {
			return;
		}
		Blueprint canonical = blueprint.canonical();
		if (WordRegistry.AURA.equals(canonical.form()) || WordRegistry.ZONE.equals(canonical.form())
				|| WordRegistry.SIGIL.equals(canonical.form()) || WordRegistry.SKYFALL.equals(canonical.form())) {
			CompiledOpExecutor.execute(this, context, compiled.entryOp());
			completeIfIdle(instance);
			return;
		}
		ResolvedCastPlan legacyPlan = instance.resolvedPlan();
		ResolvedOperation legacyOperation = legacyPlan == null ? null : legacyPlan.primaryOperation();
		SpellContext spellContext = new SpellContext(
				context.level(), context.caster(), canonical, context.balance(), context.config(),
				context.origin(), context.direction(), context.power(), instance.pageId(), instance.castId(),
				new CastHits(), instance.shoutRadiusMultiplier(), instance.shoutKnockbackMultiplier(),
				legacyPlan, legacyOperation);
		CompiledOp root = compiled.entryOp();
		if (root instanceof CompiledOp.TimingOp timingRoot
				&& containsTrigger(timingRoot, TriggerKind.ON_DAMAGE_TAKEN)) {
			new WardForm().cast(spellContext);
			return;
		}
		CompiledOp.EmitterOp emitter = findFirstEmitter(root);
		if (emitter == null) {
			return;
		}
		switch (emitter.node().kind()) {
			case PROJECTILE -> new FlickForm().cast(spellContext);
			case BEAM -> new BeamForm().cast(spellContext);
			case CONE -> new ConeForm().cast(spellContext);
			case TELEPORT -> new BlinkForm().cast(spellContext);
			default -> {
			}
		}
	}

	private static boolean containsTrigger(CompiledOp op, TriggerKind kind) {
		if (op instanceof CompiledOp.TriggerOp trigger && trigger.node().kind() == kind) {
			return true;
		}
		for (CompiledOp.Child child : op.children()) {
			if (containsTrigger(child.op(), kind)) {
				return true;
			}
		}
		return false;
	}

	private static @Nullable CompiledOp.EmitterOp findFirstEmitter(CompiledOp op) {
		if (op instanceof CompiledOp.EmitterOp emitter) {
			return emitter;
		}
		for (CompiledOp.Child child : op.children()) {
			CompiledOp.EmitterOp found = findFirstEmitter(child.op());
			if (found != null) {
				return found;
			}
		}
		return null;
	}

	// ---------- Tick / timers / anchors ----------

	public void tick(MinecraftServer server, long now) {
		if (server == null) {
			return;
		}
		lastServer = server;
		ServerConfig config = VoiceSorcery.serverConfig();
		if (config == null) {
			config = new ServerConfig();
		}
		scheduler.setMaxPending(config.caps.maxScheduledProgramTasks);
		scheduler.drainDue(now, Math.max(1, config.caps.maxProgramTasksPerTick), task -> {
			CastInstance instance = instances.get(task.castId());
			if (instance == null || !instance.active()) {
				return;
			}
			totalTasksExecuted++;
			try {
				task.action().run(now);
			} catch (RuntimeException exception) {
				VoiceSorcery.LOGGER.warn("Scheduled program task failed for {}: {}", instance.castId(),
						exception.toString());
				failInstance(instance, CastInstance.State.FAILED);
			}
			completeIfIdle(instance);
		});
		tickAnchors(server, now, config);
		upkeepInstances(server, now);
		updateMaxima();
	}

	private void tickAnchors(MinecraftServer server, long now, ServerConfig config) {
		if (anchors.isEmpty()) {
			return;
		}
		List<PersistentEmitter> snapshot = new ArrayList<>(anchors.values());
		for (PersistentEmitter anchor : snapshot) {
			if (!anchor.active()) {
				continue;
			}
			CastInstance instance = instances.get(anchor.castId());
			if (instance == null || !instance.active()) {
				removeAnchor(anchor, false);
				continue;
			}
			ServerLevel level = server.getLevel(anchor.dimension());
			if (level == null) {
				removeAnchor(anchor, false);
				continue;
			}
			ServerPlayer owner = resolveOwner(server, instance);
			if (owner == null || owner.level() != level) {
				cancelInstance(instance.castId(), CastInstance.State.CANCELLED, false);
				continue;
			}
			if (anchor.kind() == EmitterKind.ZONE || anchor.kind() == EmitterKind.SIGIL) {
				Vec3 fixed = anchor.fixedCenter();
				if (fixed == null || !level.hasChunkAt(BlockPos.containing(fixed))) {
					removeAnchor(anchor, false);
					continue;
				}
			}
			if (anchor.kind() == EmitterKind.SIGIL && !anchor.isArmed(now)) {
				continue;
			}
			if (now >= anchor.expiryTick()) {
				fireAnchorExpiry(server, instance, owner, anchor, level, now, config);
				removeAnchor(anchor, false);
				completeIfIdle(instance);
				continue;
			}
			if (now >= anchor.nextPulseTick()) {
				runAnchorPulse(server, instance, owner, anchor, level, now, config);
				if (!anchor.active()) {
					completeIfIdle(instance);
					continue;
				}
				long next = anchor.nextPulseTick() + anchor.intervalTicks();
				if (next <= now) {
					next = now + anchor.intervalTicks();
				}
				anchor.setNextPulseTick(next);
			}
		}
	}

	private void upkeepInstances(MinecraftServer server, long now) {
		List<CastInstance> snapshot = new ArrayList<>(instances.values());
		for (CastInstance instance : snapshot) {
			if (!instance.active()) {
				removeInstance(instance);
				continue;
			}
			ServerPlayer owner = resolveOwner(server, instance);
			if (owner == null) {
				cancelInstance(instance.castId(), CastInstance.State.CANCELLED, false);
				continue;
			}
			completeIfIdle(instance);
		}
	}

	private void completeIfIdle(CastInstance instance) {
		if (instance == null || !instance.active()) {
			return;
		}
		boolean hasAnchor = anchors.values().stream().anyMatch(anchor -> anchor.active()
				&& instance.castId().equals(anchor.castId()));
		boolean hasTask = scheduler.pendingForCast(instance.castId()) > 0;
		if (!hasAnchor && !hasTask) {
			instance.setActiveTriggers(0);
			instance.setState(CastInstance.State.COMPLETED);
			instancesCompleted++;
			removeInstance(instance);
			instanceTriggerStates.remove(instance.castId());
		}
	}

	private void removeInstance(CastInstance instance) {
		instances.remove(instance.castId(), instance);
	}

	private void failInstance(CastInstance instance, CastInstance.State state) {
		cancelInstance(instance.castId(), state, false);
	}

	public boolean cancelInstance(UUID castId, CastInstance.State state, boolean fireExpiry) {
		if (castId == null) {
			return false;
		}
		CastInstance instance = instances.remove(castId);
		if (instance == null) {
			return false;
		}
		instance.setActiveTriggers(0);
		instance.setState(state);
		scheduler.clearForCast(castId);
		List<PersistentEmitter> owned = new ArrayList<>();
		for (PersistentEmitter anchor : anchors.values()) {
			if (castId.equals(anchor.castId())) {
				owned.add(anchor);
			}
		}
		for (PersistentEmitter anchor : owned) {
			removeAnchor(anchor, fireExpiry);
		}
		instanceTriggerStates.remove(castId);
		if (state == CastInstance.State.CANCELLED || state == CastInstance.State.EXPIRED) {
			instancesCancelled++;
		}
		return true;
	}

	private void removeAnchor(PersistentEmitter anchor, boolean fireExpiry) {
		if (anchor == null || !anchor.active()) {
			return;
		}
		emitAnchorEnd(anchor);
		anchor.deactivate();
		anchors.remove(anchor.anchorId(), anchor);
		anchor.triggerStates().clear();
	}

	private void emitAnchorEnd(PersistentEmitter anchor) {
		if (anchor == null || lastServer == null) {
			return;
		}
		if (anchor.kind() != EmitterKind.ZONE && anchor.kind() != EmitterKind.SIGIL
				&& anchor.kind() != EmitterKind.AURA) {
			return;
		}
		try {
			ServerLevel level = lastServer.getLevel(anchor.dimension());
			if (level == null) {
				return;
			}
			Vec3 center;
			if (anchor.kind() == EmitterKind.AURA) {
				ServerPlayer owner = lastServer.getPlayerList().getPlayer(anchor.ownerId());
				if (owner == null || owner.isRemoved()) {
					return;
				}
				center = anchorCenter(anchor, owner);
			} else {
				center = anchor.fixedCenter();
			}
			if (center == null) {
				return;
			}
			double extent = anchor.visualRadius();
			Vec3 emitCenter = center;
			if (anchor.kind() == EmitterKind.AURA) {
				FormVisualEvents.sendNearby(level, emitCenter, () -> FormVisualEvents.auraEnd(
						anchor.anchorId(), anchor.visualEffect(), anchor.visualMutation(), emitCenter,
						anchor.visualRadius(), anchor.visualWeight(), anchor.visualMagnitude()), extent);
			} else {
				String form = anchorForm(anchor.kind());
				FormVisualEvents.sendNearby(level, emitCenter, () -> FormVisualEvents.anchorEnd(
						anchor.anchorId(), form, anchor.visualEffect(), anchor.visualMutation(), emitCenter,
						anchor.visualRadius(), anchor.visualWeight(), anchor.visualMagnitude()), extent);
			}
		} catch (RuntimeException exception) {
			VoiceSorcery.LOGGER.debug("Could not emit anchor end visual: {}", exception.getMessage());
		}
	}

	private static String anchorForm(EmitterKind kind) {
		return kind == EmitterKind.SIGIL ? "sigil" : kind == EmitterKind.ZONE ? "zone"
				: kind == EmitterKind.AURA ? "aura" : "";
	}

	private boolean schedule(CastInstance instance, long dueTick, ScheduledProgramTask.ProgramTask task) {
		if (instance == null || !instance.active()) {
			return false;
		}
		ServerConfig activeConfig = VoiceSorcery.serverConfig();
		int taskLimit = Math.min(instance.compiledSpell().limits().maxScheduledProgramTasks(),
				SpellLimits.from(activeConfig).maxScheduledTasks());
		scheduler.setMaxPending(taskLimit);
		boolean accepted = scheduler.schedule(dueTick, instance.castId(), task);
		if (!accepted) {
			VoiceSorcery.LOGGER.debug("Program task budget rejected schedule for {} due={}", instance.castId(), dueTick);
			SpellFeedback.actionBar(instance.casterRef(), "voicesorcery.cast.notice.task_limit");
			failInstance(instance, CastInstance.State.FAILED);
			return false;
		}
		updateMaxima();
		return true;
	}

	// ---------- Op execution ----------

	public void executeCompiled(ProgramRuntimeContext context, CompiledOp op) {
		executeOp(context, op, null, null, 1);
	}

	private void executeOp(ProgramRuntimeContext ctx, CompiledOp op, @Nullable ShapeNode activeShape,
			@Nullable Vec3 anchorCenter, int targetCap) {
		if (ctx == null || op == null || ctx.instance() == null || !ctx.instance().active()) {
			return;
		}
		if (ctx.depth() > ctx.instance().compiledSpell().limits().maxTriggerDepth() + 4) {
			VoiceSorcery.LOGGER.debug("Program depth cap reached for {}", ctx.instance().castId());
			return;
		}
		ctx.instance().incrementExecutedOps();
		switch (op) {
			case CompiledOp.CostOp ignored -> {
			}
			case CompiledOp.TriggerOp ignored -> {
				// Trigger actions only fire from their source event.
			}
			case CompiledOp.ShapeOp shapeOp -> {
				ShapeNode shape = shapeOp.node();
				ResolvedCastPlan plan = ctx.instance().resolvedPlan();
				ResolvedOperation resolved = plan == null ? null : plan.operationForShape(shape.id());
				if (resolved != null && resolved.radius() != shape.radius()) {
					shape = new ShapeNode(shape.id(), shape.kind(), resolved.radius(), shape.range(),
							shape.halfAngleDegrees(), shape.length(), shape.width(), shape.directionMode());
				}
				Vec3 center = anchorCenter != null ? anchorCenter : defaultCenter(ctx, shape);
				int shapeCap = shapeTargetCap(shape, ctx.config(), targetCap);
				for (CompiledOp.Child child : shapeOp.children()) {
					if (child.port() == ProgramPort.ACTION || child.port() == ProgramPort.NEXT) {
						executeOp(ctx, child.op(), shape, center, shapeCap);
					}
				}
			}
			case CompiledOp.EffectOp effectOp -> executeEffect(ctx, effectOp, activeShape, anchorCenter, targetCap);
			case CompiledOp.TimingOp timingOp -> executeTiming(ctx, timingOp, activeShape, anchorCenter, targetCap);
			case CompiledOp.EmitterOp emitterOp -> executeEmitter(ctx, emitterOp, activeShape, anchorCenter, targetCap);
		}
	}

	private Vec3 defaultCenter(ProgramRuntimeContext ctx, ShapeNode shape) {
		if (shape.kind() == ShapeKind.SELF) {
			return EffectApplier.bodyCenter(ctx.caster());
		}
		return ctx.origin();
	}

	private void executeEmitter(ProgramRuntimeContext ctx, CompiledOp.EmitterOp emitterOp,
			@Nullable ShapeNode inheritedShape, @Nullable Vec3 anchorCenter, int targetCap) {
		EmitterNode emitter = emitterOp.node();
		CompiledOp.ShapeOp shapeChild = findShapeChild(emitterOp);
		ShapeNode shape = shapeChild != null ? shapeChild.node() : inheritedShape;
		ShapeNode effectiveShape = shape != null ? shape : defaultShapeFor(emitter);
		ResolvedCastPlan plan = ctx.instance().resolvedPlan();
		ResolvedOperation resolvedOp = plan == null ? null : plan.operation(emitterOp.nodeId());
		if (resolvedOp != null && effectiveShape.radius() != resolvedOp.radius()) {
			effectiveShape = new ShapeNode(effectiveShape.id(), effectiveShape.kind(),
					resolvedOp.radius(), effectiveShape.range(), effectiveShape.halfAngleDegrees(),
					effectiveShape.length(), effectiveShape.width(), effectiveShape.directionMode());
		}
		Vec3 center = anchorCenter != null ? anchorCenter : ctx.origin();
		int effectiveTargetCap = Math.max(1, targetCap <= 1 ? emitter.maxTargets() : targetCap);
		Vec3 seekAim = null;
		if (effectiveShape.kind() == ShapeKind.SEEK) {
			Blueprint seekTemplate = new Blueprint(1, WordRegistry.FLICK, null, List.of(), 0, 0, null);
			SpellContext seekContext = new SpellContext(ctx.level(), ctx.caster(), seekTemplate, ctx.balance(),
					ctx.config(), ctx.origin(), ctx.direction(), ctx.power(), ctx.instance().pageId(),
					ctx.instance().castId(), new CastHits());
			Optional<SeekTargeting.Lock> lock = SeekTargeting.selectLock(seekContext, ctx.origin(), effectiveShape.range());
			if (lock.isEmpty()) {
				return;
			}
			seekAim = lock.get().point();
			Vec3 toward = seekAim.subtract(ctx.origin());
			if (toward.lengthSqr() > 1.0E-8) {
				ctx = ctx.withOriginDirection(ctx.origin(), toward.normalize());
			}
		}
		switch (emitter.kind()) {
			case PROJECTILE -> {
				CompiledOp.TimingOp persist = findPersistTiming(emitterOp);
				if (persist != null) {
					createAnchor(ctx, emitterOp, shapeChild, persist, null, effectiveShape, effectiveTargetCap);
				} else {
					executeProjectile(ctx, emitterOp, shapeChild, effectiveShape, effectiveTargetCap);
				}
			}
			case BEAM, CONE -> {
				for (CompiledOp.Child child : emitterOp.children()) {
					if (child.port() == ProgramPort.TIMING && child.op() instanceof CompiledOp.TimingOp timing
							&& timing.node().kind() != TimingKind.PERSIST) {
						executeOp(ctx, timing, effectiveShape, center, effectiveTargetCap);
					}
				}
				List<CompiledOp> actions = collectActions(emitterOp, shapeChild, null);
				for (CompiledOp action : actions) {
					executeOp(ctx, action, effectiveShape, center, effectiveTargetCap);
				}
				if (resolvedOp != null && resolvedOp.burst().enabled()) {
					Vec3 burstCenter = center;
					if (emitter.kind() == EmitterKind.BEAM) {
						double maxLength = Math.max(0.1, effectiveShape.length() > 0.0 ? effectiveShape.length()
								: Math.max(effectiveShape.range(), emitter.range() > 0.0 ? emitter.range() : 12.0));
						Vec3 dir = ctx.direction().lengthSqr() > 1.0E-8 ? ctx.direction().normalize() : new Vec3(0.0, 0.0, 1.0);
						burstCenter = resolveProgramBeamEndpoint(ctx.level(), ctx.caster(), center, dir, maxLength);
					} else {
						double range = Math.max(0.1, effectiveShape.range() > 0.0 ? effectiveShape.range() : 4.0);
						Vec3 dir = ctx.direction().lengthSqr() > 1.0E-8 ? ctx.direction().normalize() : new Vec3(0.0, 0.0, 1.0);
						burstCenter = center.add(dir.scale(range));
					}
					applyResolvedBurst(ctx, burstCenter, null, resolvedOp.burst().radius(), findFirstEffect(actions));
				}
				fireImpactTriggers(ctx, emitterOp, shapeChild, effectiveShape, center, null);
				emitProgramBeamOrCone(ctx, emitter.kind(), effectiveShape, center, actions, plan, resolvedOp);
			}
			case ZONE, AURA, SIGIL -> {
				CompiledOp.TimingOp persist = findPersistTiming(emitterOp);
				createAnchor(ctx, emitterOp, shapeChild, persist, null, effectiveShape, effectiveTargetCap);
			}
			case SKYFALL -> executeSkyfall(ctx, emitterOp, shapeChild, effectiveShape, effectiveTargetCap, seekAim);
			case TELEPORT -> executeTeleport(ctx, emitterOp, shapeChild, effectiveTargetCap);
		}
	}

	private void emitProgramBeamOrCone(ProgramRuntimeContext ctx, EmitterKind kind, ShapeNode shape, Vec3 center,
			List<CompiledOp> actions, @Nullable ResolvedCastPlan plan, @Nullable ResolvedOperation resolvedOp) {
		ServerLevel level = ctx.level();
		if (level == null || center == null || shape == null) {
			return;
		}
		EffectNode visualEffectNode = findVisualEffect(null, actions);
		Identifier effectId = visualEffectNode == null ? null : visualEffectNode.effect();
		Identifier mutationId = visualEffectNode == null ? null : visualEffectNode.mutation();
		Vec3 direction = ctx.direction();
		if (direction == null || direction.lengthSqr() < 1.0E-8) {
			direction = ctx.caster() == null ? new Vec3(0.0, 0.0, 1.0) : ctx.caster().getLookAngle();
		}
		if (direction == null || direction.lengthSqr() < 1.0E-8) {
			direction = new Vec3(0.0, 0.0, 1.0);
		}
		direction = direction.normalize();
		int weight = plan == null || plan.cost() == null ? 0 : plan.cost().weight();
		double magnitude = resolvedOp != null ? resolvedOp.visualMagnitude()
				: plan == null ? 0.0 : plan.visualMagnitude();
		if (kind == EmitterKind.BEAM) {
			double maxLength = Math.max(0.1, shape.length() > 0.0 ? shape.length()
					: shape.range() > 0.0 ? shape.range() : 12.0);
			Vec3 endpoint = resolveProgramBeamEndpoint(level, ctx.caster(), center, direction, maxLength);
			double extent = center.distanceTo(endpoint);
			long visualId = FormVisualEvents.nextVisualId();
			int casterEntityId = ctx.caster() == null ? -1 : ctx.caster().getId();
			FormVisualEvents.sendBeam(level, center, endpoint, () -> FormVisualEvents.beam(
					visualId, effectId, mutationId, center, endpoint, 0, weight, magnitude,
					casterEntityId), extent);
			double impactRadius = resolvedOp == null ? 0.0
					: resolvedOp.burst().enabled() ? resolvedOp.burst().radius() : resolvedOp.radius();
			long impactId = FormVisualEvents.nextVisualId();
			Vec3 impactPoint = endpoint;
			FormVisualEvents.sendNearby(level, impactPoint, () -> FormVisualEvents.beamImpact(
					impactId, effectId, mutationId, impactPoint, impactRadius, 0, weight, magnitude),
					Math.max(extent, impactRadius));
			if (resolvedOp != null && resolvedOp.maxTargets() > 1) {
				PierceModifier.emitPierceVisual(level, effectId, mutationId, impactPoint, direction,
						Math.max(resolvedOp.width(), impactRadius), resolvedOp.maxTargets(),
						weight, magnitude);
			}
		} else if (kind == EmitterKind.CONE) {
			double range = Math.max(0.1, resolvedOp != null && resolvedOp.range() > 0.0
					? resolvedOp.range()
					: shape.range() > 0.0 ? shape.range() : 4.0);
			double halfAngle = Math.max(0.0, Math.min(90.0,
					resolvedOp != null && resolvedOp.halfAngleDegrees() > 0.0
							? resolvedOp.halfAngleDegrees()
							: shape.halfAngleDegrees() > 0.0 ? shape.halfAngleDegrees() : 30.0));
			Vec3 coneDirection = direction;
			Vec3 endpoint = center.add(coneDirection.scale(range));
			double impactRadius = resolvedOp != null && resolvedOp.burst().enabled()
					? resolvedOp.burst().radius() : 0.0;
			long visualId = FormVisualEvents.nextVisualId();
			FormVisualEvents.sendNearby(level, center, () -> FormVisualEvents.cone(
					visualId, effectId, mutationId, center, coneDirection, range, halfAngle, 0,
					weight, magnitude), range);
			FormVisualEvents.sendNearby(level, endpoint, () -> FormVisualEvents.coneImpact(
					visualId, effectId, mutationId, endpoint, impactRadius, 0, weight, magnitude),
					range);
		}
	}

	private static Vec3 resolveProgramBeamEndpoint(ServerLevel level, @Nullable ServerPlayer caster, Vec3 origin,
			Vec3 direction, double maxLength) {
		double loaded = BeamGeometry.loadedRayLength(
				point -> level.hasChunkAt(BlockPos.containing(point)),
				origin, direction, maxLength, 0.5);
		if (loaded <= 0.0) {
			return origin;
		}
		Vec3 loadedEnd = origin.add(direction.scale(loaded));
		BlockHitResult hit = level.clip(new ClipContext(origin, loadedEnd, ClipContext.Block.COLLIDER,
				ClipContext.Fluid.NONE, caster));
		if (hit.getType() != HitResult.Type.MISS) {
			return hit.getLocation();
		}
		return loadedEnd;
	}

	private ShapeNode defaultShapeFor(EmitterNode emitter) {
		return switch (emitter.kind()) {
			case BEAM -> new ShapeNode("shape", ShapeKind.LINE, emitter.radius(),
					emitter.range() > 0.0 ? emitter.range() : 12.0, 0.0,
					emitter.range() > 0.0 ? emitter.range() : 12.0,
					Math.max(0.35, emitter.hitRadius() * 2.0), "aim");
			case CONE -> new ShapeNode("shape", ShapeKind.CONE, emitter.radius(),
					emitter.range() > 0.0 ? emitter.range() : 4.0,
					emitter.halfAngleDegrees() > 0.0 ? emitter.halfAngleDegrees() : 30.0,
					emitter.range() > 0.0 ? emitter.range() : 4.0, 0.0, "aim");
			case ZONE, SKYFALL -> new ShapeNode("shape", ShapeKind.SPHERE,
					emitter.radius() > 0.0 ? emitter.radius() : 2.0, 0.0, 0.0, 0.0, 0.0, "aim");
			case AURA -> new ShapeNode("shape", ShapeKind.SELF,
					emitter.radius() > 0.0 ? emitter.radius() : 3.0, 0.0, 0.0, 0.0, 0.0, "self");
			case TELEPORT -> new ShapeNode("shape", ShapeKind.SELF, emitter.radius(), 0.0, 0.0, 0.0, 0.0, "self");
			case PROJECTILE -> new ShapeNode("shape", ShapeKind.POINT, emitter.radius(), 0.0, 0.0, 0.0, 0.0, "aim");
			case SIGIL -> new ShapeNode("shape", ShapeKind.ZONE,
					emitter.radius() > 0.0 ? emitter.radius() : 2.5, emitter.range(), 0.0, 0.0, 0.0, "aim");
		};
	}

	private void executeTiming(ProgramRuntimeContext ctx, CompiledOp.TimingOp timingOp, @Nullable ShapeNode activeShape,
			@Nullable Vec3 anchorCenter, int targetCap) {
		TimingNode timing = timingOp.node();
		Vec3 center = anchorCenter != null ? anchorCenter : ctx.origin();
		List<CompiledOp> actions = new ArrayList<>();
		for (CompiledOp.Child child : timingOp.children()) {
			if (child.port() == ProgramPort.NEXT || child.port() == ProgramPort.ACTION) {
				actions.add(child.op());
			}
		}
		long now = ctx.level().getGameTime();
		switch (timing.kind()) {
			case INSTANT -> {
				for (CompiledOp action : actions) {
					executeOp(ctx, action, activeShape, center, targetCap);
				}
			}
			case DELAY, CHARGE -> {
				long due = now + Math.max(1, timing.ticks());
				scheduleForContext(ctx, due, activeShape, center, targetCap, actions);
			}
			case REPEAT -> {
				int count = Math.max(1, timing.count());
				int interval = Math.max(1, timing.intervalTicks());
				ProgramRuntimeContext first = ctx.withHits(new CastHits());
				for (CompiledOp action : actions) {
					executeOp(first, action, activeShape, center, targetCap);
				}
				for (int i = 1; i < count; i++) {
					long due = now + (long) i * interval;
					if (!scheduleForContext(ctx, due, activeShape, center, targetCap, actions)) {
						break;
					}
				}
			}
			case PERSIST -> {
				createAnchor(ctx, timingOp, findShapeChild(timingOp), null, timing, activeShape, targetCap);
			}
		}
	}

	private boolean scheduleForContext(ProgramRuntimeContext ctx, long due, @Nullable ShapeNode activeShape,
			Vec3 center, int targetCap, List<CompiledOp> actions) {
		return scheduleForContext(ctx, due, activeShape, center, targetCap, actions, null);
	}

	private boolean scheduleForContext(ProgramRuntimeContext ctx, long due, @Nullable ShapeNode activeShape,
			Vec3 center, int targetCap, List<CompiledOp> actions, @Nullable Runnable afterActions) {
		CastInstance instance = ctx.instance();
		ProgramRuntimeContext base = ctx;
		return schedule(instance, due, nowTick -> {
			CastInstance current = instances.get(instance.castId());
			if (current == null || !current.active()) {
				return;
			}
			ServerPlayer caster = current.casterRef();
			if (caster == null || caster.isRemoved() || !caster.isAlive() || caster.isSpectator()) {
				cancelInstance(current.castId(), CastInstance.State.CANCELLED, false);
				return;
			}
			if (!(caster.level() instanceof ServerLevel level) || !level.dimension().equals(current.dimension())) {
				cancelInstance(current.castId(), CastInstance.State.CANCELLED, false);
				return;
			}
			ServerConfig config = VoiceSorcery.serverConfig();
			ProgramRuntimeContext fresh = new ProgramRuntimeContext(
					level, caster, current, config, config.toBalanceDefaults(),
					base.origin(), base.direction(), base.power(), new CastHits(), base.depth(),
					base.eventTarget(), base.anchor());
			for (CompiledOp action : actions) {
				executeOp(fresh, action, activeShape, center, targetCap);
			}
			if (afterActions != null) {
				afterActions.run();
			}
		});
	}

	private void executeSkyfall(ProgramRuntimeContext ctx, CompiledOp.EmitterOp emitterOp,
			@Nullable CompiledOp.ShapeOp shapeChild, ShapeNode shape, int targetCap, @Nullable Vec3 overrideAim) {
		EmitterNode emitter = emitterOp.node();
		Vec3 aim = overrideAim != null ? overrideAim : resolveAimPoint(ctx, emitter, shape);
		if (aim == null) {
			return;
		}
		List<CompiledOp> actions = collectActions(emitterOp, shapeChild, null);
		List<CompiledOp> vortexActions = new ArrayList<>();
		List<CompiledOp> impactActions = new ArrayList<>();
		for (CompiledOp action : actions) {
			if (isVortexEffectAction(action)) {
				vortexActions.add(action);
			} else {
				impactActions.add(action);
			}
		}
		boolean vortexField = !vortexActions.isEmpty();
		int maxTasks = SpellLimits.from(ctx.config()).maxScheduledTasks();
		int maxCount = vortexField ? Math.max(1, maxTasks / 2) : maxTasks + 1;
		int count = Math.max(1, Math.min(emitter.count(), maxCount));
		long now = ctx.level().getGameTime();
		int spacingTicks = SkyfallGeometry.IMPACT_INTERVAL_TICKS;
		double spacingBlocks = Math.max(0.0, emitter.spacing());
		long visualId = FormVisualEvents.nextVisualId();
		EffectNode visualEffectNode = findVisualEffect(null, actions);
		Identifier visualEffect = visualEffectNode == null ? null : visualEffectNode.effect();
		Identifier visualMutation = visualEffectNode == null ? null : visualEffectNode.mutation();
		ResolvedCastPlan plan = ctx.instance().resolvedPlan();
		ResolvedOperation resolvedOp = plan == null ? null : plan.operation(emitterOp.nodeId());
		if (visualEffect == null && resolvedOp != null) {
			visualEffect = resolvedOp.effect();
			visualMutation = resolvedOp.mutation();
		}
		double resolvedRadius = resolvedOp != null && resolvedOp.radius() > 0.0
				? resolvedOp.radius() : 0.0;
		double visualRadius = Math.max(0.1, Math.min(FormVisualS2C.MAX_RADIUS,
				resolvedRadius > 0.0 ? resolvedRadius
						: emitter.radius() > 0.0 ? emitter.radius()
						: shape.radius() > 0.0 ? shape.radius() : 2.0));
		int visualWeight = plan == null || plan.cost() == null ? 0 : plan.cost().weight();
		double visualMagnitude = resolvedOp != null ? resolvedOp.visualMagnitude()
				: plan != null ? plan.visualMagnitude() : 0.0;
		int visualDuration = vortexField
				? Math.max(10, SkyfallGeometry.vortexFieldDurationTicks(count) + 10)
				: Math.max(10, (count - 1) * spacingTicks + 10);
		ServerLevel visualLevel = ctx.level();
		double emitVisualRadius = visualRadius;
		int emitVisualWeight = visualWeight;
		double emitVisualMagnitude = visualMagnitude;
		Identifier emitEffect = visualEffect;
		Identifier emitMutation = visualMutation;
		FormVisualEvents.sendNearby(visualLevel, aim, () -> FormVisualEvents.skyfallStart(
				visualId, emitEffect, emitMutation, aim, emitVisualRadius, spacingBlocks,
				visualDuration, 0, spacingTicks, count, emitVisualWeight, emitVisualMagnitude),
				emitVisualRadius);
		Set<UUID> vortexCrushClaims = new HashSet<>();
		Runnable vortexPulseVisual = vortexField
				? () -> FormVisualEvents.sendNearby(visualLevel, aim, () -> FormVisualEvents.anchorPulse(
						visualId, "skyfall", emitEffect, emitMutation, aim, emitVisualRadius,
						spacingTicks, emitVisualWeight, emitVisualMagnitude), emitVisualRadius)
				: null;
		for (int i = 0; i < count; i++) {
			Vec3 impact = SkyfallGeometry.impactPoint(aim, i, count, spacingBlocks);
			long due = now + (long) i * spacingTicks;
			double burstRadius = resolvedOp != null && resolvedOp.burst().enabled()
					? resolvedOp.burst().radius() : 0.0;
			if (i == 0) {
				executeSkyfallImpact(ctx, impactActions, actions, shape, impact, targetCap, burstRadius);
				FormVisualEvents.sendNearby(visualLevel, impact, () -> FormVisualEvents.skyfallImpact(
						visualId, emitEffect, emitMutation, impact, emitVisualRadius, count,
						emitVisualWeight, emitVisualMagnitude), emitVisualRadius);
			} else {
				Vec3 landingPoint = impact;
				if (!scheduleSkyfallForContext(ctx, due, shape, impact, targetCap, impactActions, actions,
						burstRadius, () ->
						FormVisualEvents.sendNearby(visualLevel, landingPoint,
								() -> FormVisualEvents.skyfallImpact(visualId, emitEffect,
										emitMutation, landingPoint, emitVisualRadius, count,
										emitVisualWeight, emitVisualMagnitude), emitVisualRadius))) {
					break;
				}
			}
		}
		if (vortexField && ctx.instance().active()) {
			int pulseCount = SkyfallGeometry.vortexFieldPulseCount(count);
			executeSkyfallVortexPulse(ctx, vortexActions, shape, aim, targetCap, vortexCrushClaims);
			if (vortexPulseVisual != null) {
				vortexPulseVisual.run();
			}
			for (int pulse = 1; pulse < pulseCount; pulse++) {
				long due = now + (long) pulse * spacingTicks;
				if (!scheduleSkyfallVortexPulseForContext(ctx, due, shape, aim, targetCap, vortexActions,
						vortexCrushClaims, vortexPulseVisual)) {
					break;
				}
			}
		}
	}

	private static boolean isVortexEffectAction(CompiledOp op) {
		return op instanceof CompiledOp.EffectOp effectOp && WordRegistry.VORTEX.equals(effectOp.node().effect());
	}

	private void executeSkyfallImpact(ProgramRuntimeContext ctx, List<CompiledOp> impactActions,
			List<CompiledOp> allActions, ShapeNode shape, Vec3 impact, int targetCap, double burstRadius) {
		ProgramRuntimeContext fresh = ctx.withHits(CastHits.volleyImpact())
				.withOriginDirection(impact, new Vec3(0.0, -1.0, 0.0));
		for (CompiledOp action : impactActions) {
			executeOp(fresh, action, shape, impact, targetCap);
		}
		if (burstRadius > 0.0) {
			applyResolvedBurst(fresh, impact, null, burstRadius, findFirstEffect(allActions));
		}
		if (fresh.level().hasChunkAt(BlockPos.containing(impact))) {
			SpellFeedback.send(fresh.level(), impact, "quake_pulse", WordRegistry.QUAKE);
			ResolvedCastPlan plan = fresh.instance() == null ? null : fresh.instance().resolvedPlan();
			int weight = plan == null || plan.cost() == null ? 0 : plan.cost().weight();
			double magnitude = plan != null ? plan.visualMagnitude() : 0.0;
			double pulseRadius = burstRadius > 0.0 ? burstRadius
					: Math.max(0.5, shape != null && shape.radius() > 0.0 ? shape.radius() : 2.0);
			long pulseVisualId = FormVisualEvents.nextVisualId();
			Vec3 pulseCenter = impact;
			FormVisualEvents.sendNearby(fresh.level(), pulseCenter, () -> FormVisualEvents.anchorPulse(
					pulseVisualId, "zone", WordRegistry.QUAKE, null, pulseCenter, pulseRadius, 20,
					weight, magnitude), pulseRadius);
		}
	}

	private boolean scheduleSkyfallForContext(ProgramRuntimeContext ctx, long due, ShapeNode shape, Vec3 impact,
			int targetCap, List<CompiledOp> impactActions, List<CompiledOp> allActions, double burstRadius,
			@Nullable Runnable afterActions) {
		CastInstance instance = ctx.instance();
		ProgramRuntimeContext base = ctx;
		return schedule(instance, due, nowTick -> {
			CastInstance current = instances.get(instance.castId());
			if (current == null || !current.active()) {
				return;
			}
			ServerPlayer caster = current.casterRef();
			if (caster == null || caster.isRemoved() || !caster.isAlive() || caster.isSpectator()) {
				cancelInstance(current.castId(), CastInstance.State.CANCELLED, false);
				return;
			}
			if (!(caster.level() instanceof ServerLevel level) || !level.dimension().equals(current.dimension())) {
				cancelInstance(current.castId(), CastInstance.State.CANCELLED, false);
				return;
			}
			ServerConfig config = VoiceSorcery.serverConfig();
			ProgramRuntimeContext fresh = new ProgramRuntimeContext(
					level, caster, current, config, config.toBalanceDefaults(),
					base.origin(), base.direction(), base.power(), new CastHits(), base.depth(),
					base.eventTarget(), base.anchor());
			executeSkyfallImpact(fresh, impactActions, allActions, shape, impact, targetCap, burstRadius);
			if (afterActions != null) {
				afterActions.run();
			}
		});
	}

	private void executeSkyfallVortexPulse(ProgramRuntimeContext ctx, List<CompiledOp> vortexActions, ShapeNode shape,
			Vec3 aim, int targetCap, Set<UUID> crushClaims) {
		if (vortexActions.isEmpty()) {
			return;
		}
		ProgramRuntimeContext fresh = ctx.withHits(CastHits.skyfallVortexPulse(crushClaims))
				.withOriginDirection(aim, new Vec3(0.0, -1.0, 0.0));
		for (CompiledOp action : vortexActions) {
			executeOp(fresh, action, shape, aim, targetCap);
		}
	}

	private boolean scheduleSkyfallVortexPulseForContext(ProgramRuntimeContext ctx, long due, ShapeNode shape,
			Vec3 aim, int targetCap, List<CompiledOp> vortexActions, Set<UUID> crushClaims,
			@Nullable Runnable afterActions) {
		CastInstance instance = ctx.instance();
		ProgramRuntimeContext base = ctx;
		return schedule(instance, due, nowTick -> {
			CastInstance current = instances.get(instance.castId());
			if (current == null || !current.active()) {
				return;
			}
			ServerPlayer caster = current.casterRef();
			if (caster == null || caster.isRemoved() || !caster.isAlive() || caster.isSpectator()) {
				cancelInstance(current.castId(), CastInstance.State.CANCELLED, false);
				return;
			}
			if (!(caster.level() instanceof ServerLevel level) || !level.dimension().equals(current.dimension())) {
				cancelInstance(current.castId(), CastInstance.State.CANCELLED, false);
				return;
			}
			ServerConfig config = VoiceSorcery.serverConfig();
			ProgramRuntimeContext fresh = new ProgramRuntimeContext(
					level, caster, current, config, config.toBalanceDefaults(),
					base.origin(), base.direction(), base.power(), new CastHits(), base.depth(),
					base.eventTarget(), base.anchor());
			executeSkyfallVortexPulse(fresh, vortexActions, shape, aim, targetCap, crushClaims);
			if (afterActions != null) {
				afterActions.run();
			}
		});
	}

	private void applyResolvedBurst(ProgramRuntimeContext ctx, Vec3 center, @Nullable LivingEntity directHit,
			double radius, @Nullable EffectNode effect) {
		if (ctx == null || effect == null || effect.effect() == null || !(radius > 0.0)) {
			return;
		}
		ServerConfig config = ctx.config() == null ? new ServerConfig() : ctx.config();
		Blueprint template = Blueprint.forged(WordRegistry.FLICK, effect.effect(), List.of(), 0, 0)
				.withMutation(effect.mutation());
		SpellPower scaled = ctx.power().scale(Math.max(0.01, Math.max(1.0, effect.potency())));
		SpellFeedback.send(ctx.level(), center, "modifier_detonate", effect.effect());
		ResolvedCastPlan plan = ctx.instance() == null ? null : ctx.instance().resolvedPlan();
		int visualWeight = plan == null || plan.cost() == null ? 0 : plan.cost().weight();
		ResolvedOperation burstOperation = findBurstOperation(plan, radius);
		double visualMagnitude = burstOperation != null ? burstOperation.visualMagnitude()
				: plan != null ? plan.visualMagnitude() : 0.0;
		long visualId = FormVisualEvents.nextVisualId();
		FormVisualEvents.sendNearby(ctx.level(), center, () -> FormVisualEvents.detonateImpact(
				visualId, effect.effect(), effect.mutation(), center, radius,
				visualWeight, visualMagnitude), radius);
		// For effect-only Skyfall/zone bursts, create a short-lived SpellContext and apply full area eligibility.
		SpellContext spellContext = new SpellContext(ctx.level(), ctx.caster(), template, ctx.balance(), config,
				center, ctx.direction(), scaled, ctx.instance().pageId(), ctx.instance().castId(), ctx.hits(),
				1.0, ctx.instance().shoutKnockbackMultiplier());
		EffectApplier.applyArea(spellContext, center, radius, directHit, true, 0,
				SpellLimits.from(config).maxCandidateEntitiesPerScan());
	}

	private static @Nullable ResolvedOperation findBurstOperation(@Nullable ResolvedCastPlan plan, double radius) {
		if (plan == null) {
			return null;
		}
		for (ResolvedOperation operation : plan.operations()) {
			if (operation.burst().enabled()
					&& Math.abs(operation.burst().radius() - radius) <= 1.0E-6) {
				return operation;
			}
		}
		return plan.primaryOperation();
	}

	private static @Nullable ResolvedOperation resolvedOperationFor(@Nullable ResolvedCastPlan plan,
			@Nullable CompiledOp sourceOp, @Nullable CompiledOp.ShapeOp shapeChild) {
		if (plan == null) {
			return null;
		}
		ResolvedOperation operation = sourceOp == null ? null : plan.operation(sourceOp.nodeId());
		if (operation == null && shapeChild != null) {
			operation = plan.operation(shapeChild.nodeId());
		}
		if (operation == null && plan.operations().size() == 1) {
			operation = plan.primaryOperation();
		}
		return operation;
	}

	private void executeTeleport(ProgramRuntimeContext ctx, CompiledOp.EmitterOp emitterOp,
			@Nullable CompiledOp.ShapeOp shapeChild, int targetCap) {
		EmitterNode emitter = emitterOp.node();
		ServerLevel level = ctx.level();
		ServerPlayer caster = ctx.caster();
		double distance = emitter.distance() > 0.0 ? emitter.distance() : Math.max(1.0, emitter.range());
		Blueprint template = synthesizeBlueprint(emitter, null, ctx.config());
		SpellContext spellContext = new SpellContext(level, caster, template, ctx.balance(), ctx.config(),
				ctx.origin(), ctx.direction(), ctx.power(), ctx.instance().pageId(), ctx.instance().castId(),
				new CastHits());
		Vec3 landing = BlinkForm.findLanding(spellContext, distance);
		if (landing == null) {
			VoiceSorcery.LOGGER.debug("Teleport found no safe landing for {}", caster.getUUID());
			return;
		}
		Vec3 departure = caster.position();
		boolean moved = caster.teleportTo(level, landing.x, landing.y, landing.z, Set.of(),
				caster.getYRot(), caster.getXRot(), true);
		if (!moved) {
			return;
		}
		caster.setDeltaMovement(Vec3.ZERO);
		caster.resetFallDistance();
		SpellFeedback.send(level, caster.position(), "blink", null);
		List<CompiledOp> actions = collectActions(emitterOp, shapeChild, null);
		ResolvedCastPlan plan = ctx.instance() == null ? null : ctx.instance().resolvedPlan();
		ResolvedOperation resolvedOp = resolvedOperationFor(plan, emitterOp, shapeChild);
		EffectNode visualEffectNode = findVisualEffect(emitterOp, actions);
		Identifier visualEffect = visualEffectNode == null ? null : visualEffectNode.effect();
		Identifier visualMutation = visualEffectNode == null ? null : visualEffectNode.mutation();
		if (visualEffect == null && resolvedOp != null) {
			visualEffect = resolvedOp.effect();
			visualMutation = resolvedOp.mutation();
		}
		int visualWeight = plan == null || plan.cost() == null ? 0 : plan.cost().weight();
		double visualMagnitude = resolvedOp != null ? resolvedOp.visualMagnitude()
				: plan != null ? plan.visualMagnitude() : 0.0;
		double visualExtent = resolvedOp == null ? 0.0 : resolvedOp.radius();
		Vec3 arrivalPoint = caster.position();
		double blinkTravel = departure.distanceTo(arrivalPoint);
		long blinkVisualId = FormVisualEvents.nextVisualId();
		Identifier blinkEffect = visualEffect;
		Identifier blinkMutation = visualMutation;
		Vec3 blinkDeparture = departure;
		Vec3 blinkArrival = arrivalPoint;
		FormVisualEvents.sendNearby(level, blinkDeparture, () -> FormVisualEvents.blink(
				blinkVisualId, blinkEffect, blinkMutation, blinkDeparture, blinkArrival, visualExtent,
				FormVisualEvents.BLINK_VISUAL_TICKS, visualWeight, visualMagnitude),
				Math.max(blinkTravel, Math.max(0.0, visualExtent)));
		if (resolvedOp != null && resolvedOp.burst().enabled() && resolvedOp.burst().radius() > 0.0
				&& !WordRegistry.QUAKE.equals(resolvedOp.effect())) {
			double burstRadius = resolvedOp.burst().radius();
			Vec3 burstCenter = EffectApplier.bodyCenter(caster);
			long burstVisualId = FormVisualEvents.nextVisualId();
			FormVisualEvents.sendNearby(level, burstCenter, () -> FormVisualEvents.detonateImpact(
					burstVisualId, blinkEffect, blinkMutation, burstCenter, burstRadius,
					visualWeight, visualMagnitude), burstRadius);
		}
		ProgramRuntimeContext arrival = ctx.withHits(new CastHits())
				.withOriginDirection(caster.getEyePosition(), caster.getLookAngle());
		for (CompiledOp action : actions) {
			executeOp(arrival, action, shapeChild != null ? shapeChild.node() : null,
					EffectApplier.bodyCenter(caster), targetCap);
		}
	}

	private void executeProjectile(ProgramRuntimeContext ctx, CompiledOp.EmitterOp emitterOp,
			@Nullable CompiledOp.ShapeOp shapeChild, ShapeNode shape, int targetCap) {
		EmitterNode emitter = emitterOp.node();
		List<CompiledOp> actions = collectActions(emitterOp, shapeChild, null);
		EffectNode primaryEffect = findFirstEffect(actions);
		Blueprint blueprint = synthesizeBlueprint(emitter, primaryEffect, ctx.config());
		SpellPower scaledPower = primaryEffect == null ? ctx.power()
				: ctx.power().scale(Math.max(0.01, primaryEffect.potency()));
		Vec3 look = ctx.direction();
		if (look == null || look.lengthSqr() < 1.0E-8) {
			look = ctx.caster().getLookAngle();
		}
		if (look.lengthSqr() < 1.0E-8) {
			look = new Vec3(0.0, 0.0, 1.0);
		}
		look = look.normalize();
		Vec3 spawn = ctx.origin().add(look.scale(0.6));
		double speed = emitter.speed() > 0.0 ? emitter.speed() : ctx.config().spells.flickSpeed;
		Vec3 velocity = look.scale(speed);
		int lifetime = emitter.lifetimeTicks() > 0 ? emitter.lifetimeTicks() : ctx.config().spells.flickLifetimeTicks;
		boolean canSplit = emitter.splitChildren() > 0;
		CastInstance instance = ctx.instance();
		FlickProjectile.ImpactHook hook = (serverLevel, caster, directHit, impactPosition, direction) -> {
			if (!instance.active()) {
				return;
			}
			ProgramRuntimeContext impactCtx = new ProgramRuntimeContext(
					serverLevel, caster, instance, VoiceSorcery.serverConfig(),
					VoiceSorcery.serverConfig().toBalanceDefaults(),
					impactPosition, direction, instance.power(), new CastHits(), 0, directHit, null);
			fireImpactTriggers(impactCtx, emitterOp, shapeChild, shape, impactPosition, directHit);
		};
		ResolvedCastPlan plan = ctx.instance().resolvedPlan();
		ResolvedOperation resolvedOp = plan == null ? null : plan.operation(emitterOp.nodeId());
		double resolvedBurst = resolvedOp != null
				? (resolvedOp.burst().enabled() ? resolvedOp.burst().radius() : 0.0)
				: Math.max(0.0, emitter.detonateRadius());
		double resolvedVisualExtent = resolvedOp != null
				? Math.max(resolvedOp.radius(), resolvedOp.burst().enabled()
						? resolvedOp.burst().radius() : 0.0)
				: Math.max(0.0, emitter.detonateRadius());
		int visualWeight = plan == null || plan.cost() == null ? 0 : plan.cost().weight();
		double visualMagnitude = resolvedOp != null ? resolvedOp.visualMagnitude()
				: plan == null ? 0.0 : plan.visualMagnitude();
		FlickProjectile projectile = FlickProjectile.spawnResolved(
				ctx.level(), ctx.caster(), blueprint, scaledPower, canSplit, lifetime,
				spawn, velocity, ctx.instance().pageId(), ctx.instance().castId(), hook,
				ctx.instance().shoutRadiusMultiplier(), ctx.instance().shoutKnockbackMultiplier(),
				resolvedBurst, resolvedVisualExtent, visualWeight, visualMagnitude);
		if (projectile != null) {
			SpellFeedback.send(ctx.level(), spawn, "flick_cast",
					primaryEffect == null ? null : primaryEffect.effect());
			long due = ctx.level().getGameTime() + Math.max(1, lifetime);
			schedule(instance, due, nowTick -> { });
		} else {
			cancelInstance(instance.castId(), CastInstance.State.CANCELLED, false);
		}
	}

	private static @Nullable EffectNode findFirstEffect(List<CompiledOp> actions) {
		for (CompiledOp action : actions) {
			if (action instanceof CompiledOp.EffectOp effect) {
				return effect.node();
			}
		}
		return null;
	}

	private Blueprint synthesizeBlueprint(EmitterNode emitter, @Nullable EffectNode effect, ServerConfig config) {
		Identifier form = switch (emitter.kind()) {
			case PROJECTILE, ZONE, AURA, SKYFALL -> WordRegistry.FLICK;
			case BEAM -> WordRegistry.BEAM;
			case CONE -> WordRegistry.CONE;
			case TELEPORT -> WordRegistry.BLINK;
			case SIGIL -> WordRegistry.SIGIL;
		};
		List<Identifier> modifiers = new ArrayList<>();
		if (emitter.splitChildren() > 0) {
			modifiers.add(WordRegistry.SPLIT);
		}
		if (emitter.chainJumps() > 0) {
			modifiers.add(WordRegistry.CHAIN);
		}
		if (emitter.maxTargets() > 1) {
			modifiers.add(WordRegistry.PIERCE);
		}
		int rangeLevel = 0;
		if (emitter.kind() == EmitterKind.BEAM) {
			int[] ranges = config.spells.beamRanges;
			rangeLevel = closestIntIndex(ranges, emitter.range());
		} else if (emitter.kind() == EmitterKind.CONE) {
			int[] ranges = config.spells.coneRanges;
			rangeLevel = closestIntIndex(ranges, emitter.range());
		} else if (emitter.kind() == EmitterKind.TELEPORT) {
			int[] distances = config.spells.blinkDistances;
			rangeLevel = closestIntIndex(distances, emitter.distance());
		}
		int sizeLevel = 0;
		if (emitter.kind() == EmitterKind.CONE) {
			int[] angles = IntAngles.of(config.spells.coneHalfAnglesDegrees);
			sizeLevel = closestIntIndex(angles, emitter.halfAngleDegrees());
		}
		return new Blueprint(1, form, effect == null ? null : effect.effect(), modifiers, rangeLevel, sizeLevel,
				effect == null ? null : effect.mutation());
	}

	private record IntAngles(int[] values) {
		static int[] of(double[] source) {
			int[] result = new int[source.length];
			for (int i = 0; i < source.length; i++) {
				result[i] = (int) Math.round(source[i]);
			}
			return result;
		}
	}

	private static int closestIntIndex(int[] values, double target) {
		if (values == null || values.length == 0) {
			return 0;
		}
		int best = 0;
		double bestDistance = Double.MAX_VALUE;
		for (int i = 0; i < values.length; i++) {
			double distance = Math.abs(values[i] - target);
			if (distance < bestDistance) {
				bestDistance = distance;
				best = i;
			}
		}
		return best;
	}

	// ---------- Generic effect/shape targeting ----------

	private void executeEffect(ProgramRuntimeContext ctx, CompiledOp.EffectOp effectOp, @Nullable ShapeNode activeShape,
			@Nullable Vec3 anchorCenter, int targetCap) {
		EffectNode effect = effectOp.node();
		if (effect.effect() == null) {
			return;
		}
		ServerPlayer caster = ctx.caster();
		if (caster.isRemoved() || !caster.isAlive() || caster.isSpectator()) {
			return;
		}
		ServerConfig config = ctx.config();
		BalanceDefaults balance = ctx.balance();
		Blueprint blueprint = synthesizeBlueprintForEffect(effect, config);
		SpellPower scaledPower = ctx.power().scale(Math.max(0.01, effect.potency()));
		if (ctx.eventTarget() != null && activeShape == null) {
			LivingEntity target = ctx.eventTarget();
			if (target.isAlive() && !target.isRemoved() && !target.isSpectator()
					&& SpellTargeting.isEligible(caster, target, config)) {
				SpellContext spellContext = new SpellContext(ctx.level(), caster, blueprint, balance, config,
						ctx.origin(), ctx.direction(), scaledPower, ctx.instance().pageId(),
						ctx.instance().castId(), ctx.hits(), 1.0, ctx.instance().shoutKnockbackMultiplier());
				if (EffectApplier.applyTo(spellContext, target, effect.primary())) {
					TrialService.recordFormAffected(caster, ctx.instance().pageId(),
							ctx.instance().compiledSpell().canonicalProgram(), target);
				}
			}
			return;
		}
		ShapeNode shape = activeShape != null ? activeShape : new ShapeNode("shape", ShapeKind.SPHERE, 2.0,
				0.0, 0.0, 0.0, 0.0, "aim");
		if (WordRegistry.VORTEX.equals(effect.effect())
				&& MutationRegistry.COLLAPSE.equals(effect.mutation())) {
			double expanded = VortexMath.effectiveRadius(shape.radius(), true, config.spells);
			shape = new ShapeNode(shape.id(), shape.kind(), expanded, shape.range(), shape.halfAngleDegrees(),
					shape.length(), shape.width(), shape.directionMode());
		}
		Vec3 center = anchorCenter != null ? anchorCenter
				: (ctx.anchor() != null && ctx.anchor().fixedCenter() != null ? ctx.anchor().fixedCenter()
				: (shape.kind() == ShapeKind.SELF ? EffectApplier.bodyCenter(caster) : ctx.origin()));
		Vec3 direction = ctx.direction();
		List<LivingEntity> targets = selectShapeTargets(ctx, shape, center, direction, targetCap);
		SpellContext spellContext = new SpellContext(ctx.level(), caster, blueprint, balance, config,
				center, direction, scaledPower, ctx.instance().pageId(), ctx.instance().castId(), ctx.hits(),
				1.0, ctx.instance().shoutKnockbackMultiplier());
		boolean primary = effect.primary();
		for (int i = 0; i < targets.size(); i++) {
			LivingEntity target = targets.get(i);
			if (ctx.hits().isReservedOrApplied(target.getUUID())) {
				continue;
			}
			if (EffectApplier.applyTo(spellContext, target, primary && i == 0)) {
				TrialService.recordFormAffected(caster, ctx.instance().pageId(),
						ctx.instance().compiledSpell().canonicalProgram(), target);
			}
		}
	}

	private Blueprint synthesizeBlueprintForEffect(EffectNode effect, ServerConfig config) {
		return new Blueprint(1, WordRegistry.FLICK, effect.effect(), List.of(), 0, 0, effect.mutation());
	}

	private List<LivingEntity> selectShapeTargets(ProgramRuntimeContext ctx, ShapeNode shape, Vec3 center,
			Vec3 direction, int targetCap) {
		ServerLevel level = ctx.level();
		ServerPlayer caster = ctx.caster();
		ServerConfig config = ctx.config();
		int candidateCap = SpellLimits.from(config).maxCandidateEntitiesPerScan();
		Vec3 dir = direction.lengthSqr() > 1.0E-8 ? direction.normalize() : new Vec3(0.0, 0.0, 1.0);
		Blueprint template = new Blueprint(1, WordRegistry.FLICK, null, List.of(), 0, 0, null);
		SpellContext spellContext = new SpellContext(level, caster, template, ctx.balance(), config,
				center, dir, ctx.power(), ctx.instance().pageId(), ctx.instance().castId(), ctx.hits());
		if (shape.kind() == ShapeKind.SEEK) {
			Optional<SeekTargeting.Lock> lock = SeekTargeting.selectLock(spellContext, center, shape.range());
			if (lock.isEmpty()) {
				return List.of();
			}
			return List.of(lock.get().target());
		}
		if (shape.kind() == ShapeKind.CONE) {
			double range = Math.max(0.1, shape.range() > 0.0 ? shape.range() : 4.0);
			double halfAngle = Math.toRadians(Math.max(0.0, Math.min(89.0,
					shape.halfAngleDegrees() > 0.0 ? shape.halfAngleDegrees() : 30.0)));
			AABB query = ConeGeometry.queryBox(center, dir, range, halfAngle, 2.0);
			int[] evaluated = { 0 };
			Map<UUID, LivingEntity> entities = new HashMap<>();
			List<ConeGeometry.Target> candidates = new ArrayList<>();
			List<Entity> found = level.getEntities(caster, query, entity -> {
				if (evaluated[0] >= candidateCap) {
					return false;
				}
				evaluated[0]++;
				return entity instanceof LivingEntity living && eligible(caster, living, config);
			});
			for (Entity entity : found) {
				if (entity instanceof LivingEntity living && entities.putIfAbsent(living.getUUID(), living) == null) {
					candidates.add(new ConeGeometry.Target(living.getUUID(), EffectApplier.bodyCenter(living),
							living.getBbWidth()));
				}
			}
			int limit = Math.max(1, Math.min(candidateCap, targetCap <= 0 ? candidateCap : targetCap));
			List<ConeGeometry.Target> selected = ConeGeometry.selectTargets(center, dir, range, halfAngle,
					candidates, candidateCap, limit, target -> {
						LivingEntity living = entities.get(target.id());
						return living != null && EffectApplier.hasLineOfSight(spellContext, center, living);
					});
			List<LivingEntity> result = new ArrayList<>();
			for (ConeGeometry.Target target : selected) {
				LivingEntity living = entities.get(target.id());
				if (living != null) {
					result.add(living);
				}
			}
			return result;
		}
		if (shape.kind() == ShapeKind.LINE) {
			double length = Math.max(0.1, shape.length() > 0.0 ? shape.length() : shape.range() > 0.0 ? shape.range() : 12.0);
			double hitRadius = Math.max(0.05, shape.width() > 0.0 ? shape.width() * 0.5 : 0.35);
			Vec3 end = center.add(dir.scale(length));
			AABB sweep = new AABB(center, end).inflate(hitRadius + 1.0E-4);
			int[] evaluated = { 0 };
			Map<UUID, LivingEntity> entities = new HashMap<>();
			List<BeamGeometry.Target> candidates = new ArrayList<>();
			List<Entity> found = level.getEntities(caster, sweep, entity -> {
				if (evaluated[0] >= candidateCap) {
					return false;
				}
				evaluated[0]++;
				return entity instanceof LivingEntity living && eligible(caster, living, config);
			});
			for (Entity entity : found) {
				if (entity instanceof LivingEntity living && entities.putIfAbsent(living.getUUID(), living) == null) {
					candidates.add(new BeamGeometry.Target(living.getUUID(), EffectApplier.bodyCenter(living),
							living.getBoundingBox()));
				}
			}
			int limit = Math.max(1, Math.min(candidateCap, targetCap <= 0 ? 1 : targetCap));
			List<BeamGeometry.Hit> hits = BeamGeometry.selectTargets(center, dir, length, hitRadius,
					candidates, candidateCap, limit);
			List<LivingEntity> result = new ArrayList<>();
			for (BeamGeometry.Hit hit : hits) {
				LivingEntity living = entities.get(hit.id());
				if (living != null) {
					result.add(living);
				}
			}
			return result;
		}
		// SPHERE / ZONE / POINT / SELF: continuous resolved radius, technical scan ceiling only.
		double radius;
		AABB box;
		Vec3 effectiveCenter = center;
		if (shape.kind() == ShapeKind.SELF) {
			effectiveCenter = EffectApplier.bodyCenter(caster);
			radius = Math.max(0.0, shape.radius());
			box = caster.getBoundingBox().inflate(Math.max(radius, 0.05));
		} else if (shape.kind() == ShapeKind.POINT) {
			radius = shape.radius() > 0.0 ? shape.radius() : 1.5;
			box = new AABB(effectiveCenter, effectiveCenter).inflate(radius);
		} else {
			radius = Math.max(0.0, shape.radius());
			if (radius <= 0.0) {
				return List.of();
			}
			box = new AABB(effectiveCenter, effectiveCenter).inflate(radius);
		}
		final double effectiveRadius = radius;
		final Vec3 queryCenter = effectiveCenter;
		int[] evaluated = { 0 };
		Vec3 sightOrigin = EffectApplier.burstSightOrigin(spellContext, queryCenter);
		List<LivingEntity> found = new ArrayList<>();
		List<Entity> entities = level.getEntities(caster, box, entity -> {
			if (evaluated[0] >= candidateCap) {
				return false;
			}
			evaluated[0]++;
			if (!(entity instanceof LivingEntity living) || !eligible(caster, living, config)) {
				return false;
			}
			if (ctx.hits().isReservedOrApplied(living.getUUID())) {
				return false;
			}
			if (shape.kind() == ShapeKind.SELF && effectiveRadius <= 0.0) {
				if (!living.getBoundingBox().intersects(caster.getBoundingBox())) {
					return false;
				}
			} else {
				double reach = effectiveRadius + living.getBbWidth() * 0.5;
				if (EffectApplier.bodyCenter(living).distanceToSqr(queryCenter) > reach * reach) {
					return false;
				}
			}
			return EffectApplier.hasLineOfSight(spellContext, sightOrigin, living);
		});
		for (Entity entity : entities) {
			if (entity instanceof LivingEntity living) {
				found.add(living);
			}
		}
		found.sort(Comparator
				.comparingDouble((LivingEntity target) -> EffectApplier.bodyCenter(target).distanceToSqr(queryCenter))
				.thenComparing(Entity::getUUID));
		if (shape.kind() == ShapeKind.POINT) {
			return found.isEmpty() ? List.of() : List.of(found.get(0));
		}
		// Area shapes return every eligible target in deterministic order up to the technical scan ceiling.
		return found;
	}

	private static boolean eligible(ServerPlayer caster, LivingEntity living, ServerConfig config) {
		return living != caster && living.isAlive() && !living.isRemoved() && !living.isSpectator()
				&& SpellTargeting.isEligible(caster, living, config);
	}

	private static int shapeTargetCap(ShapeNode shape, ServerConfig config, int targetCap) {
		int scan = SpellLimits.from(config).maxCandidateEntitiesPerScan();
		return switch (shape.kind()) {
			case POINT, SEEK -> 1;
			case SELF, SPHERE, ZONE -> scan;
			case CONE, LINE -> Math.max(1, Math.min(scan, targetCap <= 0 ? scan : targetCap));
		};
	}

	// ---------- Persistent anchors and triggers ----------

	private @Nullable CompiledOp.ShapeOp findShapeChild(CompiledOp op) {
		for (CompiledOp.Child child : op.children()) {
			if (child.port() == ProgramPort.SHAPE && child.op() instanceof CompiledOp.ShapeOp shape) {
				return shape;
			}
		}
		return null;
	}

	private @Nullable CompiledOp.TimingOp findPersistTiming(CompiledOp op) {
		for (CompiledOp.Child child : op.children()) {
			if (child.op() instanceof CompiledOp.TimingOp timing && timing.node().kind() == TimingKind.PERSIST) {
				return timing;
			}
			if (child.port() == ProgramPort.SHAPE && child.op() instanceof CompiledOp.ShapeOp shape) {
				for (CompiledOp.Child shapeChild : shape.children()) {
					if (shapeChild.op() instanceof CompiledOp.TimingOp timing
							&& timing.node().kind() == TimingKind.PERSIST) {
						return timing;
					}
				}
			}
		}
		return null;
	}

	private List<CompiledOp> collectActions(CompiledOp source, @Nullable CompiledOp.ShapeOp shapeChild,
			@Nullable CompiledOp.TimingOp persist) {
		LinkedHashMap<String, CompiledOp> actions = new LinkedHashMap<>();
		for (CompiledOp.Child child : source.children()) {
			if (child.port() == ProgramPort.ACTION && !(child.op() instanceof CompiledOp.TimingOp timing
					&& timing.node().kind() == TimingKind.PERSIST)) {
				actions.putIfAbsent(child.op().nodeId(), child.op());
			}
		}
		if (shapeChild != null) {
			for (CompiledOp.Child child : shapeChild.children()) {
				if (child.port() == ProgramPort.ACTION && !(child.op() instanceof CompiledOp.TriggerOp)
						&& !(child.op() instanceof CompiledOp.TimingOp timing
						&& timing.node().kind() == TimingKind.PERSIST)) {
					actions.putIfAbsent(child.op().nodeId(), child.op());
				}
			}
		}
		if (persist != null) {
			for (CompiledOp.Child child : persist.children()) {
				if ((child.port() == ProgramPort.NEXT || child.port() == ProgramPort.ACTION)
						&& !(child.op() instanceof CompiledOp.TriggerOp)
						&& !(child.op() instanceof CompiledOp.TimingOp timing
						&& timing.node().kind() == TimingKind.PERSIST)) {
					actions.putIfAbsent(child.op().nodeId(), child.op());
				}
			}
		}
		return List.copyOf(actions.values());
	}

	private void createAnchor(ProgramRuntimeContext ctx, CompiledOp sourceOp, @Nullable CompiledOp.ShapeOp shapeChild,
			@Nullable CompiledOp.TimingOp persistTiming, @Nullable TimingNode explicitTiming,
			@Nullable ShapeNode fallbackShape, int targetCap) {
		CastInstance instance = ctx.instance();
		if (!instance.active()) {
			return;
		}
		ServerConfig config = ctx.config();
		ServerLevel level = ctx.level();
		EmitterNode emitter = sourceOp instanceof CompiledOp.EmitterOp emitterOp ? emitterOp.node() : null;
		TimingNode timing = explicitTiming != null ? explicitTiming
				: persistTiming != null ? persistTiming.node() : null;
		int duration = timing != null && timing.durationTicks() > 0 ? timing.durationTicks()
				: Math.min(config.spells.programMaxDurationTicks, Math.max(20, config.spells.wardDurationTicks));
		int interval = timing != null && timing.intervalTicks() > 0 ? timing.intervalTicks() : 20;
		EmitterKind kind;
		Vec3 fixedCenter;
		ShapeNode shape;
		if (emitter != null) {
			kind = emitter.kind();
			shape = shapeChild != null ? shapeChild.node() : fallbackShape != null ? fallbackShape : defaultShapeFor(emitter);
			if (kind == EmitterKind.ZONE || kind == EmitterKind.SIGIL) {
				fixedCenter = resolveAimPoint(ctx, emitter, shape);
				if (fixedCenter == null) {
					cancelInstance(instance.castId(), CastInstance.State.CANCELLED, false);
					return;
				}
			} else {
				fixedCenter = null;
			}
		} else {
			// Owner-bound PERSIST timing anchor (for Ward-style ON_DAMAGE_TAKEN).
			kind = EmitterKind.AURA;
			shape = fallbackShape != null ? fallbackShape : new ShapeNode("shape", ShapeKind.SELF, 2.0,
					0.0, 0.0, 0.0, 0.0, "self");
			fixedCenter = null;
		}
		// Trigger states and caps are checked before creating any anchor state.
		List<CompiledOp> triggerOps = collectTriggerOps(sourceOp, shapeChild, persistTiming);
		Map<String, TriggerState> states = new LinkedHashMap<>();
		int insideCap = Math.max(64, config.caps.maxCandidateEntitiesPerHit);
		for (CompiledOp triggerOp : triggerOps) {
			if (!(triggerOp instanceof CompiledOp.TriggerOp trigger)) {
				continue;
			}
			TriggerNode node = trigger.node();
			int maxFires = Math.max(0, Math.min(node.maxFires(), config.caps.maxTriggerFiresPerNode));
			states.put(node.id(), new TriggerState(node.id(), node.kind(), maxFires, insideCap));
		}
		if (states.size() > config.caps.maxActiveTriggersPerCast
				|| instance.activeTriggers() + states.size() > config.caps.maxActiveTriggersPerCast
				|| activeTriggerCount() + states.size() > config.caps.maxActiveTriggersTotal) {
			VoiceSorcery.LOGGER.debug("Active trigger cap reached for {}; cancelling cast", instance.castId());
			cancelInstance(instance.castId(), CastInstance.State.CANCELLED, false);
			return;
		}
		if (countPersistentForCaster(instance.ownerId()) >= config.caps.maxPersistentEmittersPerCaster
				|| anchors.size() >= config.caps.maxPersistentEmittersTotal) {
			VoiceSorcery.LOGGER.debug("Persistent emitter cap reached for {}; cancelling cast", instance.castId());
			cancelInstance(instance.castId(), CastInstance.State.CANCELLED, false);
			return;
		}
		List<CompiledOp> actionOps = collectActions(sourceOp, shapeChild, persistTiming);
		if (timing != null && sourceOp instanceof CompiledOp.TimingOp timingSource) {
			actionOps = collectActions(timingSource, shapeChild, timingSource);
		}
		long now = level.getGameTime();
		long armedUntil = now;
		if (kind == EmitterKind.SIGIL) {
			for (CompiledOp.Child child : sourceOp.children()) {
				if (child.port() == ProgramPort.TIMING && child.op() instanceof CompiledOp.TimingOp armTiming
						&& armTiming.node().kind() == TimingKind.DELAY) {
					armedUntil = now + Math.max(1, armTiming.node().ticks());
				}
			}
		}
		PersistentEmitter anchor = new PersistentEmitter(
				nextAnchorId++,
				instance.castId(),
				instance.ownerId(),
				instance.dimension(),
				kind,
				sourceOp,
				shapeChild,
				actionOps,
				states,
				interval,
				now + Math.max(1, duration),
				fixedCenter,
				now + interval,
				armedUntil);
		EffectNode visualEffectNode = findVisualEffect(sourceOp, actionOps);
		Identifier visualEffect = visualEffectNode == null ? null : visualEffectNode.effect();
		Identifier visualMutation = visualEffectNode == null ? null : visualEffectNode.mutation();
		ResolvedCastPlan plan = instance.resolvedPlan();
		ResolvedOperation resolvedOp = resolvedOperationFor(plan, sourceOp, shapeChild);
		if (visualEffect == null && resolvedOp != null) {
			visualEffect = resolvedOp.effect();
			visualMutation = resolvedOp.mutation();
		}
		double visualRadius = resolvedOp != null && resolvedOp.radius() > 0.0
				? resolvedOp.radius()
				: shape.radius() > 0.0 ? shape.radius()
				: kind == EmitterKind.SIGIL ? 2.5 : 3.0;
		visualRadius = Math.max(0.1, visualRadius);
		int visualWeight = plan == null || plan.cost() == null ? 0 : plan.cost().weight();
		double visualMagnitude = resolvedOp != null ? resolvedOp.visualMagnitude()
				: plan != null ? plan.visualMagnitude() : 0.0;
		anchor.setVisualProfile(visualEffect, visualMutation, visualRadius, visualWeight, visualMagnitude);
		anchors.put(anchor.anchorId(), anchor);
		instance.setActiveTriggers(instance.activeTriggers() + states.size());
		if ((kind == EmitterKind.ZONE || kind == EmitterKind.SIGIL) && fixedCenter != null) {
			String form = anchorForm(kind);
			int armDelay = kind == EmitterKind.SIGIL
					? (int) Math.max(0L, Math.min(Integer.MAX_VALUE, armedUntil - now)) : 0;
			int visualDuration = (int) Math.max(1L, Math.min(Integer.MAX_VALUE, anchor.expiryTick() - now));
			int pulseInterval = anchor.intervalTicks();
			long visualId = anchor.anchorId();
			Identifier startEffect = visualEffect;
			Identifier startMutation = visualMutation;
			double startRadius = visualRadius;
			int startWeight = visualWeight;
			double startMagnitude = visualMagnitude;
			FormVisualEvents.sendNearby(level, fixedCenter, () -> FormVisualEvents.anchorStart(
					visualId, form, startEffect, startMutation, fixedCenter, startRadius,
					visualDuration, armDelay, pulseInterval, 0, startWeight, startMagnitude),
					startRadius);
		} else if (kind == EmitterKind.AURA) {
			Vec3 auraCenter = anchorCenter(anchor, ctx.caster());
			int visualDuration = (int) Math.max(1L, Math.min(Integer.MAX_VALUE, anchor.expiryTick() - now));
			int pulseInterval = anchor.intervalTicks();
			long visualId = anchor.anchorId();
			Identifier startEffect = visualEffect;
			Identifier startMutation = visualMutation;
			double startRadius = visualRadius;
			int startWeight = visualWeight;
			double startMagnitude = visualMagnitude;
			FormVisualEvents.sendNearby(level, auraCenter, () -> FormVisualEvents.auraStart(
					visualId, startEffect, startMutation, auraCenter, startRadius,
					visualDuration, pulseInterval, startWeight, startMagnitude), startRadius);
		}
		updateMaxima();
	}

	private EffectNode findVisualEffect(@Nullable CompiledOp sourceOp, List<CompiledOp> actions) {
		EffectNode direct = findFirstEffect(actions);
		if (direct != null) {
			return direct;
		}
		if (actions != null) {
			for (CompiledOp action : actions) {
				EffectNode nested = findEffectDeep(action, 0);
				if (nested != null) {
					return nested;
				}
			}
		}
		return findEffectDeep(sourceOp, 0);
	}

	private static @Nullable EffectNode findEffectDeep(@Nullable CompiledOp op, int depth) {
		if (op == null || depth > 256) {
			return null;
		}
		if (op instanceof CompiledOp.EffectOp effectOp) {
			return effectOp.node();
		}
		for (CompiledOp.Child child : op.children()) {
			EffectNode found = findEffectDeep(child.op(), depth + 1);
			if (found != null) {
				return found;
			}
		}
		return null;
	}

	private List<CompiledOp> collectTriggerOps(CompiledOp source, @Nullable CompiledOp.ShapeOp shapeChild,
			@Nullable CompiledOp.TimingOp persistTiming) {
		LinkedHashMap<String, CompiledOp> triggers = new LinkedHashMap<>();
		collectDirectTriggers(source, triggers);
		if (shapeChild != null) {
			collectDirectTriggers(shapeChild, triggers);
		}
		if (persistTiming != null) {
			collectDirectTriggers(persistTiming, triggers);
		}
		return List.copyOf(triggers.values());
	}

	private static void collectDirectTriggers(CompiledOp op, Map<String, CompiledOp> out) {
		for (CompiledOp.Child child : op.children()) {
			if (child.port() == ProgramPort.TRIGGER && child.op() instanceof CompiledOp.TriggerOp trigger) {
				out.putIfAbsent(trigger.nodeId(), trigger);
			}
		}
	}

	private Vec3 resolveAimPoint(ProgramRuntimeContext ctx, EmitterNode emitter, ShapeNode shape) {
		ServerLevel level = ctx.level();
		ServerPlayer caster = ctx.caster();
		Vec3 eye = caster.getEyePosition();
		if (!level.hasChunkAt(BlockPos.containing(eye))) {
			return null;
		}
		Vec3 direction = caster.getLookAngle();
		if (direction.lengthSqr() < 1.0E-8) {
			direction = new Vec3(0.0, 0.0, 1.0);
		}
		direction = direction.normalize();
		double requested = Math.max(0.5, Math.max(shape.range(), emitter.range() > 0.0 ? emitter.range() : 8.0));
		double loadedMax = 0.0;
		for (double d = 0.0; d <= requested + 1.0E-6; d += 0.5) {
			Vec3 point = eye.add(direction.scale(d));
			if (!level.hasChunkAt(BlockPos.containing(point))) {
				break;
			}
			loadedMax = Math.min(d, requested);
		}
		if (loadedMax <= 0.0) {
			return null;
		}
		Vec3 end = eye.add(direction.scale(loadedMax));
		BlockHitResult hit = level.clip(new ClipContext(eye, end, ClipContext.Block.COLLIDER,
				ClipContext.Fluid.NONE, caster));
		if (hit.getType() != HitResult.Type.MISS) {
			return hit.getLocation();
		}
		return end;
	}

	private void runAnchorPulse(MinecraftServer server, CastInstance instance, ServerPlayer owner,
			PersistentEmitter anchor, ServerLevel level, long now, ServerConfig config) {
		Vec3 center = anchorCenter(anchor, owner);
		Vec3 direction = anchor.kind() == EmitterKind.AURA ? owner.getLookAngle() : instance.direction();
		if (direction.lengthSqr() < 1.0E-8) {
			direction = new Vec3(0.0, 0.0, 1.0);
		}
		ShapeNode shape = anchor.shapeOp() != null ? anchor.shapeOp().node() : null;
		int targetCap = anchor.sourceOp() instanceof CompiledOp.EmitterOp emitter ? emitter.node().maxTargets() : 8;
		ProgramRuntimeContext ctx = new ProgramRuntimeContext(level, owner, instance, config,
				config.toBalanceDefaults(), center, direction, instance.power(), new CastHits(), 0, null, anchor);
		if (anchor.kind() == EmitterKind.ZONE || anchor.kind() == EmitterKind.SIGIL
				|| anchor.kind() == EmitterKind.AURA) {
			Vec3 pulseCenter = center;
			double pulseRadius = anchor.visualRadius();
			if (anchor.kind() == EmitterKind.AURA) {
				FormVisualEvents.sendNearby(level, pulseCenter, () -> FormVisualEvents.auraPulse(
						anchor.anchorId(), anchor.visualEffect(), anchor.visualMutation(),
						pulseCenter, pulseRadius, anchor.intervalTicks(),
						anchor.visualWeight(), anchor.visualMagnitude()), pulseRadius);
			} else {
				String form = anchorForm(anchor.kind());
				FormVisualEvents.sendNearby(level, pulseCenter, () -> FormVisualEvents.anchorPulse(
						anchor.anchorId(), form, anchor.visualEffect(), anchor.visualMutation(),
						pulseCenter, pulseRadius, anchor.intervalTicks(),
						anchor.visualWeight(), anchor.visualMagnitude()), pulseRadius);
			}
		}
		// Non-trigger pulse actions
		for (CompiledOp action : anchor.actionOps()) {
			executeOp(ctx.withHits(new CastHits()), action, shape, center, targetCap);
		}
		ResolvedCastPlan anchorPlan = instance.resolvedPlan();
		ResolvedOperation anchorResolved = anchorPlan == null ? null
				: anchorPlan.operation(anchor.sourceOp().nodeId());
		if (anchorResolved != null && anchorResolved.burst().enabled()) {
			applyResolvedBurst(ctx.withHits(new CastHits()), center, null,
					anchorResolved.burst().radius(), findFirstEffect(anchor.actionOps()));
		}
		// ON_ENTER/ON_EXIT targets based on current eligible targets in shape.
		List<CompiledOp> triggerOps = anchor.triggerOps();
		boolean needsInsideSet = triggerOps.stream().anyMatch(op ->
				op instanceof CompiledOp.TriggerOp trigger
						&& (trigger.node().kind() == TriggerKind.ON_ENTER
								|| trigger.node().kind() == TriggerKind.ON_EXIT));
		List<LivingEntity> insideEntities = needsInsideSet
				? selectAnchorInsideEntities(ctx, shape != null ? shape : defaultAnchorShape(anchor), center, config)
				: List.of();
		if (shape != null && shape.kind() == ShapeKind.ZONE && anchor.kind() == EmitterKind.SIGIL) {
			insideEntities = selectAnchorInsideEntities(ctx,
					new ShapeNode("shape", ShapeKind.ZONE, shape.radius(), 0.0, 0.0, 0.0, 0.0, "aim"),
					center, config);
		}
		Set<UUID> presentIds = new HashSet<>();
		for (LivingEntity living : insideEntities) {
			presentIds.add(living.getUUID());
		}
		for (CompiledOp triggerOp : triggerOps) {
			if (!(triggerOp instanceof CompiledOp.TriggerOp trigger)) {
				continue;
			}
			TriggerState state = anchor.triggerStates().get(trigger.nodeId());
			if (state == null) {
				continue;
			}
			switch (trigger.node().kind()) {
				case ON_ENTER -> {
					state.retainInside(presentIds);
					for (LivingEntity target : insideEntities) {
						if (!state.canFire()) {
							break;
						}
						if (state.markEntered(target.getUUID())) {
							fireTrigger(ctx, instance, anchor, trigger, state, target, center, direction);
						}
					}
				}
				case ON_EXIT -> {
					Set<UUID> exited = state.replaceInside(presentIds);
					for (UUID id : exited) {
						if (!state.canFire()) {
							break;
						}
						Entity entity = level.getEntity(id);
						if (entity instanceof LivingEntity target && target.isAlive()
								&& !target.isRemoved() && !target.isSpectator()) {
							fireTrigger(ctx, instance, anchor, trigger, state, target, center, direction);
						} else if (state.fire()) {
							instance.incrementTriggerFires();
							totalTriggerFires++;
							// Exited entity is no longer loaded/alive; still consume a bounded trigger fire.
						}
					}
				}
				case EACH_TICK -> {
					if (state.canFire()) {
						fireTrigger(ctx, instance, anchor, trigger, state, null, center, direction);
					}
				}
				default -> {
				}
			}
		}
		instance.setActiveTriggers(activeTriggersForInstance(instance.castId()));
		if (anchor.kind() == EmitterKind.SIGIL && !anchor.triggerStates().isEmpty()
				&& anchor.triggerStates().values().stream().noneMatch(TriggerState::canFire)) {
			removeAnchor(anchor, false);
		}
	}

	private ShapeNode defaultAnchorShape(PersistentEmitter anchor) {
		if (anchor.kind() == EmitterKind.AURA) {
			return new ShapeNode("shape", ShapeKind.SELF, 3.0, 0.0, 0.0, 0.0, 0.0, "self");
		}
		return new ShapeNode("shape", ShapeKind.ZONE, 3.0, 0.0, 0.0, 0.0, 0.0, "aim");
	}

	private Vec3 anchorCenter(PersistentEmitter anchor, ServerPlayer owner) {
		if (anchor.kind() == EmitterKind.AURA || anchor.fixedCenter() == null) {
			return EffectApplier.bodyCenter(owner);
		}
		return anchor.fixedCenter();
	}

	private List<LivingEntity> selectAnchorInsideEntities(ProgramRuntimeContext ctx, ShapeNode shape, Vec3 center,
			ServerConfig config) {
		// Reuse target selection with no hit exclusion by using a fresh guard.
		ProgramRuntimeContext clean = ctx.withHits(new CastHits());
		return selectShapeTargets(clean, shape, center, ctx.direction(), Math.max(1, config.caps.maxCandidateEntitiesPerHit));
	}

	private void fireAnchorExpiry(MinecraftServer server, CastInstance instance, ServerPlayer owner,
			PersistentEmitter anchor, ServerLevel level, long now, ServerConfig config) {
		Vec3 center = anchorCenter(anchor, owner);
		Vec3 direction = instance.direction();
		ProgramRuntimeContext ctx = new ProgramRuntimeContext(level, owner, instance, config,
				config.toBalanceDefaults(), center, direction, instance.power(), new CastHits(), 0, null, anchor);
		for (CompiledOp triggerOp : anchor.triggerOps()) {
			if (!(triggerOp instanceof CompiledOp.TriggerOp trigger)
					|| trigger.node().kind() != TriggerKind.ON_EXPIRY) {
				continue;
			}
			TriggerState state = anchor.triggerStates().get(trigger.nodeId());
			if (state != null && state.canFire()) {
				fireTrigger(ctx, instance, anchor, trigger, state, null, center, direction);
			}
		}
	}

	private void fireImpactTriggers(ProgramRuntimeContext ctx, CompiledOp sourceOp,
			@Nullable CompiledOp.ShapeOp shapeChild, ShapeNode shape, Vec3 center, @Nullable LivingEntity eventTarget) {
		CastInstance instance = ctx.instance();
		if (!instance.active()) {
			return;
		}
		LinkedHashMap<String, CompiledOp> triggers = new LinkedHashMap<>();
		collectDirectTriggers(sourceOp, triggers);
		if (shapeChild != null) {
			collectDirectTriggers(shapeChild, triggers);
		}
		if (triggers.isEmpty()) {
			return;
		}
		Map<String, TriggerState> states = instanceTriggerStates.computeIfAbsent(instance.castId(),
				ignored -> new LinkedHashMap<>());
		for (CompiledOp triggerOp : triggers.values()) {
			if (!(triggerOp instanceof CompiledOp.TriggerOp trigger)
					|| trigger.node().kind() != TriggerKind.ON_IMPACT) {
				continue;
			}
			TriggerNode node = trigger.node();
			TriggerState state = states.computeIfAbsent(node.id(), id -> new TriggerState(id, node.kind(),
					Math.max(0, Math.min(node.maxFires(), ctx.config().caps.maxTriggerFiresPerNode)),
					Math.max(64, ctx.config().caps.maxCandidateEntitiesPerHit)));
			if (state.canFire()) {
				fireTrigger(ctx, instance, null, trigger, state, eventTarget, center, ctx.direction());
			}
		}
		instanceTriggerStates.put(instance.castId(), states);
		instance.setActiveTriggers(activeTriggersForInstance(instance.castId()));
	}

	private void fireTrigger(ProgramRuntimeContext baseCtx, CastInstance instance, @Nullable PersistentEmitter anchor,
			CompiledOp.TriggerOp triggerOp, TriggerState state, @Nullable LivingEntity eventTarget,
			Vec3 center, Vec3 direction) {
		ServerConfig config = baseCtx.config();
		if (baseCtx.depth() + 1 > config.caps.maxTriggerDepth
				|| baseCtx.depth() + 1 > instance.compiledSpell().limits().maxTriggerDepth() + 2) {
			VoiceSorcery.LOGGER.debug("Trigger depth cap reached for {}", instance.castId());
			return;
		}
		if (!state.fire()) {
			return;
		}
		instance.incrementTriggerFires();
		totalTriggerFires++;
		Vec3 effectiveCenter = eventTarget != null ? EffectApplier.bodyCenter(eventTarget) : center;
		Vec3 effectiveDirection = eventTarget != null
				? eventTarget.getEyePosition().subtract(baseCtx.caster().getEyePosition()) : direction;
		if (effectiveDirection.lengthSqr() < 1.0E-8) {
			effectiveDirection = direction;
		}
		ProgramRuntimeContext ctx = new ProgramRuntimeContext(
				baseCtx.level(), baseCtx.caster(), instance, config, baseCtx.balance(),
				effectiveCenter, effectiveDirection, baseCtx.power(), new CastHits(),
				baseCtx.depth() + 1, eventTarget, anchor);
		ShapeNode shape = anchor != null && anchor.shapeOp() != null ? anchor.shapeOp().node() : null;
		int targetCap = anchor != null && anchor.sourceOp() instanceof CompiledOp.EmitterOp emitter
				? emitter.node().maxTargets() : 1;
		for (CompiledOp.Child child : triggerOp.children()) {
			if (child.port() != ProgramPort.ACTION) {
				continue;
			}
			CompiledOp action = child.op();
			if (eventTarget != null && action instanceof CompiledOp.EffectOp effectOp) {
				executeEffect(ctx, effectOp, null, null, 1);
			} else {
				executeOp(ctx.withHits(new CastHits()), action, shape, effectiveCenter, targetCap);
			}
		}
		if (anchor != null) {
			if (anchor.kind() == EmitterKind.ZONE || anchor.kind() == EmitterKind.SIGIL
					|| anchor.kind() == EmitterKind.AURA) {
				ServerLevel visualLevel = baseCtx.level();
				if (visualLevel != null) {
					Vec3 impactPoint = anchor.kind() == EmitterKind.AURA
							? anchorCenter(anchor, baseCtx.caster()) : effectiveCenter;
					double impactRadius = anchor.visualRadius();
					if (anchor.kind() == EmitterKind.AURA) {
						FormVisualEvents.sendNearby(visualLevel, impactPoint, () ->
								FormVisualEvents.auraImpact(anchor.anchorId(), anchor.visualEffect(),
										anchor.visualMutation(), impactPoint, impactRadius, 0,
										anchor.visualWeight(), anchor.visualMagnitude()), impactRadius);
					} else {
						String form = anchorForm(anchor.kind());
						FormVisualEvents.sendNearby(visualLevel, impactPoint, () ->
								FormVisualEvents.anchorImpact(anchor.anchorId(), form,
										anchor.visualEffect(), anchor.visualMutation(),
										impactPoint, impactRadius, anchor.visualWeight(),
										anchor.visualMagnitude()), impactRadius);
					}
				}
			}
			instance.setActiveTriggers(activeTriggersForInstance(instance.castId()));
		}
	}

	// ---------- Damage event hook ----------

	public void onDamageTaken(ServerPlayer player, DamageSource source) {
		if (player == null || source == null) {
			return;
		}
		Entity direct = source.getDirectEntity();
		if (!(direct instanceof LivingEntity attacker) || attacker == player) {
			return;
		}
		ServerConfig config = VoiceSorcery.serverConfig();
		if (!SpellTargeting.isEligible(player, attacker, config)) {
			return;
		}
		List<PersistentEmitter> snapshot = new ArrayList<>(anchors.values());
		for (PersistentEmitter anchor : snapshot) {
			if (!anchor.active() || !player.getUUID().equals(anchor.ownerId())) {
				continue;
			}
			CastInstance instance = instances.get(anchor.castId());
			if (instance == null || !instance.active()) {
				continue;
			}
			for (CompiledOp triggerOp : anchor.triggerOps()) {
				if (!(triggerOp instanceof CompiledOp.TriggerOp trigger)
						|| trigger.node().kind() != TriggerKind.ON_DAMAGE_TAKEN) {
					continue;
				}
				TriggerState state = anchor.triggerStates().get(trigger.nodeId());
				if (state == null || !state.canFire()) {
					continue;
				}
				Vec3 look = player.getLookAngle();
				ProgramRuntimeContext ctx = new ProgramRuntimeContext(
						player.level() instanceof ServerLevel serverLevel ? serverLevel : null,
						player, instance, config, config.toBalanceDefaults(),
						player.getEyePosition(),
						attacker.getEyePosition().subtract(player.getEyePosition()).lengthSqr() > 1.0E-8
								? attacker.getEyePosition().subtract(player.getEyePosition()) : look,
						instance.power(), new CastHits(), 0, attacker, anchor);
				if (ctx.level() == null) {
					continue;
				}
				fireTrigger(ctx, instance, anchor, trigger, state, attacker,
						EffectApplier.bodyCenter(player), ctx.direction());
				if (state.kind() == TriggerKind.ON_DAMAGE_TAKEN && !state.canFire()) {
					// Legacy Ward-style end when consumed.
					removeAnchor(anchor, false);
					completeIfIdle(instance);
				}
			}
		}
	}

	// ---------- Lifecycle cleanup ----------

	public void onOwnerRemoved(UUID ownerId) {
		if (ownerId == null) {
			return;
		}
		List<CastInstance> owned = new ArrayList<>();
		for (CastInstance instance : instances.values()) {
			if (ownerId.equals(instance.ownerId())) {
				owned.add(instance);
			}
		}
		for (CastInstance instance : owned) {
			cancelInstance(instance.castId(), CastInstance.State.CANCELLED, false);
		}
		for (PersistentEmitter anchor : new ArrayList<>(anchors.values())) {
			if (ownerId.equals(anchor.ownerId())) {
				removeAnchor(anchor, false);
			}
		}
	}

	public void onEntityUnload(Entity entity) {
		if (entity != null) {
			onOwnerRemoved(entity.getUUID());
		}
	}

	public void onWorldUnload(ResourceKey<Level> dimension) {
		if (dimension == null) {
			return;
		}
		List<CastInstance> inWorld = new ArrayList<>();
		for (CastInstance instance : instances.values()) {
			if (dimension.equals(instance.dimension())) {
				inWorld.add(instance);
			}
		}
		for (CastInstance instance : inWorld) {
			cancelInstance(instance.castId(), CastInstance.State.CANCELLED, false);
		}
	}

	public void reset() {
		instances.clear();
		anchors.clear();
		instanceTriggerStates.clear();
		scheduler.clear();
		lastServer = null;
		instancesStarted = 0;
		instancesCompleted = 0;
		instancesCancelled = 0;
		totalTriggerFires = 0;
		totalTasksExecuted = 0;
		maxInstancesObserved = 0;
		maxAnchorsObserved = 0;
		maxTriggersObserved = 0;
		maxTasksObserved = 0;
		nextAnchorId = 1L;
	}

	// ---------- Diagnostics ----------

	public int activeCastInstanceCount() {
		return (int) instances.values().stream().filter(CastInstance::active).count();
	}

	public int activePersistentEmitterCount() {
		return (int) anchors.values().stream().filter(PersistentEmitter::active).count();
	}

	public int activeTriggerCount() {
		int count = 0;
		for (PersistentEmitter anchor : anchors.values()) {
			if (!anchor.active()) {
				continue;
			}
			for (TriggerState state : anchor.triggerStates().values()) {
				if (state.canFire()) {
					count++;
				}
			}
		}
		for (Map<String, TriggerState> states : instanceTriggerStates.values()) {
			for (TriggerState state : states.values()) {
				if (state.canFire()) {
					count++;
				}
			}
		}
		return count;
	}

	public int pendingProgramTaskCount() {
		return scheduler.pendingCount();
	}

	public int activeCastInstanceCountFor(UUID ownerId) {
		return countInstancesForCaster(ownerId);
	}

	public int activePersistentEmitterCountFor(UUID ownerId) {
		return countPersistentForCaster(ownerId);
	}

	public long instancesStarted() {
		return instancesStarted;
	}

	public long instancesCompleted() {
		return instancesCompleted;
	}

	public long instancesCancelled() {
		return instancesCancelled;
	}

	public long totalTriggerFires() {
		return totalTriggerFires;
	}

	public long totalTasksExecuted() {
		return totalTasksExecuted;
	}

	public int maxInstancesObserved() {
		return maxInstancesObserved;
	}

	public int maxAnchorsObserved() {
		return maxAnchorsObserved;
	}

	public int maxTriggersObserved() {
		return maxTriggersObserved;
	}

	public int maxTasksObserved() {
		return maxTasksObserved;
	}

	private int countInstancesForCaster(UUID ownerId) {
		int count = 0;
		for (CastInstance instance : instances.values()) {
			if (ownerId != null && ownerId.equals(instance.ownerId()) && instance.active()) {
				count++;
			}
		}
		return count;
	}

	private int countPersistentForCaster(UUID ownerId) {
		int count = 0;
		for (PersistentEmitter anchor : anchors.values()) {
			if (anchor.active() && ownerId != null && ownerId.equals(anchor.ownerId())) {
				count++;
			}
		}
		return count;
	}

	private int activeTriggersForInstance(UUID castId) {
		int count = 0;
		for (PersistentEmitter anchor : anchors.values()) {
			if (anchor.active() && castId.equals(anchor.castId())) {
				for (TriggerState state : anchor.triggerStates().values()) {
					if (state.canFire()) {
						count++;
					}
				}
			}
		}
		Map<String, TriggerState> states = instanceTriggerStates.get(castId);
		if (states != null) {
			for (TriggerState state : states.values()) {
				if (state.canFire()) {
					count++;
				}
			}
		}
		return count;
	}

	private void updateMaxima() {
		maxInstancesObserved = Math.max(maxInstancesObserved, activeCastInstanceCount());
		maxAnchorsObserved = Math.max(maxAnchorsObserved, activePersistentEmitterCount());
		maxTriggersObserved = Math.max(maxTriggersObserved, activeTriggerCount());
		maxTasksObserved = Math.max(maxTasksObserved, scheduler.pendingCount());
	}

	private @Nullable ServerPlayer resolveOwner(MinecraftServer server, CastInstance instance) {
		if (server == null || instance == null) {
			return null;
		}
		ServerPlayer player = server.getPlayerList().getPlayer(instance.ownerId());
		if (player == null) {
			player = instance.casterRef();
		}
		if (player == null || player.isRemoved() || !player.isAlive() || player.isSpectator()) {
			return null;
		}
		if (!player.level().dimension().equals(instance.dimension())) {
			return null;
		}
		return player;
	}
}
