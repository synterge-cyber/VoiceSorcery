package dev.voicesorcery.client.render.vfx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import dev.voicesorcery.client.voice.ClientConfig.VfxDetail;
import dev.voicesorcery.network.FormVisualS2C;
import dev.voicesorcery.spell.FormVisualEvents;
import dev.voicesorcery.word.WordRegistry;

import io.netty.buffer.Unpooled;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.core.RegistryAccess;
import net.minecraft.world.phys.Vec3;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Pure-Java tests for the first-person Ward cue, smooth caster follow and recoil aim. */
class WardFirstPersonVfxTest {
	private static final int CASTER_ENTITY_ID = 42;

	@BeforeEach
	void setUp() {
		EffectVfxRegistry.reloadFromClasspath();
		FormVisualEvents.resetVisualIds();
		FormVisualEvents.resetDiagnostics();
	}

	private static FormVisualS2C ward(long id, FormVisualS2C.Action action, double x, double y, double z,
			double dx, double dy, double dz, double extent, int durationTicks, int intervalTicks,
			int count, int weight, double magnitude, int casterEntityId) {
		int duration = action == FormVisualS2C.Action.START ? durationTicks : 0;
		int interval = action == FormVisualS2C.Action.PULSE ? intervalTicks : 0;
		return new FormVisualS2C(id, action, "ward", "rime", "",
				x, y, z, dx, dy, dz, extent, 0.0, 0.0,
				duration, 0, interval, count, weight, magnitude, casterEntityId);
	}

	private static final class TestResolver implements ActiveSpellVfxManager.WardViewResolver {
		private ActiveSpellVfxManager.WardAnchor anchor;
		private boolean selfFirstPerson;
		private int selfEntityId = CASTER_ENTITY_ID;

		TestResolver(ActiveSpellVfxManager.WardAnchor anchor, boolean selfFirstPerson) {
			this.anchor = anchor;
			this.selfFirstPerson = selfFirstPerson;
		}

		@Override
		public ActiveSpellVfxManager.WardAnchor sampleAnchor(int casterEntityId) {
			return casterEntityId == selfEntityId ? anchor : null;
		}

		@Override
		public boolean isSelfFirstPerson(int casterEntityId) {
			return selfFirstPerson && casterEntityId == selfEntityId;
		}
	}

	// ---------- Payload caster identity + codec ----------

	@Test
	void payloadCarriesCasterEntityIdAndRoundTripsThroughCodec() {
		FormVisualS2C legacy = new FormVisualS2C(3L, FormVisualS2C.Action.START, "ward", "rime", "",
				0.0, 64.0, 0.0, 0.0, 0.0, 1.0, 2.0, 0.0, 0.0, 100, 0, 20, 0, 3, 8.0);
		assertEquals(-1, legacy.casterEntityId());
		assertEquals(-1, new FormVisualS2C(4L, FormVisualS2C.Action.START, "ward", "rime", "",
				0.0, 64.0, 0.0, 0.0, 0.0, 1.0, 2.0, 0.0, 0.0, 100, 0, 20, 0, 3, 8.0,
				-99).casterEntityId());

		FormVisualS2C payload = ward(9L, FormVisualS2C.Action.START, 1.0, 64.0, 2.0,
				0.0, 0.0, 1.0, 5.0, 100, 20, 0, 3, 8.0, 77);
		assertEquals(77, payload.casterEntityId());
		RegistryFriendlyByteBuf buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
		FormVisualS2C.STREAM_CODEC.encode(buffer, payload);
		assertEquals(payload, FormVisualS2C.STREAM_CODEC.decode(buffer));

		FormVisualS2C built = FormVisualEvents.wardStart(11L, WordRegistry.RIME, null,
				new Vec3(1.0, 64.0, 2.0), new Vec3(0.0, 0.0, 1.0), 5.0, 100, 3, 8.0, 88);
		assertEquals(88, built.casterEntityId());
		assertEquals(-1, FormVisualEvents.wardStart(12L, WordRegistry.RIME, null,
				new Vec3(1.0, 64.0, 2.0), new Vec3(0.0, 0.0, 1.0), 5.0, 100, 3, 8.0)
				.casterEntityId());
	}

	// ---------- Per-frame caster follow + recoil aim ----------

