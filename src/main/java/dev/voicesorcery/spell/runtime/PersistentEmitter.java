package dev.voicesorcery.spell.runtime;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import dev.voicesorcery.program.compile.CompiledOp;
import dev.voicesorcery.program.model.EmitterKind;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Bounded persistent ZONE/AURA/PERSIST anchor owned by a cast instance. */
public final class PersistentEmitter {
	private final long anchorId;
	private final UUID castId;
	private final UUID ownerId;
	private final ResourceKey<Level> dimension;
	private final EmitterKind kind;
	private final CompiledOp sourceOp;
	private final @Nullable CompiledOp.ShapeOp shapeOp;
	private final List<CompiledOp> actionOps;
	private final Map<String, TriggerState> triggerStates = new LinkedHashMap<>();
	private final int intervalTicks;
	private final long expiryTick;
	private final @Nullable Vec3 fixedCenter;
	private final long armedUntilTick;
	private long nextPulseTick;
	private boolean active = true;
	private @Nullable Identifier visualEffect;
	private @Nullable Identifier visualMutation;
	private double visualRadius;
	private int visualWeight;
	private double visualMagnitude;

	public PersistentEmitter(
			long anchorId,
			UUID castId,
			UUID ownerId,
			ResourceKey<Level> dimension,
			EmitterKind kind,
			CompiledOp sourceOp,
			@Nullable CompiledOp.ShapeOp shapeOp,
			List<CompiledOp> actionOps,
			Map<String, TriggerState> triggerStates,
			int intervalTicks,
			long expiryTick,
			@Nullable Vec3 fixedCenter,
			long nextPulseTick
	) {
		this(anchorId, castId, ownerId, dimension, kind, sourceOp, shapeOp, actionOps, triggerStates,
				intervalTicks, expiryTick, fixedCenter, nextPulseTick, 0L);
	}

	public PersistentEmitter(
			long anchorId,
			UUID castId,
			UUID ownerId,
			ResourceKey<Level> dimension,
			EmitterKind kind,
			CompiledOp sourceOp,
			@Nullable CompiledOp.ShapeOp shapeOp,
			List<CompiledOp> actionOps,
			Map<String, TriggerState> triggerStates,
			int intervalTicks,
			long expiryTick,
			@Nullable Vec3 fixedCenter,
			long nextPulseTick,
			long armedUntilTick
	) {
		this.anchorId = anchorId;
		this.castId = Objects.requireNonNull(castId, "castId");
		this.ownerId = Objects.requireNonNull(ownerId, "ownerId");
		this.dimension = Objects.requireNonNull(dimension, "dimension");
		this.kind = Objects.requireNonNull(kind, "kind");
		this.sourceOp = Objects.requireNonNull(sourceOp, "sourceOp");
		this.shapeOp = shapeOp;
		this.actionOps = List.copyOf(actionOps == null ? List.of() : actionOps);
		this.triggerStates.putAll(triggerStates == null ? Map.of() : triggerStates);
		this.intervalTicks = Math.max(1, intervalTicks);
		this.expiryTick = expiryTick;
		this.fixedCenter = fixedCenter;
		this.nextPulseTick = nextPulseTick;
		this.armedUntilTick = armedUntilTick;
	}

	public long armedUntilTick() {
		return armedUntilTick;
	}

	public boolean isArmed(long now) {
		return now >= armedUntilTick;
	}

	public long anchorId() {
		return anchorId;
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

	public EmitterKind kind() {
		return kind;
	}

	public CompiledOp sourceOp() {
		return sourceOp;
	}

	public @Nullable CompiledOp.ShapeOp shapeOp() {
		return shapeOp;
	}

	public List<CompiledOp> actionOps() {
		return actionOps;
	}

	public Map<String, TriggerState> triggerStates() {
		return triggerStates;
	}

	public List<CompiledOp> triggerOps() {
		List<CompiledOp> ops = new ArrayList<>();
		collectTriggerOps(sourceOp, ops);
		if (shapeOp != null) {
			collectTriggerOps(shapeOp, ops);
		}
		return List.copyOf(ops);
	}

	private static void collectTriggerOps(CompiledOp op, List<CompiledOp> out) {
		for (CompiledOp.Child child : op.children()) {
			if (child.port() == dev.voicesorcery.program.model.ProgramPort.TRIGGER
					&& child.op() instanceof CompiledOp.TriggerOp trigger) {
				out.add(trigger);
			}
			if (child.op() instanceof CompiledOp.ShapeOp shape) {
				collectTriggerOps(shape, out);
			}
		}
	}

	public int intervalTicks() {
		return intervalTicks;
	}

	public long expiryTick() {
		return expiryTick;
	}

	public long nextPulseTick() {
		return nextPulseTick;
	}

	public void setNextPulseTick(long nextPulseTick) {
		this.nextPulseTick = nextPulseTick;
	}

	public boolean active() {
		return active;
	}

	public void deactivate() {
		active = false;
	}

	public @Nullable Vec3 fixedCenter() {
		return fixedCenter;
	}

	public int activeTriggerCount() {
		int count = 0;
		for (TriggerState state : triggerStates.values()) {
			if (state.canFire()) {
				count++;
			}
		}
		return count;
	}

	/** Client-display metadata cached at anchor creation; never gameplay authority. */
	public void setVisualProfile(@Nullable Identifier effect, @Nullable Identifier mutation, double radius) {
		setVisualProfile(effect, mutation, radius, 0, 0.0);
	}

	public void setVisualProfile(@Nullable Identifier effect, @Nullable Identifier mutation, double radius,
			int weight, double visualMagnitude) {
		this.visualEffect = effect;
		this.visualMutation = mutation;
		this.visualRadius = Double.isFinite(radius) && radius > 0.0 ? radius : 0.0;
		this.visualWeight = Math.max(0, weight);
		this.visualMagnitude = Double.isFinite(visualMagnitude) && visualMagnitude > 0.0
				? visualMagnitude : 0.0;
	}

	public @Nullable Identifier visualEffect() {
		return visualEffect;
	}

	public @Nullable Identifier visualMutation() {
		return visualMutation;
	}

	public double visualRadius() {
		return visualRadius;
	}

	public int visualWeight() {
		return visualWeight;
	}

	public double visualMagnitude() {
		return visualMagnitude;
	}
}
