package dev.voicesorcery.spell;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.balance.SpellPower;
import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.registry.ModEntities;
import dev.voicesorcery.registry.ModItems;
import dev.voicesorcery.spell.modifiers.ChainModifier;
import dev.voicesorcery.spell.modifiers.DetonateModifier;
import dev.voicesorcery.spell.modifiers.PierceModifier;
import dev.voicesorcery.spell.modifiers.SplitModifier;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ItemSupplier;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Flick projectile. Moves itself on the server only, evaluates at most
 * {@code caps.maxCandidateEntitiesPerHit} nearby entities per tick, stops on
 * blocks, never changes blocks, and applies its Effect through the central
 * {@link EffectApplier}. Split children have {@code canSplit = false}.
 *
 * <p>With the Pierce Modifier, the projectile tracks pierced entity UUIDs,
 * applies later hits at per-index falloff, and continues until its target cap,
 * a block hit, or lifetime expiry before running the one normal impact
 * finalize (area/detonation/Quake pulse and Chain Modifier).</p>
 */
public final class FlickProjectile extends SpellProjectile implements ItemSupplier {
	private static final double EPSILON = 1.0E-9;
	private Blueprint blueprint;
	private SpellPower power;
	private boolean canSplit;
	private int lifetimeTicks;
	private int ageTicks;
	private UUID ownerUuid;
	private @Nullable UUID pageId;
	private @Nullable UUID castId;
	private boolean countedProjectile;
	private final CastHits hitGuard = new CastHits();
	private final Set<UUID> piercedIds = new LinkedHashSet<>();
	private @Nullable LivingEntity piercingOrigin;
	private int piercedHits;
	private @Nullable ImpactHook impactHook;
	private double shoutRadiusMultiplier = 1.0;
	private double shoutKnockbackMultiplier = 1.0;
	/** Non-null for schema-2 resolved-plan projectiles: numeric burst radius from the plan, never a tier boolean. */
	private @Nullable Double resolvedBurstRadius;
	private double resolvedVisualExtent;
	private int visualWeight;
	private double visualMagnitude;
	private long flickVisualId;
	private boolean flickVisualStarted;
	private boolean flickVisualEnded;
	private boolean emitStartVisual = true;

	/** Runtime hook invoked after projectile delivery resolves at an impact/hit. */
	@FunctionalInterface
	public interface ImpactHook {
		void onImpact(ServerLevel level, ServerPlayer caster, @Nullable LivingEntity directHit,
				Vec3 impactPosition, Vec3 direction);
	}

	/** EntityType factory constructor (also used on the client). */
	public FlickProjectile(EntityType<? extends FlickProjectile> type, Level level) {
		super(type, level);
		this.setNoGravity(true);
	}

	private FlickProjectile(
			EntityType<? extends FlickProjectile> type,
			ServerLevel level,
			ServerPlayer caster,
			Blueprint blueprint,
			SpellPower power,
			boolean canSplit,
			int lifetimeTicks,
			@Nullable UUID pageId,
			@Nullable UUID castId,
			@Nullable ImpactHook impactHook,
			@Nullable Double resolvedBurstRadius,
			double resolvedVisualExtent,
			int visualWeight,
			double visualMagnitude,
			boolean emitStartVisual
	) {
		super(type, level);
		this.blueprint = blueprint.canonical();
		this.resolvedBurstRadius = resolvedBurstRadius;
		this.resolvedVisualExtent = Double.isFinite(resolvedVisualExtent)
				? Math.max(0.0, resolvedVisualExtent) : 0.0;
		this.visualWeight = Math.max(0, visualWeight);
		this.visualMagnitude = Double.isFinite(visualMagnitude) && visualMagnitude > 0.0
				? visualMagnitude : 0.0;
		this.emitStartVisual = emitStartVisual;
		this.impactHook = impactHook;
		this.power = Objects.requireNonNull(power, "power");
		this.canSplit = canSplit;
		this.lifetimeTicks = lifetimeTicks;
		this.ownerUuid = caster.getUUID();
		this.pageId = pageId;
		this.castId = castId;
		this.setOwner(caster);
		this.setNoGravity(true);
	}

