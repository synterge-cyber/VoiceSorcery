package dev.voicesorcery.client.ui;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import dev.voicesorcery.client.ProgressClientState;
import dev.voicesorcery.client.VoiceClientState;
import dev.voicesorcery.client.input.CastInputController;
import dev.voicesorcery.client.input.CastInputMode;
import dev.voicesorcery.client.input.Keybinds;
import dev.voicesorcery.client.ui.widgets.UiKit;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * Radial page selector: hold the radial key, point at a page, release to
 * select. In voice mode it remains a reference/selection display and never
 * restricts which attuned page voice can invoke. The built-in Flick cantrip is
 * shown in both modes when enrolled.
 */
public final class RadialMenuScreen extends Screen {
	private final CastInputController controller;
	private final List<CastInputController.PageEntry> entries;
	private int highlightedIndex;
	private int ticksOpen;
	private boolean finished;

	public RadialMenuScreen(CastInputController controller, List<CastInputController.PageEntry> entries,
			@Nullable UUID selectedId) {
		super(Component.translatable("voicesorcery.radial.title"));
		this.controller = controller;
		this.entries = entries == null ? List.of() : new ArrayList<>(entries);
		this.highlightedIndex = 0;
		if (selectedId != null) {
			for (int i = 0; i < this.entries.size(); i++) {
				if (this.entries.get(i).id().equals(selectedId)) {
					this.highlightedIndex = i;
					break;
				}
			}
		}
	}

	@Override
	protected void init() {
		ticksOpen = 0;
	}

	public boolean isFinished() {
		return finished;
	}