	@Test
	void wardFollowsSampledCasterAnchorEveryFrameAndKeepsRecoilAimWindow() {
		ActiveSpellVfxManager manager = new ActiveSpellVfxManager();
		assertTrue(manager.accept(ward(7L, FormVisualS2C.Action.START, 0.0, 64.0, 0.0,
				0.0, 0.0, 1.0, 6.0, 100, 20, 0, 3, 8.0, CASTER_ENTITY_ID),
				1L, VfxDetail.FULL));

		TestResolver resolver = new TestResolver(
				new ActiveSpellVfxManager.WardAnchor(1.0, 64.0, 0.5, 0.0, 0.0, 1.0), false);
		SpellRenderState.Item ward = wardItem(manager.extract(2L, 0.5f, VfxDetail.FULL,
				0.0, 64.0, 0.0, 2L, resolver));
		assertEquals(1.0, ward.x(), 1.0E-9);
		assertEquals(64.0, ward.y(), 1.0E-9);
		assertEquals(0.5, ward.z(), 1.0E-9);
		assertEquals(0.0, ward.dx(), 1.0E-9);
		assertEquals(1.0, ward.dz(), 1.0E-9);

		// Next frame: interpolated anchor position/look updates immediately.
		resolver.anchor = new ActiveSpellVfxManager.WardAnchor(1.5, 64.0, 1.0, 1.0, 0.0, 0.0);
		ward = wardItem(manager.extract(3L, 0.25f, VfxDetail.FULL, 0.0, 64.0, 0.0, 3L, resolver));
		assertEquals(1.5, ward.x(), 1.0E-9);
		assertEquals(1.0, ward.z(), 1.0E-9);
		assertEquals(1.0, ward.dx(), 1.0E-9);
		assertEquals(0.0, ward.dz(), 1.0E-9);

		// IMPACT aims toward the attacker (server direction) for the recoil window.
		assertTrue(manager.accept(ward(7L, FormVisualS2C.Action.IMPACT, 1.5, 64.0, 1.0,
				0.0, 0.0, 1.99, 6.0, 0, 0, 0, 3, 8.0, CASTER_ENTITY_ID),
				25L, VfxDetail.FULL));
		ward = wardItem(manager.extract(26L, 0.5f, VfxDetail.FULL, 0.0, 64.0, 0.0, 26L, resolver));
		assertEquals(0.0, ward.dx(), 1.0E-9);
		assertEquals(1.0, ward.dz(), 1.0E-6);
		assertEquals(1.5, ward.x(), 1.0E-9);

		// After the recoil window the shield returns to the caster's live look direction.
		ward = wardItem(manager.extract(36L, 0.5f, VfxDetail.FULL, 0.0, 64.0, 0.0, 36L, resolver));
		assertEquals(1.0, ward.dx(), 1.0E-9);
		assertEquals(0.0, ward.dz(), 1.0E-9);
	}

	// ---------- First-person self classification + cue math ----------

	@Test
	void selfFirstPersonFlagOnlyMarksLocalFirstPersonCasterAndSuppressesWorldRipple() {
		ActiveSpellVfxManager manager = new ActiveSpellVfxManager();
		assertTrue(manager.accept(ward(8L, FormVisualS2C.Action.START, 0.0, 64.0, 0.0,
				0.0, 0.0, 1.0, 6.0, 100, 20, 0, 3, 8.0, CASTER_ENTITY_ID),
				1L, VfxDetail.FULL));
		TestResolver self = new TestResolver(
				new ActiveSpellVfxManager.WardAnchor(0.0, 64.0, 0.0, 0.0, 0.0, 1.0), true);
		SpellRenderState.Snapshot selfSnapshot = manager.extract(2L, 0.5f, VfxDetail.FULL,
				0.0, 64.0, 0.0, 2L, self);
		assertTrue(selfSnapshot.isSelfFirstPersonWard(8L));
		assertTrue(selfSnapshot.hasSelfFirstPersonWard());

		// Another player's Ward (different caster id) and third-person self are not flagged.
		FormVisualS2C other = ward(9L, FormVisualS2C.Action.START, 2.0, 64.0, 0.0,
				0.0, 0.0, 1.0, 6.0, 100, 20, 0, 3, 8.0, 999);
		assertTrue(manager.accept(other, 1L, VfxDetail.FULL));
		SpellRenderState.Snapshot mixed = manager.extract(2L, 0.5f, VfxDetail.FULL,
				0.0, 64.0, 0.0, 2L, self);
		assertTrue(mixed.isSelfFirstPersonWard(8L));
		assertFalse(mixed.isSelfFirstPersonWard(9L));

		TestResolver thirdPerson = new TestResolver(
				new ActiveSpellVfxManager.WardAnchor(0.0, 64.0, 0.0, 0.0, 0.0, 1.0), false);
		SpellRenderState.Snapshot third = manager.extract(2L, 0.5f, VfxDetail.FULL,
				0.0, 64.0, 0.0, 2L, thirdPerson);
		assertFalse(third.hasSelfFirstPersonWard());

		// IMPACT marks its ripple one-shot with the same visualId so the renderer skips it.
		assertTrue(manager.accept(ward(8L, FormVisualS2C.Action.PULSE, 0.0, 64.0, 0.0,
				0.0, 0.0, 1.0, 6.0, 0, 20, 0, 3, 8.0, CASTER_ENTITY_ID),
				20L, VfxDetail.FULL));
		SpellRenderState.Snapshot impact = manager.extract(21L, 0.5f, VfxDetail.FULL,
				0.0, 64.0, 0.0, 21L, self);
		assertTrue(impact.items().stream().anyMatch(i -> i.kind() == SpellRenderState.Kind.IMPACT
				&& i.form().equals("ward") && impact.isSelfFirstPersonWard(i.visualId())));
	}

