package dev.voicesorcery.client.ui;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import dev.voicesorcery.client.ProgressClientState;
import dev.voicesorcery.client.VoiceClientState;
import dev.voicesorcery.client.input.CastInputController;
import dev.voicesorcery.client.ui.widgets.UiKit;
import dev.voicesorcery.client.voice.AudioCapture;
import dev.voicesorcery.client.voice.VoiceCalibration;
import dev.voicesorcery.progression.PlayerProgress;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * Vanilla-screen voice settings: mode toggle, microphone selection/test, host
 * recognition status, and spoken-name shortcuts. Preferences are local only
 * and persist in client.json; recognition status and spoken names come from
 * the server.
 */
public final class VoiceSettingsScreen extends Screen {
	private final CastInputController controller;
	private final @Nullable Screen parent;
	private boolean wasCalibrationPending;
	private @Nullable Component statusMessage;
	private List<String> deviceChoices = new ArrayList<>();
	private int selectedDeviceIndex;

	public VoiceSettingsScreen(CastInputController controller, @Nullable Screen parent) {
		super(Component.translatable("voicesorcery.settings.title"));
		this.controller = controller;
		this.parent = parent;
	}

	@Override
	protected void init() {
		clearWidgets();
		int panelWidth = Math.min(this.width - 20, 430);
		int panelHeight = Math.min(this.height - 20, 250);
		int panelLeft = (this.width - panelWidth) / 2;
		int panelTop = (this.height - panelHeight) / 2;
		int contentLeft = panelLeft + 14;
		int contentWidth = panelWidth - 28;
		int half = (contentWidth - 6) / 2;
		wasCalibrationPending = controller.calibrationPending();

		deviceChoices = new ArrayList<>();
		deviceChoices.add(null);
		for (AudioCapture.CaptureDevice device : controller.microphoneDevices()) {
			if (!deviceChoices.contains(device.mixerName())) {
				deviceChoices.add(device.mixerName());
			}
		}
		String selectedDevice = controller.selectedMicrophoneDevice();
		if (selectedDevice != null && !deviceChoices.contains(selectedDevice)) {
			deviceChoices.add(selectedDevice);
		}
		int deviceIndex = deviceChoices.indexOf(selectedDevice);
		selectedDeviceIndex = deviceIndex < 0 ? 0 : deviceIndex;
		int arrowWidth = 18;
		int arrowY = panelTop + 37;
		addRenderableWidget(Button.builder(Component.literal("<"), button -> cycleMicrophoneDevice(-1))
				.bounds(contentLeft + contentWidth - arrowWidth * 2 - 2, arrowY, arrowWidth, 16).build());
		addRenderableWidget(Button.builder(Component.literal(">"), button -> cycleMicrophoneDevice(1))
				.bounds(contentLeft + contentWidth - arrowWidth, arrowY, arrowWidth, 16).build());

		Button toggle = Button.builder(Component.translatable(controller.mode() == dev.voicesorcery.client.input.CastInputMode.VOICE
				? "voicesorcery.settings.switch_to_keyboard"
				: "voicesorcery.settings.switch_to_voice"), button -> {
			controller.toggleMode();
			statusMessage = null;
			init();
		}).bounds(contentLeft, panelTop + 114, half, 20).build();
		addRenderableWidget(toggle);

		Button test = Button.builder(Component.translatable("voicesorcery.settings.test_microphone"), button -> {
			statusMessage = null;
			boolean started = controller.testMicrophone();
			if (!started) {
				statusMessage = Component.translatable("voicesorcery.settings.test_failed",
						CastInputController.errorText(controller.lastCalibration().errorCode()));
			}
			init();
		}).bounds(contentLeft + half + 6, panelTop + 114, half, 20).build();
		test.active = !controller.calibrationPending();
		addRenderableWidget(test);

		Button cantrip = Button.builder(Component.translatable(cantripButtonKey()), button -> openCantripAlias())
				.bounds(contentLeft, panelTop + 140, contentWidth, 20).build();
		cantrip.active = canEditCantrip();
		addRenderableWidget(cantrip);

		addRenderableWidget(Button.builder(Component.translatable(controller.config().shoutToggle()
				? "voicesorcery.settings.shout_toggle_on"
				: "voicesorcery.settings.shout_toggle_off"), button -> {
			controller.config().setShoutToggle(!controller.config().shoutToggle());
			if (!controller.config().shoutToggle()) {
				controller.setShoutToggled(false);
			}
			statusMessage = null;
			init();
		}).bounds(contentLeft + (contentWidth - 200) / 2, panelTop + 198, 200, 20).build());

		addRenderableWidget(Button.builder(Component.translatable("voicesorcery.table.close"), button -> onClose())
				.bounds(contentLeft + (contentWidth - 160) / 2, panelTop + 168, 160, 20).build());
	}