	/**
	 * Spawns a projectile if the per-caster live projectile cap allows it. A
	 * capped spawn fails gracefully (debug log) and never creates uncapped work.
	 */
	@Nullable
	public static FlickProjectile spawn(
			ServerLevel level,
			ServerPlayer caster,
			Blueprint blueprint,
			SpellPower power,
			boolean canSplit,
			int lifetimeTicks,
			Vec3 position,
			Vec3 velocity
	) {
		return spawn(level, caster, blueprint, power, canSplit, lifetimeTicks, position, velocity, null, null);
	}

	@Nullable
	public static FlickProjectile spawn(
			ServerLevel level,
			ServerPlayer caster,
			Blueprint blueprint,
			SpellPower power,
			boolean canSplit,
			int lifetimeTicks,
			Vec3 position,
			Vec3 velocity,
			@Nullable UUID pageId,
			@Nullable UUID castId
	) {
		return spawnWithHook(level, caster, blueprint, power, canSplit, lifetimeTicks, position, velocity,
				pageId, castId, null);
	}

	@Nullable
	public static FlickProjectile spawnWithHook(
			ServerLevel level,
			ServerPlayer caster,
			Blueprint blueprint,
			SpellPower power,
			boolean canSplit,
			int lifetimeTicks,
			Vec3 position,
			Vec3 velocity,
			@Nullable UUID pageId,
			@Nullable UUID castId,
			@Nullable ImpactHook impactHook
	) {
		return spawnWithHook(level, caster, blueprint, power, canSplit, lifetimeTicks, position, velocity,
				pageId, castId, impactHook, 1.0, 1.0);
	}

	@Nullable
	public static FlickProjectile spawnWithHook(
			ServerLevel level,
			ServerPlayer caster,
			Blueprint blueprint,
			SpellPower power,
			boolean canSplit,
			int lifetimeTicks,
			Vec3 position,
			Vec3 velocity,
			@Nullable UUID pageId,
			@Nullable UUID castId,
			@Nullable ImpactHook impactHook,
			double shoutRadiusMultiplier,
			double shoutKnockbackMultiplier
	) {
		return spawnWithHook(level, caster, blueprint, power, canSplit, lifetimeTicks, position, velocity,
				pageId, castId, impactHook, shoutRadiusMultiplier, shoutKnockbackMultiplier, null);
	}

	/** Resolved-plan projectile spawn: carries a concrete burst radius independent of legacy size tiers. */
	@Nullable
	public static FlickProjectile spawnResolved(
			ServerLevel level,
			ServerPlayer caster,
			Blueprint blueprint,
			SpellPower power,
			boolean canSplit,
			int lifetimeTicks,
			Vec3 position,
			Vec3 velocity,
			@Nullable UUID pageId,
			@Nullable UUID castId,
			@Nullable ImpactHook impactHook,
			double shoutRadiusMultiplier,
			double shoutKnockbackMultiplier,
			double resolvedBurstRadius
	) {
		return spawnWithHook(level, caster, blueprint, power, canSplit, lifetimeTicks, position, velocity,
				pageId, castId, impactHook, shoutRadiusMultiplier, shoutKnockbackMultiplier,
				Math.max(0.0, resolvedBurstRadius));
	}

	/** Resolved-plan projectile spawn carrying the full cosmetic envelope. */
	@Nullable
	public static FlickProjectile spawnResolved(
			ServerLevel level,
			ServerPlayer caster,
			Blueprint blueprint,
			SpellPower power,
			boolean canSplit,
			int lifetimeTicks,
			Vec3 position,
			Vec3 velocity,
			@Nullable UUID pageId,
			@Nullable UUID castId,
			@Nullable ImpactHook impactHook,
			double shoutRadiusMultiplier,
			double shoutKnockbackMultiplier,
			double resolvedBurstRadius,
			double resolvedVisualExtent,
			int visualWeight,
			double visualMagnitude
	) {
		return spawnInternal(level, caster, blueprint, power, canSplit, lifetimeTicks, position, velocity,
				pageId, castId, impactHook, shoutRadiusMultiplier, shoutKnockbackMultiplier,
				Math.max(0.0, resolvedBurstRadius), resolvedVisualExtent, visualWeight,
				visualMagnitude, true);
	}