	@Test
	void firstPersonCueStaysLowOutsideCrosshairAndHonorsDetailTiers() {
		assertEquals(0.0f, WardFirstPersonCue.baseAlpha(VfxDetail.OFF, 1.0f), 1.0E-6f);
		assertTrue(WardFirstPersonCue.baseAlpha(VfxDetail.FULL, 1.0f)
				> WardFirstPersonCue.baseAlpha(VfxDetail.REDUCED, 1.0f));
		assertEquals(0.0f, WardFirstPersonCue.flashStrength(0.1f, VfxDetail.REDUCED), 1.0E-6f);
		assertEquals(0.0f, WardFirstPersonCue.flashStrength(-1.0f, VfxDetail.FULL), 1.0E-6f);
		assertTrue(WardFirstPersonCue.flashStrength(0.0f, VfxDetail.FULL)
				> WardFirstPersonCue.flashStrength(0.25f, VfxDetail.FULL));
		assertEquals(0.0f, WardFirstPersonCue.flashStrength(
				WardFirstPersonCue.FLASH_DURATION_SECONDS, VfxDetail.FULL), 1.0E-6f);
		assertTrue(WardFirstPersonCue.halfThickness(VfxDetail.FULL, 1.0f)
				> WardFirstPersonCue.halfThickness(VfxDetail.FULL, 0.0f));
		assertEquals(1.0f, WardFirstPersonCue.endFade(0.0, 0.78f), 1.0E-6f);
		assertEquals(0.0f, WardFirstPersonCue.endFade(0.78f, 0.78f), 1.0E-6f);

		double[] identity = WardFirstPersonCue.identityBasis();
		float maxThickness = WardFirstPersonCue.BASE_HALF_THICKNESS_RADIANS
				+ WardFirstPersonCue.FLASH_HALF_THICKNESS_RADIANS;
		for (double yaw = -WardFirstPersonCue.HALF_SPAN_RADIANS;
				yaw <= WardFirstPersonCue.HALF_SPAN_RADIANS + 1.0E-6;
				yaw += WardFirstPersonCue.HALF_SPAN_RADIANS / 4.0) {
			for (double elevOffset : new double[]{ -maxThickness, 0.0, maxThickness }) {
				double[] point = WardFirstPersonCue.cuePoint(identity, yaw,
						WardFirstPersonCue.CENTER_ELEVATION_RADIANS + elevOffset,
						WardFirstPersonCue.CUE_RADIUS);
				double length = Math.sqrt(point[0] * point[0] + point[1] * point[1]
						+ point[2] * point[2]);
				assertEquals(WardFirstPersonCue.CUE_RADIUS, length, 1.0E-5);
				assertTrue(point[1] / WardFirstPersonCue.CUE_RADIUS < -0.45,
						"cue vertex stays well below the view centre/crosshair: " + point[1]);
			}
		}

		// Rotated camera basis keeps the same local elevation/azimuth geometry.
		Quaternionf rotation = new Quaternionf().rotationY(0.7f).rotateX(-0.35f);
		Vector3f forward = new Vector3f(0.0f, 0.0f, -1.0f).rotate(rotation);
		Vector3f right = new Vector3f(1.0f, 0.0f, 0.0f).rotate(rotation);
		Vector3f up = new Vector3f(0.0f, 1.0f, 0.0f).rotate(rotation);
		double[] basis = {
				forward.x, forward.y, forward.z,
				right.x, right.y, right.z,
				up.x, up.y, up.z
		};
		double yaw = 0.3;
		double elevation = WardFirstPersonCue.CENTER_ELEVATION_RADIANS;
		double[] point = WardFirstPersonCue.cuePoint(basis, yaw, elevation,
				WardFirstPersonCue.CUE_RADIUS);
		double dotForward = (point[0] * basis[0] + point[1] * basis[1] + point[2] * basis[2])
				/ WardFirstPersonCue.CUE_RADIUS;
		double dotRight = (point[0] * basis[3] + point[1] * basis[4] + point[2] * basis[5])
				/ WardFirstPersonCue.CUE_RADIUS;
		double dotUp = (point[0] * basis[6] + point[1] * basis[7] + point[2] * basis[8])
				/ WardFirstPersonCue.CUE_RADIUS;
		assertEquals(Math.cos(elevation) * Math.cos(yaw), dotForward, 1.0E-5);
		assertEquals(Math.cos(elevation) * Math.sin(yaw), dotRight, 1.0E-5);
		assertEquals(Math.sin(elevation), dotUp, 1.0E-5);
	}

