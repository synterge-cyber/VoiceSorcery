package dev.voicesorcery.client.render;

import java.util.UUID;

import dev.voicesorcery.client.input.CastInputController;
import dev.voicesorcery.client.input.CastInputMode;
import dev.voicesorcery.network.CastSyncS2C;
import dev.voicesorcery.spell.CastMode;
import dev.voicesorcery.spell.CastState;

import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * Pure, testable contextual HUD state machine. Rendering is a function of the
 * {@link View} returned by {@link #update(Sample)}; this class never touches
 * OpenGL or the Minecraft client singleton.
 */
public final class CastHudState {
	public static final int TOAST_TICKS = 40;
	public static final int TOAST_FADE_TICKS = 10;
	public static final int FEEDBACK_TICKS = 45;
	public static final int FEEDBACK_FADE_TICKS = 10;
	public static final int AETHER_LINGER_TICKS = 40;

	public enum ToastKind {
		INPUT_MODE,
		SHOUT_ON,
		SHOUT_OFF,
		PAGE
	}

	public record Toast(ToastKind kind, String text, long startTick, int durationTicks) {
		public double alpha(long localTick) {
			long elapsed = Math.max(0L, localTick - startTick);
			if (elapsed >= durationTicks) {
				return 0.0;
			}
			long fadeStart = Math.max(0L, durationTicks - TOAST_FADE_TICKS);
			if (elapsed <= fadeStart) {
				return 1.0;
			}
			return Math.max(0.0, (durationTicks - elapsed) / (double) TOAST_FADE_TICKS);
		}
	}

	public record CastBar(
			UUID pageId,
			CastState state,
			int totalTicks,
			double fraction,
			double remainingTicks,
			int delayTicks,
			CastMode mode,
			int aetherCost
	) {
		public boolean delayed() {
			return state == CastState.DELAYED;
		}
	}

	public record CooldownBar(
			UUID pageId,
			int totalTicks,
			int remainingTicks,
			CastMode mode,
			int aetherCost
	) {
		public double fraction() {
			if (totalTicks <= 0) {
				return 0.0;
			}
			return Math.max(0.0, Math.min(1.0, remainingTicks / (double) totalTicks));
		}
	}

	public record Sample(
			long localTick,
			CastInputMode inputMode,
			CastMode castMode,
			@Nullable UUID selectedPageId,
			String selectedPageName,
			boolean listening,
			long listeningRemainingMs,
			@Nullable CastSyncS2C castSnapshot,
			int castTotalTicks,
			double castFraction,
			double castRemainingTicks,
			int aether,
			int maxAether,
			int observedCooldownRemaining,
			@Nullable Component feedbackText,
			CastInputController.FeedbackTone feedbackTone
	) {
		public Sample {
			inputMode = inputMode == null ? CastInputMode.KEYBOARD : inputMode;
			castMode = CastMode.fromNullable(castMode);
			selectedPageName = selectedPageName == null ? "" : selectedPageName;
			castTotalTicks = Math.max(0, castTotalTicks);
			castFraction = Double.isFinite(castFraction) ? Math.max(0.0, Math.min(1.0, castFraction)) : 0.0;
			castRemainingTicks = Double.isFinite(castRemainingTicks) ? Math.max(0.0, castRemainingTicks) : 0.0;
			aether = Math.max(0, aether);
			maxAether = Math.max(0, maxAether);
			observedCooldownRemaining = Math.max(0, observedCooldownRemaining);
			feedbackTone = feedbackTone == null ? CastInputController.FeedbackTone.INFO : feedbackTone;
		}
	}

	public record View(
			long localTick,
			@Nullable Toast toast,
			boolean listening,
			long listeningRemainingMs,
			@Nullable CastBar castBar,
			@Nullable CooldownBar cooldownBar,
			boolean showAether,
			int aether,
			int maxAether,
			boolean showShoutCost,
			int shoutAetherCost,
			boolean showFeedback,
			@Nullable Component feedbackText,
			CastInputController.FeedbackTone feedbackTone,
			float feedbackAlpha,
			boolean hideAfterDeathOrDisconnect,
			@Nullable CastInputMode inputMode,
			CastMode castMode,
			@Nullable UUID selectedPageId,
			String selectedPageName
	) {
		public boolean isIdle() {
			return toast == null && !listening && castBar == null && cooldownBar == null
					&& !showAether && !showFeedback;
		}
	}

	private record TrackedCooldown(UUID pageId, int totalTicks, int remainingAtAnchor, long anchorTick,
			CastMode mode, int aetherCost, long startTick) {
		int remaining(long localTick) {
			long elapsed = Math.max(0L, localTick - anchorTick);
			return (int) Math.max(0L, remainingAtAnchor - elapsed);
		}
	}

	private boolean initialized;
	private CastInputMode lastInputMode = CastInputMode.KEYBOARD;
	private CastMode lastCastMode = CastMode.NORMAL;
	private @Nullable UUID lastSelectedPageId;
	private String lastSelectedPageName = "";
	private @Nullable Toast toast;
	private @Nullable UUID lastCastSessionId;
	private @Nullable CastState lastCastState;
	private boolean completionRecorded;
	private @Nullable TrackedCooldown trackedCooldown;
	private boolean aetherInitialized;
	private int lastAether;
	private long aetherEventTick = Long.MIN_VALUE / 4;
	private @Nullable Component feedbackToken;
	private CastInputController.FeedbackTone feedbackTone = CastInputController.FeedbackTone.INFO;
	private long feedbackStartTick;
	private boolean feedbackActive;

	public void reset() {
		initialized = false;
		lastInputMode = CastInputMode.KEYBOARD;
		lastCastMode = CastMode.NORMAL;
		lastSelectedPageId = null;
		lastSelectedPageName = "";
		toast = null;
		lastCastSessionId = null;
		lastCastState = null;
		completionRecorded = false;
		trackedCooldown = null;
		aetherInitialized = false;
		lastAether = 0;
		aetherEventTick = Long.MIN_VALUE / 4;
		feedbackToken = null;
		feedbackTone = CastInputController.FeedbackTone.INFO;
		feedbackStartTick = 0L;
		feedbackActive = false;
	}

	public @Nullable UUID trackedPageId() {
		return trackedCooldown == null ? null : trackedCooldown.pageId();
	}

	public @Nullable CooldownBar trackedCooldown(long localTick) {
		if (trackedCooldown == null) {
			return null;
		}
		int remaining = trackedCooldown.remaining(localTick);
		if (remaining <= 0) {
			trackedCooldown = null;
			return null;
		}
		return new CooldownBar(trackedCooldown.pageId(), trackedCooldown.totalTicks(), remaining,
				trackedCooldown.mode(), trackedCooldown.aetherCost());
	}

	public View update(Sample sample) {
		long localTick = sample.localTick();
		// Mode/page toast changes (only after the first sample; never on join).
		if (!initialized) {
			initialized = true;
			lastInputMode = sample.inputMode();
			lastCastMode = sample.castMode();
			lastSelectedPageId = sample.selectedPageId();
			lastSelectedPageName = sample.selectedPageName();
		} else {
			if (sample.inputMode() != lastInputMode) {
				lastInputMode = sample.inputMode();
				toast = new Toast(ToastKind.INPUT_MODE, lastInputMode.name(), localTick, TOAST_TICKS);
			}
			if (sample.castMode() != lastCastMode) {
				lastCastMode = sample.castMode();
				toast = new Toast(lastCastMode == CastMode.SHOUT ? ToastKind.SHOUT_ON : ToastKind.SHOUT_OFF,
						lastCastMode.name(), localTick, TOAST_TICKS);
			}
			if (!java.util.Objects.equals(sample.selectedPageId(), lastSelectedPageId)) {
				lastSelectedPageId = sample.selectedPageId();
				lastSelectedPageName = sample.selectedPageName();
				toast = new Toast(ToastKind.PAGE, lastSelectedPageName, localTick, TOAST_TICKS);
			}
		}
		if (toast != null && toast.alpha(localTick) <= 0.0) {
			toast = null;
		}

		// Track completed casts from the authoritative snapshot transition.
		CastSyncS2C snapshot = sample.castSnapshot();
		if (snapshot != null) {
			boolean sameSession = snapshot.sessionId().equals(lastCastSessionId);
			boolean isCompleted = snapshot.state() == CastState.COMPLETED;
			if (isCompleted && !(sameSession && completionRecorded && lastCastState == CastState.COMPLETED)) {
				completionRecorded = true;
				if (snapshot.cooldownTicks() > 0 && snapshot.pageId() != null) {
					trackedCooldown = new TrackedCooldown(snapshot.pageId(),
							Math.max(1, snapshot.cooldownTicks()), Math.max(1, snapshot.cooldownTicks()),
							localTick, snapshot.mode(), snapshot.aetherCost(), localTick);
				} else {
					trackedCooldown = null;
				}
			}
			lastCastSessionId = snapshot.sessionId();
			lastCastState = snapshot.state();
		} else {
			lastCastSessionId = null;
			lastCastState = null;
		}
		if (trackedCooldown != null) {
			if (sample.observedCooldownRemaining() > 0) {
				trackedCooldown = new TrackedCooldown(trackedCooldown.pageId(), trackedCooldown.totalTicks(),
						sample.observedCooldownRemaining(), localTick, trackedCooldown.mode(),
						trackedCooldown.aetherCost(), trackedCooldown.startTick());
			}
			if (trackedCooldown.remaining(localTick) <= 0) {
				trackedCooldown = null;
			}
		}
		CooldownBar cooldownBar = trackedCooldown(localTick);

		CastBar castBar = null;
		if (snapshot != null && (snapshot.state() == CastState.CHANNELING || snapshot.state() == CastState.DELAYED)
				&& sample.castTotalTicks() > 0) {
			castBar = new CastBar(snapshot.pageId(), snapshot.state(), sample.castTotalTicks(),
					sample.castFraction(), sample.castRemainingTicks(), snapshot.delayTicks(),
					snapshot.mode(), snapshot.aetherCost());
		}

		// Aether change/failed low-Aether feedback stays visible briefly.
		if (!aetherInitialized) {
			aetherInitialized = true;
			lastAether = sample.aether();
		} else if (sample.aether() != lastAether) {
			lastAether = sample.aether();
			aetherEventTick = localTick;
		}
		boolean aetherChanged = localTick - aetherEventTick <= AETHER_LINGER_TICKS
				&& localTick >= aetherEventTick;
		boolean activeCast = castBar != null;
		boolean showAether = activeCast || aetherChanged;
		boolean showShoutCost = castBar != null && castBar.mode() == CastMode.SHOUT && castBar.aetherCost() > 0;

		// Feedback/rejection notice: show while controller feedback is alive, then expire.
		Component feedback = sample.feedbackText();
		if (feedback != null) {
			if (feedbackToken != feedback || !feedbackActive) {
				feedbackToken = feedback;
				feedbackTone = sample.feedbackTone();
				feedbackStartTick = localTick;
				feedbackActive = true;
			}
		} else if (feedbackActive) {
			long elapsed = localTick - feedbackStartTick;
			if (elapsed >= FEEDBACK_TICKS) {
				feedbackActive = false;
				feedbackToken = null;
			}
		}
		long feedbackElapsed = Math.max(0L, localTick - feedbackStartTick);
		if (feedbackActive && feedbackElapsed >= FEEDBACK_TICKS) {
			feedbackActive = false;
			feedbackToken = null;
		}
		float feedbackAlpha = 1.0F;
		if (feedbackActive) {
			long fadeStart = Math.max(0L, FEEDBACK_TICKS - FEEDBACK_FADE_TICKS);
			if (feedbackElapsed > fadeStart) {
				feedbackAlpha = (float) Math.max(0.0, (FEEDBACK_TICKS - feedbackElapsed)
						/ (double) FEEDBACK_FADE_TICKS);
			}
		}
		boolean showFeedback = feedbackActive && feedbackToken != null;

		return new View(localTick, toast, sample.listening(), Math.max(0L, sample.listeningRemainingMs()),
				castBar, cooldownBar, showAether, sample.aether(), sample.maxAether(), showShoutCost,
				showShoutCost ? castBar.aetherCost() : 0, showFeedback, showFeedback ? feedbackToken : null,
				feedbackTone, showFeedback ? feedbackAlpha : 0.0F, false, sample.inputMode(),
				sample.castMode(), sample.selectedPageId(), sample.selectedPageName());
	}
}
