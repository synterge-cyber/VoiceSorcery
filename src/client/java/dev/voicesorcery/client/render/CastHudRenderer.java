package dev.voicesorcery.client.render;

import java.util.Locale;
import java.util.UUID;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.client.CastClientState;
import dev.voicesorcery.client.ProgressClientState;
import dev.voicesorcery.client.input.CastInputController;
import dev.voicesorcery.client.input.CastInputMode;
import dev.voicesorcery.client.ui.widgets.UiKit;
import dev.voicesorcery.client.voice.ClientConfig;
import dev.voicesorcery.network.CastSyncS2C;
import dev.voicesorcery.network.ProgressSyncS2C;
import dev.voicesorcery.spell.CastState;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

/**
 * State-driven contextual cast HUD. Idle gameplay renders nothing; mode/page
 * toasts, listening prompt, cast/cooldown bars, Aether context, and feedback
 * appear only while relevant. Cooldown is keyed to the spell actually cast.
 */
public final class CastHudRenderer {
	private static final Identifier WAND_SIGIL = VoiceSorcery.id("textures/gui/wand_sigil.png");
	private static final CastHudState STATE = new CastHudState();
	private static @Nullable CastInputController lastController;
	private static @Nullable UUID lastPlayerId;

	private CastHudRenderer() {
	}

	@SuppressWarnings("deprecation")
	public static void render(GuiGraphics graphics, Object tickCounter) {
		Minecraft client = Minecraft.getInstance();
		if (client == null || client.player == null || client.options == null || client.options.hideGui) {
			return;
		}
		CastInputController controller = CastInputController.instance();
		Player player = client.player;
		if (controller == null || player == null || !player.isAlive()) {
			reset();
			return;
		}
		UUID playerId = player.getUUID();
		if (controller != lastController || !playerId.equals(lastPlayerId)) {
			STATE.reset();
			lastController = controller;
			lastPlayerId = playerId;
		}
		if (client.screen != null) {
			// Keep the world HUD out of open screens without losing tracked cooldown state.
			return;
		}
		long localTick = controller.localTick();
		ProgressSyncS2C progress = ProgressClientState.progress();
		CastSyncS2C snapshot = CastClientState.latest();
		CastInputController.PageEntry selected = controller.selectedPage();
		int aether = progress == null ? 0 : progress.aether();
		int maxAether = progress == null ? 0 : progress.maxAether();
		int castTotal = CastClientState.progressTotalTicks();
		double castFraction = CastClientState.progressFraction(localTick);
		double castRemaining = CastClientState.remainingTicks(localTick);
		UUID trackedPage = STATE.trackedPageId();
		int observedCooldown = trackedPage == null ? 0
				: ProgressClientState.cooldownRemainingTicks(trackedPage, localTick);
		CastHudState.Sample sample = new CastHudState.Sample(
				localTick,
				controller.mode(),
				controller.castMode(),
				controller.selectedPageId(),
				selected == null ? "" : selected.name().getString(),
				controller.isListening(),
				controller.listeningRemainingMs(),
				snapshot,
				castTotal,
				castFraction,
				castRemaining,
				aether,
				maxAether,
				observedCooldown,
				controller.feedbackText(),
				controller.feedbackTone());
		CastHudState.View view = STATE.update(sample);
		ClientConfig.HudMode mode = controller.config().hudMode();
		if (mode == ClientConfig.HudMode.ALWAYS_COMPACT) {
			renderCompact(graphics, client, controller, view);
		} else {
			renderContextual(graphics, client, controller, view);
		}
	}

	private static void reset() {
		STATE.reset();
		lastController = null;
		lastPlayerId = null;
	}

