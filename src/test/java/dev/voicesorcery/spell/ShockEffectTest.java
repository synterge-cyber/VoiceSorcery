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

import dev.voicesorcery.balance.BalanceDefaults;
import dev.voicesorcery.balance.SpellPower;
import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.spell.effects.ShockEffect;
import dev.voicesorcery.spell.effects.SpellEffect;
import dev.voicesorcery.spell.effects.SpellEffects;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.world.phys.Vec3;

final class ShockEffectTest {
	private static final double EPSILON = 1.0E-9;
	private static final SpellTargeting.Scaling PVE = new SpellTargeting.Scaling(1.0, 1.0);
	private static final SpellTargeting.Scaling PVP = new SpellTargeting.Scaling(0.5, 0.5);

	@Test
	void shockScalesInstantDamageAndOverloadOnlyOnThePrimaryHit() {
		ServerConfig config = new ServerConfig();
		ServerConfig.Spells spells = config.spells;
		BalanceDefaults balance = config.toBalanceDefaults();
		Blueprint shock = Blueprint.forged(WordRegistry.FLICK, WordRegistry.SHOCK);
		SpellPower apprentice = SpellPower.of(shock, WandTier.APPRENTICE, balance);
		SpellPower adept = SpellPower.of(shock.withMutation(MutationRegistry.OVERLOAD),
				WandTier.ADEPT, balance);

		ShockEffect.Scaled baseApprentice = ShockEffect.scaled(spells, apprentice, PVE, false);
		assertEquals(10.0, baseApprentice.baseDamage(), EPSILON);
		assertEquals(baseApprentice.baseDamage(), baseApprentice.damage(), EPSILON);

		ShockEffect.Scaled overloadApprentice = ShockEffect.scaled(spells, apprentice, PVE, true);
		assertEquals(10.0, overloadApprentice.baseDamage(), EPSILON);
		assertEquals(10.0 * 1.6, overloadApprentice.damage(), EPSILON);

		// Default damage scaling is flat 1.0x across tiers and focus; Overload's
		// mutation only boosts the primary hit relative to the same cast's base.
		ShockEffect.Scaled overloadAdept = ShockEffect.scaled(spells, adept, PVE, true);
		ShockEffect.Scaled areaAdept = ShockEffect.scaled(spells, adept, PVE, false);
		assertEquals(10.0, areaAdept.damage(), EPSILON);
		assertEquals(areaAdept.baseDamage() * 1.6, overloadAdept.damage(), EPSILON);

		ShockEffect.Scaled pvp = ShockEffect.scaled(spells, apprentice, PVP, false);
		assertEquals(10.0 * 0.5, pvp.damage(), EPSILON);
		assertEquals(10.0 * 0.5 * 1.6,
				ShockEffect.scaled(spells, apprentice, PVP, true).damage(), EPSILON);
	}

	@Test
	void chainHopDamageUsesConfiguredFalloffAndPerTargetScaling() {
		ServerConfig config = new ServerConfig();
		ServerConfig.Spells spells = config.spells;
		SpellPower power = new SpellPower(WandTier.APPRENTICE, 1.25, 1.0, 0);
		double hop1 = ShockEffect.chainHopDamage(spells, power, PVE, 1);
		double hop2 = ShockEffect.chainHopDamage(spells, power, PVE, 2);
		double hop3 = ShockEffect.chainHopDamage(spells, power, PVE, 3);
		assertEquals(10.0 * 0.65 * 1.25, hop1, EPSILON);
		assertEquals(10.0 * 0.65 * 0.65 * 1.25, hop2, EPSILON);
		assertEquals(10.0 * Math.pow(0.65, 3) * 1.25, hop3, EPSILON);
		assertTrue(hop1 > hop2 && hop2 > hop3);
		assertEquals(0.0, ShockEffect.chainHopDamage(spells, power, PVE, 0), EPSILON);
		assertEquals(hop1 * 0.5, ShockEffect.chainHopDamage(spells, power, PVP, 1), EPSILON,
				"PvP scaling applies to each chain target");
	}

