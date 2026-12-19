package dev.voicesorcery.spell.geometry;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;

import net.minecraft.world.phys.Vec3;

/**
 * Pure deterministic target lock for ShapeKind.SEEK: nearest eligible target
 * within range, tie broken by distance then UUID. No randomness or homing
 * search beyond the bounded candidate list.
 */
public final class SeekGeometry {
	public record Candidate(UUID id, Vec3 center, double width) {
	}

	public record Lock(UUID id, Vec3 center, double distanceSquared) {
	}

	private SeekGeometry() {
	}

	public static Optional<Lock> selectNearest(
			List<Candidate> candidates,
			Vec3 origin,
			double maxRange,
			int maxEvaluated,
			Predicate<Candidate> eligible
	) {
		if (candidates == null || candidates.isEmpty() || origin == null || eligible == null) {
			return Optional.empty();
		}
		if (!Double.isFinite(maxRange) || maxRange <= 0.0) {
			return Optional.empty();
		}
		double maxRangeSquared = maxRange * maxRange;
		List<Candidate> sorted = new ArrayList<>(candidates);
		sorted.sort(Comparator
				.comparingDouble((Candidate candidate) -> candidate.center().distanceToSqr(origin))
				.thenComparing(Candidate::id));
		int evaluated = 0;
		int cap = maxEvaluated <= 0 ? sorted.size() : maxEvaluated;
		for (Candidate candidate : sorted) {
			if (evaluated >= cap) {
				break;
			}
			evaluated++;
			if (candidate.id() == null || candidate.center() == null) {
				continue;
			}
			double distanceSquared = candidate.center().distanceToSqr(origin);
			double reach = maxRange + Math.max(0.0, candidate.width()) * 0.5;
			if (distanceSquared > reach * reach + 1.0E-9 || distanceSquared > maxRangeSquared + 1.0E-9) {
				continue;
			}
			if (eligible.test(candidate)) {
				return Optional.of(new Lock(candidate.id(), candidate.center(), distanceSquared));
			}
		}
		return Optional.empty();
	}
}
