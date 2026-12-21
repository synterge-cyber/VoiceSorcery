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
	void batchAFormsSupportAllSevenEffectsAndLegalModifiersWithSyntheticPreview() {
		for (String effect : ALL_EFFECTS) {
			for (String form : List.of("flick", "cone", "split", "pierce")) {
				PlanResult result = plan(true, true, form, effect, "radius=3 range=8 weight=4",
						ORIGIN, LOOK, emptyLocator());
				assertTrue(result.success(), form + "/" + effect + ": " + result.message());
				assertFalse(result.emissions().isEmpty());
				FormVisualS2C payload = result.emissions().get(0).payload();
				assertEquals(form, payload.form());
				assertEquals(effect, payload.effect());
				assertEquals(4, payload.weight());
				assertEquals(1.0 + 8.0 * 0.35 + 0.25, payload.visualMagnitude(), 1.0E-9);
			}
		}

		PlanResult flickSplit = plan(true, true, "flick", "ember", "split radius=4",
				ORIGIN, LOOK, emptyLocator());
		assertTrue(flickSplit.success(), flickSplit.message());
		assertEquals(2, flickSplit.emissions().size());
		assertEquals("flick", flickSplit.emissions().get(0).payload().form());
		assertEquals("split", flickSplit.emissions().get(1).payload().form());
		assertEquals(4.0, flickSplit.emissions().get(1).payload().radius(), 1.0E-9);
		assertEquals(VfxDebugRegistry.MAX_SPLIT_PREVIEW_CHILDREN,
				flickSplit.emissions().get(1).payload().count());

		PlanResult flickPierce = plan(true, true, "flick", "ember", "pierce radius=2",
				ORIGIN, LOOK, emptyLocator());
		assertTrue(flickPierce.success(), flickPierce.message());
		assertTrue(flickPierce.emissions().size() >= 2);
		assertTrue(flickPierce.emissions().stream().anyMatch(e -> "pierce".equals(e.payload().form())));

		PlanResult beamPierce = plan(true, true, "beam", "rime", "pierce radius=2",
				ORIGIN, LOOK, emptyLocator());
		assertTrue(beamPierce.success(), beamPierce.message());
		assertTrue(beamPierce.emissions().stream().anyMatch(e -> "pierce".equals(e.payload().form())));

		PlanResult coneChain = plan(true, true, "cone", "rime", "chain radius=2",
				ORIGIN, LOOK, emptyLocator());
		assertTrue(coneChain.success(), coneChain.message());
		assertEquals(4, coneChain.emissions().size(), "cone plus three synthetic chain arcs");

		PlanResult flickChain = plan(true, true, "flick", "ember", "chain radius=2",
				ORIGIN, LOOK, emptyLocator());
		assertTrue(flickChain.success(), flickChain.message());
		assertTrue(flickChain.emissions().stream().anyMatch(e -> "chain".equals(e.payload().form())));

		assertFalse(plan(true, true, "cone", "rime", "split", ORIGIN, LOOK, emptyLocator()).success());
		assertFalse(plan(true, true, "split", "ember", "chain", ORIGIN, LOOK, emptyLocator()).success());
		assertFalse(plan(true, true, "pierce", "ember", "split", ORIGIN, LOOK, emptyLocator()).success());
		assertTrue(VfxDebugRegistry.formIds().containsAll(List.of("flick", "cone", "split", "pierce")));
		assertTrue(VfxDebugRegistry.modifierIds().containsAll(List.of("split", "pierce", "chain")));
	}

	@Test
	void unknownOrMalformedOptionsFormsAndModifiersFailSafely() {
		assertFalse(plan(true, true, "future_form", "ember", "", ORIGIN, LOOK, emptyLocator()).success());
		assertFalse(plan(true, true, "sigil", "ember", "split", ORIGIN, LOOK, emptyLocator()).success());
		assertFalse(plan(true, true, "beam", "ember", "split", ORIGIN, LOOK, emptyLocator()).success());
		assertFalse(plan(true, true, "beam", "ember", "radius=abc", ORIGIN, LOOK, emptyLocator()).success());
		assertFalse(plan(true, true, "beam", "ember", "bogus=1", ORIGIN, LOOK, emptyLocator()).success());
		assertFalse(plan(true, true, "beam", "ember", "chain extra", ORIGIN, LOOK, emptyLocator()).success());
		assertFalse(plan(true, true, "", "ember", "", ORIGIN, LOOK, emptyLocator()).success());
		assertTrue(VfxDebugRegistry.formIds().contains("beam"));
		assertTrue(VfxDebugRegistry.modifierIds().contains("chain"));
	}

	@Test
	void batchBFormsSupportAllSevenEffectsAndLegalCombosWithArbitraryRadius() {
		for (String effect : ALL_EFFECTS) {
			for (String form : List.of("zone", "blink", "detonate")) {
				PlanResult result = plan(true, true, form, effect, "radius=20 range=8 weight=4",
						ORIGIN, LOOK, emptyLocator());
				assertTrue(result.success(), form + "/" + effect + ": " + result.message());
				assertFalse(result.emissions().isEmpty());
				FormVisualS2C payload = result.emissions().get(0).payload();
				assertEquals(form, payload.form());
				assertEquals(effect, payload.effect());
				assertEquals(20.0, payload.radius(), 1.0E-9);
				assertEquals(4, payload.weight());
				assertEquals(1.0 + 20.0 * 0.35 + 0.25, payload.visualMagnitude(), 1.0E-9);
			}
		}

		PlanResult zoneGaleChain = plan(true, true, "zone", "gale", "chain radius=20",
				ORIGIN, LOOK, emptyLocator());
		assertTrue(zoneGaleChain.success(), zoneGaleChain.message());
		assertEquals("zone", zoneGaleChain.emissions().get(0).payload().form());
		assertEquals(20.0, zoneGaleChain.emissions().get(0).payload().radius(), 1.0E-9);
		assertTrue(zoneGaleChain.emissions().stream().anyMatch(e -> "chain".equals(e.payload().form())));
		assertEquals(4, zoneGaleChain.emissions().size(), "zone plus three synthetic chain arcs");

		PlanResult zoneVortex = plan(true, true, "zone", "vortex", "radius=20",
				ORIGIN, LOOK, emptyLocator());
		assertTrue(zoneVortex.success(), zoneVortex.message());
		assertEquals("vortex", zoneVortex.emissions().get(0).payload().effect());
		assertTrue(zoneVortex.emissions().stream().anyMatch(e -> "zone".equals(e.payload().form())));

		PlanResult blinkDetonate = plan(true, true, "blink", "rime", "detonate radius=6 range=18",
				ORIGIN, LOOK, emptyLocator());
		assertTrue(blinkDetonate.success(), blinkDetonate.message());
		assertEquals(2, blinkDetonate.emissions().size());
		assertEquals("blink", blinkDetonate.emissions().get(0).payload().form());
		assertEquals(FormVisualS2C.Action.START, blinkDetonate.emissions().get(0).payload().action());
		assertEquals("detonate", blinkDetonate.emissions().get(1).payload().form());
		assertEquals(6.0, blinkDetonate.emissions().get(1).payload().radius(), 1.0E-9);
		assertEquals("rime", blinkDetonate.emissions().get(1).payload().effect());

		PlanResult beamDetonate = plan(true, true, "beam", "ember", "detonate radius=20",
				ORIGIN, LOOK, emptyLocator());
		assertTrue(beamDetonate.success(), beamDetonate.message());
		assertTrue(beamDetonate.emissions().stream().anyMatch(e -> "detonate".equals(e.payload().form())
				&& e.payload().radius() == 20.0));

		assertFalse(plan(true, true, "cone", "rime", "detonate", ORIGIN, LOOK, emptyLocator()).success());
		assertFalse(plan(true, true, "detonate", "ember", "chain", ORIGIN, LOOK, emptyLocator()).success());
		assertTrue(VfxDebugRegistry.formIds().containsAll(List.of("zone", "blink", "detonate")));
		assertTrue(VfxDebugRegistry.modifierIds().contains("detonate"));
	}

	@Test
	void blinkPreviewUsesGroundedDepartureAndTerrainSafeArrivalResolverWhenLookingAtGround() {
		Vec3 lookDown = new Vec3(0.0, -1.0, 0.0);
		Vec3 feet = new Vec3(ORIGIN.x, 63.0, ORIGIN.z);
		AtomicBoolean called = new AtomicBoolean(false);
		VfxDebugRegistry.BlinkArrivalResolver resolver = (origin, direction, distance) -> {
			called.set(true);
			assertEquals(5.0, distance, 1.0E-9);
			assertEquals(ORIGIN.y, origin.y, 1.0E-9,
					"arrival raycast still originates from the player's eye");
			return new Vec3(origin.x, 63.02, origin.z);
		};
		PlanResult resolved = VfxDebugCommand.plan(true, true, "blink", "ember", "range=5",
				ORIGIN, lookDown, emptyLocator(), resolver, feet);
		assertTrue(resolved.success(), resolved.message());
		assertTrue(called.get());
		FormVisualS2C blink = resolved.emissions().get(0).payload();
		assertEquals("blink", blink.form());
		assertEquals(feet.x, blink.x(), 1.0E-9);
		assertEquals(feet.y, blink.y(), 1.0E-9,
				"departure anchor must sit at the player's feet/ground, not head height");
		assertEquals(feet.z, blink.z(), 1.0E-9);
		assertEquals(63.02, blink.y() + blink.dy(), 1.0E-9,
				"arrival anchor must sit on the resolved ground surface, not 5 blocks underground");
		assertTrue(blink.y() + blink.dy() > 63.0);
		assertEquals(feet, resolved.emissions().get(0).from());

		PlanResult fallback = VfxDebugCommand.plan(true, true, "blink", "ember", "range=5",
				ORIGIN, lookDown, emptyLocator(), (origin, direction, distance) -> null);
		assertTrue(fallback.success(), fallback.message());
		FormVisualS2C raw = fallback.emissions().get(0).payload();
		assertEquals(ORIGIN.y - 5.0, raw.y() + raw.dy(), 1.0E-9,
				"null resolver falls back to the unclipped look endpoint safely");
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
