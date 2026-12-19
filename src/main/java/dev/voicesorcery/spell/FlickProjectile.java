package dev.voicesorcery.spell;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.balance.SpellPower;
import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.registry.ModEntities;
import dev.voicesorcery.registry.ModItems;
import dev.voicesorcery.spell.modifiers.SplitModifier;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.core.BlockPos;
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
 */
public final class FlickProjectile extends SpellProjectile implements ItemSupplier {
	private Blueprint blueprint;
	private SpellPower power;
	private boolean canSplit;
	private int lifetimeTicks;
	private int ageTicks;
	private UUID ownerUuid;
	private @Nullable UUID pageId;
	private @Nullable UUID castId;
	private boolean countedProjectile;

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
			@Nullable UUID castId
	) {
		super(type, level);
		this.blueprint = blueprint.canonical();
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
				castId
		);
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
		return projectile;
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
		if (++ageTicks > lifetimeTicks) {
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
			return living != getOwner()
					&& !living.isRemoved()
					&& living.isAlive()
					&& SpellTargeting.isEligible(caster, living, config);
		});

		EntityHitResult entityHit = null;
		double bestDistanceSq = nearestDistanceSq;
		for (Entity entity : candidates) {
			Optional<Vec3> hit = entity.getBoundingBox().inflate(0.3).clip(start, end);
			if (hit.isPresent()) {
				double distanceSq = start.distanceToSqr(hit.get());
				if (distanceSq <= bestDistanceSq) {
					bestDistanceSq = distanceSq;
					entityHit = new EntityHitResult(entity, hit.get());
				}
			}
		}

		if (entityHit != null) {
			Vec3 impact = entityHit.getLocation();
			setPos(impact);
			impact(serverLevel, caster, entityHit.getEntity(), impact);
		} else if (blockHit.getType() != HitResult.Type.MISS) {
			Vec3 impact = blockHit.getLocation();
			setPos(impact);
			impact(serverLevel, caster, null, impact);
		} else {
			setPos(end);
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
				storedCastId
		);
		if (storedBlueprint.isCantrip()) {
			if (directHit instanceof LivingEntity living) {
				applyCantripKnockback(context, living);
			}
		} else if (storedBlueprint.effect() != null) {
			if (directHit instanceof LivingEntity living) {
				EffectApplier.applyTo(context, living, true);
			}
			double radius = EffectApplier.areaRadius(context);
			if (radius > 0.0) {
				LivingEntity exclude = directHit instanceof LivingEntity living ? living : null;
				EffectApplier.applyArea(context, impactPosition, radius, exclude, true);
			}
		}

		if (storedCanSplit
				&& WordRegistry.FLICK.equals(storedBlueprint.form())
				&& storedBlueprint.modifiers().contains(WordRegistry.SPLIT)) {
			SplitModifier.spawnChildren(serverLevel, caster, storedBlueprint, impactPosition, movement, storedPower, storedPageId, storedCastId);
		}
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
