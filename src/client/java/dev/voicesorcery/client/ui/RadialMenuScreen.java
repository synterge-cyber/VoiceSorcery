package dev.voicesorcery.client.ui;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import dev.voicesorcery.client.ProgressClientState;
import dev.voicesorcery.client.VoiceClientState;
import dev.voicesorcery.client.input.CastInputController;
import dev.voicesorcery.client.input.CastMode;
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
		double radius = Math.min(this.width, this.height) * 0.30;
		double mouseDx = mouseX - centerX;
		double mouseDy = mouseY - centerY;
		double mouseDistance = Math.sqrt(mouseDx * mouseDx + mouseDy * mouseDy);
		if (!entries.isEmpty() && mouseDistance > 36.0) {
			double pointerAngle = Math.atan2(mouseDy, mouseDx);
			double bestDelta = Double.MAX_VALUE;
			int bestIndex = highlightedIndex;
			for (int i = 0; i < entries.size(); i++) {
				double angle = slotAngle(i, entries.size());
				double deltaAngle = Math.abs(wrapAngle(pointerAngle - angle));
				if (deltaAngle < bestDelta) {
					bestDelta = deltaAngle;
					bestIndex = i;
				}
			}
			highlightedIndex = bestIndex;
		}

		graphics.drawCenteredString(this.font, this.title, centerX, 16, UiKit.COLOR_ACCENT);
		Component mode = Component.translatable("voicesorcery.hud.mode", controller.mode().label());
		graphics.drawCenteredString(this.font, mode, centerX, 28, UiKit.COLOR_MUTED);

		if (entries.isEmpty()) {
			graphics.drawCenteredString(this.font, Component.translatable("voicesorcery.radial.empty"),
					centerX, centerY - 6, UiKit.COLOR_WARNING);
			super.render(graphics, mouseX, mouseY, delta);
			return;
		}

		CastInputController.PageEntry selected = entries.get(Mth.clamp(highlightedIndex, 0, entries.size() - 1));
		long localTick = controller.localTick();
		for (int i = 0; i < entries.size(); i++) {
			CastInputController.PageEntry entry = entries.get(i);
			double angle = slotAngle(i, entries.size());
			int cardX = (int) Math.round(centerX + Math.cos(angle) * radius) - 64;
			int cardY = (int) Math.round(centerY + Math.sin(angle) * radius) - 24;
			boolean highlighted = i == highlightedIndex;
			int fill = highlighted ? UiKit.COLOR_SELECTED : UiKit.COLOR_CARD;
			UiKit.box(graphics, cardX, cardY, 128, 48, fill,
					highlighted ? UiKit.COLOR_ACCENT : UiKit.COLOR_BORDER_MUTED);
			String name = UiKit.fit(this.font, entry.name(), 118);
			graphics.drawString(this.font, (highlighted ? "> " : "  ") + name, cardX + 5, cardY + 4,
					highlighted ? UiKit.COLOR_ACCENT : UiKit.COLOR_TEXT, false);
			CastMode activeMode = controller.mode();
			int channelTicks = entry.effectiveChannelTicks(activeMode);
			Component entryStats = Component.translatable(activeMode == CastMode.VOICE
							? "voicesorcery.radial.stats_voice"
							: "voicesorcery.radial.stats",
					entry.weight(), entry.aetherCost(),
					String.format("%.2f", channelTicks / 20.0));
			graphics.drawString(this.font, UiKit.fit(this.font, entryStats, 118),
					cardX + 5, cardY + 16, UiKit.COLOR_MUTED, false);
			int cooldown = ProgressClientState.cooldownRemainingTicks(entry.id(), localTick);
			Component cooldownText = cooldown > 0
					? Component.translatable("voicesorcery.radial.cooldown", String.format("%.1f", cooldown / 20.0))
					: Component.translatable("voicesorcery.radial.ready");
			graphics.drawString(this.font, UiKit.fit(this.font, cooldownText, 118), cardX + 5, cardY + 27,
					cooldown > 0 ? UiKit.COLOR_WARNING : UiKit.COLOR_GOOD, false);
			boolean profile = VoiceClientState.hasAlias(entry.id());
			Component profileText = Component.translatable(profile
					? "voicesorcery.radial.voice_recorded"
					: "voicesorcery.radial.voice_missing");
			graphics.drawString(this.font, UiKit.fit(this.font, profileText, 118), cardX + 5, cardY + 38,
					profile ? UiKit.COLOR_INFO : UiKit.COLOR_MUTED, false);
		}

		// Center hub with selected page summary.
		int hubWidth = Math.min(this.width - 40, 220);
		int hubX = centerX - hubWidth / 2;
		int hubY = centerY - 26;
		UiKit.box(graphics, hubX, hubY, hubWidth, 52, UiKit.COLOR_BG, UiKit.COLOR_BORDER);
		graphics.drawCenteredString(this.font, UiKit.fit(this.font, selected.name(), hubWidth - 12), centerX,
				hubY + 6, UiKit.COLOR_ACCENT);
		graphics.drawCenteredString(this.font,
				Component.translatable("voicesorcery.radial.selected"), centerX, hubY + 19, UiKit.COLOR_TEXT);
		graphics.drawCenteredString(this.font, Component.translatable("voicesorcery.radial.hint"), centerX,
				hubY + 33, UiKit.COLOR_MUTED);

		graphics.drawCenteredString(this.font, Component.translatable("voicesorcery.radial.footer"), centerX,
				this.height - 18, UiKit.COLOR_MUTED);
		super.render(graphics, mouseX, mouseY, delta);
	}

	private static double slotAngle(int index, int count) {
		return -Math.PI / 2.0 + (Math.PI * 2.0 * index) / Math.max(1, count);
	}

	private static double wrapAngle(double angle) {
		while (angle > Math.PI) {
			angle -= Math.PI * 2.0;
		}
		while (angle < -Math.PI) {
			angle += Math.PI * 2.0;
		}
		return angle;
	}
}
