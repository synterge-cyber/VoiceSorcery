package dev.voicesorcery.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;

import dev.voicesorcery.client.input.CastInputController;
import dev.voicesorcery.client.input.CastInputMode;
import dev.voicesorcery.client.render.CastHudState;
import dev.voicesorcery.network.CastSyncS2C;
import dev.voicesorcery.spell.CastMode;
import dev.voicesorcery.spell.CastState;

import net.minecraft.network.chat.Component;

import org.junit.jupiter.api.Test;

class CastHudStateTest {
	private final UUID pageA = new UUID(1L, 1L);
	private final UUID pageB = new UUID(2L, 2L);
	private final UUID session = new UUID(3L, 3L);

	private CastHudState.Sample sample(long tick, CastInputMode input, CastMode cast, UUID selected,
			CastSyncS2C snapshot) {
		int total = snapshot != null && (snapshot.state() == CastState.CHANNELING || snapshot.state() == CastState.DELAYED)
				? 20 : 0;
		return new CastHudState.Sample(tick, input, cast, selected, "Page", false, 0L, snapshot, total,
				total == 0 ? 0.0 : Math.min(1.0, tick / 20.0), total == 0 ? 0.0 : Math.max(0, total - tick),
				50, 100, 0, null, CastInputController.FeedbackTone.INFO);
	}

	@Test
	void idleIsEmptyAndToastOnlyAppearsOnChange() {
		CastHudState state = new CastHudState();
		CastHudState.View first = state.update(sample(0L, CastInputMode.KEYBOARD, CastMode.NORMAL, pageA, null));
		assertTrue(first.isIdle());
		assertNull(first.toast());

		CastHudState.View changed = state.update(sample(1L, CastInputMode.VOICE, CastMode.NORMAL, pageA, null));
		assertEquals(CastHudState.ToastKind.INPUT_MODE, changed.toast().kind());
		assertTrue(changed.toast().alpha(2L) > 0.9);
		CastHudState.View expired = state.update(sample(45L, CastInputMode.VOICE, CastMode.NORMAL, pageA, null));
		assertNull(expired.toast());
	}

	@Test
	void pageChangeAndShoutToggleToast() {
		CastHudState state = new CastHudState();
		state.update(sample(0L, CastInputMode.KEYBOARD, CastMode.NORMAL, pageA, null));
		CastHudState.View page = state.update(sample(1L, CastInputMode.KEYBOARD, CastMode.NORMAL, pageB, null));
		assertEquals(CastHudState.ToastKind.PAGE, page.toast().kind());
		CastHudState.View shout = state.update(sample(2L, CastInputMode.KEYBOARD, CastMode.SHOUT, pageB, null));
		assertEquals(CastHudState.ToastKind.SHOUT_ON, shout.toast().kind());
		CastHudState.View normal = state.update(sample(3L, CastInputMode.KEYBOARD, CastMode.NORMAL, pageB, null));
		assertEquals(CastHudState.ToastKind.SHOUT_OFF, normal.toast().kind());
	}

	@Test
	void castBarFollowsChannelAndClearsOnComplete() {
		CastHudState state = new CastHudState();
		CastSyncS2C channel = new CastSyncS2C(session, pageA, CastState.CHANNELING, 0L, 20L, 20, 0, "",
				CastMode.NORMAL, 15, 10, false, "");
		CastHudState.View view = state.update(sample(5L, CastInputMode.KEYBOARD, CastMode.NORMAL, pageA, channel));
		assertTrue(view.castBar() != null);
		assertEquals(CastState.CHANNELING, view.castBar().state());
		assertTrue(view.showAether());
		assertTrue(view.cooldownBar() == null);

		CastSyncS2C cancelled = new CastSyncS2C(session, pageA, CastState.CANCELLED, 0L, 20L, 20, 0, "",
				CastMode.NORMAL, 15, 10, false, "");
		CastHudState.View cleared = state.update(sample(6L, CastInputMode.KEYBOARD, CastMode.NORMAL, pageA, cancelled));
		assertNull(cleared.castBar());
		assertNull(cleared.cooldownBar());
	}