	private static void renderContextual(GuiGraphics graphics, Minecraft client, CastInputController controller,
			CastHudState.View view) {
		if (view.isIdle()) {
			return;
		}
		int guiWidth = graphics.guiWidth();
		int guiHeight = graphics.guiHeight();
		int boxWidth = Math.min(228, Math.max(150, guiWidth - 16));
		int x = (guiWidth - boxWidth) / 2;
		int y = guiHeight - 58;

		// Bottom slot: cast bar or cooldown bar (mutually exclusive).
		if (view.castBar() != null) {
			CastHudState.CastBar bar = view.castBar();
			boolean showShout = view.showShoutCost();
			int height = showShout ? 36 : 26;
			y -= height;
			drawCastBar(graphics, client, controller, bar, x, y, boxWidth, height, view);
			y -= 4;
		} else if (view.cooldownBar() != null) {
			int height = 26;
			y -= height;
			drawCooldownBar(graphics, client, controller, view.cooldownBar(), x, y, boxWidth, height);
			y -= 4;
		}

		if (view.showFeedback() && view.feedbackText() != null) {
			int height = 16;
			y -= height;
			drawMessageBox(graphics, client, view.feedbackText(), view.feedbackTone(),
					view.feedbackAlpha(), x, y, boxWidth);
			y -= 3;
		}
		if (view.listening()) {
			int height = 16;
			y -= height;
			Component prompt = Component.translatable("voicesorcery.cast.listening_prompt",
					String.format(Locale.ROOT, "%.1f", view.listeningRemainingMs() / 1000.0));
			UiKit.box(graphics, x, y, boxWidth, height, UiKit.COLOR_BG, UiKit.COLOR_BORDER_MUTED);
			graphics.drawString(client.font, UiKit.fit(client.font, prompt, boxWidth - 10), x + 5, y + 4,
					UiKit.COLOR_ACCENT, false);
			y -= 3;
		}
		if (view.showAether()) {
			int height = 14;
			y -= height;
			UiKit.box(graphics, x, y, boxWidth, height, UiKit.COLOR_BG, UiKit.COLOR_BORDER_MUTED);
			String aetherText = view.aether() + "/" + view.maxAether();
			Component line = Component.translatable("voicesorcery.hud.aether_only", aetherText);
			graphics.drawString(client.font, UiKit.fit(client.font, line, boxWidth - 10), x + 5, y + 3,
					UiKit.COLOR_MUTED, false);
			y -= 3;
		}
		if (view.toast() != null) {
			y -= 16;
			drawToast(graphics, client, view.toast(), view.localTick(), x, y, boxWidth);
		}
	}

	private static void drawCastBar(GuiGraphics graphics, Minecraft client, CastInputController controller,
			CastHudState.CastBar bar, int x, int y, int width, int height, CastHudState.View view) {
		UiKit.box(graphics, x, y, width, height, UiKit.COLOR_BG,
				bar.delayed() ? UiKit.COLOR_WARNING : UiKit.COLOR_BORDER_MUTED);
		int textX = x + 5;
		int textWidth = width - 10;
		Component name = pageNameFor(controller, bar.pageId());
		Component stateText = Component.translatable(bar.delayed()
				? "voicesorcery.advanced.hud.cast.delayed"
				: "voicesorcery.advanced.hud.cast.casting");
		if (bar.delayed()) {
			stateText = Component.translatable("voicesorcery.advanced.hud.cast.delayed_delay", bar.delayTicks());
		}
		Component line = Component.translatable("voicesorcery.advanced.hud.cast.line", name,
				stateText, String.format(Locale.ROOT, "%.1f", bar.remainingTicks() / 20.0));
		graphics.drawString(client.font, UiKit.fit(client.font, line, textWidth), textX, y + 3,
				bar.delayed() ? UiKit.COLOR_WARNING : UiKit.COLOR_INFO, false);
		int barY = y + 13;
		int barWidth = textWidth;
		graphics.fill(textX, barY, textX + barWidth, barY + 7, 0xFF15121F);
		int fillColor = bar.delayed() ? UiKit.COLOR_WARNING : UiKit.COLOR_ACCENT;
		int fillWidth = (int) Math.round(barWidth * Math.max(0.0, Math.min(1.0, bar.fraction())));
		graphics.fill(textX, barY, textX + fillWidth, barY + 7, fillColor);
		int markerX = textX + fillWidth;
		graphics.fill(Math.max(textX, markerX - 1), barY - 1, Math.min(textX + barWidth, markerX + 1),
				barY + 8, UiKit.COLOR_TEXT);
		graphics.fill(textX, barY, textX + barWidth, barY + 1, UiKit.COLOR_BORDER_MUTED);
		graphics.fill(textX, barY + 6, textX + barWidth, barY + 7, UiKit.COLOR_BORDER_MUTED);
		graphics.fill(textX, barY, textX + 1, barY + 7, UiKit.COLOR_BORDER_MUTED);
		graphics.fill(textX + barWidth - 1, barY, textX + barWidth, barY + 7, UiKit.COLOR_BORDER_MUTED);
		if (view.showShoutCost()) {
			Component shoutLine = Component.translatable("voicesorcery.hud.shout_cost", view.shoutAetherCost());
			graphics.drawString(client.font, UiKit.fit(client.font, shoutLine, textWidth), textX, y + 23,
					UiKit.COLOR_WARNING, false);
		}
	}

