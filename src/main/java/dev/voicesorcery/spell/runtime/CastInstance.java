package dev.voicesorcery.spell.runtime;

import java.util.Objects;
import java.util.UUID;

import dev.voicesorcery.balance.SpellPower;
import dev.voicesorcery.program.compile.CompiledSpell;
import dev.voicesorcery.program.compile.CostPlan;
import dev.voicesorcery.program.compile.ShoutProfile;
import dev.voicesorcery.spell.CastMode;
import dev.voicesorcery.spell.plan.ResolvedCastPlan;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Server-memory-only bounded cast instance owning timeline/trigger/anchor work. */
public final class CastInstance {
	public enum State {
		ACTIVE,
		COMPLETED,
		CANCELLED,
		EXPIRED,
		FAILED
	}

	private final UUID castId;
	private final UUID ownerId;
	private final ResourceKey<Level> dimension;
	private final CompiledSpell compiledSpell;
	private final CostPlan costPlan;
	private final SpellPower power;
	private final Vec3 origin;
	private final Vec3 direction;
	private final @Nullable UUID pageId;
	private final long startTick;
	private State state = State.ACTIVE;
	private int executedOps;
	private int triggerFires;
	private int scheduleSequence;
	private int activeTriggers;
	private double tollPaid;
	private CastMode castMode = CastMode.NORMAL;
	private double shoutRadiusMultiplier = 1.0;
	private double shoutKnockbackMultiplier = 1.0;
	private @Nullable ServerPlayer casterRef;
	private @Nullable ResolvedCastPlan resolvedPlan;

	CastInstance(
			UUID castId,
			UUID ownerId,
			ResourceKey<Level> dimension,
			CompiledSpell compiledSpell,
			SpellPower power,
			Vec3 origin,
			Vec3 direction,
			@Nullable UUID pageId,
			long startTick
	) {
		this.castId = Objects.requireNonNull(castId, "castId");
		this.ownerId = Objects.requireNonNull(ownerId, "ownerId");
		this.dimension = Objects.requireNonNull(dimension, "dimension");
		this.compiledSpell = Objects.requireNonNull(compiledSpell, "compiledSpell");
		this.costPlan = compiledSpell.costPlan();
		this.power = Objects.requireNonNull(power, "power");
		this.origin = Objects.requireNonNull(origin, "origin");
		this.direction = Objects.requireNonNull(direction, "direction");
		this.pageId = pageId;
		this.startTick = startTick;
	}

	public UUID castId() {
		return castId;
	}

	public UUID ownerId() {
		return ownerId;
	}

	public ResourceKey<Level> dimension() {
		return dimension;
	}

	public CompiledSpell compiledSpell() {
		return compiledSpell;
	}

	public CostPlan costPlan() {
		return costPlan;
	}

	public SpellPower power() {
		return power;
	}

	public Vec3 origin() {
		return origin;
	}

	public Vec3 direction() {
		return direction;
	}

	public @Nullable UUID pageId() {
		return pageId;
	}

	public long startTick() {
		return startTick;
	}

	public State state() {
		return state;
	}

	public void setState(State state) {
		this.state = Objects.requireNonNull(state, "state");
	}

	public boolean active() {
		return state == State.ACTIVE;
	}

	public int executedOps() {
		return executedOps;
	}

	public void incrementExecutedOps() {
		executedOps++;
	}

	public int triggerFires() {
		return triggerFires;
	}

	public void incrementTriggerFires() {
		triggerFires++;
	}

	public int scheduleSequence() {
		return scheduleSequence;
	}

	public int nextSequence() {
		return scheduleSequence++;
	}

	public int activeTriggers() {
		return activeTriggers;
	}

	public void setActiveTriggers(int activeTriggers) {
		this.activeTriggers = Math.max(0, activeTriggers);
	}

	public double tollPaid() {
		return tollPaid;
	}

	public void setTollPaid(double tollPaid) {
		this.tollPaid = tollPaid;
	}

	public CastMode castMode() {
		return castMode;
	}

	public void applyShoutProfile(@Nullable ShoutProfile profile, CastMode mode) {
		this.castMode = CastMode.fromNullable(mode);
		if (profile != null && profile.supported()) {
			this.shoutRadiusMultiplier = profile.radiusMultiplier();
			this.shoutKnockbackMultiplier = profile.knockbackMultiplier();
		} else {
			this.shoutRadiusMultiplier = 1.0;
			this.shoutKnockbackMultiplier = 1.0;
		}
	}

	public double shoutRadiusMultiplier() {
		return shoutRadiusMultiplier;
	}

	public double shoutKnockbackMultiplier() {
		return shoutKnockbackMultiplier;
	}

	public @Nullable ServerPlayer casterRef() {
		return casterRef;
	}

	public @Nullable ResolvedCastPlan resolvedPlan() {
		return resolvedPlan;
	}

	public void setResolvedPlan(ResolvedCastPlan resolvedPlan) {
		this.resolvedPlan = resolvedPlan;
	}

	public void setCasterRef(@Nullable ServerPlayer casterRef) {
		this.casterRef = casterRef;
	}
}