	@Test
	void cooldownStartsOnlyAfterCompletionAndTracksCastPageWhenSelectedChanges() {
		CastHudState state = new CastHudState();
		state.update(sample(0L, CastInputMode.KEYBOARD, CastMode.NORMAL, pageA, null));
		CastSyncS2C completed = new CastSyncS2C(session, pageA, CastState.COMPLETED, 0L, 20L, 20, 0, "",
				CastMode.NORMAL, 15, 10, false, "");
		CastHudState.View view = state.update(sample(1L, CastInputMode.KEYBOARD, CastMode.NORMAL, pageA, completed));
		assertNotNull(view.cooldownBar());
		assertEquals(pageA, view.cooldownBar().pageId());
		assertEquals(10, view.cooldownBar().remainingTicks());

		CastHudState.View switched = state.update(sample(4L, CastInputMode.KEYBOARD, CastMode.NORMAL, pageB, completed));
		assertNotNull(switched.cooldownBar());
		assertEquals(pageA, switched.cooldownBar().pageId());
		assertEquals(7, switched.cooldownBar().remainingTicks());

		CastHudState.View gone = state.update(sample(12L, CastInputMode.KEYBOARD, CastMode.NORMAL, pageB, completed));
		assertNull(gone.cooldownBar());
	}

	@Test
	void newerCompletedCastReplacesCooldownAndProgressSyncAnchorsIt() {
		CastHudState state = new CastHudState();
		CastSyncS2C first = new CastSyncS2C(session, pageA, CastState.COMPLETED, 0L, 20L, 20, 0, "",
				CastMode.NORMAL, 15, 30, false, "");
		state.update(sample(0L, CastInputMode.KEYBOARD, CastMode.NORMAL, pageB, first));
		UUID session2 = new UUID(4L, 4L);
		CastSyncS2C second = new CastSyncS2C(session2, pageB, CastState.COMPLETED, 0L, 20L, 20, 0, "",
				CastMode.SHOUT, 20, 60, false, "");
		CastHudState.View replaced = state.update(sample(5L, CastInputMode.KEYBOARD, CastMode.NORMAL, pageB, second));
		assertEquals(pageB, replaced.cooldownBar().pageId());
		assertEquals(60, replaced.cooldownBar().remainingTicks());
		assertEquals(CastMode.SHOUT, replaced.cooldownBar().mode());

		CastHudState.Sample anchored = new CastHudState.Sample(6L, CastInputMode.KEYBOARD, CastMode.NORMAL,
				pageB, "Page", false, 0L, second, 0, 0.0, 0.0, 50, 100, 42, null,
				CastInputController.FeedbackTone.INFO);
		CastHudState.View synced = state.update(anchored);
		assertEquals(42, synced.cooldownBar().remainingTicks());
	}

	@Test
	void listeningAndFeedbackAndAetherExpire() {
		CastHudState state = new CastHudState();
		Component feedback = Component.literal("Rejected");
		CastHudState.Sample base = new CastHudState.Sample(0L, CastInputMode.VOICE, CastMode.NORMAL, pageA,
				"Page", false, 0L, null, 0, 0.0, 0.0, 50, 100, 0, null,
				CastInputController.FeedbackTone.INFO);
		state.update(base);
		CastHudState.Sample listening = new CastHudState.Sample(1L, CastInputMode.VOICE, CastMode.NORMAL, pageA,
				"Page", true, 1200L, null, 0, 0.0, 0.0, 50, 100, 0, feedback,
				CastInputController.FeedbackTone.BAD);
		CastHudState.View active = state.update(listening);
		assertTrue(active.listening());
		assertEquals(1200L, active.listeningRemainingMs());
		assertTrue(active.showFeedback());
		assertEquals(CastInputController.FeedbackTone.BAD, active.feedbackTone());
		assertFalse(active.showAether(), "unchanged aether without an active cast stays hidden");

		CastHudState.Sample later = new CastHudState.Sample(60L, CastInputMode.VOICE, CastMode.NORMAL, pageA,
				"Page", false, 0L, null, 0, 0.0, 0.0, 70, 100, 0, null,
				CastInputController.FeedbackTone.INFO);
		CastHudState.View faded = state.update(later);
		assertFalse(faded.showFeedback());
		assertTrue(faded.showAether());
		CastHudState.Sample muchLater = new CastHudState.Sample(110L, CastInputMode.VOICE, CastMode.NORMAL, pageA,
				"Page", false, 0L, null, 0, 0.0, 0.0, 70, 100, 0, null,
				CastInputController.FeedbackTone.INFO);
		assertFalse(state.update(muchLater).showAether());
	}

	private static void assertNotNull(Object value) {
		assertTrue(value != null);
	}
}