	/** Legacy-path spawn carrying resolved cosmetic envelope while preserving nullable burst behavior. */
	@Nullable
	public static FlickProjectile spawnEnveloped(
			ServerLevel level,
			ServerPlayer caster,
			Blueprint blueprint,
			SpellPower power,
			boolean canSplit,
			int lifetimeTicks,
			Vec3 position,
			Vec3 velocity,
			@Nullable UUID pageId,
			@Nullable UUID castId,
			@Nullable ImpactHook impactHook,
			double shoutRadiusMultiplier,
			double shoutKnockbackMultiplier,
			@Nullable Double resolvedBurstRadius,
			double resolvedVisualExtent,
			int visualWeight,
			double visualMagnitude
	) {
		return spawnInternal(level, caster, blueprint, power, canSplit, lifetimeTicks, position, velocity,
				pageId, castId, impactHook, shoutRadiusMultiplier, shoutKnockbackMultiplier,
				resolvedBurstRadius, resolvedVisualExtent, visualWeight, visualMagnitude, true);
	}

	/** Split child spawn: the Split visual renders the branches, so suppress a child START. */
	@Nullable
	public static FlickProjectile spawnSplitChild(
			ServerLevel level,
			ServerPlayer caster,
			Blueprint blueprint,
			SpellPower power,
			int lifetimeTicks,
			Vec3 position,
			Vec3 velocity,
			@Nullable UUID pageId,
			@Nullable UUID castId,
			double resolvedVisualExtent,
			int visualWeight,
			double visualMagnitude
	) {
		return spawnInternal(level, caster, blueprint, power, false, lifetimeTicks, position, velocity,
				pageId, castId, null, 1.0, 1.0, null, resolvedVisualExtent, visualWeight,
				visualMagnitude, false);
	}

	@Nullable
	public static FlickProjectile spawnWithHook(
			ServerLevel level,
			ServerPlayer caster,
			Blueprint blueprint,
			SpellPower power,
			boolean canSplit,
			int lifetimeTicks,
			Vec3 position,
			Vec3 velocity,
			@Nullable UUID pageId,
			@Nullable UUID castId,
			@Nullable ImpactHook impactHook,
			double shoutRadiusMultiplier,
			double shoutKnockbackMultiplier,
			@Nullable Double resolvedBurstRadius
	) {
		double extent = resolvedBurstRadius != null ? Math.max(0.0, resolvedBurstRadius) : 0.0;
		return spawnInternal(level, caster, blueprint, power, canSplit, lifetimeTicks, position, velocity,
				pageId, castId, impactHook, shoutRadiusMultiplier, shoutKnockbackMultiplier,
				resolvedBurstRadius, extent, 0, 0.0, true);
	}

	private static @Nullable FlickProjectile spawnInternal(
			ServerLevel level,
			ServerPlayer caster,
			Blueprint blueprint,
			SpellPower power,
			boolean canSplit,
			int lifetimeTicks,
			Vec3 position,
			Vec3 velocity,
			@Nullable UUID pageId,
			@Nullable UUID castId,
			@Nullable ImpactHook impactHook,
			double shoutRadiusMultiplier,
			double shoutKnockbackMultiplier,
			@Nullable Double resolvedBurstRadius,
			double resolvedVisualExtent,
			int visualWeight,
			double visualMagnitude,
			boolean emitStartVisual
	) {
		CastService service = VoiceSorcery.castService();
		if (service == null || !service.tryRegisterProjectile(caster.getUUID())) {
			VoiceSorcery.LOGGER.debug("Projectile cap reached for {}; spawn skipped", caster.getUUID());
			return null;
		}
		FlickProjectile projectile = new FlickProjectile(
				ModEntities.FLICK_PROJECTILE,
				level,
				caster,
				blueprint,
				power,
				canSplit,
				lifetimeTicks,
				pageId,
				castId,
				impactHook,
				resolvedBurstRadius,
				resolvedVisualExtent,
				visualWeight,
				visualMagnitude,
				emitStartVisual
		);
		projectile.shoutRadiusMultiplier = Double.isFinite(shoutRadiusMultiplier) && shoutRadiusMultiplier > 0.0
				? shoutRadiusMultiplier : 1.0;
		projectile.shoutKnockbackMultiplier = Double.isFinite(shoutKnockbackMultiplier)
				&& shoutKnockbackMultiplier > 0.0 ? shoutKnockbackMultiplier : 1.0;
		projectile.setPos(position.x, position.y, position.z);
		projectile.setDeltaMovement(velocity);
		projectile.setYRot(caster.getYRot());
		projectile.setXRot(caster.getXRot());
		projectile.countedProjectile = true;
		if (!level.addFreshEntity(projectile)) {
			projectile.countedProjectile = false;
			service.releaseProjectile(caster.getUUID());
			return null;
		}
		service.recordProjectileSpawned();
		if (emitStartVisual) {
			projectile.emitStartVisual(level);
		}
		return projectile;
	}

