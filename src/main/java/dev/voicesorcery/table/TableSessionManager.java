package dev.voicesorcery.table;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import dev.voicesorcery.registry.ModBlocks;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

/**
 * Binds each player to the Arcane Table position they opened and re-checks
 * that binding on every request: same dimension, table block still present,
 * player alive/not spectator, and within interaction distance.
 */
public final class TableSessionManager {
	public static final double MAX_INTERACTION_DISTANCE = 8.0;
	private static final Map<UUID, TableSession> SESSIONS = new ConcurrentHashMap<>();

	private TableSessionManager() {
	}

	public static void registerEvents() {
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
			if (handler != null && handler.getPlayer() != null) {
				clear(handler.getPlayer().getUUID());
			}
		});
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> clearAll());
	}

	public static TableSession bind(ServerPlayer player, BlockPos pos) {
		if (player == null || pos == null || player.level() == null) {
			return null;
		}
		TableSession session = new TableSession(
				player.getUUID(),
				player.level().dimension(),
				pos.immutable(),
				player.level().getGameTime()
		);
		SESSIONS.put(player.getUUID(), session);
		return session;
	}

	public static void clear(UUID playerId) {
		if (playerId != null) {
			SESSIONS.remove(playerId);
		}
	}

	public static void clear(ServerPlayer player) {
		if (player != null) {
			clear(player.getUUID());
		}
	}

	public static void clearAll() {
		SESSIONS.clear();
	}

	public static int sessionCount() {
		return SESSIONS.size();
	}

	public static @Nullable TableSession session(ServerPlayer player) {
		if (player == null) {
			return null;
		}
		return SESSIONS.get(player.getUUID());
	}

	/** Returns the live binding if every condition still holds, otherwise clears it and returns null. */
	public static @Nullable TableSession validSession(ServerPlayer player) {
		if (player == null || !player.isAlive() || player.isSpectator() || player.level() == null) {
			return null;
		}
		TableSession session = SESSIONS.get(player.getUUID());
		if (session == null) {
			return null;
		}
		if (!session.dimension().equals(player.level().dimension())) {
			SESSIONS.remove(player.getUUID());
			return null;
		}
		BlockPos pos = session.pos();
		if (!player.level().getBlockState(pos).is(ModBlocks.ARCANE_TABLE)) {
			SESSIONS.remove(player.getUUID());
			return null;
		}
		double distanceSq = player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
		if (distanceSq > MAX_INTERACTION_DISTANCE * MAX_INTERACTION_DISTANCE) {
			return null;
		}
		return session;
	}

	public static boolean isBound(ServerPlayer player) {
		return validSession(player) != null;
	}
}
