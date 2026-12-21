package dev.voicesorcery.progression;

/**
 * Immutable per-page cast statistics persisted with {@link PlayerProgress}.
 * Counts only server-validated completed casts; rejected or cancelled attempts
 * are not recorded here. Values are clamped non-negative at every boundary.
 */
public record PageCastStats(long completedCasts, long totalChannelTicks) {
	public static final PageCastStats NONE = new PageCastStats(0L, 0L);

	public PageCastStats {
		completedCasts = Math.max(0L, completedCasts);
		totalChannelTicks = Math.max(0L, totalChannelTicks);
	}

	public PageCastStats plusCompletedCast(int channelTicks) {
		return new PageCastStats(completedCasts + 1L, totalChannelTicks + Math.max(0, channelTicks));
	}

	public boolean isEmpty() {
		return completedCasts == 0L && totalChannelTicks == 0L;
	}
}