	private static void drawCooldownBar(GuiGraphics graphics, Minecraft client, CastInputController controller,
			CastHudState.CooldownBar bar, int x, int y, int width, int height) {
		UiKit.box(graphics, x, y, width, height, UiKit.COLOR_BG, UiKit.COLOR_BORDER_MUTED);
		int textX = x + 5;
		int textWidth = width - 10;
		Component name = pageNameFor(controller, bar.pageId());
		Component line = Component.translatable("voicesorcery.advanced.hud.cooldown.line", name,
				String.format(Locale.ROOT, "%.1f", bar.remainingTicks() / 20.0));
		graphics.drawString(client.font, UiKit.fit(client.font, line, textWidth), textX, y + 3,
				UiKit.COLOR_WARNING, false);
		int barY = y + 13;
		int barWidth = textWidth;
		graphics.fill(textX, barY, textX + barWidth, barY + 7, 0xFF15121F);
		int fillWidth = (int) Math.round(barWidth * bar.fraction());
		graphics.fill(textX, barY, textX + fillWidth, barY + 7, UiKit.COLOR_WARNING);
		graphics.fill(textX, barY, textX + barWidth, barY + 1, UiKit.COLOR_BORDER_MUTED);
		graphics.fill(textX, barY + 6, textX + barWidth, barY + 7, UiKit.COLOR_BORDER_MUTED);
		graphics.fill(textX, barY, textX + 1, barY + 7, UiKit.COLOR_BORDER_MUTED);
		graphics.fill(textX + barWidth - 1, barY, textX + barWidth, barY + 7, UiKit.COLOR_BORDER_MUTED);
	}

	private static void drawMessageBox(GuiGraphics graphics, Minecraft client, Component text,
			CastInputController.FeedbackTone tone, float alpha, int x, int y, int width) {
		UiKit.box(graphics, x, y, width, 16, UiKit.COLOR_BG, feedbackColor(tone));
		graphics.drawString(client.font, UiKit.fit(client.font, text, width - 10), x + 5, y + 4,
				applyAlpha(feedbackColor(tone), alpha), false);
	}

	private static void drawToast(GuiGraphics graphics, Minecraft client, CastHudState.Toast toast, long localTick,
			int x, int y, int width) {
		float alpha = (float) toast.alpha(localTick);
		Component text = switch (toast.kind()) {
			case INPUT_MODE -> Component.translatable("voicesorcery.hud.mode",
					CastInputMode.valueOf(toast.text()).label());
			case SHOUT_ON -> Component.translatable("voicesorcery.cast.mode.shout");
			case SHOUT_OFF -> Component.translatable("voicesorcery.cast.mode.normal");
			case PAGE -> Component.translatable("voicesorcery.hud.selected", toast.text());
		};
		drawToastLine(graphics, client, text, UiKit.COLOR_ACCENT, alpha, x, y, width);
	}