	private boolean canEditCantrip() {
		return ProgressClientState.progress() != null
				&& ProgressClientState.progress().firstAttunementComplete()
				&& ProgressClientState.progress().cantripEnrolled();
	}

	private String cantripButtonKey() {
		return VoiceClientState.hasAlias(PlayerProgress.CANTRIP_PAGE_ID)
				? "voicesorcery.settings.change_cantrip_alias"
				: "voicesorcery.settings.set_cantrip_alias";
	}

	private void cycleMicrophoneDevice(int offset) {
		if (deviceChoices.isEmpty()) {
			return;
		}
		int next = Math.floorMod(selectedDeviceIndex + offset, deviceChoices.size());
		boolean selected = controller.selectMicrophoneDevice(deviceChoices.get(next));
		statusMessage = Component.translatable(selected
				? "voicesorcery.settings.device_selected"
				: "voicesorcery.settings.device_failed");
		init();
	}

	private Component currentDeviceLabel() {
		if (deviceChoices.isEmpty() || selectedDeviceIndex <= 0 || selectedDeviceIndex >= deviceChoices.size()) {
			return Component.translatable("voicesorcery.settings.device_auto");
		}
		String selected = deviceChoices.get(selectedDeviceIndex);
		if (selected == null) {
			return Component.translatable("voicesorcery.settings.device_auto");
		}
		boolean available = false;
		for (AudioCapture.CaptureDevice device : controller.microphoneDevices()) {
			if (selected.equals(device.mixerName())) {
				available = true;
				break;
			}
		}
		return available
				? Component.literal(selected)
				: Component.translatable("voicesorcery.settings.device_unavailable", selected);
	}

	private void openCantripAlias() {
		if (!canEditCantrip()) {
			statusMessage = Component.translatable("voicesorcery.cast.no_attuned_pages");
			return;
		}
		if (this.minecraft != null) {
			this.minecraft.setScreen(new RecordIncantationScreen(this, PlayerProgress.CANTRIP_PAGE_ID, "Flick Cantrip"));
		}
	}

	@Override
	public void tick() {
		super.tick();
		if (wasCalibrationPending && !controller.calibrationPending()) {
			wasCalibrationPending = false;
			init();
		}
	}

