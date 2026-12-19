package dev.voicesorcery.spell.runtime;

import java.util.Objects;
import java.util.UUID;

/** Opaque compiled-op invocation task ordered by (dueTick, castId, sequence). */
public record ScheduledProgramTask(long dueTick, UUID castId, int sequence, ProgramTask action) implements Comparable<ScheduledProgramTask> {
	public ScheduledProgramTask {
		Objects.requireNonNull(castId, "castId");
		Objects.requireNonNull(action, "action");
	}

	@FunctionalInterface
	public interface ProgramTask {
		void run(long nowTick);
	}

	@Override
	public int compareTo(ScheduledProgramTask other) {
		int byTick = Long.compare(dueTick, other.dueTick);
		if (byTick != 0) {
			return byTick;
		}
		int byCast = castId.compareTo(other.castId);
		if (byCast != 0) {
			return byCast;
		}
		return Integer.compare(sequence, other.sequence);
	}
}
