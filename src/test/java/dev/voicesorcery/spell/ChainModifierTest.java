package dev.voicesorcery.spell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.spell.effects.ShockEffect;
import dev.voicesorcery.spell.geometry.TargetChainMath;
import dev.voicesorcery.spell.modifiers.ChainModifier;

import net.minecraft.world.phys.Vec3;

final class ChainModifierTest {
	private static final double EPSILON = 1.0E-9;

	@Test
	void jumpCapAndFalloffClampToConfiguredAndHardLimits() {
		ServerConfig defaults = new ServerConfig();
		assertEquals(2, ChainModifier.maxJumps(defaults));
		assertEquals(0.65, ChainModifier.potency(defaults, 1), EPSILON);
		assertEquals(0.65 * 0.65, ChainModifier.potency(defaults, 2), EPSILON);
		assertEquals(0.0, ChainModifier.potency(defaults, 0), EPSILON);

		defaults.spells.chainMaxJumps = 99;
		assertEquals(ServerConfig.HARD_MAX_CHAIN_JUMPS, ChainModifier.maxJumps(defaults));
		defaults.spells.chainMaxJumps = -3;
		assertEquals(0, ChainModifier.maxJumps(defaults));

		defaults.spells.chainFalloff = 5.0;
		assertEquals(1.0, ChainModifier.potency(defaults, 1), EPSILON);
		defaults.spells.chainFalloff = 0.0;
		assertEquals(0.1, ChainModifier.potency(defaults, 1), EPSILON);
		defaults.spells.chainFalloff = Double.NaN;
		assertEquals(0.65, ChainModifier.potency(defaults, 1), EPSILON);
	}

	@Test
	void nextHopOrdersByDistanceThenUuidAndSkipsExcludedCandidates() {
		UUID low = new UUID(0L, 1L);
		UUID high = new UUID(0L, 2L);
		UUID far = new UUID(0L, 3L);
		TargetChainMath.Candidate nearLow = new TargetChainMath.Candidate(low, new Vec3(1.0, 0.0, 0.0), 0.6);
		TargetChainMath.Candidate nearHigh = new TargetChainMath.Candidate(high, new Vec3(-1.0, 0.0, 0.0), 0.6);
		TargetChainMath.Candidate farCandidate = new TargetChainMath.Candidate(far, new Vec3(4.0, 0.0, 0.0), 0.6);
		List<TargetChainMath.Candidate> candidates = List.of(nearHigh, farCandidate, nearLow);
		Vec3 origin = Vec3.ZERO;

		assertEquals(low, ChainModifier.selectNextHop(
				candidates, origin, 6.0, 16, Set.of(), ignored -> true).orElseThrow().id());
		assertEquals(low, ChainModifier.selectNextHop(
				List.of(nearLow, nearHigh, farCandidate), origin, 6.0, 16, Set.of(), ignored -> true)
				.orElseThrow().id(), "input order must not affect deterministic selection");

		Optional<TargetChainMath.Candidate> second = ChainModifier.selectNextHop(
				candidates, origin, 6.0, 16, Set.of(low), ignored -> true);
		assertEquals(high, second.orElseThrow().id());

		// Candidate cap counts inspected candidates, including excluded ones.
		assertTrue(ChainModifier.selectNextHop(
				candidates, origin, 6.0, 1, Set.of(low), ignored -> true).isEmpty());
		assertEquals(high, ChainModifier.selectNextHop(
				candidates, origin, 6.0, 2, Set.of(low), ignored -> true).orElseThrow().id());

		// Out-of-range and eligibility predicate rejections skip the candidate.
		assertTrue(ChainModifier.selectNextHop(
				List.of(farCandidate), origin, 3.0, 16, Set.of(), ignored -> true).isEmpty());
		assertEquals(far, ChainModifier.selectNextHop(
				candidates, origin, 6.0, 16, Set.of(low, high),
				candidate -> candidate.id().equals(far)).orElseThrow().id());
	}

	@Test
	void boundedSimulationNeverRecursesOrRepeatsTargets() {
		ServerConfig config = new ServerConfig();
		List<TargetChainMath.Candidate> candidates = new ArrayList<>();
		for (int i = 1; i <= 6; i++) {
			candidates.add(new TargetChainMath.Candidate(
					new UUID(0L, i), new Vec3(i, 0.0, 0.0), 0.6));
		}
		Set<UUID> excluded = new HashSet<>();
		excluded.add(new UUID(0L, 1L));
		Vec3 origin = Vec3.ZERO;
		List<UUID> hops = new ArrayList<>();
		int maxJumps = ChainModifier.maxJumps(config);
		for (int hop = 1; hop <= maxJumps; hop++) {
			Optional<TargetChainMath.Candidate> selected = ChainModifier.selectNextHop(
					candidates, origin, config.spells.chainRange, 16, excluded, ignored -> true);
			if (selected.isEmpty()) {
				break;
			}
			TargetChainMath.Candidate chosen = selected.get();
			assertFalse(hops.contains(chosen.id()));
			hops.add(chosen.id());
			excluded.add(chosen.id());
			origin = chosen.center();
		}
		assertEquals(List.of(new UUID(0L, 2L), new UUID(0L, 3L)), hops);
		assertEquals(maxJumps, hops.size(), "the general modifier never jumps beyond the cap");
	}

	@Test
	void sharedHelperMatchesLegacyShockChainSelectorExactly() {
		List<ShockEffect.ChainCandidate> shockCandidates = List.of(
				new ShockEffect.ChainCandidate(new UUID(0L, 2L), new Vec3(-1.0, 0.0, 0.0), 0.6),
				new ShockEffect.ChainCandidate(new UUID(0L, 1L), new Vec3(1.0, 0.0, 0.0), 0.6),
				new ShockEffect.ChainCandidate(new UUID(0L, 3L), new Vec3(2.0, 0.0, 0.0), 0.6));
		List<TargetChainMath.Candidate> mapped = shockCandidates.stream()
				.map(candidate -> new TargetChainMath.Candidate(candidate.id(), candidate.center(), candidate.width()))
				.toList();
		Set<UUID> excluded = Set.of(new UUID(0L, 1L));
		Optional<ShockEffect.ChainCandidate> legacy = ShockEffect.selectNextChainTarget(
				shockCandidates, Vec3.ZERO, new Vec3(0.0, 0.0, 0.0), 0.0, 6.0, 16, excluded, ignored -> true);
		Optional<TargetChainMath.Candidate> shared = ChainModifier.selectNextHop(
				mapped, Vec3.ZERO, 6.0, 16, excluded, ignored -> true);
		assertEquals(legacy.orElseThrow().id(), shared.orElseThrow().id());
		assertEquals(new UUID(0L, 2L), shared.orElseThrow().id());
	}
}
