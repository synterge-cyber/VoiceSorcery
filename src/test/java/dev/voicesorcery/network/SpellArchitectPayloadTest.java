package dev.voicesorcery.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import dev.voicesorcery.network.SpellArchitectResultS2C.CandidateView;
import dev.voicesorcery.network.SpellArchitectResultS2C.Status;

import io.netty.buffer.Unpooled;

import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;

class SpellArchitectPayloadTest {
	private static RegistryFriendlyByteBuf newBuffer() {
		return new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
	}

	@Test
	void generateAndCancelRoundTripAndBoundPrompt() {
		SpellArchitectGenerateC2S generate = new SpellArchitectGenerateC2S(17, "A slow frost trap");
		RegistryFriendlyByteBuf buffer = newBuffer();
		SpellArchitectGenerateC2S.STREAM_CODEC.encode(buffer, generate);
		assertEquals(generate, SpellArchitectGenerateC2S.STREAM_CODEC.decode(buffer));
		assertEquals("", new SpellArchitectGenerateC2S(1, null).prompt());
		String longPrompt = "p".repeat(SpellArchitectGenerateC2S.MAX_PROMPT_CHARS + 50);
		SpellArchitectGenerateC2S bounded = new SpellArchitectGenerateC2S(2, longPrompt);
		assertEquals(SpellArchitectGenerateC2S.MAX_PROMPT_CHARS, bounded.prompt().length());

		SpellArchitectCancelC2S cancel = new SpellArchitectCancelC2S(17);
		RegistryFriendlyByteBuf cancelBuffer = newBuffer();
		SpellArchitectCancelC2S.STREAM_CODEC.encode(cancelBuffer, cancel);
		assertEquals(cancel, SpellArchitectCancelC2S.STREAM_CODEC.decode(cancelBuffer));

		SpellArchitectStatusC2S statusRequest = SpellArchitectStatusC2S.INSTANCE;
		RegistryFriendlyByteBuf statusRequestBuffer = newBuffer();
		SpellArchitectStatusC2S.STREAM_CODEC.encode(statusRequestBuffer, statusRequest);
		assertEquals(statusRequest, SpellArchitectStatusC2S.STREAM_CODEC.decode(statusRequestBuffer));
	}

	@Test
	void statusResponseRoundTripsAndBoundsDetailKey() {
		SpellArchitectStatusS2C status = new SpellArchitectStatusS2C(true, false, true,
				"d".repeat(SpellArchitectStatusS2C.MAX_DETAIL + 30));
		assertEquals(SpellArchitectStatusS2C.MAX_DETAIL, status.detailKey().length());
		RegistryFriendlyByteBuf buffer = newBuffer();
		SpellArchitectStatusS2C.STREAM_CODEC.encode(buffer, status);
		assertEquals(status, SpellArchitectStatusS2C.STREAM_CODEC.decode(buffer));
		SpellArchitectStatusS2C empty = new SpellArchitectStatusS2C(false, false, false, null);
		assertEquals("", empty.detailKey());
	}

	@Test
	void resultRoundTripsCandidatesTypedKnobsAndNotes() {
		LinkedHashMap<String, Object> knobs = new LinkedHashMap<>();
		knobs.put("effect", "voicesorcery:rime");
		knobs.put("radius", 2.5);
		knobs.put("targets", 2);
		knobs.put("seek", true);
		knobs.put("empty", "");
		CandidateView candidate = new CandidateView("flick", knobs, "Frost Dart",
				List.of("Interprets slow as Rime."), List.of("No permanent freezing."));
		SpellArchitectResultS2C result = new SpellArchitectResultS2C(42, Status.SUCCESS, "voicesorcery.spellcraft.result.success",
				List.of(candidate), "voicesorcery.spellcraft.detail.ready");
		RegistryFriendlyByteBuf buffer = newBuffer();
		SpellArchitectResultS2C.STREAM_CODEC.encode(buffer, result);
		SpellArchitectResultS2C decoded = SpellArchitectResultS2C.STREAM_CODEC.decode(buffer);
		assertEquals(result, decoded);
		assertEquals(knobs, decoded.candidates().get(0).knobs());
		assertEquals(candidate.selection(), decoded.candidates().get(0).selection());
	}

	@Test
	void resultBoundsEmptyAndMaxListsStringsAndUnknownSafeValues() {
		CandidateView empty = new CandidateView(null, null, null, null, null);
		assertEquals("", empty.recipeId());
		assertEquals("", empty.name());
		assertTrue(empty.knobs().isEmpty());
		assertTrue(empty.assumptions().isEmpty());
		assertTrue(empty.unsupportedRequests().isEmpty());

		LinkedHashMap<String, Object> manyKnobs = new LinkedHashMap<>();
		manyKnobs.put("huge", "x".repeat(CandidateView.MAX_STRING_VALUE + 100));
		for (int i = 0; i < CandidateView.MAX_KNOBS + 5; i++) {
			manyKnobs.put("knob_" + i, i);
		}
		List<String> manyNotes = new ArrayList<>();
		for (int i = 0; i < CandidateView.MAX_NOTES + 5; i++) {
			manyNotes.add(i == 0 ? "n".repeat(CandidateView.MAX_NOTE_CHARS + 50) : "note " + i);
		}
		CandidateView bounded = new CandidateView("r".repeat(100), manyKnobs, "n".repeat(100), manyNotes,
				List.of("u".repeat(1000)));
		assertEquals(CandidateView.MAX_RECIPE_ID, bounded.recipeId().length());
		assertEquals(CandidateView.MAX_NAME, bounded.name().length());
		assertEquals(CandidateView.MAX_KNOBS, bounded.knobs().size());
		assertEquals(CandidateView.MAX_NOTES, bounded.assumptions().size());
		assertEquals(CandidateView.MAX_NOTE_CHARS, bounded.assumptions().get(0).length());
		assertEquals(CandidateView.MAX_NOTE_CHARS, bounded.unsupportedRequests().get(0).length());
		assertEquals(CandidateView.MAX_STRING_VALUE, bounded.knobs().get("huge").toString().length());

		List<CandidateView> candidates = new ArrayList<>();
		for (int i = 0; i < SpellArchitectResultS2C.MAX_CANDIDATES + 3; i++) {
			candidates.add(bounded);
		}
		SpellArchitectResultS2C result = new SpellArchitectResultS2C(7, Status.SUCCESS,
				"m".repeat(500), candidates, "d".repeat(500));
		assertEquals(SpellArchitectResultS2C.MAX_CANDIDATES, result.candidates().size());
		assertEquals(SpellArchitectResultS2C.MAX_MESSAGE_KEY, result.messageKey().length());
		assertEquals(SpellArchitectResultS2C.MAX_DETAIL_KEY, result.detailKey().length());
		RegistryFriendlyByteBuf buffer = newBuffer();
		SpellArchitectResultS2C.STREAM_CODEC.encode(buffer, result);
		assertEquals(result, SpellArchitectResultS2C.STREAM_CODEC.decode(buffer));

		for (Status status : Status.values()) {
			assertEquals(status, Status.fromOrdinal(status.ordinal()));
			assertTrue(status.messageKey().startsWith("voicesorcery.spellcraft.result."));
		}
		assertEquals(Status.FAILED, Status.fromOrdinal(999));
		assertEquals(Status.FAILED, Status.fromOrdinal(-1));
		assertEquals(Status.FAILED, new SpellArchitectResultS2C(1, null, null, null, null).status());
	}
}