	@Override
	public void tick() {
		super.tick();
		ticksOpen++;
		if (finished) {
			return;
		}
		if (ticksOpen > 1 && Keybinds.RADIAL != null && !Keybinds.isPhysicallyDown(Keybinds.RADIAL)) {
			commitSelection();
		}
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		int key = event.key();
		if (key == GLFW.GLFW_KEY_LEFT || key == GLFW.GLFW_KEY_A) {
			highlightedIndex = entries.isEmpty() ? 0 : Mth.positiveModulo(highlightedIndex - 1, entries.size());
			return true;
		}
		if (key == GLFW.GLFW_KEY_RIGHT || key == GLFW.GLFW_KEY_D) {
			highlightedIndex = entries.isEmpty() ? 0 : Mth.positiveModulo(highlightedIndex + 1, entries.size());
			return true;
		}
		if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
			commitSelection();
			return true;
		}
		return super.keyPressed(event);
	}

	private void commitSelection() {
		if (finished) {
			return;
		}
		finished = true;
		if (!entries.isEmpty() && highlightedIndex >= 0 && highlightedIndex < entries.size()) {
			controller.selectPage(entries.get(highlightedIndex).id());
		}
		if (this.minecraft != null) {
			this.minecraft.setScreen(null);
		}
	}

	@Override
	public void onClose() {
		finished = true;
		if (this.minecraft != null) {
			this.minecraft.setScreen(null);
		}
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
		int centerX = this.width / 2;
		int centerY = this.height / 2;
		graphics.drawCenteredString(this.font, this.title, centerX, 16, UiKit.COLOR_ACCENT);
		Component mode = Component.translatable("voicesorcery.hud.mode", controller.mode().label());
		graphics.drawCenteredString(this.font, mode, centerX, 28, UiKit.COLOR_MUTED);

		if (entries.isEmpty()) {
			graphics.drawCenteredString(this.font, Component.translatable("voicesorcery.radial.empty"),
					centerX, centerY - 6, UiKit.COLOR_WARNING);
			super.render(graphics, mouseX, mouseY, delta);
			return;
		}

		RadialMenuLayout.Layout layout = RadialMenuLayout.compute(this.width, this.height, entries.size());
		if (!layout.hub().contains(mouseX, mouseY)) {
			int hovered = layout.cardAt(mouseX, mouseY);
			if (hovered >= 0) {
				highlightedIndex = hovered;
			} else {
				long mouseDx = mouseX - centerX;
				long mouseDy = mouseY - centerY;
				if (mouseDx * mouseDx + mouseDy * mouseDy > 36L * 36L) {
					int nearest = layout.nearestCard(mouseX, mouseY);
					if (nearest >= 0) {
						highlightedIndex = nearest;
					}
				}
			}
		}

		CastInputController.PageEntry selected = entries.get(Mth.clamp(highlightedIndex, 0, entries.size() - 1));
		long localTick = controller.localTick();
		for (int i = 0; i < entries.size(); i++) {
			CastInputController.PageEntry entry = entries.get(i);
			RadialMenuLayout.Rect card = layout.cards().get(i);
			boolean highlighted = i == highlightedIndex;
			int fill = highlighted ? UiKit.COLOR_SELECTED : UiKit.COLOR_CARD;
			UiKit.box(graphics, card.x(), card.y(), card.width(), card.height(), fill,
					highlighted ? UiKit.COLOR_ACCENT : UiKit.COLOR_BORDER_MUTED);
			int textWidth = Math.max(0, card.width() - 10);
			String prefix = highlighted ? "> " : "  ";
			int nameWidth = Math.max(0, textWidth - this.font.width(prefix));
			String name = UiKit.fit(this.font, entry.name(), nameWidth);
			graphics.drawString(this.font, prefix + name, card.x() + 5, card.y() + 4,
					highlighted ? UiKit.COLOR_ACCENT : UiKit.COLOR_TEXT, false);
			CastInputMode activeMode = controller.mode();
			int channelTicks = entry.effectiveChannelTicks(activeMode);
			Component entryStats = Component.translatable(activeMode == CastInputMode.VOICE
							? "voicesorcery.radial.stats_voice"
							: "voicesorcery.radial.stats",
					entry.weight(), entry.aetherCost(),
					String.format("%.2f", channelTicks / 20.0));
			graphics.drawString(this.font, UiKit.fit(this.font, entryStats, textWidth),
					card.x() + 5, card.y() + 16, UiKit.COLOR_MUTED, false);
			int cooldown = ProgressClientState.cooldownRemainingTicks(entry.id(), localTick);
			Component cooldownText = cooldown > 0
					? Component.translatable("voicesorcery.radial.cooldown", String.format("%.1f", cooldown / 20.0))
					: Component.translatable("voicesorcery.radial.ready");
			graphics.drawString(this.font, UiKit.fit(this.font, cooldownText, textWidth),
					card.x() + 5, card.y() + 27,
					cooldown > 0 ? UiKit.COLOR_WARNING : UiKit.COLOR_GOOD, false);
			boolean profile = VoiceClientState.hasAlias(entry.id());
			Component profileText = Component.translatable(profile
					? "voicesorcery.radial.voice_recorded"
					: "voicesorcery.radial.voice_missing");
			graphics.drawString(this.font, UiKit.fit(this.font, profileText, textWidth),
					card.x() + 5, card.y() + 38,
					profile ? UiKit.COLOR_INFO : UiKit.COLOR_MUTED, false);
		}

		// Center hub with selected page summary.
		RadialMenuLayout.Rect hub = layout.hub();
		UiKit.box(graphics, hub.x(), hub.y(), hub.width(), hub.height(), UiKit.COLOR_BG, UiKit.COLOR_BORDER);
		int hubCenterX = hub.x() + hub.width() / 2;
		int hubTextWidth = Math.max(0, hub.width() - 12);
		graphics.drawCenteredString(this.font, UiKit.fit(this.font, selected.name(), hubTextWidth), hubCenterX,
				hub.y() + 6, UiKit.COLOR_ACCENT);
		graphics.drawCenteredString(this.font,
				UiKit.fit(this.font, Component.translatable("voicesorcery.radial.selected"), hubTextWidth),
				hubCenterX, hub.y() + 19, UiKit.COLOR_TEXT);
		graphics.drawCenteredString(this.font,
				UiKit.fit(this.font, Component.translatable("voicesorcery.radial.hint"), hubTextWidth),
				hubCenterX, hub.y() + 33, UiKit.COLOR_MUTED);

		graphics.drawCenteredString(this.font, UiKit.fit(this.font,
				Component.translatable("voicesorcery.radial.footer"), Math.max(0, this.width - 16)),
				centerX, this.height - 18, UiKit.COLOR_MUTED);
		super.render(graphics, mouseX, mouseY, delta);
	}
}
