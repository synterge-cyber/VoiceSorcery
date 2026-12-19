package dev.voicesorcery.spell;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.balance.SpellPower;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.spell.geometry.QuakePulse;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Bounded, server-memory-only pending delayed pulse service (Quake
 * Aftershock). It resolves only the owner's loaded level and bounded entity
 * queries, never loads chunks, and drops records on due tick, expiry, owner
 * death/logout/unload, or reset/server stop.
 */
public final class PendingPulseService {
	public static final int MIN_DELAY_TICKS = 1;
	public static final int MAX_DELAY_TICKS = 100;
	public static final long MAX_PULSE_AGE_TICKS = 200L;

	public record PendingPulse(
			UUID ownerId,
			ResourceKey<Level> dimension,
			long dueTick,
			long expiresAtTick,
			@Nullable SpellContext snapshot,
			QuakePulse.Pulse pulse,
			double potency
	) {
	}

	private final List<PendingPulse> pending = new ArrayList<>();

	/** Pure schedule validation shared by runtime and unit tests. */
	public static boolean canSchedule(
			int delayTicks,
			double potency,
			int currentCount,
			int cap
	) {
		return delayTicks >= MIN_DELAY_TICKS
				&& delayTicks <= MAX_DELAY_TICKS
				&& Double.isFinite(potency)
				&& potency >= 0.0
				&& cap > 0
				&& currentCount < cap;
	}

	public boolean schedule(
			SpellContext context,
			QuakePulse.Pulse pulse,
			double potency,
			int delayTicks
	) {
		if (context == null || pulse == null) {
			return false;
		}
		ServerConfig config = context.config();
		int cap = Math.max(0, Math.min(ServerConfig.HARD_MAX_PENDING_AFTERSHOCKS,
				config.caps.maxPendingAftershocks));
		if (!canSchedule(delayTicks, potency, pending.size(), cap)) {
			VoiceSorcery.LOGGER.debug("Pending pulse rejected (delay={}, potency={}, pending={}, cap={})",
					delayTicks, potency, pending.size(), cap);
			return false;
		}
		ServerLevel level = context.level();
		long now = level.getGameTime();
		long dueTick = now + delayTicks;
		SpellContext snapshot = new SpellContext(
				level,
				context.caster(),
				context.blueprint().canonical(),
				context.balance(),
				context.config(),
				context.origin(),
				context.direction(),
				context.power(),
				context.pageId(),
				context.castId(),
				new CastHits());
		pending.add(new PendingPulse(
				context.caster().getUUID(),
				level.dimension(),
				dueTick,
				dueTick + MAX_PULSE_AGE_TICKS,
				snapshot,
				pulse,
				potency));
		return true;
	}

	public void tick(MinecraftServer server, long now) {
		if (server == null || pending.isEmpty()) {
			return;
		}
		List<PendingPulse> snapshot = new ArrayList<>(pending);
		for (PendingPulse record : snapshot) {
			if (now < record.dueTick()) {
				continue;
			}
			pending.remove(record);
			if (now > record.expiresAtTick()) {
				VoiceSorcery.LOGGER.debug("Pending pulse expired for {} due={}", record.ownerId(), record.dueTick());
				continue;
			}
			execute(server, record);
		}
	}

	private void execute(MinecraftServer server, PendingPulse record) {
		SpellContext snapshot = record.snapshot();
		if (snapshot == null || record.pulse() == null) {
			return;
		}
		ServerLevel level = server.getLevel(record.dimension());
		if (level == null) {
			return;
		}
		ServerPlayer owner = server.getPlayerList().getPlayer(record.ownerId());
		if (owner == null && snapshot.caster() != null
				&& record.ownerId().equals(snapshot.caster().getUUID())) {
			// Selftest/fake-player fallback: the snapshot only carries a loaded caster
			// reference; production logout/death/unload hooks still cancel the record.
			owner = snapshot.caster();
		}
		if (owner == null || owner.isRemoved() || !owner.isAlive() || owner.isSpectator()) {
			return;
		}
		if (owner.level() != level) {
			return;
		}
		Vec3 center = record.pulse().center();
		if (!level.hasChunkAt(BlockPos.containing(center))) {
			return;
		}
		if (!boundsLoaded(level, record.pulse().queryBox())) {
			return;
		}
		SpellPower scaled = snapshot.power().scale(record.potency());
		SpellContext current = new SpellContext(
				level,
				owner,
				snapshot.blueprint(),
				snapshot.balance(),
				snapshot.config(),
				snapshot.origin(),
				snapshot.direction(),
				scaled,
				snapshot.pageId(),
				snapshot.castId(),
				new CastHits());
		try {
			EffectApplier.applyQuakePulse(current, record.pulse(), false);
		} catch (RuntimeException exception) {
			VoiceSorcery.LOGGER.warn("Pending Quake pulse failed for {}: {}", record.ownerId(), exception.toString());
		}
	}

	private static boolean boundsLoaded(ServerLevel level, AABB box) {
		double minX = box.minX;
		double maxX = box.maxX;
		double minY = box.minY;
		double maxY = box.maxY;
		double minZ = box.minZ;
		double maxZ = box.maxZ;
		return loaded(level, minX, minY, minZ)
				&& loaded(level, minX, maxY, minZ)
				&& loaded(level, minX, minY, maxZ)
				&& loaded(level, minX, maxY, maxZ)
				&& loaded(level, maxX, minY, minZ)
				&& loaded(level, maxX, maxY, minZ)
				&& loaded(level, maxX, minY, maxZ)
				&& loaded(level, maxX, maxY, maxZ);
	}

	private static boolean loaded(ServerLevel level, double x, double y, double z) {
		return level.hasChunkAt(BlockPos.containing(x, y, z));
	}

	public void cancelOwnedBy(@Nullable UUID ownerId) {
		if (ownerId == null) {
			return;
		}
		pending.removeIf(record -> ownerId.equals(record.ownerId()));
	}

	public void clear() {
		pending.clear();
	}

	public int pendingCount() {
		return pending.size();
	}

	public int pendingCount(UUID ownerId) {
		if (ownerId == null) {
			return 0;
		}
		int count = 0;
		for (PendingPulse record : pending) {
			if (ownerId.equals(record.ownerId())) {
				count++;
			}
		}
		return count;
	}

	/** Test-only bounded hook for lifecycle/cap checks without a live server. */
	public boolean trackOrphanForTest(
			UUID ownerId,
			ResourceKey<Level> dimension,
			long dueTick,
			long expiresAtTick,
			QuakePulse.Pulse pulse,
			double potency
	) {
		if (ownerId == null || dimension == null || pulse == null
				|| pending.size() >= ServerConfig.HARD_MAX_PENDING_AFTERSHOCKS) {
			return false;
		}
		pending.add(new PendingPulse(ownerId, dimension, dueTick, expiresAtTick, null, pulse, potency));
		return true;
	}
}
