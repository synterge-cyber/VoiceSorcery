package dev.voicesorcery.spell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.balance.BalanceDefaults;
import dev.voicesorcery.balance.SpellPower;
import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.spell.effects.QuakeEffect;
import dev.voicesorcery.spell.geometry.FaultLineGeometry;
import dev.voicesorcery.spell.geometry.QuakePulse;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

final class QuakePulseTest {
	private static final double EPSILON = 1.0E-9;

	@Test
	void sphereRadiusUsesQuakeBaseSizeDetonateAndGlobalCap() {
		ServerConfig config = new ServerConfig();
		Blueprint quake = Blueprint.forged(WordRegistry.FLICK, WordRegistry.QUAKE);
		assertEquals(2.0, EffectApplier.areaRadius(quake, config), EPSILON);
		assertEquals(4.0, EffectApplier.areaRadius(quake.withSizeLevel(1), config), EPSILON);
		assertEquals(5.0, EffectApplier.areaRadius(quake.withSizeLevel(2), config), EPSILON);
		Blueprint detonate = Blueprint.forged(WordRegistry.BEAM, WordRegistry.QUAKE,
				List.of(WordRegistry.DETONATE), 0, 0);
		assertEquals(3.0, EffectApplier.areaRadius(detonate, config), EPSILON, "Quake base 2 + Detonate 1");
		assertEquals(6.0, EffectApplier.areaRadius(detonate.withSizeLevel(2), config), EPSILON);

		config.spells.maxAreaRadius = 4.0;
		assertEquals(4.0, EffectApplier.areaRadius(quake.withSizeLevel(2), config), EPSILON,
				"combined radius clamps to maxAreaRadius");
		assertEquals(4.0, EffectApplier.areaRadius(detonate.withSizeLevel(2), config), EPSILON);

		ServerConfig defaults = new ServerConfig();
		Blueprint flickEmber = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER);
		assertEquals(0.0, EffectApplier.areaRadius(flickEmber, defaults), EPSILON);
		assertEquals(2.0, EffectApplier.areaRadius(flickEmber.withSizeLevel(1), defaults), EPSILON);
		assertEquals(3.0, EffectApplier.areaRadius(flickEmber.withSizeLevel(2), defaults), EPSILON);
		assertEquals(4.0, EffectApplier.areaRadius(flickEmber.withSizeLevel(2)
				.withMutation(MutationRegistry.FLARE), defaults), EPSILON);
		Blueprint emberFlare = Blueprint.forged(WordRegistry.CONE, WordRegistry.EMBER,
				List.of(), 0, 0).withMutation(MutationRegistry.FLARE);
		assertEquals(1.0, EffectApplier.areaRadius(emberFlare, defaults), EPSILON);
		Blueprint emberFlareDetonate = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER,
				List.of(WordRegistry.DETONATE), 0, 2).withMutation(MutationRegistry.FLARE);
		assertEquals(5.0, EffectApplier.areaRadius(emberFlareDetonate, defaults), EPSILON,
				"size 3 + Flare 1 + Detonate 1");
	}

	@Test
	void pulseShapeDefaultsToSphereAndFaultLineSwitchesToDirectedCorridor() {
		ServerConfig config = new ServerConfig();
		Blueprint sphere = Blueprint.forged(WordRegistry.BEAM, WordRegistry.QUAKE);
		QuakePulse.Pulse spherePulse = QuakePulse.forBlueprint(sphere, config, new Vec3(0, 0, 0), new Vec3(0, 0, 1));
		assertEquals(QuakePulse.Shape.SPHERE, spherePulse.shape());
		assertEquals(2.0, spherePulse.radius(), EPSILON);
		assertTrue(spherePulse.contains(new Vec3(0, 0, 1.5), 0.6));
		assertFalse(spherePulse.contains(new Vec3(0, 0, 3.0), 0.0));
		assertTrue(spherePulse.contains(new AABB(-0.5, -0.5, 1.0, 0.5, 1.5, 2.0)));

		Blueprint fault = Blueprint.forged(WordRegistry.BEAM, WordRegistry.QUAKE,
				List.of(), 0, 1).withMutation(MutationRegistry.FAULT_LINE);
		QuakePulse.Pulse line = QuakePulse.forBlueprint(fault, config, new Vec3(0, 0, 0), new Vec3(0, 0, 1));
		assertEquals(QuakePulse.Shape.FAULT_LINE, line.shape());
		assertEquals(6.0, line.length(), EPSILON);
		assertEquals(0.75, line.halfWidth(), EPSILON, "configured width 1.5 is full width");
		assertTrue(line.contains(new Vec3(0.0, 0.0, 3.0), 0.6));
		assertTrue(line.contains(new Vec3(0.7, 0.0, 3.0), 0.2));
		assertFalse(line.contains(new Vec3(1.0, 0.0, 3.0), 0.0));
		assertFalse(line.contains(new Vec3(0.0, 0.0, 7.0), 0.0), "beyond corridor length");
		assertFalse(line.contains(new Vec3(0.0, 0.0, -1.0), 0.0), "behind corridor start");
		assertTrue(line.contains(new AABB(-0.4, 0.0, 2.0, 0.4, 1.8, 3.0)));
		assertFalse(line.contains(new AABB(1.2, 0.0, 2.0, 2.0, 1.8, 3.0)));

		Blueprint faultDetonate = Blueprint.forged(WordRegistry.FLICK, WordRegistry.QUAKE,
				List.of(WordRegistry.DETONATE), 0, 0).withMutation(MutationRegistry.FAULT_LINE);
		QuakePulse.Pulse widened = QuakePulse.forBlueprint(faultDetonate, config, Vec3.ZERO, new Vec3(0, 0, 1));
		assertEquals(1.75, widened.halfWidth(), EPSILON, "Detonate radius bonus widens the corridor");
	}

	@Test
	void faultLineGeometryUsesCapsuleDistanceAndBoxBounds() {
		Vec3 start = Vec3.ZERO;
		Vec3 end = new Vec3(0, 0, 5);
		assertEquals(1.0, FaultLineGeometry.pointToSegmentDistanceSquared(
				new Vec3(1, 0, 2), start, end), EPSILON);
		assertEquals(8.0, FaultLineGeometry.pointToSegmentDistanceSquared(
				new Vec3(2, 0, 7), start, end), EPSILON);
		assertTrue(FaultLineGeometry.intersectsSegment(start, end, 1.0,
				new AABB(0.8, -0.5, 2.0, 1.2, 0.5, 3.0)));
		assertFalse(FaultLineGeometry.intersectsSegment(start, end, 1.0,
				new AABB(1.2, -0.5, 2.0, 1.6, 0.5, 3.0)));
		FaultLineGeometry.Corridor corridor = FaultLineGeometry.corridor(Vec3.ZERO, new Vec3(0, 0, 1), 6.0, 1.5);
		assertEquals(0.75, corridor.halfWidth(), EPSILON);
		assertTrue(corridor.queryBox(2.0).contains(new Vec3(0, 0, 3)));
	}

	@Test
	void pendingPulseValidationCapsAndLifecycleHooks() {
		assertTrue(PendingPulseService.canSchedule(1, 0.6, 0, 1));
		assertTrue(PendingPulseService.canSchedule(100, 1.0, 0, 128));
		assertFalse(PendingPulseService.canSchedule(0, 0.6, 0, 1));
		assertFalse(PendingPulseService.canSchedule(101, 0.6, 0, 1));
		assertFalse(PendingPulseService.canSchedule(20, Double.NaN, 0, 1));
		assertFalse(PendingPulseService.canSchedule(20, -0.1, 0, 1));
		assertFalse(PendingPulseService.canSchedule(20, 0.6, 0, 0));
		assertFalse(PendingPulseService.canSchedule(20, 0.6, 1, 1));

		PendingPulseService service = new PendingPulseService();
		QuakePulse.Pulse pulse = QuakePulse.forBlueprint(
				Blueprint.forged(WordRegistry.FLICK, WordRegistry.QUAKE),
				new ServerConfig(), Vec3.ZERO, new Vec3(0, 0, 1));
		UUID ownerA = new UUID(0L, 1L);
		UUID ownerB = new UUID(0L, 2L);
		ResourceKey<Level> overworld = ResourceKey.create(Registries.DIMENSION,
				Identifier.fromNamespaceAndPath("minecraft", "overworld"));
		assertTrue(service.trackOrphanForTest(ownerA, overworld, 20, 220, pulse, 0.6));
		assertTrue(service.trackOrphanForTest(ownerA, overworld, 40, 240, pulse, 0.6));
		assertTrue(service.trackOrphanForTest(ownerB, overworld, 20, 220, pulse, 0.6));
		assertEquals(3, service.pendingCount());
		assertEquals(2, service.pendingCount(ownerA));
		service.cancelOwnedBy(ownerA);
		assertEquals(1, service.pendingCount());
		assertEquals(0, service.pendingCount(ownerA));
		assertEquals(1, service.pendingCount(ownerB));
		service.clear();
		assertEquals(0, service.pendingCount());
	}

	@Test
	void aftershockPotencyScalesTheDelayedPulsePower() {
		BalanceDefaults balance = new ServerConfig().toBalanceDefaults();
		Blueprint quake = Blueprint.forged(WordRegistry.FLICK, WordRegistry.QUAKE)
				.withMutation(MutationRegistry.AFTERSHOCK);
		SpellPower base = SpellPower.of(quake, WandTier.ADEPT, balance);
		SpellPower aftershock = base.scale(0.6);
		assertEquals(base.damage() * 0.6, aftershock.damage(), EPSILON);
		assertEquals(base.control() * 0.6, aftershock.control(), EPSILON);
		QuakeEffect.Scaled scaled = QuakeEffect.scaled(
				new ServerConfig().spells, aftershock, new SpellTargeting.Scaling(1.0, 1.0));
		assertEquals(1.65, base.control(), EPSILON, "Aftershock adds 1 focus point before potency");
		assertEquals(6.0 * 0.6, scaled.damage(), EPSILON);
		assertEquals(30, scaled.staggerTicks(), "round(30 * 1.65 * 0.6) = 30");
	}
}