	private void emitStartVisual(ServerLevel level) {
		if (blueprint == null) {
			return;
		}
		flickVisualId = FormVisualEvents.nextVisualId();
		flickVisualStarted = true;
		double extent = visualBroadcastExtent();
		Vec3 origin = position();
		Vec3 velocity = getDeltaMovement();
		int lifetime = Math.max(1, lifetimeTicks);
		Identifier effect = blueprint.effect();
		Identifier mutation = blueprint.mutation();
		int weight = visualWeight;
		double magnitude = visualMagnitude;
		FormVisualEvents.sendNearby(level, origin, () -> FormVisualEvents.flick(
				flickVisualId, effect, mutation, origin, velocity, lifetime, resolvedVisualExtent,
				1, weight, magnitude), extent);
	}

	private void emitEndVisual() {
		if (!flickVisualStarted || flickVisualEnded || level() == null || level().isClientSide()) {
			return;
		}
		flickVisualEnded = true;
		if (!(level() instanceof ServerLevel serverLevel) || blueprint == null) {
			return;
		}
		Vec3 point = position();
		double extent = visualBroadcastExtent();
		long visualId = flickVisualId;
		Identifier effect = blueprint.effect();
		Identifier mutation = blueprint.mutation();
		FormVisualEvents.sendNearby(serverLevel, point, () -> FormVisualEvents.flickEnd(
				visualId, effect, mutation, point, extent), extent);
	}

	private void emitImpactVisual(ServerLevel level, Vec3 point, int count) {
		if (level == null || point == null || blueprint == null) {
			return;
		}
		double radius = resolvedBurstRadius != null && resolvedBurstRadius > 0.0
				? resolvedBurstRadius : resolvedVisualExtent;
		double extent = Math.max(radius, 0.0);
		long id = FormVisualEvents.nextVisualId();
		Identifier effect = blueprint.effect();
		Identifier mutation = blueprint.mutation();
		int weight = visualWeight;
		double magnitude = visualMagnitude;
		FormVisualEvents.sendNearby(level, point, () -> FormVisualEvents.flickImpact(
				id, effect, mutation, point, radius, count, weight, magnitude), extent);
	}

	private double visualBroadcastExtent() {
		if (resolvedVisualExtent > 0.0) {
			return resolvedVisualExtent;
		}
		return resolvedBurstRadius != null ? Math.max(0.0, resolvedBurstRadius) : 0.0;
	}

	private double resolvedPierceExtent() {
		double extent = visualBroadcastExtent();
		return extent > 0.0 ? extent : 0.0;
	}

	@Override
	public ItemStack getItem() {
		return new ItemStack(ModItems.FLICK_PROJECTILE_ITEM);
	}

	@Override
	public void tick() {
		if (isRemoved()) {
			return;
		}
		super.tick();
		if (level().isClientSide()) {
			return;
		}
		advanceServerTick();
	}