	// ---------- Self first-person particle redirect ----------

	@Test
	void selfFirstPersonWardParticlesStayLowAndSkipFrontPlaneBursts() {
		ActiveSpellVfxManager selfManager = new ActiveSpellVfxManager();
		assertTrue(selfManager.accept(ward(15L, FormVisualS2C.Action.START, 0.0, 64.0, 0.0,
				0.0, 0.0, 1.0, 12.0, 100, 20, 0, 3, 8.0, CASTER_ENTITY_ID),
				1L, VfxDetail.FULL));
		TestResolver self = new TestResolver(
				new ActiveSpellVfxManager.WardAnchor(0.0, 64.0, 0.0, 0.0, 0.0, 1.0), true);
		List<ActiveSpellVfxManager.ParticleSpawn> particles = selfManager.tick(
				2L, VfxDetail.FULL, 0.0, 64.0, 0.0, self);
		assertFalse(particles.isEmpty());
		assertTrue(particles.size() <= 2, "self first-person ward caps ambient motes");
		for (ActiveSpellVfxManager.ParticleSpawn spawn : particles) {
			assertTrue(Math.hypot(spawn.x(), spawn.z()) <= 1.0,
					"self first-person motes stay close to the body, not out on the shield plane");
			assertTrue(spawn.y() >= 64.15 && spawn.y() <= 64.65,
					"self first-person motes stay low near the feet/lower view edge");
		}

		assertTrue(selfManager.accept(ward(15L, FormVisualS2C.Action.IMPACT, 0.0, 64.0, 0.0,
				0.0, 0.0, 1.0, 12.0, 0, 0, 0, 3, 8.0, CASTER_ENTITY_ID),
				20L, VfxDetail.FULL));
		List<ActiveSpellVfxManager.ParticleSpawn> afterImpact = selfManager.tick(
				21L, VfxDetail.FULL, 0.0, 64.0, 0.0, self);
		assertTrue(afterImpact.size() <= 2,
				"world-space impact burst suppressed for self first-person ward");
		for (ActiveSpellVfxManager.ParticleSpawn spawn : afterImpact) {
			assertTrue(Math.hypot(spawn.x(), spawn.z()) <= 1.0);
		}

		// Other viewers/third-person still receive the full-extent shield-plane cloud.
		ActiveSpellVfxManager otherManager = new ActiveSpellVfxManager();
		assertTrue(otherManager.accept(ward(16L, FormVisualS2C.Action.START, 0.0, 64.0, 0.0,
				0.0, 0.0, 1.0, 12.0, 100, 20, 0, 3, 8.0, CASTER_ENTITY_ID),
				1L, VfxDetail.FULL));
		TestResolver otherViewer = new TestResolver(
				new ActiveSpellVfxManager.WardAnchor(0.0, 64.0, 0.0, 0.0, 0.0, 1.0), false);
		double maxRadial = 0.0;
		for (long tick = 2L; tick <= 12L; tick++) {
			for (ActiveSpellVfxManager.ParticleSpawn spawn : otherManager.tick(
					tick, VfxDetail.FULL, 0.0, 64.0, 0.0, otherViewer)) {
				maxRadial = Math.max(maxRadial, Math.hypot(spawn.x(), spawn.z()));
			}
		}
		assertTrue(maxRadial > 3.0, "other viewers keep full-extent ward particles: " + maxRadial);
	}

	private static SpellRenderState.Item wardItem(SpellRenderState.Snapshot snapshot) {
		SpellRenderState.Item item = snapshot.items().stream()
				.filter(i -> i.kind() == SpellRenderState.Kind.WARD).findFirst().orElse(null);
		assertNotNull(item);
		return item;
	}
}
