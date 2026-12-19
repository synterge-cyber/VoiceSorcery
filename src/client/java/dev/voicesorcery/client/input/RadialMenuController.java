package dev.voicesorcery.client.input;

import java.util.List;

import dev.voicesorcery.client.ui.RadialMenuScreen;

import net.minecraft.client.Minecraft;

/** Opens the radial wheel on radial-key hold and lets the screen commit on release. */
public final class RadialMenuController {
	private final Minecraft client;
	private final CastInputController controller;
	private boolean keyWasDown;

	public RadialMenuController(Minecraft client, CastInputController controller) {
		this.client = client;
		this.controller = controller;
	}

	public void tick(Minecraft client) {
		if (Keybinds.RADIAL == null) {
			return;
		}
		boolean down = Keybinds.isPhysicallyDown(Keybinds.RADIAL);
		if (client.screen instanceof RadialMenuScreen) {
			keyWasDown = down;
			return;
		}
		// Screens own their input, including text fields that may contain the
		// radial key character. Do not replace an Arcane Table, chat, or other
		// screen with the radial wheel; keep tracking the physical state so a
		// key held across screen close does not open the wheel until re-pressed.
		if (client.screen != null) {
			keyWasDown = down;
			return;
		}
		if (down && !keyWasDown) {
			keyWasDown = true;
			if (controller.hasActiveCast() || controller.isListening()) {
				return;
			}
			List<CastInputController.PageEntry> entries = controller.entries();
			if (entries.isEmpty()) {
				controller.showFeedback(
						net.minecraft.network.chat.Component.translatable("voicesorcery.cast.no_attuned_pages"),
						CastInputController.FeedbackTone.WARNING, 1800L);
				return;
			}
			client.setScreen(new RadialMenuScreen(controller, entries, controller.selectedPageId()));
			return;
		}
		keyWasDown = down;
	}

	public void reset() {
		keyWasDown = false;
	}
}