	private void advanceServerTick() {
		if (!(level() instanceof ServerLevel serverLevel)) {
			return;
		}
		boolean piercing = PierceModifier.isActive(blueprint);
		if (++ageTicks > lifetimeTicks) {
			if (piercing) {
				ServerPlayer caster = resolveServerCaster();
				if (caster != null) {
					finalizePiercing(serverLevel, caster, position(), currentDirection(caster));
				}
			}
			discard();
			return;
		}
		ServerPlayer caster = resolveServerCaster();
		if (caster == null) {
			discard();
			return;
		}
		Vec3 start = position();
		Vec3 movement = getDeltaMovement();
		if (movement.lengthSqr() < 1.0E-8) {
			discard();
			return;
		}
		Vec3 end = start.add(movement);

		BlockHitResult blockHit = serverLevel.clip(new ClipContext(
				start,
				end,
				ClipContext.Block.COLLIDER,
				ClipContext.Fluid.NONE,
				this
		));
		double nearestDistanceSq = movement.lengthSqr();
		if (blockHit.getType() != HitResult.Type.MISS) {
			nearestDistanceSq = start.distanceToSqr(blockHit.getLocation());
		}

		ServerConfig config = VoiceSorcery.serverConfig();
		int candidateCap = config.caps.maxCandidateEntitiesPerHit;
		int[] evaluated = { 0 };
		AABB sweep = getBoundingBox().expandTowards(movement).inflate(0.3);
		List<Entity> candidates = serverLevel.getEntities(this, sweep, entity -> {
			if (evaluated[0] >= candidateCap) {
				return false;
			}
			evaluated[0]++;
			if (!(entity instanceof LivingEntity living)) {
				return false;
			}
			if (piercing && piercedIds.contains(living.getUUID())) {
				return false;
			}
			return living != getOwner()
					&& !living.isRemoved()
					&& living.isAlive()
					&& SpellTargeting.isEligible(caster, living, config);
		});

		EntityHitResult entityHit = null;
		double bestDistanceSq = nearestDistanceSq;
		UUID bestId = null;
		for (Entity entity : candidates) {
			Optional<Vec3> hit = entity.getBoundingBox().inflate(0.3).clip(start, end);
			if (hit.isPresent()) {
				double distanceSq = start.distanceToSqr(hit.get());
				boolean better;
				if (piercing) {
					better = distanceSq < bestDistanceSq - EPSILON
							|| (Math.abs(distanceSq - bestDistanceSq) <= EPSILON
									&& distanceSq <= nearestDistanceSq + EPSILON
									&& (bestId == null || entity.getUUID().compareTo(bestId) < 0));
				} else {
					better = distanceSq <= bestDistanceSq;
				}
				if (better) {
					bestDistanceSq = distanceSq;
					bestId = entity.getUUID();
					entityHit = new EntityHitResult(entity, hit.get());
				}
			}
		}

		if (entityHit != null) {
			Vec3 impact = entityHit.getLocation();
			setPos(impact);
			if (piercing) {
				handlePiercingHit(serverLevel, caster, entityHit.getEntity(), impact);
			} else {
				impact(serverLevel, caster, entityHit.getEntity(), impact);
			}
		} else if (blockHit.getType() != HitResult.Type.MISS) {
			Vec3 impact = blockHit.getLocation();
			setPos(impact);
			if (piercing) {
				finalizePiercing(serverLevel, caster, impact, currentDirection(caster));
				discard();
			} else {
				impact(serverLevel, caster, null, impact);
			}
		} else {
			setPos(end);
		}
	}

	private Vec3 currentDirection(ServerPlayer caster) {
		Vec3 movement = getDeltaMovement();
		Vec3 direction = movement.lengthSqr() > 1.0E-8 ? movement.normalize() : caster.getLookAngle().normalize();
		if (direction.lengthSqr() < 1.0E-8) {
			direction = new Vec3(0.0, 0.0, 1.0);
		}
		return direction;
	}

	private SpellContext buildContext(ServerLevel serverLevel, ServerPlayer caster, Vec3 impactPosition, Vec3 direction) {
		ServerConfig config = VoiceSorcery.serverConfig();
		return new SpellContext(
				serverLevel,
				caster,
				blueprint,
				config.toBalanceDefaults(),
				config,
				impactPosition,
				direction,
				power,
				pageId,
				castId,
				hitGuard,
				shoutRadiusMultiplier,
				shoutKnockbackMultiplier
		);
	}

