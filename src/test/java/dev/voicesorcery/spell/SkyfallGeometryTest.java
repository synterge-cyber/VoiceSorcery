package dev.voicesorcery.spell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.spell.geometry.SkyfallGeometry;
import dev.voicesorcery.spell.runtime.ProgramScheduler;

import net.minecraft.world.phys.Vec3;

final class SkyfallGeometryTest {
	@Test
	void singleImpactLandsExactlyAtAimPoint() {
		Vec3 aim = new Vec3(10.5, 70.0, -4.25);
		assertEquals(aim, SkyfallGeometry.impactPoint(aim, 0, 1, 8.0));
		assertEquals(aim, SkyfallGeometry.impactPoint(aim, 5, 0, 8.0));
		assertEquals(0.0, SkyfallGeometry.ringRadius(1, 8.0));
		assertEquals(0.0, SkyfallGeometry.ringRadius(4, 0.0));
		assertEquals(aim, SkyfallGeometry.impactPoint(aim, 2, 4, -5.0));
	}

	@Test
	void spacingControlsAdjacentImpactDistanceOnRingAroundAim() {
		Vec3 aim = new Vec3(100.5, 64.0, 92.5);
		int count = 4;
		double spacing = 2.0;
		List<Vec3> points = new ArrayList<>();
		for (int i = 0; i < count; i++) {
			Vec3 point = SkyfallGeometry.impactPoint(aim, i, count, spacing);
			assertEquals(aim.y, point.y, 1.0E-9, "impacts stay on the aim plane");
			points.add(point);
		}
		for (int i = 0; i < count; i++) {
			Vec3 current = points.get(i);
			Vec3 next = points.get((i + 1) % count);
			double chord = Math.sqrt(
					Math.pow(next.x - current.x, 2.0) + Math.pow(next.z - current.z, 2.0));
			assertEquals(spacing, chord, 1.0E-9, "adjacent impact centers are spacing blocks apart");
		}
		Vec3 average = Vec3.ZERO;
		for (Vec3 point : points) {
			average = average.add(point);
		}
		average = average.scale(1.0 / count);
		assertEquals(aim.x, average.x, 1.0E-9);
		assertEquals(aim.z, average.z, 1.0E-9);
	}

	@Test
	void layoutIsDeterministicAndBoundedForLargeVolleys() {
		Vec3 aim = new Vec3(-3.0, 80.0, 7.0);
		for (int i = 0; i < 64; i++) {
			assertEquals(SkyfallGeometry.impactPoint(aim, i, 64, 64.0),
					SkyfallGeometry.impactPoint(aim, i, 64, 64.0));
		}
		double maxOffset = 0.0;
		for (int i = 0; i < 64; i++) {
			Vec3 offset = SkyfallGeometry.impactOffset(i, 64, 64.0);
			maxOffset = Math.max(maxOffset, Math.hypot(offset.x, offset.z));
			assertEquals(aim.y, SkyfallGeometry.impactPoint(aim, i, 64, 64.0).y, 1.0E-9);
		}
		assertTrue(maxOffset <= SkyfallGeometry.MAX_RING_RADIUS_BLOCKS + 1.0E-9,
				"volley footprint is bounded around the aim point");
		assertEquals(SkyfallGeometry.MAX_RING_RADIUS_BLOCKS,
				SkyfallGeometry.ringRadius(64, 64.0), 1.0E-9);
		assertEquals(SkyfallGeometry.impactPoint(aim, 0, 4, 2.0),
				SkyfallGeometry.impactPoint(aim, 4, 4, 2.0), "index wraps deterministically");
	}

	@Test
	void vortexFieldCoversVolleyAndLingerWithBoundedPulseCounts() {
		assertEquals(20, SkyfallGeometry.vortexFieldDurationTicks(1));
		assertEquals(40, SkyfallGeometry.vortexFieldDurationTicks(3));
		assertEquals(3, SkyfallGeometry.vortexFieldPulseCount(1));
		assertEquals(5, SkyfallGeometry.vortexFieldPulseCount(3));
		assertEquals(2, SkyfallGeometry.vortexFieldScheduledPulseCount(1));
		assertEquals(4, SkyfallGeometry.vortexFieldScheduledPulseCount(3));
		assertEquals(2, SkyfallGeometry.scheduledTaskCount(1, true));
		assertEquals(6, SkyfallGeometry.scheduledTaskCount(3, true));
		assertEquals(2, SkyfallGeometry.scheduledTaskCount(3, false));
		assertEquals(14, SkyfallGeometry.scheduledTaskCount(7, true));
	}

	@Test
	void impactsScheduleAtSafeDeterministicTicks() {
		assertEquals(10, SkyfallGeometry.IMPACT_INTERVAL_TICKS);
		ProgramScheduler scheduler = new ProgramScheduler(8);
		UUID cast = UUID.randomUUID();
		List<Long> fired = new ArrayList<>();
		for (int i = 0; i < 3; i++) {
			long due = 200L + (long) i * SkyfallGeometry.IMPACT_INTERVAL_TICKS;
			assertTrue(scheduler.schedule(due, cast, now -> fired.add(now)));
		}
		for (long tick = 200; tick <= 200 + 2L * SkyfallGeometry.IMPACT_INTERVAL_TICKS; tick++) {
			scheduler.drainDue(tick, 1, task -> task.action().run(task.dueTick()));
		}
		assertEquals(List.of(200L, 210L, 220L), fired);
	}
}
