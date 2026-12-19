package dev.voicesorcery.spell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.spell.geometry.BeamGeometry;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

final class BeamGeometryTest {
	private static final UUID ID_ONE = new UUID(0L, 1L);
	private static final UUID ID_TWO = new UUID(0L, 2L);
	private static final UUID ID_THREE = new UUID(0L, 3L);

	@Test
	void normalizesFallbackDirectionsAndClipsToBlockHits() {
		assertEquals(new Vec3(0.0, 0.0, 1.0), BeamGeometry.normalizeDirection(null));
		assertEquals(new Vec3(0.0, 0.0, 1.0), BeamGeometry.normalizeDirection(Vec3.ZERO));
		Vec3 origin = Vec3.ZERO;
		Vec3 dir = new Vec3(0.0, 0.0, 1.0);
		assertEquals(20.0, BeamGeometry.clipToBlockHit(origin, dir, 20.0, null));
		assertEquals(5.0, BeamGeometry.clipToBlockHit(origin, dir, 20.0, new Vec3(0.0, 0.0, 5.0)));
		assertEquals(20.0, BeamGeometry.clipToBlockHit(origin, dir, 20.0, new Vec3(0.0, 0.0, 50.0)));
		assertEquals(0.0, BeamGeometry.clipToBlockHit(origin, dir, 20.0, new Vec3(0.0, 0.0, -3.0)));
	}

	@Test
	void loadedRayStopsBeforeUnloadedPositionAndNeverExceedsRequestedLength() {
		Vec3 origin = Vec3.ZERO;
		Vec3 dir = new Vec3(0.0, 0.0, 1.0);
		assertEquals(0.0, BeamGeometry.loadedRayLength(point -> false, origin, dir, 10.0, 1.0));
		assertEquals(10.0, BeamGeometry.loadedRayLength(point -> true, origin, dir, 10.0, 0.5));
		assertEquals(3.0, BeamGeometry.loadedRayLength(
				point -> point.z <= 3.5, origin, dir, 10.0, 1.0));
		assertEquals(2.0, BeamGeometry.loadedRayLength(
				point -> point.z <= 2.9, origin, dir, 10.0, 1.0));
	}

	@Test
	void segmentAabbIntersectionIsDeterministicAndHandlesParallelAndMisses() {
		Vec3 start = new Vec3(0.0, 0.0, 0.0);
		Vec3 end = new Vec3(10.0, 0.0, 0.0);
		Optional<Double> hit = BeamGeometry.intersectSegmentAabb(start, end,
				new AABB(4.0, -1.0, -1.0, 5.0, 1.0, 1.0));
		assertTrue(hit.isPresent());
		assertEquals(4.0, hit.orElseThrow(), 1.0E-9);
		assertTrue(BeamGeometry.intersectSegmentAabb(start, end,
				new AABB(4.0, 2.0, -1.0, 5.0, 3.0, 1.0)).isEmpty());
		assertTrue(BeamGeometry.intersectSegmentAabb(start, end,
				new AABB(4.0, 0.5, -1.0, 5.0, 1.0, 1.0)).isEmpty());
		assertEquals(0.0, BeamGeometry.intersectSegmentAabb(
				new Vec3(4.5, 0.0, 0.0), end,
				new AABB(4.0, -1.0, -1.0, 5.0, 1.0, 1.0)).orElseThrow(), 1.0E-9);
	}

	@Test
	void targetsSortByProjectedDistanceThenUuidAndRespectRayLength() {
		Vec3 origin = Vec3.ZERO;
		Vec3 dir = new Vec3(1.0, 0.0, 0.0);
		BeamGeometry.Target tieHigh = target(ID_TWO, 4.0, 0.0, 0.0);
		BeamGeometry.Target tieLow = target(ID_ONE, 4.0, 0.0, 0.0);
		BeamGeometry.Target near = target(ID_THREE, 2.0, 0.0, 0.0);
		BeamGeometry.Target beyond = target(new UUID(0L, 4L), 12.0, 0.0, 0.0);
		BeamGeometry.Target behind = target(new UUID(0L, 5L), -2.0, 0.0, 0.0);

		List<BeamGeometry.Hit> hits = BeamGeometry.selectTargets(
				origin, dir, 10.0, 0.0,
				List.of(tieHigh, beyond, tieLow, near, behind),
				16, 3);
		assertEquals(List.of(ID_THREE, ID_ONE, ID_TWO),
				hits.stream().map(BeamGeometry.Hit::id).toList());
		assertEquals(2.0, hits.get(0).projectedDistance(), 1.0E-9);
		assertEquals(4.0, hits.get(1).projectedDistance(), 1.0E-9);

		List<BeamGeometry.Hit> clipped = BeamGeometry.selectTargets(
				origin, dir, 3.0, 0.0, List.of(tieHigh, tieLow, near), 16, 5);
		assertEquals(List.of(ID_THREE), clipped.stream().map(BeamGeometry.Hit::id).toList());
	}

	@Test
	void hitRadiusInflatesBoxesAndCapsLimitEvaluatedAndSelectedTargets() {
		Vec3 origin = Vec3.ZERO;
		Vec3 dir = new Vec3(1.0, 0.0, 0.0);
		BeamGeometry.Target offset = new BeamGeometry.Target(
				ID_ONE,
				new Vec3(3.0, 0.5, 0.0),
				new AABB(2.5, 0.45, -0.25, 3.5, 0.55, 0.25));
		assertTrue(BeamGeometry.selectTargets(origin, dir, 10.0, 0.0, List.of(offset), 16, 1).isEmpty());
		assertEquals(1, BeamGeometry.selectTargets(origin, dir, 10.0, 0.6, List.of(offset), 16, 1).size());

		List<BeamGeometry.Target> ordered = List.of(
				target(ID_ONE, 1.0, 0.0, 0.0),
				target(ID_TWO, 2.0, 0.0, 0.0),
				target(ID_THREE, 3.0, 0.0, 0.0));
		List<BeamGeometry.Hit> capped = BeamGeometry.selectTargets(origin, dir, 10.0, 0.0, ordered, 2, 5);
		assertEquals(2, capped.size());
		assertEquals(List.of(ID_ONE, ID_TWO), capped.stream().map(BeamGeometry.Hit::id).toList());
		List<BeamGeometry.Hit> selectedCap = BeamGeometry.selectTargets(origin, dir, 10.0, 0.0, ordered, 16, 1);
		assertEquals(List.of(ID_ONE), selectedCap.stream().map(BeamGeometry.Hit::id).toList());
	}

	private static BeamGeometry.Target target(UUID id, double x, double y, double z) {
		return new BeamGeometry.Target(id, new Vec3(x, y, z),
				new AABB(x - 0.3, y - 0.5, z - 0.3, x + 0.3, y + 0.5, z + 0.3));
	}
}