	private void handlePiercingHit(
			ServerLevel serverLevel,
			ServerPlayer caster,
			Entity directHit,
			Vec3 impactPosition
	) {
		if (!(directHit instanceof LivingEntity living)) {
			finalizePiercing(serverLevel, caster, impactPosition, currentDirection(caster));
			discard();
			return;
		}
		if (blueprint == null) {
			discard();
			return;
		}
		ServerConfig config = VoiceSorcery.serverConfig();
		int index = piercedHits;
		SpellContext context = buildContext(serverLevel, caster, impactPosition, currentDirection(caster));
		if (!blueprint.isCantrip() && blueprint.effect() != null) {
			double potency = index == 0 ? 1.0 : PierceModifier.potency(config, index);
			EffectApplier.applyTo(context, living, index == 0, power.scale(potency));
		}
		piercedIds.add(living.getUUID());
		piercedHits++;
		if (index == 0) {
			piercingOrigin = living;
		}
		SpellFeedback.send(serverLevel, impactPosition, "impact", blueprint.effect());
		emitImpactVisual(serverLevel, impactPosition, 1);
		PierceModifier.emitPierceVisual(serverLevel, blueprint.effect(), blueprint.mutation(),
				impactPosition, currentDirection(caster), resolvedPierceExtent(), 1,
				visualWeight, visualMagnitude);
		if (impactHook != null) {
			try {
				impactHook.onImpact(serverLevel, caster, living, impactPosition, currentDirection(caster));
			} catch (RuntimeException exception) {
				VoiceSorcery.LOGGER.warn("Projectile impact hook failed: {}", exception.toString());
			}
		}
		if (piercedHits >= PierceModifier.maxTargets(config)) {
			finalizePiercing(serverLevel, caster, impactPosition, currentDirection(caster));
			discard();
		} else {
			setPos(impactPosition);
		}
	}

	/** Runs the one normal impact finalize after Flick's Pierce hits stop. */
	private void finalizePiercing(ServerLevel serverLevel, ServerPlayer caster, Vec3 impactPosition, Vec3 direction) {
		if (blueprint == null) {
			return;
		}
		if (piercedHits == 0) {
			SpellFeedback.send(serverLevel, impactPosition, "impact",
					blueprint.isCantrip() ? null : blueprint.effect());
			emitImpactVisual(serverLevel, impactPosition, 1);
			if (impactHook != null) {
				try {
					impactHook.onImpact(serverLevel, caster, null, impactPosition, direction);
				} catch (RuntimeException exception) {
					VoiceSorcery.LOGGER.warn("Projectile impact hook failed: {}", exception.toString());
				}
			}
		}
		if (blueprint.isCantrip() || blueprint.effect() == null) {
			return;
		}
		SpellContext context = buildContext(serverLevel, caster, impactPosition, direction);
		if (resolvedBurstRadius != null) {
			applyResolvedBurst(serverLevel, context, impactPosition, null);
		} else if (WordRegistry.QUAKE.equals(blueprint.effect())) {
			EffectApplier.triggerQuakePulse(context, impactPosition, direction);
		} else {
			DetonateModifier.applyImpactBurst(context, impactPosition, null, true);
		}
		if (piercingOrigin != null) {
			ChainModifier.apply(context, piercingOrigin);
		}
		if (canSplit && SplitModifier.shouldSplit(blueprint)) {
			SplitModifier.spawnChildren(serverLevel, caster, blueprint, impactPosition,
					getDeltaMovement(), power, pageId, castId, visualWeight, visualMagnitude,
					resolvedVisualExtent);
		}
	}

	private void impact(ServerLevel serverLevel, ServerPlayer caster, @Nullable Entity directHit, Vec3 impactPosition) {
		ServerConfig config = VoiceSorcery.serverConfig();
		Blueprint storedBlueprint = blueprint;
		SpellPower storedPower = power;
		boolean storedCanSplit = canSplit;
		Vec3 movement = getDeltaMovement();
		Vec3 direction = movement.lengthSqr() > 1.0E-8 ? movement.normalize() : caster.getLookAngle().normalize();
		if (direction.lengthSqr() < 1.0E-8) {
			direction = new Vec3(0.0, 0.0, 1.0);
		}
		// Remove the parent before spawning Split children so it does not count
		// against the live projectile cap or remain as an extra entity.
		discard();

		if (storedBlueprint == null) {
			return;
		}
		SpellFeedback.send(serverLevel, impactPosition, "impact",
				storedBlueprint.isCantrip() ? null : storedBlueprint.effect());
		emitImpactVisual(serverLevel, impactPosition, 1);
		UUID storedPageId = pageId;
		UUID storedCastId = castId;
		SpellContext context = new SpellContext(
				serverLevel,
				caster,
				storedBlueprint,
				config.toBalanceDefaults(),
				config,
				impactPosition,
				direction,
				storedPower,
				storedPageId,
				storedCastId,
				hitGuard,
				shoutRadiusMultiplier,
				shoutKnockbackMultiplier
		);
		if (storedBlueprint.isCantrip()) {
			if (directHit instanceof LivingEntity living) {
				applyCantripKnockback(context, living);
			}
		} else if (storedBlueprint.effect() != null) {
			if (directHit instanceof LivingEntity living) {
				context.hits().reserve(living.getUUID());
				EffectApplier.applyTo(context, living, true);
			}
			if (resolvedBurstRadius != null) {
				LivingEntity exclude = directHit instanceof LivingEntity living ? living : null;
				applyResolvedBurst(serverLevel, context, impactPosition, exclude);
			} else if (WordRegistry.QUAKE.equals(storedBlueprint.effect())) {
				EffectApplier.triggerQuakePulse(context, impactPosition, direction);
			} else {
				LivingEntity exclude = directHit instanceof LivingEntity living ? living : null;
				DetonateModifier.applyImpactBurst(context, impactPosition, exclude, true);
			}
			if (directHit instanceof LivingEntity living) {
				ChainModifier.apply(context, living);
			}
		}

		if (storedCanSplit && SplitModifier.shouldSplit(storedBlueprint)) {
			SplitModifier.spawnChildren(serverLevel, caster, storedBlueprint, impactPosition, movement,
					storedPower, storedPageId, storedCastId, visualWeight, visualMagnitude,
					resolvedVisualExtent);
		}
		if (impactHook != null) {
			try {
				impactHook.onImpact(serverLevel, caster, directHit instanceof LivingEntity living ? living : null,
						impactPosition, direction);
			} catch (RuntimeException exception) {
				VoiceSorcery.LOGGER.warn("Projectile impact hook failed: {}", exception.toString());
			}
		}
	}

