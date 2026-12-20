package dev.voicesorcery.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.netty.buffer.Unpooled;

import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;

import org.junit.jupiter.api.Test;

class FormVisualPayloadTest {
	private static RegistryFriendlyByteBuf newBuffer() {
		return new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
	}

	@Test
	void roundTripsAllFieldsAtRepresentativeValues() {
		FormVisualS2C payload = new FormVisualS2C(
				42L, FormVisualS2C.Action.START, "sigil", "rime", "deep_chill",
				1.5, 64.0, -3.25, 0.25, -0.5, 0.75, 2.5, 30.0,
				200, 20, 10, 3
		);
		RegistryFriendlyByteBuf buffer = newBuffer();
		FormVisualS2C.STREAM_CODEC.encode(buffer, payload);
		assertEquals(payload, FormVisualS2C.STREAM_CODEC.decode(buffer));
	}

	@Test
	void roundTripsEmptyZeroAndEndValues() {
		FormVisualS2C empty = new FormVisualS2C(
				Long.MAX_VALUE, FormVisualS2C.Action.END, "zone", "ember", "",
				0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0, 0, 0, 0
		);
		RegistryFriendlyByteBuf buffer = newBuffer();
		FormVisualS2C.STREAM_CODEC.encode(buffer, empty);
		assertEquals(empty, FormVisualS2C.STREAM_CODEC.decode(buffer));
	}

	@Test
	void constructorClampsOversizedAndNonFiniteValues() {
		String longForm = "x".repeat(100);
		String longEffect = "e".repeat(100);
		String longMutation = "m".repeat(100);
		FormVisualS2C payload = new FormVisualS2C(
				-9L, null, "  " + longForm + "  ", longEffect, longMutation,
				Double.NaN, Double.POSITIVE_INFINITY, -1.0E30,
				1.0E30, Double.NEGATIVE_INFINITY, 0.0,
				1.0E9, 999.0, Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE
		);
		assertEquals(0L, payload.visualId());
		assertEquals(FormVisualS2C.Action.UNKNOWN, payload.action());
		assertEquals(FormVisualS2C.MAX_FORM_CHARS, payload.form().length());
		assertEquals(FormVisualS2C.MAX_ID_CHARS, payload.effect().length());
		assertEquals(FormVisualS2C.MAX_ID_CHARS, payload.mutation().length());
		assertEquals(0.0, payload.x());
		assertEquals(0.0, payload.y());
		assertEquals(-FormVisualS2C.MAX_COORDINATE, payload.z());
		assertEquals(FormVisualS2C.MAX_VECTOR, payload.dx());
		assertEquals(0.0, payload.dy());
		assertEquals(FormVisualS2C.MAX_RADIUS, payload.radius());
		assertEquals(FormVisualS2C.MAX_HALF_ANGLE_DEGREES, payload.halfAngle());
		assertEquals(FormVisualS2C.MAX_DURATION_TICKS, payload.durationTicks());
		assertEquals(FormVisualS2C.MAX_DELAY_TICKS, payload.delayTicks());
		assertEquals(FormVisualS2C.MAX_INTERVAL_TICKS, payload.intervalTicks());
		assertEquals(FormVisualS2C.MAX_COUNT, payload.count());

		FormVisualS2C negatives = new FormVisualS2C(
				1L, FormVisualS2C.Action.PULSE, "zone", "gale", "gust",
				0.0, 0.0, 0.0, 0.0, 0.0, 0.0, -4.0, -20.0, -1, -2, -3, -4
		);
		assertEquals(0.0, negatives.radius());
		assertEquals(0.0, negatives.halfAngle());
		assertEquals(0, negatives.durationTicks());
		assertEquals(0, negatives.delayTicks());
		assertEquals(0, negatives.intervalTicks());
		assertEquals(0, negatives.count());

		FormVisualS2C nullStrings = new FormVisualS2C(
				1L, FormVisualS2C.Action.START, null, null, null,
				0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 1, 0, 0, 1
		);
		assertEquals("", nullStrings.form());
		assertEquals("", nullStrings.effect());
		assertEquals("", nullStrings.mutation());
	}

	@Test
	void unknownWireActionsAndFormsDecodeSafelyAndStillRoundTrip() {
		FormVisualS2C unknown = new FormVisualS2C(
				7L, FormVisualS2C.Action.UNKNOWN, "future_form", "future_effect", "future_mutation",
				1.0, 2.0, 3.0, 0.0, 0.0, 0.0, 1.0, 0.0, 5, 0, 0, 1
		);
		RegistryFriendlyByteBuf buffer = newBuffer();
		FormVisualS2C.STREAM_CODEC.encode(buffer, unknown);
		assertEquals(unknown, FormVisualS2C.STREAM_CODEC.decode(buffer));

		// Simulate a newer server sending an unrecognized action name on the wire.
		RegistryFriendlyByteBuf raw = newBuffer();
		raw.writeLong(9L);
		raw.writeUtf("TELEPORT", 16);
		raw.writeUtf("zone", 16);
		raw.writeUtf("ember", 32);
		raw.writeUtf("", 32);
		for (int i = 0; i < 8; i++) {
			raw.writeDouble(i == 0 ? 1.0 : 0.0);
		}
		raw.writeVarInt(10);
		raw.writeVarInt(0);
		raw.writeVarInt(5);
		raw.writeVarInt(1);
		FormVisualS2C decoded = FormVisualS2C.STREAM_CODEC.decode(raw);
		assertEquals(FormVisualS2C.Action.UNKNOWN, decoded.action());
		assertEquals("zone", decoded.form());
		assertEquals("ember", decoded.effect());
		assertEquals(10, decoded.durationTicks());
		assertNotEquals(FormVisualS2C.Action.START, FormVisualS2C.Action.fromName("future"));
		assertTrue(FormVisualS2C.Action.fromName("impact") == FormVisualS2C.Action.IMPACT);
	}
}