	@Override
	public void onClose() {
		controller.onSettingsClosed();
		if (this.minecraft != null) {
			this.minecraft.setScreen(parent);
		}
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
		int panelWidth = Math.min(this.width - 20, 430);
		int panelHeight = Math.min(this.height - 20, 250);
		int panelLeft = (this.width - panelWidth) / 2;
		int panelTop = (this.height - panelHeight) / 2;
		UiKit.box(graphics, panelLeft, panelTop, panelWidth, panelHeight, UiKit.COLOR_BG, UiKit.COLOR_BORDER);
		int x = panelLeft + 14;
		int width = panelWidth - 28;
		int y = panelTop + 8;
		graphics.drawString(this.font, this.title, x, y, UiKit.COLOR_ACCENT, false);
		y += 13;
		Component mode = Component.translatable("voicesorcery.settings.mode_line", controller.mode().label());
		graphics.drawString(this.font, UiKit.fit(this.font, mode, width), x, y, UiKit.COLOR_TEXT, false);
		y += 10;
		Component micLine = controller.voiceService().isRunning()
				? Component.translatable("voicesorcery.settings.mic_active", controller.voiceService().mixerDescription())
				: Component.translatable("voicesorcery.settings.mic_inactive");
		graphics.drawString(this.font, UiKit.fit(this.font, micLine, width), x, y, UiKit.COLOR_MUTED, false);
		y += 10;
		Component deviceLine = Component.translatable("voicesorcery.settings.device_line", currentDeviceLabel());
		graphics.drawString(this.font, UiKit.fit(this.font, deviceLine, Math.max(40, width - 44)), x, y,
				UiKit.COLOR_MUTED, false);
		y += 12;
		Component serviceLine;
		int serviceColor;
		if (!VoiceClientState.known()) {
			serviceLine = Component.translatable("voicesorcery.settings.voice_checking");
			serviceColor = UiKit.COLOR_MUTED;
		} else if (VoiceClientState.available()) {
			serviceLine = Component.translatable("voicesorcery.settings.voice_available");
			serviceColor = UiKit.COLOR_GOOD;
		} else {
			serviceLine = Component.translatable("voicesorcery.settings.voice_unavailable");
			serviceColor = UiKit.COLOR_WARNING;
		}
		graphics.drawString(this.font, UiKit.fit(this.font, serviceLine, width), x, y, serviceColor, false);
		y += 10;
		int aliasCount = VoiceClientState.aliases().size();
		Component aliasLine = Component.translatable("voicesorcery.settings.spoken_names_line", aliasCount);
		graphics.drawString(this.font, UiKit.fit(this.font, aliasLine, width), x, y, UiKit.COLOR_TEXT, false);
		y += 10;
		Component calibrationLine = calibrationLine();
		graphics.drawString(this.font, UiKit.fit(this.font, calibrationLine, width), x, y,
				controller.calibrationPending() ? UiKit.COLOR_ACCENT : UiKit.COLOR_MUTED, false);
		y += 11;
		int shown = 0;
		for (UUID pageId : VoiceClientState.aliases().keySet()) {
			if (shown >= 1) {
				break;
			}
			String alias = VoiceClientState.alias(pageId);
			Component line = Component.translatable("voicesorcery.settings.alias_line",
					alias == null ? "?" : alias);
			graphics.drawString(this.font, UiKit.fit(this.font, line, width), x, y, UiKit.COLOR_MUTED, false);
			y += 10;
			shown++;
		}
		if (aliasCount > shown) {
			Component more = Component.translatable("voicesorcery.settings.aliases_more", aliasCount - shown);
			graphics.drawString(this.font, UiKit.fit(this.font, more, width), x, y, UiKit.COLOR_MUTED, false);
		}

		int statusY = panelTop + 198;
		if (statusMessage != null) {
			UiKit.drawWrapped(graphics, this.font, statusMessage, x, statusY, width, UiKit.COLOR_ACCENT, 2);
		} else {
			UiKit.drawWrapped(graphics, this.font, Component.translatable("voicesorcery.settings.footer_hint"),
					x, statusY, width, UiKit.COLOR_MUTED, 2);
		}
		super.render(graphics, mouseX, mouseY, delta);
	}

	private Component calibrationLine() {
		if (controller.calibrationPending()) {
			return Component.translatable("voicesorcery.settings.calibrating");
		}
		VoiceCalibration.Result result = controller.lastCalibration();
		if (result == null || "not_tested".equals(result.errorCode())) {
			return Component.translatable("voicesorcery.settings.calibration_not_run");
		}
		if (result.usable()) {
			return Component.translatable("voicesorcery.settings.calibration_ok",
					String.format(Locale.ROOT, "%.4f", result.noiseFloor()),
					String.format(Locale.ROOT, "%.4f", result.rms()),
					result.peak());
		}
		return Component.translatable("voicesorcery.settings.calibration_failed",
				CastInputController.errorText(result.errorCode()));
	}
}