	private void applyResolvedBurst(ServerLevel serverLevel, SpellContext context, Vec3 impactPosition,
			@Nullable LivingEntity directHit) {
		double radius = resolvedBurstRadius == null ? 0.0 : resolvedBurstRadius;
		if (!(radius > 0.0) || context == null || context.effectId() == null) {
			return;
		}
		ServerConfig config = VoiceSorcery.serverConfig();
		int candidateCap = dev.voicesorcery.spell.plan.SpellLimits.from(config).maxCandidateEntitiesPerScan();
		EffectApplier.applyArea(context, impactPosition, radius, directHit, true, 0, candidateCap);
		SpellFeedback.send(serverLevel, impactPosition, "modifier_detonate", context.effectId());
		long visualId = FormVisualEvents.nextVisualId();
		int weight = visualWeight;
		double magnitude = visualMagnitude;
		FormVisualEvents.sendNearby(serverLevel, impactPosition, () -> FormVisualEvents.detonateImpact(
				visualId, context.effectId(), context.blueprint().mutation(), impactPosition, radius,
				weight, magnitude), radius);
	}

	private void applyCantripKnockback(SpellContext context, LivingEntity target) {
		Optional<SpellTargeting.Scaling> scaling = SpellTargeting.resolve(context, target);
		if (scaling.isEmpty()) {
			return;
		}
		Vec3 away = target.position().subtract(context.origin());
		Vec3 flat = new Vec3(away.x, 0.0, away.z);
		if (flat.lengthSqr() < 1.0E-6) {
			Vec3 look = context.direction();
			flat = new Vec3(look.x, 0.0, look.z);
		}
		if (flat.lengthSqr() < 1.0E-6) {
			flat = new Vec3(1.0, 0.0, 0.0);
		}
		// The cantrip keeps its original unscaled knockback path.
		double strength = context.config().spells.cantripKnockback * scaling.get().controlScale();
		flat = flat.normalize();
		Vec3 current = target.getDeltaMovement();
		target.setDeltaMovement(current.x + flat.x * strength, current.y, current.z + flat.z * strength);
		target.hurtMarked = true;
	}

	@Override
	public void remove(RemovalReason reason) {
		emitEndVisual();
		boolean release = countedProjectile;
		countedProjectile = false;
		super.remove(reason);
		if (release && VoiceSorcery.castService() != null) {
			VoiceSorcery.castService().releaseProjectile(ownerUuid);
		}
	}

	/** Entity persistence is disabled for projectiles; these are no-ops for safety. */
	@Override
	protected void defineSynchedData(SynchedEntityData.Builder builder) {
	}

	@Override
	protected void readAdditionalSaveData(net.minecraft.world.level.storage.ValueInput input) {
	}

	@Override
	protected void addAdditionalSaveData(net.minecraft.world.level.storage.ValueOutput output) {
	}
}
