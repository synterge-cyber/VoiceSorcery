package dev.voicesorcery.spell.runtime;

import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import dev.voicesorcery.program.model.TriggerKind;

/** Bounded per-source/trigger fire counter and ON_ENTER inside set. */
public final class TriggerState {
	private final String triggerNodeId;
	private final TriggerKind kind;
	private final int maxFires;
	private final int insideCap;
	private final LinkedHashSet<UUID> inside = new LinkedHashSet<>();
	private int fires;

	public TriggerState(String triggerNodeId, TriggerKind kind, int maxFires, int insideCap) {
		this.triggerNodeId = Objects.requireNonNull(triggerNodeId, "triggerNodeId");
		this.kind = Objects.requireNonNull(kind, "kind");
		this.maxFires = Math.max(0, maxFires);
		this.insideCap = Math.max(1, insideCap);
	}

	public String triggerNodeId() {
		return triggerNodeId;
	}

	public TriggerKind kind() {
		return kind;
	}

	public int maxFires() {
		return maxFires;
	}

	public int fires() {
		return fires;
	}

	public boolean canFire() {
		return fires < maxFires;
	}

	public boolean fire() {
		if (!canFire()) {
			return false;
		}
		fires++;
		return true;
	}

	/** Marks an eligible target inside the area; returns true only for a newly entered target. */
	public boolean markEntered(UUID id) {
		if (id == null) {
			return false;
		}
		if (inside.contains(id)) {
			return false;
		}
		if (inside.size() >= insideCap) {
			UUID eldest = inside.iterator().next();
			inside.remove(eldest);
		}
		inside.add(id);
		return true;
	}

	public void retainInside(Set<UUID> present) {
		inside.retainAll(present);
	}

	public int insideCount() {
		return inside.size();
	}

	public Set<UUID> insideSnapshot() {
		return Set.copyOf(inside);
	}

	/** Replaces the inside set with {@code present} and returns IDs that just exited. */
	public Set<UUID> replaceInside(Set<UUID> present) {
		Set<UUID> exited = new LinkedHashSet<>();
		for (UUID id : inside) {
			if (!present.contains(id)) {
				exited.add(id);
			}
		}
		inside.clear();
		for (UUID id : present) {
			if (inside.size() >= insideCap) {
				break;
			}
			inside.add(id);
		}
		return exited;
	}

	public void clearInside() {
		inside.clear();
	}
}
