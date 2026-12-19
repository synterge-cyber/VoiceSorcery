package dev.voicesorcery.spell.runtime;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.UUID;

import dev.voicesorcery.VoiceSorcery;

/**
 * Deterministic bounded server-thread scheduler ordered by
 * (dueTick, castId, sequence). Sequence is monotonically increasing per cast.
 * Due tasks beyond the per-tick work budget remain queued in order.
 */
public final class ProgramScheduler {
	private final PriorityQueue<ScheduledProgramTask> queue = new PriorityQueue<>();
	private final Map<UUID, Integer> nextSequence = new HashMap<>();
	private int maxPending;

	public ProgramScheduler(int maxPending) {
		this.maxPending = Math.max(1, maxPending);
	}

	public ProgramScheduler() {
		this(1024);
	}

	public void setMaxPending(int maxPending) {
		this.maxPending = Math.max(1, maxPending);
	}

	public int maxPending() {
		return maxPending;
	}

	public boolean schedule(long dueTick, UUID castId, ScheduledProgramTask.ProgramTask action) {
		if (castId == null || action == null) {
			return false;
		}
		if (queue.size() >= maxPending) {
			VoiceSorcery.LOGGER.debug("Program scheduler full ({}); rejecting task for {}", maxPending, castId);
			return false;
		}
		int sequence = nextSequence.getOrDefault(castId, 0);
		nextSequence.put(castId, sequence + 1);
		return schedule(new ScheduledProgramTask(dueTick, castId, sequence, action));
	}

	public boolean schedule(ScheduledProgramTask task) {
		if (task == null) {
			return false;
		}
		if (queue.size() >= maxPending) {
			VoiceSorcery.LOGGER.debug("Program scheduler full ({}); rejecting task for {}", maxPending, task.castId());
			return false;
		}
		queue.add(task);
		return true;
	}

	public int drainDue(long nowTick, int maxTasks, TaskConsumer consumer) {
		if (consumer == null) {
			return 0;
		}
		int budget = Math.max(0, maxTasks);
		int processed = 0;
		while (processed < budget && !queue.isEmpty() && queue.peek().dueTick() <= nowTick) {
			ScheduledProgramTask task = queue.poll();
			processed++;
			consumer.accept(task);
		}
		return processed;
	}

	public int pendingCount() {
		return queue.size();
	}

	public int pendingForCast(UUID castId) {
		if (castId == null) {
			return 0;
		}
		int count = 0;
		for (ScheduledProgramTask task : queue) {
			if (castId.equals(task.castId())) {
				count++;
			}
		}
		return count;
	}

	public int clearForCast(UUID castId) {
		if (castId == null) {
			return 0;
		}
		int before = queue.size();
		queue.removeIf(task -> castId.equals(task.castId()));
		nextSequence.remove(castId);
		return before - queue.size();
	}

	public List<ScheduledProgramTask> snapshot() {
		List<ScheduledProgramTask> copy = new ArrayList<>(queue);
		copy.sort(Comparator.naturalOrder());
		return List.copyOf(copy);
	}

	public void clear() {
		queue.clear();
		nextSequence.clear();
	}

	@FunctionalInterface
	public interface TaskConsumer {
		void accept(ScheduledProgramTask task);
	}
}