	@Test
	void chainSelectionOrdersByDistanceThenUuidDeterministically() {
		UUID lowId = new UUID(0L, 1L);
		UUID highId = new UUID(0L, 2L);
		ShockEffect.ChainCandidate nearLow = candidate(lowId, 1.0, 0.0, 0.0, 0.6);
		ShockEffect.ChainCandidate nearHigh = candidate(highId, -1.0, 0.0, 0.0, 0.6);
		ShockEffect.ChainCandidate far = candidate(new UUID(0L, 3L), 0.0, 0.0, 2.0, 0.6);
		Vec3 origin = Vec3.ZERO;

		List<ShockEffect.ChainCandidate> forward = List.of(nearHigh, far, nearLow);
		List<ShockEffect.ChainCandidate> reverse = List.of(far, nearLow, nearHigh);
		Optional<ShockEffect.ChainCandidate> first = ShockEffect.selectNextChainTarget(
				forward, origin, Vec3.ZERO, 0.0, 6.0, 16, Set.of(), ignored -> true);
		Optional<ShockEffect.ChainCandidate> second = ShockEffect.selectNextChainTarget(
				reverse, origin, Vec3.ZERO, 0.0, 6.0, 16, Set.of(), ignored -> true);
		assertEquals(lowId, first.orElseThrow().id(), "equal distance ties break by UUID");
		assertEquals(first, second, "input order must not affect selection");

		ShockEffect.ChainCandidate closerHigh = candidate(highId, 0.5, 0.0, 0.0, 0.6);
		Optional<ShockEffect.ChainCandidate> closer = ShockEffect.selectNextChainTarget(
				List.of(nearLow, closerHigh), origin, Vec3.ZERO, 0.0, 6.0, 16, Set.of(), ignored -> true);
		assertEquals(highId, closer.orElseThrow().id(), "distance wins before UUID");
	}

	@Test
	void chainSelectionRespectsRangeCapExclusionsAndAreaRadius() {
		UUID primary = new UUID(0L, 1L);
		UUID nearest = new UUID(0L, 2L);
		UUID second = new UUID(0L, 3L);
		UUID outside = new UUID(0L, 4L);
		ShockEffect.ChainCandidate primaryCandidate = candidate(primary, 0.0, 0.0, 0.5, 0.6);
		ShockEffect.ChainCandidate nearestCandidate = candidate(nearest, 0.0, 0.0, 1.0, 0.6);
		ShockEffect.ChainCandidate secondCandidate = candidate(second, 0.0, 0.0, 2.5, 0.6);
		ShockEffect.ChainCandidate outsideCandidate = candidate(outside, 0.0, 0.0, 7.0, 0.6);
		Vec3 origin = Vec3.ZERO;
		List<ShockEffect.ChainCandidate> all = List.of(primaryCandidate, nearestCandidate,
				secondCandidate, outsideCandidate);

		assertEquals(nearest, ShockEffect.selectNextChainTarget(
				all, origin, Vec3.ZERO, 0.0, 6.0, 16, Set.of(primary), ignored -> true)
				.orElseThrow().id());
		assertEquals(second, ShockEffect.selectNextChainTarget(
				all, origin, Vec3.ZERO, 0.0, 6.0, 16, Set.of(primary, nearest), ignored -> true)
				.orElseThrow().id());
		assertTrue(ShockEffect.selectNextChainTarget(
				all, origin, Vec3.ZERO, 0.0, 6.0, 16, Set.of(primary, nearest, second), ignored -> true)
				.isEmpty(), "already-chained targets are never returned");
		assertTrue(ShockEffect.selectNextChainTarget(
				List.of(outsideCandidate), origin, Vec3.ZERO, 0.0, 6.0, 16, Set.of(), ignored -> true)
				.isEmpty(), "targets outside shockChainRange are skipped");

		// Cap counts inspected candidates: the excluded nearest target uses the
		// single evaluation slot, so no jump happens with cap 1.
		assertTrue(ShockEffect.selectNextChainTarget(
				all, origin, Vec3.ZERO, 0.0, 6.0, 1, Set.of(primary), ignored -> true).isEmpty());
		assertEquals(nearest, ShockEffect.selectNextChainTarget(
				all, origin, Vec3.ZERO, 0.0, 6.0, 2, Set.of(primary), ignored -> true)
				.orElseThrow().id());

		// Nonzero area radius around the impact point excludes targets inside it
		// so the primary Chain jump cannot double-hit with Flick's area burst.
		Vec3 areaCenter = new Vec3(0.0, 0.0, 1.0);
		assertEquals(second, ShockEffect.selectNextChainTarget(
				all, origin, areaCenter, 1.0, 6.0, 16, Set.of(primary), ignored -> true)
				.orElseThrow().id(), "nearest is inside area radius; second is outside");
		assertEquals(nearest, ShockEffect.selectNextChainTarget(
				all, origin, null, 0.0, 6.0, 16, Set.of(primary), ignored -> true)
				.orElseThrow().id(), "zero area radius disables area exclusion");
	}

