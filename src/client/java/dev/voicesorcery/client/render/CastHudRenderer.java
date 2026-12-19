package dev.voicesorcery.client.render;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.client.CastClientState;
import dev.voicesorcery.client.ProgressClientState;
import dev.voicesorcery.client.input.CastInputController;
import dev.voicesorcery.client.input.CastInputMode;
import dev.voicesorcery.client.ui.widgets.UiKit;
import dev.voicesorcery.network.CastSyncS2C;
import dev.voicesorcery.network.ProgressSyncS2C;
import dev.voicesorcery.spell.CastState;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;

/**
 * Client cast HUD: active mode and selected keyboard page (always), listening
 * prompt with tinted wand sigil, authoritative channel progress bar with a
 * sliding delay marker, Aether/cooldown state, and resolved-cast feedback.
 * Progress is rendered only from synced server snapshots; the client never
 * decides that a cast succeeded.
 */
public final class CastHudRenderer {
	private static final Identifier WAND_SIGIL = VoiceSorcery.id("textures/gui/wand_sigil.png");

	private CastHudRenderer() {
	}

	@SuppressWarnings("deprecation")
	public static void render(GuiGraphics graphics, Object tickCounter) {
		Minecraft client = Minecraft.getInstance();
		if (client == null || client.player == null || client.options == null || client.options.hideGui) {
			return;
		}
		CastInputController controller = CastInputController.instance();
		if (controller == null) {
			return;
		}
		Player player = client.player;
		if (player == null || !player.isAlive()) {
			return;
		}
		long localTick = controller.localTick();
		int guiWidth = graphics.guiWidth();
		int guiHeight = graphics.guiHeight();
		int x = 8;
		int boxWidth = Math.min(226, Math.max(160, guiWidth - 16));
		int y = guiHeight - 78;
		CastSyncS2C snapshot = CastClientState.latest();
		CastState castState = snapshot == null ? null : snapshot.state();
		boolean channeling = (castState == CastState.CHANNELING || castState == CastState.DELAYED)
				&& CastClientState.progressTotalTicks() > 0;
		boolean listening = controller.isListening();
		Component feedback = controller.feedbackText();
		int boxHeight = 48;
		if (listening) {
			boxHeight += 14;
		}
		if (channeling) {
			boxHeight += 28;
		}
		if (feedback != null && !channeling) {
			boxHeight += 14;
		}
		y -= (boxHeight - 48);
		if (y < 4) {
			y = 4;
		}
		UiKit.box(graphics, x, y, boxWidth, boxHeight, UiKit.COLOR_BG, UiKit.COLOR_BORDER_MUTED);
		int textX = x + 6;
		int textWidth = boxWidth - 12;
		int lineY = y + 5;

		// Mode and selected keyboard page are always visible.
		int sigilColor = listening ? UiKit.COLOR_ACCENT
				: controller.mode() == CastInputMode.VOICE ? UiKit.COLOR_INFO : UiKit.COLOR_MUTED;
		drawWandSigil(graphics, textX, lineY - 1, sigilColor);
		int lineX = textX + 15;
		int lineWidth = textWidth - 15;
		CastInputController.PageEntry selected = controller.selectedPage();
		boolean shoutMode = controller.castMode() == dev.voicesorcery.spell.CastMode.SHOUT
				|| (snapshot != null && snapshot.mode() == dev.voicesorcery.spell.CastMode.SHOUT);
		Component modeComponent = shoutMode
				? Component.translatable("voicesorcery.hud.shout_mode", controller.mode().label())
				: Component.translatable("voicesorcery.hud.mode", controller.mode().label());
		graphics.drawString(client.font, UiKit.fit(client.font, modeComponent, lineWidth), lineX, lineY,
				shoutMode ? UiKit.COLOR_WARNING
						: controller.mode() == CastInputMode.VOICE ? UiKit.COLOR_INFO : UiKit.COLOR_ACCENT, false);
		lineY += 11;
		Component selectedLine = selected == null
				? Component.translatable("voicesorcery.hud.selected_none")
				: Component.translatable("voicesorcery.hud.selected", selected.name());
		graphics.drawString(client.font, UiKit.fit(client.font, selectedLine, textWidth), textX, lineY,
				selected == null ? UiKit.COLOR_WARNING : UiKit.COLOR_TEXT, false);
		lineY += 11;

		// Aether and selected-page cooldown.
		ProgressSyncS2C progress = ProgressClientState.progress();
		String aetherText = progress == null ? "?"
				: progress.aether() + "/" + progress.maxAether();
		int cooldown = selected == null ? 0
				: ProgressClientState.cooldownRemainingTicks(selected.id(), localTick);
		Component cooldownText = selected == null ? Component.empty()
				: cooldown > 0
						? Component.translatable("voicesorcery.hud.cooldown",
								String.format(Locale.ROOT, "%.1f", cooldown / 20.0))
						: Component.translatable("voicesorcery.hud.ready");
		if (shoutMode && snapshot != null && snapshot.aetherCost() > 0) {
			Component shoutCost = Component.translatable("voicesorcery.hud.shout_cost", snapshot.aetherCost());
			graphics.drawString(client.font, UiKit.fit(client.font, shoutCost, textWidth), textX, lineY,
					UiKit.COLOR_WARNING, false);
			lineY += 11;
		}
		Component resourceLine = selected == null
				? Component.translatable("voicesorcery.hud.aether_only", aetherText)
				: Component.translatable("voicesorcery.hud.resources", aetherText, cooldownText);
		graphics.drawString(client.font, UiKit.fit(client.font, resourceLine, textWidth), textX, lineY,
				cooldown > 0 ? UiKit.COLOR_WARNING : UiKit.COLOR_MUTED, false);
		lineY += 12;

		if (listening) {
			long remaining = controller.listeningRemainingMs();
			Component prompt = Component.translatable("voicesorcery.cast.listening_prompt",
					String.format(Locale.ROOT, "%.1f", remaining / 1000.0));
			graphics.drawString(client.font, UiKit.fit(client.font, prompt, textWidth), textX, lineY,
					UiKit.COLOR_ACCENT, false);
			lineY += 14;
		}

		if (channeling && snapshot != null) {
			int total = Math.max(1, CastClientState.progressTotalTicks());
			double fraction = CastClientState.progressFraction(localTick);
			boolean delayed = castState == CastState.DELAYED;
			Component pageName = selected != null && selected.id().equals(snapshot.pageId())
					? selected.name()
					: pageNameFor(snapshot.pageId());
			Component stateLine = delayed
					? Component.translatable("voicesorcery.hud.channel_delayed", snapshot.delayTicks())
					: Component.translatable("voicesorcery.hud.channeling", pageName);
			graphics.drawString(client.font, UiKit.fit(client.font, stateLine, textWidth), textX, lineY,
					delayed ? UiKit.COLOR_WARNING : UiKit.COLOR_INFO, false);
			lineY += 11;
			int barY = lineY;
			int barWidth = textWidth;
			graphics.fill(textX, barY, textX + barWidth, barY + 7, 0xFF15121F);
			int fillColor = delayed ? UiKit.COLOR_WARNING : UiKit.COLOR_ACCENT;
			int fillWidth = (int) Math.round(barWidth * Math.max(0.0, Math.min(1.0, fraction)));
			graphics.fill(textX, barY, textX + fillWidth, barY + 7, fillColor);
			// Progress marker visibly slides back when damage extends the channel.
			int markerX = textX + fillWidth;
			graphics.fill(Math.max(textX, markerX - 1), barY - 1, Math.min(textX + barWidth, markerX + 1),
					barY + 8, UiKit.COLOR_TEXT);
			graphics.fill(textX, barY, textX + barWidth, barY + 1, UiKit.COLOR_BORDER_MUTED);
			graphics.fill(textX, barY + 6, textX + barWidth, barY + 7, UiKit.COLOR_BORDER_MUTED);
			graphics.fill(textX, barY, textX + 1, barY + 7, UiKit.COLOR_BORDER_MUTED);
			graphics.fill(textX + barWidth - 1, barY, textX + barWidth, barY + 7, UiKit.COLOR_BORDER_MUTED);
			lineY += 13;
		}

		if (feedback != null && !channeling) {
			int color = switch (controller.feedbackTone()) {
				case GOOD -> UiKit.COLOR_GOOD;
				case WARNING -> UiKit.COLOR_WARNING;
				case BAD -> UiKit.COLOR_BAD;
				case INFO -> UiKit.COLOR_INFO;
			};
			graphics.drawString(client.font, UiKit.fit(client.font, feedback, textWidth), textX, lineY, color, false);
		} else if (listening || channeling) {
			// Prompt/bar have focus; no extra line.
		} else if (controller.mode() == CastInputMode.VOICE && feedback == null) {
			Component hint = Component.translatable("voicesorcery.hud.voice_hint");
			graphics.drawString(client.font, UiKit.fit(client.font, hint, textWidth), textX, lineY, UiKit.COLOR_MUTED,
					false);
		}
	}

	private static Component pageNameFor(UUID pageId) {
		CastInputController controller = CastInputController.instance();
		if (controller != null) {
			CastInputController.PageEntry entry = controller.entry(pageId);
			if (entry != null) {
				return entry.name();
			}
		}
		return Component.translatable("voicesorcery.cast.unknown_page");
	}

	private static void drawWandSigil(GuiGraphics graphics, int x, int y, int color) {
		// Tinted texture icon (android-style pixel diamond + shaft) using the active state color.
		graphics.blit(RenderPipelines.GUI_TEXTURED, WAND_SIGIL, x, y, 0.0F, 0.0F, 12, 11, 12, 11, color);
	}
}