	private static void drawToastLine(GuiGraphics graphics, Minecraft client, Component text, int color,
			float alpha, int x, int y, int width) {
		UiKit.box(graphics, x, y, width, 14, UiKit.COLOR_BG, UiKit.COLOR_BORDER_MUTED);
		graphics.drawString(client.font, UiKit.fit(client.font, text, width - 10), x + 5, y + 3,
				applyAlpha(color, alpha), false);
	}

	private static void renderCompact(GuiGraphics graphics, Minecraft client, CastInputController controller,
			CastHudState.View view) {
		int width = Math.min(188, Math.max(128, graphics.guiWidth() - 16));
		int lines = 3 + (view.cooldownBar() != null ? 1 : 0);
		int height = 6 + lines * 10;
		int x = 8;
		int y = Math.max(4, graphics.guiHeight() - 62 - height);
		UiKit.box(graphics, x, y, width, height, UiKit.COLOR_BG, UiKit.COLOR_BORDER_MUTED);
		int textX = x + 5;
		int textWidth = width - 10;
		int lineY = y + 4;
		boolean shout = view.castMode() == dev.voicesorcery.spell.CastMode.SHOUT;
		Component mode = shout ? Component.translatable("voicesorcery.hud.shout_mode", view.inputMode().label())
				: Component.translatable("voicesorcery.hud.mode", view.inputMode().label());
		graphics.drawString(client.font, UiKit.fit(client.font, mode, textWidth), textX, lineY,
				shout ? UiKit.COLOR_WARNING : UiKit.COLOR_ACCENT, false);
		lineY += 10;
		Component selected = view.selectedPageId() == null
				? Component.translatable("voicesorcery.hud.selected_none")
				: Component.translatable("voicesorcery.hud.selected", view.selectedPageName());
		graphics.drawString(client.font, UiKit.fit(client.font, selected, textWidth), textX, lineY,
				view.selectedPageId() == null ? UiKit.COLOR_WARNING : UiKit.COLOR_TEXT, false);
		lineY += 10;
		String aetherText = view.aether() + "/" + view.maxAether();
		Component aether = Component.translatable("voicesorcery.hud.aether_only", aetherText);
		graphics.drawString(client.font, UiKit.fit(client.font, aether, textWidth), textX, lineY,
				UiKit.COLOR_MUTED, false);
		lineY += 10;
		if (view.cooldownBar() != null) {
			Component name = pageNameFor(controller, view.cooldownBar().pageId());
			Component cooldown = Component.translatable("voicesorcery.advanced.hud.cooldown.line", name,
					String.format(Locale.ROOT, "%.1f", view.cooldownBar().remainingTicks() / 20.0));
			graphics.drawString(client.font, UiKit.fit(client.font, cooldown, textWidth), textX, lineY,
					UiKit.COLOR_WARNING, false);
		}
	}

	private static int feedbackColor(CastInputController.FeedbackTone tone) {
		return switch (tone) {
			case GOOD -> UiKit.COLOR_GOOD;
			case WARNING -> UiKit.COLOR_WARNING;
			case BAD -> UiKit.COLOR_BAD;
			case INFO -> UiKit.COLOR_INFO;
		};
	}

	private static int applyAlpha(int color, float alpha) {
		int a = (int) Math.round(Math.max(0.0F, Math.min(1.0F, alpha)) * ((color >>> 24) & 0xFF));
		return (a << 24) | (color & 0xFFFFFF);
	}

	private static Component pageNameFor(CastInputController controller, UUID pageId) {
		CastInputController.PageEntry entry = controller == null || pageId == null ? null : controller.entry(pageId);
		return entry == null ? Component.translatable("voicesorcery.cast.unknown_page") : entry.name();
	}
}
