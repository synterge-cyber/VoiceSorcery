package dev.voicesorcery.command.vfx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import dev.voicesorcery.command.vfx.VfxDebugCommand.PlanResult;
import dev.voicesorcery.command.vfx.VfxDebugRegistry.DebugEmission;
import dev.voicesorcery.network.FormVisualS2C;

import net.minecraft.world.phys.Vec3;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class VfxDebugCommandTest {
	private static final List<String> ALL_EFFECTS = List.of(
			"ember", "gale", "rime", "shock", "rend", "quake", "vortex");
	private static final Vec3 ORIGIN = new Vec3(1.0, 64.0, 2.0);
	private static final Vec3 LOOK = new Vec3(0.0, 0.0, 1.0);

	@BeforeEach
	void resetVisualIds() {
		dev.voicesorcery.spell.FormVisualEvents.resetVisualIds();
		dev.voicesorcery.spell.FormVisualEvents.resetDiagnostics();
	}

	private static PlanResult plan(boolean gamemaster, boolean debugEnabled, String form, String effect,
			String rawArgs, Vec3 origin, Vec3 look, VfxDebugRegistry.ChainTargetLocator locator) {
		return VfxDebugCommand.plan(gamemaster, debugEnabled, form, effect, rawArgs,
				origin, look, locator);
	}

	private static VfxDebugRegistry.ChainTargetLocator emptyLocator() {
		return (endpoint, radius, maxTargets) -> List.of();
	}

	@Test
	void gatingRequiresBothGamemasterPermissionAndDebugCommandsEnabled() {
		assertFalse(VfxDebugCommand.isGatingAllowed(false, false));
		assertFalse(VfxDebugCommand.isGatingAllowed(false, true));
		assertFalse(VfxDebugCommand.isGatingAllowed(true, false));
		assertTrue(VfxDebugCommand.isGatingAllowed(true, true));

		AtomicBoolean locatorCalled = new AtomicBoolean(false);
		VfxDebugRegistry.ChainTargetLocator locator = (endpoint, radius, maxTargets) -> {
			locatorCalled.set(true);
			return List.of();
		};

		PlanResult noPermission = plan(false, true, "beam", "rime", "chain",
				ORIGIN, LOOK, locator);
		assertFalse(noPermission.success());
		assertTrue(noPermission.emissions().isEmpty());
		assertFalse(locatorCalled.get());

		PlanResult debugOff = plan(true, false, "beam", "rime", "chain",
				ORIGIN, LOOK, locator);
		assertFalse(debugOff.success());
		assertTrue(debugOff.emissions().isEmpty());
		assertFalse(locatorCalled.get());

		PlanResult allowed = plan(true, true, "beam", "rime", "chain",
				ORIGIN, LOOK, locator);
		assertTrue(allowed.success(), allowed.message());
		assertFalse(allowed.emissions().isEmpty());
		assertTrue(locatorCalled.get());
	}

	@Test
	void beamSupportsAllSevenEffectsWithSensibleDefaults() {
		for (String effect : ALL_EFFECTS) {
			PlanResult result = plan(true, true, "beam", effect, "",
					ORIGIN, LOOK, emptyLocator());
			assertTrue(result.success(), result.message());
			assertEquals(1, result.emissions().size());
			FormVisualS2C payload = result.emissions().get(0).payload();
			assertEquals(FormVisualS2C.Action.START, payload.action());
			assertEquals("beam", payload.form());
			assertEquals(effect, payload.effect());
			assertEquals(VfxDebugSpec.DEFAULT_WEIGHT, payload.weight());
			assertEquals(0.0, payload.dx(), 1.0E-9);
			assertEquals(0.0, payload.dy(), 1.0E-9);
			assertEquals(VfxDebugSpec.DEFAULT_RANGE, payload.dz(), 1.0E-9);
			assertEquals(ORIGIN.x, payload.x(), 1.0E-9);
			assertEquals(ORIGIN.y, payload.y(), 1.0E-9);
			assertEquals(ORIGIN.z, payload.z(), 1.0E-9);
			double expectedMagnitude = 1.0 + VfxDebugSpec.DEFAULT_RANGE * 0.35 + 0.25;
			assertEquals(expectedMagnitude, payload.visualMagnitude(), 1.0E-9);
			assertEquals(expectedMagnitude, payload.magnitude(), 1.0E-9);
		}
	}

	@Test
	void optionalKeyValueArgumentsParseInAnyOrderAndClampToTechnicalCeiling() {
		PlanResult parsed = plan(true, true, "beam", "rime", "weight=10 range=64 radius=20",
				ORIGIN, LOOK, emptyLocator());
		assertTrue(parsed.success(), parsed.message());
		FormVisualS2C payload = parsed.emissions().get(0).payload();
		assertEquals(64.0, payload.dz(), 1.0E-9);
		assertEquals(10, payload.weight());
		double expectedMagnitude = 1.0 + 64.0 * 0.35 + 0.25;
		assertEquals(expectedMagnitude, payload.visualMagnitude(), 1.0E-9);

		PlanResult clamped = plan(true, true, "beam", "rime", "radius=999 range=999 weight=999",
				ORIGIN, LOOK, emptyLocator());
		assertTrue(clamped.success(), clamped.message());
		FormVisualS2C clampedPayload = clamped.emissions().get(0).payload();
		assertEquals(FormVisualS2C.MAX_RADIUS, clampedPayload.dz(), 1.0E-9);
		assertEquals(FormVisualS2C.MAX_WEIGHT, clampedPayload.weight());
		assertEquals(1.0 + FormVisualS2C.MAX_RADIUS * 0.35 + 0.25,
				clampedPayload.visualMagnitude(), 1.0E-9);

		VfxDebugSpec.ParseResult negative = VfxDebugSpec.parse(
				"beam", "rime", "radius=-5 range=-2 weight=-3");
		assertTrue(negative.success());
		assertNotNull(negative.spec());
		assertEquals(0.0, negative.spec().radius(), 1.0E-9);
		assertEquals(0.0, negative.spec().range(), 1.0E-9);
		assertEquals(0, negative.spec().weight());

		VfxDebugSpec.ParseResult partial = VfxDebugSpec.parse("beam", "EMBER", "radius=5");
		assertTrue(partial.success());
		assertNotNull(partial.spec());
		assertEquals("beam", partial.spec().form());
		assertEquals("ember", partial.spec().effect());
		assertEquals(5.0, partial.spec().radius(), 1.0E-9);
		assertEquals(VfxDebugSpec.DEFAULT_RANGE, partial.spec().range(), 1.0E-9);
		assertEquals(VfxDebugSpec.DEFAULT_WEIGHT, partial.spec().weight());
	}

	@Test
	void chainFallsBackToThreeSyntheticPreviewOffsetsNearBeamEndpoint() {
		PlanResult result = plan(true, true, "beam", "rime", "chain radius=2",
				new Vec3(0.0, 64.0, 0.0), LOOK, emptyLocator());
		assertTrue(result.success(), result.message());
		List<DebugEmission> emissions = result.emissions();
		assertEquals(4, emissions.size(), "beam plus three synthetic chain arcs");
		DebugEmission beam = emissions.get(0);
		assertEquals("beam", beam.payload().form());
		assertEquals("rime", beam.payload().effect());
		Vec3 endpoint = new Vec3(
				beam.payload().x() + beam.payload().dx(),
				beam.payload().y() + beam.payload().dy(),
				beam.payload().z() + beam.payload().dz());
		assertEquals(12.0, endpoint.z(), 1.0E-9);

		int chainCount = 0;
		Vec3 expectedOrigin = endpoint;
		for (int i = 1; i < emissions.size(); i++) {
			DebugEmission emission = emissions.get(i);
			FormVisualS2C payload = emission.payload();
			assertEquals(FormVisualS2C.Action.START, payload.action());
			assertEquals("chain", payload.form());
			assertEquals("rime", payload.effect());
			assertEquals(VfxDebugSpec.DEFAULT_WEIGHT, payload.weight());
			assertEquals(expectedOrigin.x, payload.x(), 1.0E-9);
			assertEquals(expectedOrigin.y, payload.y(), 1.0E-9);
			assertEquals(expectedOrigin.z, payload.z(), 1.0E-9);
			double length = Math.sqrt(payload.dx() * payload.dx()
					+ payload.dy() * payload.dy() + payload.dz() * payload.dz());
			assertTrue(length >= 0.5, "chain arc must be visible: " + length);
			assertTrue(expectedOrigin.distanceTo(new Vec3(
					payload.x() + payload.dx(),
					payload.y() + payload.dy(),
					payload.z() + payload.dz())) <= 6.0);
			expectedOrigin = new Vec3(
					payload.x() + payload.dx(),
					payload.y() + payload.dy(),
					payload.z() + payload.dz());
			assertTrue(emission.extent() > 0.0);
			chainCount++;
		}
		assertEquals(3, chainCount);
		assertTrue(expectedOrigin.distanceTo(endpoint) <= 8.0,
				"synthetic preview offsets stay near the beam endpoint");
	}

	@Test
	void chainUsesNearbyEntityTargetsWhenPresentInsteadOfSyntheticFallback() {
		Vec3 endpoint = new Vec3(0.0, 64.0, 12.0);
		List<Vec3> entityTargets = List.of(
				new Vec3(1.0, 64.0, 12.0),
				new Vec3(-1.0, 65.0, 12.0));
		List<Double> observedRadius = new ArrayList<>();
		List<Integer> observedMax = new ArrayList<>();
		VfxDebugRegistry.ChainTargetLocator locator = (anchor, radius, maxTargets) -> {
			assertEquals(endpoint.x, anchor.x, 1.0E-9);
			assertEquals(endpoint.y, anchor.y, 1.0E-9);
			assertEquals(endpoint.z, anchor.z, 1.0E-9);
			observedRadius.add(radius);
			observedMax.add(maxTargets);
			return entityTargets;
		};

		PlanResult result = plan(true, true, "beam", "shock", "chain radius=6",
				new Vec3(0.0, 64.0, 0.0), LOOK, locator);
		assertTrue(result.success(), result.message());
		assertEquals(3, result.emissions().size());
		assertEquals(List.of(6.0), observedRadius);
		assertEquals(List.of(VfxDebugRegistry.MAX_CHAIN_PREVIEW_JUMPS), observedMax);

		FormVisualS2C firstChain = result.emissions().get(1).payload();
		assertEquals("chain", firstChain.form());
		assertEquals("shock", firstChain.effect());
		assertEquals(1.0, firstChain.dx(), 1.0E-9);
		assertEquals(0.0, firstChain.dy(), 1.0E-9);
		assertEquals(0.0, firstChain.dz(), 1.0E-9);

		FormVisualS2C secondChain = result.emissions().get(2).payload();
		assertEquals(1.0, secondChain.x(), 1.0E-9);
		assertEquals(-2.0, secondChain.dx(), 1.0E-9);
		assertEquals(1.0, secondChain.dy(), 1.0E-9);
		assertEquals(0.0, secondChain.dz(), 1.0E-9);
	}

	@Test
	void unknownOrMalformedOptionsFormsAndModifiersFailSafely() {
		assertFalse(plan(true, true, "zone", "ember", "", ORIGIN, LOOK, emptyLocator()).success());
		assertFalse(plan(true, true, "beam", "ember", "split", ORIGIN, LOOK, emptyLocator()).success());
		assertFalse(plan(true, true, "beam", "ember", "radius=abc", ORIGIN, LOOK, emptyLocator()).success());
		assertFalse(plan(true, true, "beam", "ember", "bogus=1", ORIGIN, LOOK, emptyLocator()).success());
		assertFalse(plan(true, true, "beam", "ember", "chain extra", ORIGIN, LOOK, emptyLocator()).success());
		assertFalse(plan(true, true, "", "ember", "", ORIGIN, LOOK, emptyLocator()).success());
		assertTrue(VfxDebugRegistry.formIds().contains("beam"));
		assertTrue(VfxDebugRegistry.modifierIds().contains("chain"));
	}

	@Test
	void allowedDebugOnlyProducesCosmeticStartPayloadsWithoutTouchingGameplay() {
		PlanResult result = plan(true, true, "beam", "vortex", "chain radius=20 range=30 weight=9",
				new Vec3(0.0, 70.0, 0.0), new Vec3(0.0, 0.0, 1.0), emptyLocator());
		assertTrue(result.success(), result.message());
		assertFalse(result.emissions().isEmpty());
		for (DebugEmission emission : result.emissions()) {
			FormVisualS2C payload = emission.payload();
			assertEquals(FormVisualS2C.Action.START, payload.action());
			assertTrue(payload.form().equals("beam") || payload.form().equals("chain"));
			assertTrue(payload.effect().equals("vortex"));
			assertEquals(9, payload.weight());
			assertTrue(payload.durationTicks() <= FormVisualS2C.MAX_DURATION_TICKS);
			assertTrue(payload.radius() <= FormVisualS2C.MAX_RADIUS);
		}
	}
}
