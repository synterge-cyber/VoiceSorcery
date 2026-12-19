package dev.voicesorcery.spell;

import java.util.Comparator;
import java.util.PriorityQueue;

import dev.voicesorcery.VoiceSorcery;

/**
 * Small bounded server-thread scheduler for deferred, already-validated spell
 * work (for example a Blink arrival burst on the next tick). It is ticked from
 * the active-cast loop, so its cost is O(pending tasks), never a world scan.
 */
public final class EffectScheduler {
	private static final int MAX_PENDING = 4096;

	private record Task(long dueTick, Runnable action) {
	}

	private final PriorityQueue<Task> tasks = new PriorityQueue<>(Comparator.comparingLong(Task::dueTick));

	public boolean schedule(long dueTick, Runnable action) {
		if (action == null) {
			return false;
		}
		if (tasks.size() >= MAX_PENDING) {
			VoiceSorcery.LOGGER.debug("EffectScheduler full ({}); dropping task", MAX_PENDING);
			return false;
		}
		tasks.add(new Task(dueTick, action));
		return true;
	}

	public void tick(long nowTick) {
		while (!tasks.isEmpty() && tasks.peek().dueTick() <= nowTick) {
			Task task = tasks.poll();
			try {
				task.action().run();
			} catch (RuntimeException exception) {
				VoiceSorcery.LOGGER.warn("Scheduled spell task failed: {}", exception.toString());
			}
		}
	}

	public int pendingTasks() {
		return tasks.size();
	}

	public void clear() {
		tasks.clear();
	}
}
