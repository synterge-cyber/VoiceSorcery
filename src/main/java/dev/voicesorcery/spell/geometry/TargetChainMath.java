package dev.voicesorcery.spell.geometry;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

import net.minecraft.world.phys.Vec3;

/**
 * Shared pure deterministic chain-target ordering used by the Shock Chain
 * mutation and, in v0.1.4, the general Chain Modifier. Candidates are ordered
 * by (distanceSquared ascending, UUID); at most maxEvaluated candidates are
 * inspected per jump, excluding already-chained targets and optional area
 * overlaps.
 */
public final class TargetChainMath {
	public record Candidate(UUID id, Vec3 center, double width) {
	}

	private TargetChainMath() {
	}

	public static Optional<Candidate> selectNext(
			List<Candidate> candidates,
			Vec3 origin,
			Vec3 areaCenter,
			double areaRadius,
			double range,
			int maxEvaluated,
			Set<UUID> excluded,
			Predicate<Candidate> eligible
	) {
		if (candidates == null || origin == null || excluded == null || eligible == null
				|| !Double.isFinite(range) || range < 0.0 || maxEvaluated <= 0) {
			return Optional.empty();
		}
		List<Candidate> sorted = new ArrayList<>(candidates.size());
		for (Candidate candidate : candidates) {
			if (candidate != null && candidate.id() != null && candidate.center() != null) {
				sorted.add(candidate);
			}
		}
		sorted.sort(Comparator
				.comparingDouble((Candidate candidate) -> candidate.center().distanceToSqr(origin))
				.thenComparing(Candidate::id));
		double rangeSq = range * range;
		int evaluated = 0;
		for (Candidate candidate : sorted) {
			if (evaluated >= maxEvaluated) {
				break;
			}
			evaluated++;
			if (excluded.contains(candidate.id())) {
				continue;
			}
			if (candidate.center().distanceToSqr(origin) > rangeSq) {
				continue;
			}
			if (areaCenter != null && areaRadius > 0.0) {
				double reach = areaRadius + Math.max(0.0, candidate.width()) * 0.5;
				if (candidate.center().distanceToSqr(areaCenter) <= reach * reach) {
					continue;
				}
			}
			if (!eligible.test(candidate)) {
				continue;
			}
			return Optional.of(candidate);
		}
		return Optional.empty();
	}
}
