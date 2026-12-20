package dev.voicesorcery.spell;

import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

/**
 * Per-cast, server-thread, bounded hit guard. Forms reserve planned initial
 * targets before applying them and {@link EffectApplier} records applied
 * targets; selectors for area bursts, pulses, pierces, chains, and Split
 * delivery steps exclude every tracked UUID so one delivery never double-hits
 * a target. Excess entries beyond the hard cap fail closed (returns false).
 */
public final class CastHits {
	public static final int HARD_CAP = 4096;

	private final Set<UUID> tracked = new LinkedHashSet<>();
	private final boolean bypassesDamageCooldown;
	private final @Nullable Set<UUID> claimedCrushes;

	public CastHits() {
		this(false, null);
	}

	private CastHits(boolean bypassesDamageCooldown, @Nullable Set<UUID> claimedCrushes) {
		this.bypassesDamageCooldown = bypassesDamageCooldown;
		this.claimedCrushes = claimedCrushes;
	}

	/**
	 * Fresh hit guard for one scheduled Skyfall volley impact. Each impact is a
	 * separate delivery on its own schedule, so vanilla hurt cooldowns from an
	 * earlier impact must not swallow it.
	 */
	public static CastHits volleyImpact() {
		return new CastHits(true, null);
	}

	/**
	 * Fresh hit guard for one pulse of a Skyfall-delivered Vortex field. The
	 * shared claim set limits Crush to at most one trigger per target per volley.
	 */
	public static CastHits skyfallVortexPulse(Set<UUID> claimedCrushes) {
		return new CastHits(true, Objects.requireNonNull(claimedCrushes, "claimedCrushes"));
	}

	public boolean bypassesDamageCooldown() {
		return bypassesDamageCooldown;
	}

	/** Returns whether Crush may trigger for this target on this call. */
	public boolean tryClaimCrush(UUID targetId) {
		if (targetId == null) {
			return false;
		}
		if (claimedCrushes == null) {
			return true;
		}
		if (claimedCrushes.size() >= HARD_CAP) {
			return false;
		}
		return claimedCrushes.add(targetId);
	}

	/** Reserves a planned target; returns true when tracked (or already present). */
	public boolean reserve(UUID id) {
		if (id == null) {
			return false;
		}
		if (tracked.contains(id)) {
			return true;
		}
		if (tracked.size() >= HARD_CAP) {
			return false;
		}
		tracked.add(id);
		return true;
	}

	/** Records an applied target; returns false safely when the guard is full. */
	public boolean markApplied(UUID id) {
		if (id == null) {
			return false;
		}
		if (tracked.contains(id)) {
			return true;
		}
		if (tracked.size() >= HARD_CAP) {
			return false;
		}
		tracked.add(id);
		return true;
	}

	public boolean isReservedOrApplied(UUID id) {
		return id != null && tracked.contains(id);
	}

	public int size() {
		return tracked.size();
	}

	public void clear() {
		tracked.clear();
	}
}
