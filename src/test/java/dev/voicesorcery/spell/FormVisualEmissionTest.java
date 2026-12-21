package dev.voicesorcery.spell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voicesorcery.network.FormVisualS2C;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.world.phys.Vec3;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class FormVisualEmissionTest {
	@BeforeEach
	void resetIds() {
		FormVisualEvents.resetVisualIds();
		FormVisualEvents.resetDiagnostics();
	}

	@Test
	void visualIdsAreMonotonicAndBounded() {
		assertEquals(1L, FormVisualEvents.nextVisualId());
		assertEquals(2L, FormVisualEvents.nextVisualId());
		assertEquals(3L, FormVisualEvents.nextVisualId());
		FormVisualEvents.resetVisualIds();
		assertEquals(1L, FormVisualEvents.nextVisualId());
	}

	@Test
	void beamBuilderCarriesOriginEndpointDeltaAndClampsExtremes() {
		FormVisualS2C payload = FormVisualEvents.beam(
				12L, WordRegistry.EMBER, MutationRegistry.CINDER,
				new Vec3(1.0, 65.0, 2.0), new Vec3(1.0, 65.0, 12.0), 3);
		assertEquals(12L, payload.visualId());
		assertEquals(FormVisualS2C.Action.START, payload.action());
		assertEquals("beam", payload.form());
		assertEquals("ember", payload.effect());
		assertEquals("cinder", payload.mutation());
		assertEquals(1.0, payload.x());
		assertEquals(65.0, payload.y());
		assertEquals(2.0, payload.z());
		assertEquals(0.0, payload.dx());
		assertEquals(0.0, payload.dy());
		assertEquals(10.0, payload.dz());
		assertEquals(0.0, payload.radius());
		assertEquals(FormVisualEvents.SHORT_VISUAL_TICKS, payload.durationTicks());
		assertEquals(3, payload.count());
		assertEquals(0, payload.weight());
		assertEquals(0.0, payload.visualMagnitude());
		assertEquals(10.0, payload.visualReach());

		FormVisualS2C clamped = FormVisualEvents.beam(
				13L, WordRegistry.SHOCK, null,
				new Vec3(Double.NaN, 0.0, 0.0), new Vec3(9000.0, -9000.0, 9000.0), 999);
		assertTrue(Math.abs(clamped.dx()) <= FormVisualS2C.MAX_VECTOR);
		assertTrue(Math.abs(clamped.dy()) <= FormVisualS2C.MAX_VECTOR);
		assertTrue(Math.abs(clamped.dz()) <= FormVisualS2C.MAX_VECTOR);
		assertEquals(FormVisualS2C.MAX_COUNT, clamped.count());
		assertEquals("", clamped.mutation());
		assertEquals(-1, clamped.casterEntityId());

		FormVisualS2C owned = FormVisualEvents.beam(
				17L, WordRegistry.EMBER, null,
				new Vec3(1.0, 65.0, 2.0), new Vec3(1.0, 65.0, 12.0), 1, 4, 2.5, 42);
		assertEquals(42, owned.casterEntityId());
	}

	@Test
	void resolvedBeamBuilderCarriesWeightAndVisualMagnitudeWithDefensiveClamps() {
		FormVisualS2C resolved = FormVisualEvents.beam(
				14L, WordRegistry.RIME, MutationRegistry.DEEP_CHILL,
				new Vec3(0.0, 64.0, 0.0), new Vec3(0.0, 64.0, 20.0), 2, 7, 33.5);
		assertEquals(7, resolved.weight());
		assertEquals(33.5, resolved.visualMagnitude());
		assertEquals(33.5, resolved.magnitude());
		assertEquals(20.0, resolved.visualReach());

		FormVisualS2C clamped = FormVisualEvents.beam(
				15L, WordRegistry.SHOCK, null,
				Vec3.ZERO, new Vec3(1.0, 0.0, 0.0), 1, 9999, -25.0);
		assertEquals(FormVisualS2C.MAX_WEIGHT, clamped.weight());
		assertEquals(0.0, clamped.visualMagnitude());

		FormVisualS2C hugeMagnitude = FormVisualEvents.beam(
				16L, WordRegistry.SHOCK, null,
				Vec3.ZERO, new Vec3(1.0, 0.0, 0.0), 1, 4, 1.0E9);
		assertEquals(FormVisualS2C.MAX_VISUAL_MAGNITUDE, hugeMagnitude.visualMagnitude());
	}

	@Test
	void chainBuilderCarriesEndpointsBoundedWeightAndMagnitude() {
		Vec3 from = new Vec3(1.0, 65.0, 2.0);
		Vec3 to = new Vec3(4.0, 65.0, 6.0);
		FormVisualS2C payload = FormVisualEvents.chain(
				21L, WordRegistry.EMBER, MutationRegistry.CINDER, from, to, 1, 6, 14.25);
		assertEquals(21L, payload.visualId());
		assertEquals(FormVisualS2C.Action.START, payload.action());
		assertEquals("chain", payload.form());
		assertEquals("ember", payload.effect());
		assertEquals("cinder", payload.mutation());
		assertEquals(1.0, payload.x());
		assertEquals(65.0, payload.y());
		assertEquals(2.0, payload.z());
		assertEquals(3.0, payload.dx(), 1.0E-9);
		assertEquals(0.0, payload.dy(), 1.0E-9);
		assertEquals(4.0, payload.dz(), 1.0E-9);
		assertEquals(FormVisualEvents.SHORT_VISUAL_TICKS, payload.durationTicks());
		assertEquals(1, payload.count());
		assertEquals(6, payload.weight());
		assertEquals(14.25, payload.visualMagnitude());
		assertEquals(5.0, payload.visualReach(), 1.0E-9);

		FormVisualS2C legacyCountOnly = FormVisualEvents.chain(
				22L, WordRegistry.GALE, null, from, to, 3);
		assertEquals(0, legacyCountOnly.weight());
		assertEquals(0.0, legacyCountOnly.visualMagnitude());
		assertEquals("", legacyCountOnly.mutation());

		FormVisualS2C clamped = FormVisualEvents.chain(
				23L, WordRegistry.GALE, null, null, null, 999, -3, 1.0E9);
		assertEquals(Vec3.ZERO.x(), clamped.x());
		assertEquals(FormVisualS2C.MAX_COUNT, clamped.count());
		assertEquals(0, clamped.weight());
		assertEquals(FormVisualS2C.MAX_VISUAL_MAGNITUDE, clamped.visualMagnitude());
	}

	@Test
	void coneBuilderNormalizesDirectionAndClampsRangeAngleAndCount() {
		FormVisualS2C payload = FormVisualEvents.cone(
				5L, WordRegistry.GALE, null,
				new Vec3(0.0, 64.0, 0.0), new Vec3(0.0, 0.0, 3.0), 8.0, 35.0, 4);
		assertEquals("cone", payload.form());
		assertEquals(FormVisualS2C.Action.START, payload.action());
		assertEquals("gale", payload.effect());
		assertEquals(0.0, payload.dx(), 1.0E-9);
		assertEquals(0.0, payload.dy(), 1.0E-9);
		assertEquals(1.0, payload.dz(), 1.0E-9);
		assertEquals(8.0, payload.radius(), 1.0E-9);
		assertEquals(35.0, payload.halfAngle(), 1.0E-9);
		assertEquals(4, payload.count());

		FormVisualS2C clamped = FormVisualEvents.cone(
				6L, WordRegistry.RIME, MutationRegistry.DEEP_CHILL,
				new Vec3(0, 0, 0), new Vec3(0, 0, 0), 9999.0, 720.0, 500);
		assertEquals(FormVisualS2C.MAX_RADIUS, clamped.radius());
		assertEquals(FormVisualS2C.MAX_HALF_ANGLE_DEGREES, clamped.halfAngle());
		assertEquals(FormVisualS2C.MAX_COUNT, clamped.count());
		assertEquals(1.0, clamped.dz(), 1.0E-9);
	}

	@Test
	void flickBuilderCarriesTravelDisplacementExtentWeightAndMagnitude() {
		Vec3 origin = new Vec3(1.0, 64.0, 2.0);
		FormVisualS2C payload = FormVisualEvents.flick(
				31L, WordRegistry.EMBER, MutationRegistry.CINDER,
				origin, new Vec3(0.0, 0.0, 1.5), 16, 4.0, 1, 5, 9.5);
		assertEquals("flick", payload.form());
		assertEquals(FormVisualS2C.Action.START, payload.action());
		assertEquals(origin.x, payload.x());
		assertEquals(origin.y, payload.y());
		assertEquals(origin.z, payload.z());
		assertEquals(24.0, payload.dz(), 1.0E-9);
		assertEquals(4.0, payload.radius(), 1.0E-9);
		assertEquals(16, payload.durationTicks());
		assertEquals(1, payload.count());
		assertEquals(5, payload.weight());
		assertEquals(9.5, payload.visualMagnitude());
		assertEquals(24.0, payload.visualReach(), 1.0E-9);

		FormVisualS2C impact = FormVisualEvents.flickImpact(
				32L, WordRegistry.EMBER, null, origin, 20.0, 3, 4, 8.0);
		assertEquals("flick", impact.form());
		assertEquals(FormVisualS2C.Action.IMPACT, impact.action());
		assertEquals(20.0, impact.radius());
		assertEquals(4, impact.weight());
		assertEquals(8.0, impact.visualMagnitude());

		FormVisualS2C end = FormVisualEvents.flickEnd(31L, WordRegistry.EMBER, null, origin, 4.0);
		assertEquals(FormVisualS2C.Action.END, end.action());
		assertEquals("flick", end.form());
	}

	@Test
	void resolvedConeSplitAndPierceBuildersCarryWeightMagnitudeAndGeometry() {
		FormVisualS2C cone = FormVisualEvents.cone(
				41L, WordRegistry.RIME, MutationRegistry.DEEP_CHILL,
				new Vec3(0, 64, 0), new Vec3(0, 0, 3), 12.0, 40.0, 2, 6, 14.0);
		assertEquals("cone", cone.form());
		assertEquals(1.0, cone.dz(), 1.0E-9);
		assertEquals(12.0, cone.radius(), 1.0E-9);
		assertEquals(40.0, cone.halfAngle(), 1.0E-9);
		assertEquals(6, cone.weight());
		assertEquals(14.0, cone.visualMagnitude());

		FormVisualS2C coneImpact = FormVisualEvents.coneImpact(
				41L, WordRegistry.RIME, null, new Vec3(0, 64, 8), 3.0, 2, 6, 14.0);
		assertEquals(FormVisualS2C.Action.IMPACT, coneImpact.action());
		assertEquals("cone", coneImpact.form());
		assertEquals(3.0, coneImpact.radius());
		assertEquals(6, coneImpact.weight());

		FormVisualS2C split = FormVisualEvents.split(
				51L, WordRegistry.SHOCK, null, new Vec3(0, 64, 4), new Vec3(0, 0, 2),
				6.0, 25.0, 2, 20, 5, 11.0);
		assertEquals("split", split.form());
		assertEquals(FormVisualS2C.Action.START, split.action());
		assertEquals(1.0, split.dz(), 1.0E-9);
		assertEquals(6.0, split.radius());
		assertEquals(25.0, split.halfAngle());
		assertEquals(2, split.count());
		assertEquals(20, split.durationTicks());
		assertEquals(5, split.weight());
		assertEquals(11.0, split.visualMagnitude());

		FormVisualS2C pierce = FormVisualEvents.pierce(
				61L, WordRegistry.REND, null, new Vec3(0, 64, 6), new Vec3(0, 0, -3),
				4.0, 1, 3, 7.5);
		assertEquals("pierce", pierce.form());
		assertEquals(FormVisualS2C.Action.START, pierce.action());
		assertEquals(-1.0, pierce.dz(), 1.0E-9);
		assertEquals(4.0, pierce.radius());
		assertEquals(3, pierce.weight());
		assertEquals(7.5, pierce.visualMagnitude());
	}

	@Test
	void sigilZoneBuildersCarryAnchorRadiusTimingAndActions() {
		Vec3 center = new Vec3(3.0, 64.0, -2.0);
		FormVisualS2C start = FormVisualEvents.anchorStart(
				77L, "sigil", WordRegistry.RIME, MutationRegistry.FROSTBITE,
				center, 2.5, 200, 20, 10, 0);
		assertEquals(FormVisualS2C.Action.START, start.action());
		assertEquals("sigil", start.form());
		assertEquals(2.5, start.radius());
		assertEquals(200, start.durationTicks());
		assertEquals(20, start.delayTicks());
		assertEquals(10, start.intervalTicks());
		assertEquals("rime", start.effect());
		assertEquals("frostbite", start.mutation());

		FormVisualS2C pulse = FormVisualEvents.anchorPulse(
				77L, "zone", WordRegistry.VORTEX, null, center, 4.0, 20);
		assertEquals(FormVisualS2C.Action.PULSE, pulse.action());
		assertEquals("zone", pulse.form());
		assertEquals(20, pulse.intervalTicks());

		FormVisualS2C impact = FormVisualEvents.anchorImpact(
				77L, "sigil", WordRegistry.RIME, null, center.add(0, 1, 0), 2.5);
		assertEquals(FormVisualS2C.Action.IMPACT, impact.action());
		assertEquals(65.0, impact.y());

		FormVisualS2C end = FormVisualEvents.anchorEnd(
				77L, "zone", WordRegistry.VORTEX, null, center, 4.0);
		assertEquals(FormVisualS2C.Action.END, end.action());
		assertEquals(4.0, end.radius());

		FormVisualS2C clamped = FormVisualEvents.anchorStart(
				78L, "zone", null, null, center, -5.0, -10, -3, -1, 999);
		assertEquals(0.0, clamped.radius());
		assertEquals(0, clamped.durationTicks());
		assertEquals(0, clamped.delayTicks());
		assertEquals(0, clamped.intervalTicks());
		assertEquals(FormVisualS2C.MAX_COUNT, clamped.count());
	}

	@Test
	void skyfallBuildersCarryBoundedScheduleAndLandingImpact() {
		Vec3 center = new Vec3(10.0, 70.0, 10.0);
		FormVisualS2C start = FormVisualEvents.skyfallStart(
				90L, WordRegistry.QUAKE, MutationRegistry.AFTERSHOCK,
				center, 6.0, 3.0, 45, 0, 15, 4);
		assertEquals("skyfall", start.form());
		assertEquals(FormVisualS2C.Action.START, start.action());
		assertEquals(6.0, start.radius());
		assertEquals(3.0, start.spacing());
		assertEquals(45, start.durationTicks());
		assertEquals(15, start.intervalTicks());
		assertEquals(4, start.count());

		FormVisualS2C impact = FormVisualEvents.skyfallImpact(
				90L, WordRegistry.QUAKE, null, center.add(1.5, 0, 0), 6.0, 4);
		assertEquals(FormVisualS2C.Action.IMPACT, impact.action());
		assertEquals("skyfall", impact.form());
		assertEquals(11.5, impact.x());

		FormVisualS2C clamped = FormVisualEvents.skyfallStart(
				91L, null, null, new Vec3(1.0E9, -1.0E9, 1.0E9),
				999.0, 999.0, 999999, 999999, 999999, 999999);
		assertEquals(FormVisualS2C.MAX_COORDINATE, clamped.x());
		assertEquals(-FormVisualS2C.MAX_COORDINATE, clamped.y());
		assertEquals(FormVisualS2C.MAX_RADIUS, clamped.radius());
		assertEquals(FormVisualS2C.MAX_SPACING, clamped.spacing());
		assertEquals(FormVisualS2C.MAX_DURATION_TICKS, clamped.durationTicks());
		assertEquals(FormVisualS2C.MAX_DELAY_TICKS, clamped.delayTicks());
		assertEquals(FormVisualS2C.MAX_INTERVAL_TICKS, clamped.intervalTicks());
		assertEquals(FormVisualS2C.MAX_COUNT, clamped.count());
	}

	@Test
	void broadcastRangeScalesWithExtentAndIsNullSafe() {
		assertEquals(64.0, FormVisualEvents.broadcastDistance(0.0));
		assertEquals(64.0, FormVisualEvents.broadcastDistance(-10.0));
		assertEquals(64.0, FormVisualEvents.broadcastDistance(48.0));
		assertEquals(64.01, FormVisualEvents.broadcastDistance(48.01), 1.0E-9);
		assertEquals(116.0, FormVisualEvents.broadcastDistance(100.0));

		Vec3 origin = new Vec3(0.0, 64.0, 0.0);
		assertTrue(FormVisualEvents.withinBroadcastRange(origin, origin));
		assertTrue(FormVisualEvents.withinBroadcastRange(origin, new Vec3(64.0, 64.0, 0.0)));
		assertFalse(FormVisualEvents.withinBroadcastRange(origin, new Vec3(64.01, 64.0, 0.0)));
		assertFalse(FormVisualEvents.withinBroadcastRange(null, origin));
		assertFalse(FormVisualEvents.withinBroadcastRange(origin, null));
		assertTrue(FormVisualEvents.withinBroadcastRange(origin, new Vec3(116.0, 64.0, 0.0), 100.0));
		assertFalse(FormVisualEvents.withinBroadcastRange(origin, new Vec3(116.01, 64.0, 0.0), 100.0));
		assertFalse(FormVisualEvents.withinBroadcastRange(null, origin, 100.0));
		assertFalse(FormVisualEvents.withinBroadcastRange(origin, null, 100.0));

		assertEquals(0, FormVisualEvents.sendNearby(null, origin, FormVisualEvents.anchorEnd(
				1L, "zone", WordRegistry.EMBER, null, origin, 3.0)));
		assertEquals(0, FormVisualEvents.sendNearby(null, origin, FormVisualEvents.anchorEnd(
				1L, "zone", WordRegistry.EMBER, null, origin, 3.0), 100.0));
		assertEquals(0, FormVisualEvents.sendBeam(null, origin, origin, () -> FormVisualEvents.beam(
				1L, WordRegistry.EMBER, null, origin, origin, 0)));
		assertEquals(0, FormVisualEvents.sendBeam(null, origin, origin, () -> FormVisualEvents.beam(
				1L, WordRegistry.EMBER, null, origin, origin, 0), 100.0));
		assertEquals(0, FormVisualEvents.sendChain(null, origin, origin, () -> FormVisualEvents.chain(
				1L, WordRegistry.EMBER, null, origin, origin, 0)));
		assertEquals(0, FormVisualEvents.sendChain(null, origin, origin, () -> FormVisualEvents.chain(
				1L, WordRegistry.EMBER, null, origin, origin, 0), 100.0));
		assertFalse(FormVisualEvents.hasNearbyPlayer(null, origin));
		assertFalse(FormVisualEvents.hasNearbyPlayer(null, origin, 100.0));
	}

	@Test
	void builderDiagnosticsCountOnlyConstructedEvents() {
		assertEquals(0L, FormVisualEvents.builtEventCount());
		FormVisualEvents.beam(1L, WordRegistry.EMBER, null, Vec3.ZERO, new Vec3(0, 0, 5), 1);
		id();
		FormVisualEvents.cone(2L, WordRegistry.GALE, null, Vec3.ZERO, new Vec3(0, 0, 1), 4, 30, 0);
		FormVisualEvents.chain(3L, WordRegistry.SHOCK, null, Vec3.ZERO, new Vec3(0, 0, 2), 1, 4, 8.0);
		assertEquals(3L, FormVisualEvents.builtEventCount());
		assertEquals(0L, FormVisualEvents.sentPacketCount());
	}

	private static void id() {
		FormVisualEvents.nextVisualId();
	}
}
