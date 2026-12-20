package dev.voicesorcery.spell;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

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
