package dev.voicesorcery.client;

import dev.voicesorcery.network.CastSyncS2C;
import dev.voicesorcery.spell.CastState;

import org.jetbrains.annotations.Nullable;

/**
 * Latest authoritative cast snapshot received by the client. The channel
 * progress is rendered from these server ticks with a local receipt anchor so
 * a damage-delay sync visibly slides the marker back.
 */
public final class CastClientState {
	private static volatile @Nullable CastSyncS2C latest;
	private static volatile long receivedLocalTick;
	private static volatile int progressTotalTicks;
	private static volatile int progressRemainingAtReceipt;
	private static volatile long progressSessionIdMost;
	private static volatile long progressSessionIdLeast;

	private CastClientState() {
	}

	public static void accept(CastSyncS2C payload) {
		accept(payload, 0L);
	}

	public static void accept(CastSyncS2C payload, long localTick) {
		if (payload == null) {
			return;
		}
		CastSyncS2C previous = latest;
		CastState state = payload.state();
		if (state == CastState.CHANNELING) {
			int total = Math.max(1, payload.channelTicks());
			progressSessionIdMost = payload.sessionId().getMostSignificantBits();
			progressSessionIdLeast = payload.sessionId().getLeastSignificantBits();
			progressTotalTicks = total;
			progressRemainingAtReceipt = total;
			receivedLocalTick = localTick;
		} else if (state == CastState.DELAYED) {
			boolean sameSession = previous != null && previous.sessionId().equals(payload.sessionId())
					&& (progressSessionIdMost != 0L || progressSessionIdLeast != 0L);
			if (sameSession && progressTotalTicks > 0) {
				long elapsed = Math.max(0L, localTick - receivedLocalTick);
				double remainingNow = Math.max(0.0, progressRemainingAtReceipt - elapsed);
				int newTotal = Math.max(1, (int) Math.max(1L, payload.endGameTick() - payload.startGameTick()));
				int oldTotal = previous == null ? newTotal
						: (int) Math.max(1L, previous.endGameTick() - previous.startGameTick());
				double delta = Math.max(0.0, newTotal - oldTotal);
				if (delta == 0.0 && payload.delayTicks() > (previous == null ? 0 : previous.delayTicks())) {
					delta = payload.delayTicks() - (previous == null ? 0 : previous.delayTicks());
				}
				double newRemaining = Math.min(newTotal, remainingNow + delta);
				progressTotalTicks = newTotal;
				progressRemainingAtReceipt = (int) Math.round(newRemaining);
				receivedLocalTick = localTick;
			}
		} else {
			progressTotalTicks = 0;
			progressRemainingAtReceipt = 0;
			receivedLocalTick = localTick;
		}
		latest = payload;
	}

	public static @Nullable CastSyncS2C latest() {
		return latest;
	}

	public static @Nullable CastState state() {
		CastSyncS2C snapshot = latest;
		return snapshot == null ? null : snapshot.state();
	}

	public static long receivedLocalTick() {
		return receivedLocalTick;
	}

	public static int progressTotalTicks() {
		return progressTotalTicks;
	}

	public static double remainingTicks(long localTick) {
		if (progressTotalTicks <= 0) {
			return 0.0;
		}
		long elapsed = Math.max(0L, localTick - receivedLocalTick);
		return Math.max(0.0, progressRemainingAtReceipt - elapsed);
	}

	public static double progressFraction(long localTick) {
		if (progressTotalTicks <= 0) {
			return 0.0;
		}
		double remaining = remainingTicks(localTick);
		double fraction = 1.0 - remaining / Math.max(1.0, progressTotalTicks);
		return Math.max(0.0, Math.min(1.0, fraction));
	}

	public static void clear() {
		latest = null;
		receivedLocalTick = 0L;
		progressTotalTicks = 0;
		progressRemainingAtReceipt = 0;
		progressSessionIdMost = 0L;
		progressSessionIdLeast = 0L;
	}
}
