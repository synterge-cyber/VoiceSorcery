package dev.voicesorcery.client;

import java.util.UUID;

import dev.voicesorcery.network.GrimoireSyncS2C;
import dev.voicesorcery.network.ProgressSyncS2C;

import org.jetbrains.annotations.Nullable;

/** Latest owner-only progression snapshots received by the client. */
public final class ProgressClientState {
	private static volatile @Nullable ProgressSyncS2C progress;
	private static volatile @Nullable GrimoireSyncS2C grimoire;
	private static volatile long progressReceivedLocalTick;
	private static volatile long grimoireReceivedLocalTick;

	private ProgressClientState() {
	}

	public static void accept(ProgressSyncS2C payload) {
		accept(payload, 0L);
	}

	public static void accept(ProgressSyncS2C payload, long localTick) {
		progress = payload;
		progressReceivedLocalTick = localTick;
	}

	public static void accept(GrimoireSyncS2C payload, long localTick) {
		grimoire = payload;
		grimoireReceivedLocalTick = localTick;
	}

	public static void accept(GrimoireSyncS2C payload) {
		accept(payload, 0L);
	}

	public static @Nullable ProgressSyncS2C progress() {
		return progress;
	}

	public static @Nullable GrimoireSyncS2C grimoire() {
		return grimoire;
	}

	public static long progressReceivedLocalTick() {
		return progressReceivedLocalTick;
	}

	public static long grimoireReceivedLocalTick() {
		return grimoireReceivedLocalTick;
	}

	/** Estimated server game tick at the current local client tick. */
	public static long estimatedServerTick(long localTick) {
		ProgressSyncS2C snapshot = progress;
		if (snapshot == null) {
			return localTick;
		}
		return snapshot.syncGameTick() + Math.max(0L, localTick - progressReceivedLocalTick);
	}

	public static int cooldownRemainingTicks(UUID pageId, long localTick) {
		ProgressSyncS2C snapshot = progress;
		if (snapshot == null || pageId == null) {
			return 0;
		}
		long now = estimatedServerTick(localTick);
		long end = 0L;
		for (ProgressSyncS2C.CooldownEntry entry : snapshot.cooldowns()) {
			if (pageId.equals(entry.pageId())) {
				end = entry.endGameTick();
				break;
			}
		}
		if (end <= now) {
			return 0;
		}
		long remaining = end - now;
		return (int) Math.min(Integer.MAX_VALUE, remaining);
	}

	public static void clear() {
		progress = null;
		grimoire = null;
		progressReceivedLocalTick = 0L;
		grimoireReceivedLocalTick = 0L;
	}
}