	@Test
	void chainSimulationNeverRepeatsTargetsOrRecurses() {
		List<ShockEffect.ChainCandidate> candidates = new ArrayList<>();
		for (int i = 1; i <= 5; i++) {
			candidates.add(candidate(new UUID(0L, i), i, 0.0, 0.0, 0.6));
		}
		Set<UUID> excluded = new HashSet<>();
		excluded.add(new UUID(0L, 1L));
		Vec3 origin = Vec3.ZERO;
		List<UUID> hops = new ArrayList<>();
		for (int hop = 1; hop <= 4; hop++) {
			Optional<ShockEffect.ChainCandidate> selected = ShockEffect.selectNextChainTarget(
					candidates, origin, Vec3.ZERO, 0.0, 6.0, 16, excluded, ignored -> true);
			if (selected.isEmpty()) {
				break;
			}
			ShockEffect.ChainCandidate chosen = selected.get();
			assertFalse(hops.contains(chosen.id()), "chain never revisits a target");
			hops.add(chosen.id());
			excluded.add(chosen.id());
			origin = chosen.center();
		}
		assertEquals(List.of(new UUID(0L, 2L), new UUID(0L, 3L), new UUID(0L, 4L), new UUID(0L, 5L)), hops);
	}

	@Test
	void legacyShockChainConfigAndFormulaStaySeparateFromGeneralChainModifier() {
		ServerConfig config = new ServerConfig();
		ServerConfig.Spells spells = config.spells;
		SpellPower power = SpellPower.of(Blueprint.forged(WordRegistry.FLICK, WordRegistry.SHOCK),
				WandTier.APPRENTICE, config.toBalanceDefaults());
		double oldHop = ShockEffect.chainHopDamage(spells, power, PVE, 1);
		assertEquals(10.0 * 0.65, oldHop, EPSILON);

		// Changing the general Chain Modifier knobs must not alter the old mutation.
		spells.chainRange = 0.0;
		spells.chainMaxJumps = 0;
		spells.chainFalloff = 0.1;
		assertEquals(0, dev.voicesorcery.spell.modifiers.ChainModifier.maxJumps(config));
		assertEquals(0.1, dev.voicesorcery.spell.modifiers.ChainModifier.potency(config, 1), EPSILON);
		assertEquals(oldHop, ShockEffect.chainHopDamage(spells, power, PVE, 1), EPSILON);

		// Changing the old Shock Chain knobs must not alter the general Chain Modifier.
		spells.chainMaxJumps = 2;
		spells.chainFalloff = 0.65;
		spells.shockChainRange = 0.0;
		spells.shockChainMaxJumps = 0;
		spells.shockChainFalloff = 0.2;
		assertEquals(2, dev.voicesorcery.spell.modifiers.ChainModifier.maxJumps(config));
		assertEquals(0.65, dev.voicesorcery.spell.modifiers.ChainModifier.potency(config, 1), EPSILON);
		assertEquals(10.0 * 0.2, ShockEffect.chainHopDamage(spells, power, PVE, 1), EPSILON);
	}

	@Test
	void shockIsRegisteredAndApplyPrimaryDefaultsToApply() {
		assertTrue(SpellEffects.get(WordRegistry.SHOCK).isPresent());
		boolean[] called = { false };
		SpellEffect custom = (context, target, scaling) -> called[0] = true;
		custom.applyPrimary(null, null, null);
		assertTrue(called[0], "default applyPrimary delegates to apply");
	}

	private static ShockEffect.ChainCandidate candidate(UUID id, double x, double y, double z, double width) {
		return new ShockEffect.ChainCandidate(id, new Vec3(x, y, z), width);
	}
}
