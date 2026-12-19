package dev.voicesorcery.spell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.spell.geometry.ConeGeometry;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

final class ConeGeometryTest {
	private static final UUID ID_ONE = new UUID(0L, 1L);
	private static final UUID ID_TWO = new UUID(0L, 2L);
	private static final UUID ID_THREE = new UUID(0L, 3L);
	private static final double HALF_ANGLE_30 = Math.toRadians(30.0);

	@Test
	void widthToleranceUsesBoundedAsinFormula() {
		double expected = Math.asin(0.05);
		assertEquals(expected, ConeGeometry.widthToleranceRadians(10.0, 1.0), 1.0E-9);
		assertEquals(Math.PI / 2.0, ConeGeometry.widthToleranceRadians(0.0, 10.0), 1.0E-9);
		assertEquals(0.0, ConeGeometry.widthToleranceRadians(5.0, 0.0), 1.0E-9);
		assertEquals(0.0, ConeGeometry.widthToleranceRadians(5.0, -2.0), 1.0E-9);
	}

	@Test
	void eligibilityChecksRangeAngleAndWidthTolerance() {
		Vec3 origin = Vec3.ZERO;
		Vec3 dir = new Vec3(0.0, 0.0, 1.0);
		assertTrue(ConeGeometry.isEligible(origin, dir, 5.0, HALF_ANGLE_30,
				new ConeGeometry.Target(ID_ONE, new Vec3(0.0, 0.0, 5.2), 0.4)));
		assertFalse(ConeGeometry.isEligible(origin, dir, 5.0, HALF_ANGLE_30,
				new ConeGeometry.Target(ID_ONE, new Vec3(0.0, 0.0, 5.01), 0.0)));
		assertTrue(ConeGeometry.isEligible(origin, dir, 10.0, HALF_ANGLE_30,
				new ConeGeometry.Target(ID_ONE, new Vec3(0.0, 0.0, 10.0), 0.0)));
		double edge = 10.0 * Math.tan(Math.toRadians(30.0));
		assertTrue(ConeGeometry.isEligible(origin, dir, 20.0, HALF_ANGLE_30,
				new ConeGeometry.Target(ID_ONE, new Vec3(edge, 0.0, 10.0), 0.0)));
		assertFalse(ConeGeometry.isEligible(origin, dir, 20.0, HALF_ANGLE_30,
				new ConeGeometry.Target(ID_ONE, new Vec3(edge + 0.1, 0.0, 10.0), 0.0)));
		// Width tolerance widens the allowed angle: at distance 10, width 2
		// allows asin(0.1) ~= 5.74 degrees beyond the 30-degree cone edge.
		Vec3 insideTolerance = new Vec3(10.0 * Math.sin(Math.toRadians(35.0)), 0.0,
				10.0 * Math.cos(Math.toRadians(35.0)));
		assertTrue(ConeGeometry.isEligible(origin, dir, 20.0, HALF_ANGLE_30,
				new ConeGeometry.Target(ID_ONE, insideTolerance, 2.0)));
		assertFalse(ConeGeometry.isEligible(origin, dir, 20.0, HALF_ANGLE_30,
				new ConeGeometry.Target(ID_ONE, insideTolerance, 0.0)));
		Vec3 outsideTolerance = new Vec3(10.0 * Math.sin(Math.toRadians(38.0)), 0.0,
				10.0 * Math.cos(Math.toRadians(38.0)));
		assertFalse(ConeGeometry.isEligible(origin, dir, 20.0, HALF_ANGLE_30,
				new ConeGeometry.Target(ID_ONE, outsideTolerance, 2.0)));
		assertFalse(ConeGeometry.isEligible(origin, dir, 20.0, HALF_ANGLE_30,
				new ConeGeometry.Target(ID_ONE, new Vec3(0.0, 0.0, -3.0), 0.0)));
		assertTrue(ConeGeometry.isEligible(origin, dir, 20.0, Math.toRadians(180.0),
				new ConeGeometry.Target(ID_ONE, new Vec3(0.0, 0.0, -3.0), 0.0)));
	}

	@Test
	void selectionOrdersByDistanceSquaredThenUuidAndNearestIsFirst() {
		Vec3 origin = Vec3.ZERO;
		Vec3 dir = new Vec3(1.0, 0.0, 0.0);
		double wide = Math.toRadians(80.0);
		ConeGeometry.Target sameDistanceHigh = new ConeGeometry.Target(ID_TWO, new Vec3(2.0, 0.0, 0.0), 0.5);
		ConeGeometry.Target sameDistanceLow = new ConeGeometry.Target(ID_ONE, new Vec3(2.0, 0.0, 0.0), 0.5);
		ConeGeometry.Target nearest = new ConeGeometry.Target(ID_THREE, new Vec3(1.0, 0.0, 0.0), 0.5);
		List<ConeGeometry.Target> selected = ConeGeometry.selectTargets(
				origin, dir, 10.0, wide,
				List.of(sameDistanceHigh, sameDistanceLow, nearest), 16, 3, null);
		assertEquals(List.of(ID_THREE, ID_ONE, ID_TWO),
				selected.stream().map(ConeGeometry.Target::id).toList());
	}

	@Test
	void selectionEnforcesLineOfSightCandidateAndTargetCaps() {
		Vec3 origin = Vec3.ZERO;
		Vec3 dir = new Vec3(0.0, 0.0, 1.0);
		List<ConeGeometry.Target> targets = List.of(
				new ConeGeometry.Target(ID_ONE, new Vec3(0.0, 0.0, 1.0), 0.2),
				new ConeGeometry.Target(ID_TWO, new Vec3(0.0, 0.0, 2.0), 0.2),
				new ConeGeometry.Target(ID_THREE, new Vec3(0.0, 0.0, 3.0), 0.2));
		List<ConeGeometry.Target> losFiltered = ConeGeometry.selectTargets(
				origin, dir, 10.0, HALF_ANGLE_30, targets, 16, 3, target -> !target.id().equals(ID_ONE));
		assertEquals(List.of(ID_TWO, ID_THREE),
				losFiltered.stream().map(ConeGeometry.Target::id).toList());
		List<ConeGeometry.Target> targetCapped = ConeGeometry.selectTargets(
				origin, dir, 10.0, HALF_ANGLE_30, targets, 16, 2, null);
		assertEquals(List.of(ID_ONE, ID_TWO),
				targetCapped.stream().map(ConeGeometry.Target::id).toList());
		List<ConeGeometry.Target> candidateCapped = ConeGeometry.selectTargets(
				origin, dir, 10.0, HALF_ANGLE_30, targets, 1, 3, null);
		assertEquals(List.of(ID_ONE),
				candidateCapped.stream().map(ConeGeometry.Target::id).toList());
	}

	@Test
	void queryBoxIsBoundedAndContainsForwardConeSamples() {
		Vec3 origin = new Vec3(10.0, 20.0, 30.0);
		Vec3 dir = new Vec3(0.0, 0.0, 1.0);
		AABB box = ConeGeometry.queryBox(origin, dir, 6.0, Math.toRadians(45.0), 2.0);
		assertTrue(Double.isFinite(box.minX) && Double.isFinite(box.maxY) && Double.isFinite(box.maxZ));
		assertTrue(box.contains(origin));
		assertTrue(box.contains(origin.add(0.0, 0.0, 6.0)));
		assertTrue(box.contains(origin.add(3.0, 0.0, 3.0)));
		assertTrue(box.getXsize() <= 20.0 && box.getZsize() <= 20.0);
	}
}
