package dev.voicesorcery.spell;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.spell.geometry.SeekGeometry;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Server-side Seek target query. Bounded loaded-entity query with line of sight
 * and shared friendly/PvP eligibility; deterministic nearest lock.
 */
public final class SeekTargeting {
	public record Lock(LivingEntity target, Vec3 point, double distance) {
	}

	private SeekTargeting() {
	}

	public static Optional<Lock> selectLock(SpellContext context, Vec3 origin, double requestedRange) {
		if (context == null || origin == null) {
			return Optional.empty();
		}
		ServerConfig config = context.config();
		ServerLevel level = context.level();
		ServerPlayer caster = context.caster();
		double capRange = Math.max(0.0, Math.min(ServerConfig.HARD_MAX_SEEK_RANGE, config.caps.maxSeekRange));
		double range = requestedRange > 0.0 ? Math.min(requestedRange, capRange) : capRange;
		if (range <= 0.0) {
			return Optional.empty();
		}
		int candidateCap = Math.max(1, Math.min(ServerConfig.HARD_MAX_CANDIDATE_ENTITIES,
				config.caps.maxCandidateEntitiesPerHit));
		AABB box = new AABB(origin, origin).inflate(range + 2.0);
		int[] evaluated = { 0 };
		Map<UUID, LivingEntity> entities = new HashMap<>();
		List<SeekGeometry.Candidate> candidates = new ArrayList<>();
		List<Entity> found = level.getEntities(caster, box, entity -> {
			if (evaluated[0] >= candidateCap) {
				return false;
			}
			evaluated[0]++;
			if (!(entity instanceof LivingEntity living) || living == caster) {
				return false;
			}
			if (living.isRemoved() || !living.isAlive() || living.isSpectator()) {
				return false;
			}
			return SpellTargeting.isEligible(caster, living, config);
		});
		for (Entity entity : found) {
			if (!(entity instanceof LivingEntity living)) {
				continue;
			}
			if (entities.putIfAbsent(living.getUUID(), living) == null) {
				candidates.add(new SeekGeometry.Candidate(living.getUUID(), EffectApplier.bodyCenter(living),
						living.getBbWidth()));
			}
		}
		SpellContext sightContext = context.withOriginAndDirection(origin, context.direction());
		Optional<SeekGeometry.Lock> selected = SeekGeometry.selectNearest(
				candidates,
				origin,
				range,
				candidateCap,
				candidate -> {
					LivingEntity living = entities.get(candidate.id());
					return living != null && EffectApplier.hasLineOfSight(sightContext, origin, living);
				});
		if (selected.isEmpty()) {
			return Optional.empty();
		}
		LivingEntity target = entities.get(selected.get().id());
		if (target == null) {
			return Optional.empty();
		}
		double distance = Math.sqrt(selected.get().distanceSquared());
		return Optional.of(new Lock(target, selected.get().center(), distance));
	}
}
