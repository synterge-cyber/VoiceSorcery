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
 * Bounded, server-memory-only pending delayed Quake Aftershock service. Each
 * record has a two-stage lifecycle: an implosion pull toward the pulse center,
 * then the delayed second pulse at reduced potency. It resolves only the
 * owner's loaded level and bounded entity queries, never loads chunks, and
 * drops records on blast completion, expiry, owner death/logout/unload, or
 * reset/server stop.
 */
public final class PendingPulseService {
	public static final int MIN_DELAY_TICKS = 1;
	public static final int MAX_DELAY_TICKS = 100;
	public static final int MIN_PULL_TICKS = 1;
	public static final int MAX_PULL_TICKS = 20;
	public static final long MAX_PULSE_AGE_TICKS = 200L;

	private static final class PendingPulse {
		final UUID ownerId;
		final ResourceKey<Level> dimension;
		final long pullDueTick;
		final long blastDueTick;
		final long expiresAtTick;
		final @Nullable SpellContext snapshot;
		final QuakePulse.Pulse pulse;
		final double potency;
		final double pullStrength;
		boolean pullApplied;

		PendingPulse(
				UUID ownerId,
				ResourceKey<Level> dimension,
				long pullDueTick,
				long blastDueTick,
				long expiresAtTick,
				@Nullable SpellContext snapshot,
				QuakePulse.Pulse pulse,
				double potency,
				double pullStrength
		) {
			this.ownerId = ownerId;
			this.dimension = dimension;
			this.pullDueTick = pullDueTick;
			this.blastDueTick = blastDueTick;
			this.expiresAtTick = expiresAtTick;
			this.snapshot = snapshot;
			this.pulse = pulse;
			this.potency = potency;
			this.pullStrength = pullStrength;
		}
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
		long pullDueTick = now + delayTicks;
		int pullTicks = Math.max(MIN_PULL_TICKS, Math.min(MAX_PULL_TICKS,
				config.spells.quakeAftershockPullTicks));
		long blastDueTick = pullDueTick + pullTicks;
		double pullStrength = config.spells.quakeAftershockPullStrength;
		if (!Double.isFinite(pullStrength) || pullStrength < 0.0) {
			pullStrength = 0.0;
		}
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
				pullDueTick,
				blastDueTick,
				pullDueTick + MAX_PULSE_AGE_TICKS,
				snapshot,
				pulse,
				potency,
				pullStrength));
		return true;
	}

	public void tick(MinecraftServer server, long now) {
		if (server == null || pending.isEmpty()) {
			return;
		}
		List<PendingPulse> snapshot = new ArrayList<>(pending);
		for (PendingPulse record : snapshot) {
			if (now < record.pullDueTick) {
				continue;
			}
			if (now > record.expiresAtTick) {
				pending.remove(record);
				VoiceSorcery.LOGGER.debug("Pending pulse expired for {} due={}", record.ownerId,
						record.pullDueTick);
				continue;
			}
			if (!record.pullApplied) {
				SpellContext current = resolveContext(server, record);
				if (current == null) {
					pending.remove(record);
					continue;
				}
				try {
					EffectApplier.applyAftershockPull(current, record.pulse, record.pullStrength);
				} catch (RuntimeException exception) {
					VoiceSorcery.LOGGER.warn("Pending Quake implosion failed for {}: {}",
							record.ownerId, exception.toString());
				}
				record.pullApplied = true;
			}
			if (now < record.blastDueTick) {
				continue;
			}
			pending.remove(record);
			SpellContext current = resolveContext(server, record);
			if (current == null) {
				continue;
			}
			try {
				EffectApplier.applyQuakePulse(current, record.pulse, false);
			} catch (RuntimeException exception) {
				VoiceSorcery.LOGGER.warn("Pending Quake pulse failed for {}: {}", record.ownerId,
						exception.toString());
			}
		}
	}

	private @Nullable SpellContext resolveContext(MinecraftServer server, PendingPulse record) {
		SpellContext snapshot = record.snapshot;
		if (snapshot == null || record.pulse == null) {
			return null;
		}
		ServerLevel level = server.getLevel(record.dimension);
		if (level == null) {
			return null;
		}
		ServerPlayer owner = server.getPlayerList().getPlayer(record.ownerId);
		if (owner == null && snapshot.caster() != null
				&& record.ownerId.equals(snapshot.caster().getUUID())) {
			// Selftest/fake-player fallback: the snapshot only carries a loaded caster
			// reference; production logout/death/unload hooks still cancel the record.
			owner = snapshot.caster();
		}
		if (owner == null || owner.isRemoved() || !owner.isAlive() || owner.isSpectator()) {
			return null;
		}
		if (owner.level() != level) {
			return null;
		}
		Vec3 center = record.pulse.center();
		if (!level.hasChunkAt(BlockPos.containing(center))) {
			return null;
		}
		if (!boundsLoaded(level, record.pulse.queryBox()) || !boundsLoaded(level, pullQueryBox(record.pulse))) {
			return null;
		}
		SpellPower scaled = snapshot.power().scale(record.potency);
		return new SpellContext(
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
	}

	private static AABB pullQueryBox(QuakePulse.Pulse pulse) {
		double pullRadius = pulse.radius() + EffectApplier.AFTERSHOCK_PULL_MARGIN;
		return new AABB(pulse.center(), pulse.center()).inflate(pullRadius + 2.0);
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
		pending.removeIf(record -> ownerId.equals(record.ownerId));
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
			if (ownerId.equals(record.ownerId)) {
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
		pending.add(new PendingPulse(ownerId, dimension, dueTick, dueTick + MIN_PULL_TICKS,
				expiresAtTick, null, pulse, potency, 0.0));
		return true;
	}
}
