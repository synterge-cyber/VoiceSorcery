package dev.voicesorcery.client.ui;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import dev.voicesorcery.client.ProgressClientState;
import dev.voicesorcery.client.VoiceClientState;
import dev.voicesorcery.client.input.CastInputController;
import dev.voicesorcery.client.input.CastInputMode;
import dev.voicesorcery.client.input.Keybinds;
import dev.voicesorcery.client.ui.widgets.UiKit;
import dev.voicesorcery.client.voice.MicrophoneDevice;
import dev.voicesorcery.client.voice.VoiceCalibration;
import dev.voicesorcery.progression.PlayerProgress;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

/**
 * Voice &amp; Casting Settings: compact header, three section tabs
 * (Microphone, Casting, Spoken Names), scrollable content, and a fixed Close
 * footer. Every action is locally rendered so the layout stays readable and
 * non-overlapping at 320x240 and at large GUI scales.
 */
public final class VoiceSettingsScreen extends Screen {
	private enum Section {
		MICROPHONE("voicesorcery.settings.tab.microphone"),
		CASTING("voicesorcery.settings.tab.casting"),
		SPOKEN_NAMES("voicesorcery.settings.tab.spoken_names");

		final String titleKey;

		Section(String titleKey) {
			this.titleKey = titleKey;
		}
	}

	private record Rect(int x, int y, int width, int height) {
		boolean contains(double mouseX, double mouseY) {
			return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
		}

		int right() {
			return x + width;
		}

		int bottom() {
			return y + height;
		}
	}

	private record Badge(String text, int color) {
	}

	private record HitRegion(Rect rect, boolean clippedToContent, Runnable action) {
	}

	private static final int HEADER_HEIGHT = 20;
	private static final int TABS_HEIGHT = 18;
	private static final int FOOTER_HEIGHT = 28;
	private static final int CONTENT_PAD = 4;
	private static final int INNER_GUTTER = 5;

	private final CastInputController controller;
	private final @Nullable Screen parent;
	private final List<HitRegion> hitRegions = new ArrayList<>();
	private Section section = Section.MICROPHONE;
	private double scroll;
	private double maxScroll;
	private boolean popupOpen;
	private int popupScroll;
	private boolean requestedRefresh;
	private Rect viewport = new Rect(0, 0, 0, 0);
	private Rect selectorRect = new Rect(0, 0, 0, 0);
	private Rect popupRect = new Rect(0, 0, 0, 0);
	private int contentHeight;

	public VoiceSettingsScreen(CastInputController controller, @Nullable Screen parent) {
		super(Component.translatable("voicesorcery.settings.title"));
		this.controller = controller;
		this.parent = parent;
	}

	@Override
	protected void init() {
		if (!requestedRefresh) {
			requestedRefresh = true;
			controller.refreshMicrophoneDevices();
		}
	}

	@Override
	public void removed() {
		super.removed();
		controller.onSettingsClosed();
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (popupOpen && event.key() == GLFW.GLFW_KEY_ESCAPE) {
			popupOpen = false;
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		double mouseX = event.x();
		double mouseY = event.y();
		if (event.button() == 0) {
			if (popupOpen && !popupRect.contains(mouseX, mouseY) && !selectorRect.contains(mouseX, mouseY)) {
				popupOpen = false;
				return true;
			}
			for (int i = hitRegions.size() - 1; i >= 0; i--) {
				HitRegion region = hitRegions.get(i);
				if (!region.rect().contains(mouseX, mouseY)) {
					continue;
				}
				if (region.clippedToContent()) {
					if (!viewport.contains(mouseX, mouseY)) {
						continue;
					}
					// Content is clipped to the viewport; ensure the region is not scrolled away.
					int clipTop = viewport.y();
					int clipBottom = viewport.bottom();
					if (region.rect().bottom() <= clipTop || region.rect().y() >= clipBottom) {
						continue;
					}
				}
				region.action().run();
				return true;
			}
			if (popupOpen) {
				return true;
			}
			return super.mouseClicked(event, doubleClick);
		}
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		if (popupOpen && popupRect.contains(mouseX, mouseY)) {
			List<RowEntry> entries = deviceEntries();
			int maxRows = popupVisibleRows(entries.size());
			int maxPopupScroll = Math.max(0, entries.size() - maxRows);
			int next = (int) Math.round(popupScroll - scrollY);
			popupScroll = Math.max(0, Math.min(maxPopupScroll, next));
			return true;
		}
		if (viewport.contains(mouseX, mouseY)) {
			double delta = -scrollY * 14.0;
			double next = Math.max(0.0, Math.min(maxScroll, scroll + delta));
			if (next != scroll) {
				scroll = next;
				return true;
			}
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
	}

	private int panelWidth() {
		return Math.max(0, Math.min(this.width - 16, 440));
	}

	private int panelHeight() {
		return Math.max(0, Math.min(this.height - 16, 330));
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
		int panelW = panelWidth();
		int panelH = panelHeight();
		if (panelW <= 0 || panelH <= 0) {
			return;
		}
		int panelLeft = (this.width - panelW) / 2;
		int panelTop = (this.height - panelH) / 2;
		int contentLeft = panelLeft + 10;
		int contentWidth = Math.max(0, panelW - 20);
		int contentTop = panelTop + HEADER_HEIGHT + TABS_HEIGHT + 4;
		int footerTop = panelTop + panelH - FOOTER_HEIGHT;
		int contentBottom = Math.max(contentTop, footerTop);
		viewport = new Rect(contentLeft, contentTop, contentWidth, contentBottom - contentTop);
		hitRegions.clear();
		if (section != Section.MICROPHONE) {
			popupOpen = false;
		}

		UiKit.box(graphics, panelLeft, panelTop, panelW, panelH, UiKit.COLOR_BG, UiKit.COLOR_BORDER);
		renderHeader(graphics, panelLeft, panelTop, contentLeft, contentWidth);
		renderTabs(graphics, mouseX, mouseY, panelTop + HEADER_HEIGHT, contentLeft, contentWidth);

		int innerWidth = Math.max(0, contentWidth - INNER_GUTTER);
		graphics.enableScissor(contentLeft, contentTop, contentLeft + contentWidth, contentBottom);
		try {
			int height = switch (section) {
				case MICROPHONE -> renderMicrophonePage(graphics, mouseX, mouseY,
						contentLeft, contentTop, innerWidth, contentWidth);
				case CASTING -> renderCastingPage(graphics, mouseX, mouseY,
						contentLeft, contentTop, innerWidth);
				case SPOKEN_NAMES -> renderSpokenNamesPage(graphics, mouseX, mouseY,
						contentLeft, contentTop, innerWidth);
			};
			contentHeight = Math.max(height, CONTENT_PAD * 2);
		} finally {
			graphics.disableScissor();
		}
		maxScroll = Math.max(0.0, contentHeight - viewport.height());
		if (scroll > maxScroll) {
			scroll = maxScroll;
		}
		if (maxScroll > 0.0) {
			renderScrollbar(graphics, contentLeft, contentTop, contentWidth, viewport.height());
		}
		renderFooter(graphics, mouseX, mouseY, panelLeft, panelTop, contentLeft, contentWidth, footerTop);
		if (popupOpen) {
			renderPopup(graphics, mouseX, mouseY, contentLeft, contentTop, contentBottom);
		}
		super.render(graphics, mouseX, mouseY, delta);
	}

	private void renderHeader(GuiGraphics graphics, int panelLeft, int panelTop, int contentLeft, int contentWidth) {
		Component mode = controller.mode().label();
		int modeColor = controller.mode() == CastInputMode.VOICE ? UiKit.COLOR_GOOD : UiKit.COLOR_INFO;
		String modeText = UiKit.fit(this.font, mode, Math.max(0, contentWidth / 2));
		int modeWidth = this.font.width(modeText);
		int titleMax = Math.max(0, contentWidth - modeWidth - 6);
		graphics.drawString(this.font, UiKit.fit(this.font, this.title, titleMax), contentLeft, panelTop + 6,
				UiKit.COLOR_ACCENT, false);
		graphics.drawString(this.font, modeText, contentLeft + contentWidth - modeWidth, panelTop + 6,
				modeColor, false);
	}

	private void renderTabs(GuiGraphics graphics, int mouseX, int mouseY, int tabsTop, int contentLeft,
			int contentWidth) {
		Section[] sections = Section.values();
		int gap = 2;
		int tabWidth = Math.max(0, (contentWidth - gap * (sections.length - 1)) / sections.length);
		int x = contentLeft;
		for (Section tab : sections) {
			boolean selected = tab == section;
			boolean hover = mouseX >= x && mouseX < x + tabWidth && mouseY >= tabsTop && mouseY < tabsTop + 16;
			int fill = selected ? UiKit.COLOR_SELECTED : hover ? UiKit.COLOR_CARD_HOVER : UiKit.COLOR_CARD;
			int border = selected ? UiKit.COLOR_ACCENT : hover ? UiKit.COLOR_BORDER : UiKit.COLOR_BORDER_MUTED;
			int color = selected ? UiKit.COLOR_ACCENT : UiKit.COLOR_TEXT;
			UiKit.box(graphics, x, tabsTop, tabWidth, 16, fill, border);
			String label = UiKit.fit(this.font, Component.translatable(tab.titleKey), Math.max(0, tabWidth - 6));
			graphics.drawString(this.font, label, x + Math.max(0, (tabWidth - this.font.width(label)) / 2),
					tabsTop + 4, color, false);
			final Section target = tab;
			registerHit(new Rect(x, tabsTop, tabWidth, 16), false, () -> {
				section = target;
				scroll = 0;
				popupOpen = false;
				popupScroll = 0;
			});
			x += tabWidth + gap;
		}
	}

	private void renderFooter(GuiGraphics graphics, int mouseX, int mouseY, int panelLeft, int panelTop,
			int contentLeft, int contentWidth, int footerTop) {
		graphics.fill(contentLeft, footerTop, contentLeft + contentWidth, footerTop + 1, UiKit.COLOR_BORDER_MUTED);
		int closeWidth = Math.min(140, Math.max(60, contentWidth));
		int closeX = contentLeft + (contentWidth - closeWidth) / 2;
		drawButton(graphics, mouseX, mouseY, closeX, footerTop + 5, closeWidth, 18,
				Component.translatable("voicesorcery.table.close"), true, this::onClose, false);
	}

	private void renderScrollbar(GuiGraphics graphics, int contentLeft, int contentTop, int contentWidth,
			int viewportHeight) {
		int trackX = contentLeft + contentWidth - 3;
		int trackTop = contentTop + CONTENT_PAD;
		int trackHeight = Math.max(1, viewportHeight - CONTENT_PAD * 2);
		graphics.fill(trackX, trackTop, trackX + 2, trackTop + trackHeight, UiKit.COLOR_FIELD);
		int thumbHeight = Math.max(12, (int) Math.round(trackHeight * (viewportHeight / (double) contentHeight)));
		thumbHeight = Math.min(trackHeight, thumbHeight);
		double ratio = maxScroll <= 0.0 ? 0.0 : scroll / maxScroll;
		int thumbY = trackTop + (int) Math.round((trackHeight - thumbHeight) * ratio);
		graphics.fill(trackX, thumbY, trackX + 2, thumbY + thumbHeight, UiKit.COLOR_ACCENT);
	}

	private int renderMicrophonePage(GuiGraphics graphics, int mouseX, int mouseY, int left, int contentTop,
			int width, int contentWidth) {
		int cursor = 0;
		int baseY = contentTop + CONTENT_PAD - (int) Math.round(scroll);
		int right = left + width;

		// Device selector.
		int labelY = baseY + cursor;
		drawText(graphics, left, labelY, width, Component.translatable("voicesorcery.settings.device_selector"),
				UiKit.COLOR_MUTED);
		cursor += 10;
		int selectorY = baseY + cursor;
		selectorRect = new Rect(left, selectorY, width, 18);
		MicrophoneDevice activeDevice = controller.activeMicrophoneDevice();
		Component selectedLabel = activeDevice == null
				? Component.translatable("voicesorcery.settings.device_auto")
				: activeDevice.isDefault()
						? Component.translatable("voicesorcery.settings.device_default", activeDevice.displayName())
						: Component.literal(activeDevice.displayName());
		boolean selectorHover = selectorRect.contains(mouseX, mouseY) && viewport.contains(mouseX, mouseY);
		UiKit.box(graphics, selectorRect.x(), selectorRect.y(), selectorRect.width(), selectorRect.height(),
				selectorHover ? UiKit.COLOR_CARD_HOVER : UiKit.COLOR_FIELD,
				popupOpen ? UiKit.COLOR_ACCENT : UiKit.COLOR_BORDER);
		String selectorText = UiKit.fit(this.font, selectedLabel, Math.max(0, width - 20));
		graphics.drawString(this.font, selectorText, left + 5, selectorY + 5, UiKit.COLOR_TEXT, false);
		String chevron = popupOpen ? "^" : "v";
		graphics.drawString(this.font, chevron, right - 4 - this.font.width(chevron), selectorY + 5,
				UiKit.COLOR_ACCENT, false);
		registerHit(selectorRect, true, () -> {
			popupOpen = !popupOpen;
			popupScroll = 0;
		});
		cursor += 20;

		// Refresh and Test buttons.
		int gap = 3;
		int refreshWidth = Math.min(88, Math.max(54, width / 3));
		int testWidth = Math.max(0, width - refreshWidth - gap);
		boolean refreshing = controller.microphoneRefreshPending();
		int buttonY = baseY + cursor;
		drawButton(graphics, mouseX, mouseY, left, buttonY, refreshWidth, 18,
				Component.translatable(refreshing ? "voicesorcery.settings.refreshing" : "voicesorcery.settings.refresh"),
				!refreshing, controller::refreshMicrophoneDevices, true);
		boolean testing = controller.calibrationPending();
		drawButton(graphics, mouseX, mouseY, left + refreshWidth + gap, buttonY, testWidth, 18,
				Component.translatable(testing ? "voicesorcery.settings.stop_test" : "voicesorcery.settings.test_microphone"),
				true, testing ? controller::stopMicrophoneTest : controller::testMicrophone, true);
		cursor += 21;

		// Device notice (missing saved device fallback or device switch notice).
		Component notice = controller.microphoneNotice();
		if (notice != null) {
			int noticeY = baseY + cursor;
			int lines = drawWrapped(graphics, left, noticeY, width, notice,
					controller.savedMicrophoneMissing() ? UiKit.COLOR_WARNING : UiKit.COLOR_ACCENT, 2);
			cursor += lines * 10 + 2;
		}

		// Microphone test status, live meter/waveform, and readable result.
		cursor += drawTestStatus(graphics, left, baseY + cursor, width);

		// Compact status rows.
		Badge modeBadge = new Badge(controller.mode().label().getString(),
				controller.mode() == CastInputMode.VOICE ? UiKit.COLOR_GOOD : UiKit.COLOR_INFO);
		drawStatusRow(graphics, left, baseY + cursor, width, Component.translatable("voicesorcery.settings.status_mode"),
				modeBadge);
		cursor += 12;

		boolean capturing = controller.voiceService().isRunning();
		Badge captureBadge = capturing
				? new Badge(Component.translatable("voicesorcery.settings.input_active").getString(), UiKit.COLOR_GOOD)
				: new Badge(Component.translatable("voicesorcery.settings.input_inactive").getString(), UiKit.COLOR_MUTED);
		drawStatusRow(graphics, left, baseY + cursor, width,
				Component.translatable("voicesorcery.settings.status_capture"), captureBadge);
		cursor += 12;
		if (capturing) {
			Component description = Component.literal(controller.voiceService().mixerDescription());
			drawText(graphics, left + 4, baseY + cursor, width - 4, description, UiKit.COLOR_MUTED);
			cursor += 10;
		}

		Badge hostBadge = hostRecognitionBadge();
		drawStatusRow(graphics, left, baseY + cursor, width,
				Component.translatable("voicesorcery.settings.status_host"), hostBadge);
		cursor += 12;
		int hostLines = drawWrapped(graphics, left + 4, baseY + cursor, Math.max(0, width - 4),
				Component.translatable("voicesorcery.settings.host_explanation"), UiKit.COLOR_MUTED, 2);
		cursor += hostLines * 10 + 4;

		// Device details: friendly detail plus raw ID only in this troubleshooting area.
		if (activeDevice != null) {
			Component detail = activeDevice.detail().isBlank()
					? Component.literal("OpenAL")
					: Component.literal(activeDevice.detail());
			drawText(graphics, left, baseY + cursor, width,
					Component.translatable("voicesorcery.settings.device_details", detail), UiKit.COLOR_MUTED);
			cursor += 10;
			drawText(graphics, left, baseY + cursor, width,
					Component.translatable("voicesorcery.settings.device_id", activeDevice.id()), UiKit.COLOR_MUTED);
			cursor += 10;
		} else {
			int hintLines = drawWrapped(graphics, left, baseY + cursor, width,
					Component.translatable("voicesorcery.settings.device_auto_hint"), UiKit.COLOR_MUTED, 2);
			cursor += hintLines * 10;
		}
		return cursor + CONTENT_PAD;
	}

	private int drawTestStatus(GuiGraphics graphics, int left, int y, int width) {
		Badge testBadge = testBadge();
		int consumed = 0;
		drawStatusRow(graphics, left, y, width, Component.translatable("voicesorcery.settings.test_label"), testBadge);
		consumed += 12;
		if (controller.calibrationPending()) {
			int visualY = y + consumed;
			drawWaveform(graphics, left, visualY, width);
			consumed += 38;
		}
		Component detail = testDetail();
		int lines = drawWrapped(graphics, left + 2, y + consumed, Math.max(0, width - 2), detail, testDetailColor(), 2);
		consumed += lines * 10 + 3;
		return consumed;
	}

	private void drawWaveform(GuiGraphics graphics, int x, int y, int width) {
		int boxHeight = 28;
		UiKit.box(graphics, x, y, width, boxHeight, UiKit.COLOR_FIELD, UiKit.COLOR_BORDER_MUTED);
		double[] levels = controller.voiceService().recentLevels();
		int centerY = y + boxHeight / 2;
		if (width > 6 && levels.length > 0) {
			float step = (width - 4) / (float) levels.length;
			for (int i = 0; i < levels.length; i++) {
				int bx = x + 2 + Math.round(i * step);
				int bw = Math.max(1, Math.round(step) - 1);
				double level = Math.max(0.0, Math.min(1.0, levels[i]));
				int half = (int) Math.round(level * (boxHeight / 2.0 - 3.0));
				if (half <= 0) {
					graphics.fill(bx, centerY, bx + bw, centerY + 1, 0xFF2A2540);
				} else {
					graphics.fill(bx, centerY - half, bx + bw, centerY + half + 1, UiKit.COLOR_INFO);
				}
			}
		}
		int barY = y + boxHeight + 3;
		graphics.fill(x, barY, x + width, barY + 4, UiKit.COLOR_FIELD);
		double live = Math.max(0.0, Math.min(1.0, controller.voiceService().liveLevel()));
		int fillWidth = (int) Math.round(live * width);
		if (fillWidth > 0) {
			graphics.fill(x, barY, x + fillWidth, barY + 4, UiKit.COLOR_GOOD);
		}
	}

	private Badge hostRecognitionBadge() {
		if (!VoiceClientState.known()) {
			return new Badge(Component.translatable("voicesorcery.settings.host_checking").getString(), UiKit.COLOR_MUTED);
		}
		if (VoiceClientState.available()) {
			return new Badge(Component.translatable("voicesorcery.settings.host_ready").getString(), UiKit.COLOR_GOOD);
		}
		return new Badge(Component.translatable("voicesorcery.settings.host_unavailable").getString(), UiKit.COLOR_WARNING);
	}

	private Badge testBadge() {
		if (controller.calibrationPending()) {
			return new Badge(Component.translatable("voicesorcery.settings.test_pending").getString(), UiKit.COLOR_ACCENT);
		}
		VoiceCalibration.Result result = controller.lastCalibration();
		if (result == null || "not_tested".equals(result.errorCode())) {
			return new Badge(Component.translatable("voicesorcery.settings.test_not_run").getString(), UiKit.COLOR_MUTED);
		}
		if (result.usable()) {
			return new Badge(Component.translatable("voicesorcery.settings.test_pass").getString(), UiKit.COLOR_GOOD);
		}
		if ("too_quiet".equals(result.errorCode()) || "empty".equals(result.errorCode())) {
			return new Badge(Component.translatable("voicesorcery.settings.test_silence").getString(), UiKit.COLOR_WARNING);
		}
		if ("stopped".equals(result.errorCode())) {
			return new Badge(Component.translatable("voicesorcery.settings.test_stopped").getString(), UiKit.COLOR_MUTED);
		}
		return new Badge(Component.translatable("voicesorcery.settings.test_error").getString(), UiKit.COLOR_BAD);
	}

	private int testDetailColor() {
		if (controller.calibrationPending()) {
			return UiKit.COLOR_ACCENT;
		}
		VoiceCalibration.Result result = controller.lastCalibration();
		if (result == null || "not_tested".equals(result.errorCode())) {
			return UiKit.COLOR_MUTED;
		}
		if (result.usable()) {
			return UiKit.COLOR_MUTED;
		}
		if ("too_quiet".equals(result.errorCode()) || "empty".equals(result.errorCode())
				|| "clipped".equals(result.errorCode())) {
			return UiKit.COLOR_WARNING;
		}
		if ("stopped".equals(result.errorCode())) {
			return UiKit.COLOR_MUTED;
		}
		return UiKit.COLOR_BAD;
	}

	private Component testDetail() {
		if (controller.calibrationPending()) {
			return Component.translatable("voicesorcery.settings.calibrating");
		}
		VoiceCalibration.Result result = controller.lastCalibration();
		if (result == null || "not_tested".equals(result.errorCode())) {
			return Component.translatable("voicesorcery.settings.test_not_run_hint");
		}
		if (result.usable()) {
			return Component.translatable("voicesorcery.settings.calibration_ok",
					String.format(Locale.ROOT, "%.4f", result.noiseFloor()),
					String.format(Locale.ROOT, "%.4f", result.rms()),
					result.peak());
		}
		String code = result.errorCode() == null ? "" : result.errorCode();
		return switch (code) {
			case "too_quiet", "empty" -> Component.translatable("voicesorcery.settings.test_silence_detail");
			case "no_device" -> Component.translatable("voicesorcery.settings.test_open_error_detail");
			case "clipped" -> Component.translatable("voicesorcery.settings.test_clipped_detail");
			case "stopped" -> Component.translatable("voicesorcery.settings.test_stopped_detail");
			default -> Component.translatable("voicesorcery.settings.calibration_failed",
					CastInputController.errorText(code));
		};
	}

	private int renderCastingPage(GuiGraphics graphics, int mouseX, int mouseY, int left, int contentTop,
			int width) {
		int cursor = 0;
		int baseY = contentTop + CONTENT_PAD - (int) Math.round(scroll);

		boolean voice = controller.mode() == CastInputMode.VOICE;
		drawStatusRow(graphics, left, baseY + cursor, width,
				Component.translatable("voicesorcery.settings.status_mode"),
				new Badge(controller.mode().label().getString(), voice ? UiKit.COLOR_GOOD : UiKit.COLOR_INFO));
		cursor += 12;
		int modeHintLines = drawWrapped(graphics, left + 2, baseY + cursor, Math.max(0, width - 2),
				Component.translatable(voice
						? "voicesorcery.settings.voice_mode_hint" : "voicesorcery.settings.keyboard_mode_hint"),
				UiKit.COLOR_MUTED, 2);
		cursor += modeHintLines * 10 + 4;

		drawButton(graphics, mouseX, mouseY, left, baseY + cursor, width, 20,
				Component.translatable(voice
						? "voicesorcery.settings.switch_to_keyboard" : "voicesorcery.settings.switch_to_voice"),
				true, controller::toggleMode, true);
		cursor += 23;

		drawButton(graphics, mouseX, mouseY, left, baseY + cursor, width, 20,
				Component.translatable(controller.config().shoutToggle()
						? "voicesorcery.settings.shout_toggle_on"
						: "voicesorcery.settings.shout_toggle_off"),
				true, () -> {
					controller.config().setShoutToggle(!controller.config().shoutToggle());
					if (!controller.config().shoutToggle()) {
						controller.setShoutToggled(false);
					}
				}, true);
		cursor += 25;

		CastInputController.PageEntry selected = controller.selectedPage();
		String selectedName = selected == null
				? Component.translatable("voicesorcery.settings.selected_page_none").getString()
				: selected.name().getString();
		drawStatusRow(graphics, left, baseY + cursor, width,
				Component.translatable("voicesorcery.settings.status_selected_page"),
				new Badge(selectedName, selected == null ? UiKit.COLOR_WARNING : UiKit.COLOR_TEXT));
		cursor += 12;
		int selectedHintLines = drawWrapped(graphics, left + 2, baseY + cursor, Math.max(0, width - 2),
				Component.translatable("voicesorcery.settings.selected_page_hint"), UiKit.COLOR_MUTED, 2);
		cursor += selectedHintLines * 10 + 7;

		// Own key-help card so help text can never overlap buttons.
		List<Component> keyLines = new ArrayList<>();
		keyLines.add(keyHelpLine("key.voicesorcery.radial", Keybinds.RADIAL));
		keyLines.add(keyHelpLine("key.voicesorcery.cycle", Keybinds.CYCLE));
		keyLines.add(keyHelpLine("key.voicesorcery.toggle_mode", Keybinds.TOGGLE_MODE));
		keyLines.add(keyHelpLine("key.voicesorcery.settings", Keybinds.SETTINGS));
		keyLines.add(keyHelpLine("key.voicesorcery.shout", Keybinds.SHOUT));
		int boxY = baseY + cursor;
		int boxHeight = 6 + 10 + 2 + keyLines.size() * 10 + 10;
		UiKit.box(graphics, left, boxY, width, boxHeight, UiKit.COLOR_CARD, UiKit.COLOR_BORDER_MUTED);
		graphics.drawString(this.font, Component.translatable("voicesorcery.settings.key_help_title"),
				left + 6, boxY + 5, UiKit.COLOR_ACCENT, false);
		int lineY = boxY + 17;
		for (Component line : keyLines) {
			graphics.drawString(this.font, UiKit.fit(this.font, line, Math.max(0, width - 12)), left + 6, lineY,
					UiKit.COLOR_TEXT, false);
			lineY += 10;
		}
		graphics.drawString(this.font, UiKit.fit(this.font,
				Component.translatable("voicesorcery.settings.cast_hint"), Math.max(0, width - 12)),
				left + 6, lineY, UiKit.COLOR_MUTED, false);
		cursor += boxHeight;
		return cursor + CONTENT_PAD;
	}

	private Component keyHelpLine(String descriptionKey, @Nullable KeyMapping mapping) {
		String key = mapping == null ? "?" : mapping.getTranslatedKeyMessage().getString();
		return Component.translatable("voicesorcery.settings.key_help_line", key,
				Component.translatable(descriptionKey));
	}

	private int renderSpokenNamesPage(GuiGraphics graphics, int mouseX, int mouseY, int left, int contentTop,
			int width) {
		int cursor = 0;
		int baseY = contentTop + CONTENT_PAD - (int) Math.round(scroll);
		int aliasCount = VoiceClientState.aliases().size();
		Component countLine = Component.translatable("voicesorcery.settings.spoken_names_line", aliasCount);
		graphics.drawString(this.font, UiKit.fit(this.font, countLine, width), left, baseY + cursor,
				UiKit.COLOR_TEXT, false);
		cursor += 12;
		int explanationLines = drawWrapped(graphics, left + 2, baseY + cursor, Math.max(0, width - 2),
				Component.translatable("voicesorcery.settings.spoken_names_explanation"), UiKit.COLOR_MUTED, 4);
		cursor += explanationLines * 10 + 8;

		boolean canEdit = canEditCantrip();
		drawButton(graphics, mouseX, mouseY, left, baseY + cursor, width, 20,
				Component.translatable(cantripButtonKey()), canEdit, this::openCantripAlias, true);
		cursor += 24;
		if (!canEdit) {
			int lockedLines = drawWrapped(graphics, left + 2, baseY + cursor, Math.max(0, width - 2),
					Component.translatable("voicesorcery.settings.cantrip_locked"), UiKit.COLOR_MUTED, 2);
			cursor += lockedLines * 10;
		}
		return cursor + CONTENT_PAD;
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

	private void openCantripAlias() {
		if (!canEditCantrip()) {
			return;
		}
		if (this.minecraft != null) {
			this.minecraft.setScreen(new RecordIncantationScreen(this, PlayerProgress.CANTRIP_PAGE_ID, "Flick Cantrip"));
		}
	}

	private record RowEntry(@Nullable MicrophoneDevice device, Component label, String detail) {
	}

	private List<RowEntry> deviceEntries() {
		List<RowEntry> entries = new ArrayList<>();
		entries.add(new RowEntry(null, Component.translatable("voicesorcery.settings.device_auto"),
				Component.translatable("voicesorcery.settings.device_auto_detail").getString()));
		for (MicrophoneDevice device : controller.microphoneDevices()) {
			Component label = device.isDefault()
					? Component.translatable("voicesorcery.settings.device_default", device.displayName())
					: Component.literal(device.displayName());
			entries.add(new RowEntry(device, label, device.detail()));
		}
		return entries;
	}

	private int popupRowHeight() {
		return 14;
	}

	private int popupAvailableHeight(int contentTop, int contentBottom) {
		if (selectorRect.height() <= 0) {
			return Math.max(popupRowHeight(), contentBottom - contentTop);
		}
		int below = contentBottom - (selectorRect.bottom() + 1) - 2;
		int above = selectorRect.y() - 1 - contentTop - 2;
		return Math.max(0, Math.max(below, above));
	}

	private boolean popupPlaceBelow(int contentTop, int contentBottom) {
		int below = contentBottom - (selectorRect.bottom() + 1) - 2;
		int above = selectorRect.y() - 1 - contentTop - 2;
		if (below >= above) {
			return true;
		}
		return below >= popupRowHeight() * 2 && selectorRect.y() < contentTop + selectorRect.height() + 24;
	}

	private int popupVisibleRows(int entryCount) {
		if (selectorRect.height() <= 0) {
			return Math.max(1, entryCount);
		}
		// Caller re-renders with current layout; compute from the stored popup geometry if present.
		int available = popupRect.height() > 0 ? popupRect.height() : 14 * 6;
		int rows = Math.max(1, available / popupRowHeight());
		return Math.max(1, Math.min(entryCount, rows));
	}

	private void renderPopup(GuiGraphics graphics, int mouseX, int mouseY, int contentLeft, int contentTop,
			int contentBottom) {
		if (selectorRect.width() <= 0) {
			popupOpen = false;
			return;
		}
		List<RowEntry> entries = deviceEntries();
		int available = popupAvailableHeight(contentTop, contentBottom);
		int rowHeight = popupRowHeight();
		int maxRows = Math.max(1, available / rowHeight);
		int maxRowsWithoutIndicator = Math.max(1, maxRows);
		boolean needsIndicator = entries.size() > maxRowsWithoutIndicator;
		if (needsIndicator) {
			maxRows = Math.max(1, (available - 10) / rowHeight);
			needsIndicator = entries.size() > maxRows;
		}
		int maxPopupScroll = Math.max(0, entries.size() - maxRows);
		popupScroll = Math.max(0, Math.min(maxPopupScroll, popupScroll));
		int indicatorHeight = needsIndicator ? 10 : 0;
		int popupHeight = maxRows * rowHeight + indicatorHeight;
		int popupX = selectorRect.x();
		int popupWidth = selectorRect.width();
		boolean placeBelow = popupPlaceBelow(contentTop, contentBottom);
		int popupY = placeBelow
				? selectorRect.bottom() + 1
				: selectorRect.y() - popupHeight - 1;
		popupY = Math.max(contentTop, Math.min(contentBottom - popupHeight, popupY));
		popupRect = new Rect(popupX, popupY, popupWidth, popupHeight);
		UiKit.box(graphics, popupX, popupY, popupWidth, popupHeight, UiKit.COLOR_BG, UiKit.COLOR_ACCENT);
		MicrophoneDevice activeDevice = controller.activeMicrophoneDevice();
		for (int row = 0; row < maxRows; row++) {
			int index = popupScroll + row;
			if (index >= entries.size()) {
				break;
			}
			RowEntry entry = entries.get(index);
			Rect rowRect = new Rect(popupX + 1, popupY + row * rowHeight, popupWidth - 2, rowHeight);
			boolean selected = entry.device() == null
					? activeDevice == null
					: activeDevice != null && activeDevice.id().equals(entry.device().id());
			boolean hover = rowRect.contains(mouseX, mouseY);
			int fill = selected ? UiKit.COLOR_SELECTED : hover ? UiKit.COLOR_CARD_HOVER : UiKit.COLOR_BG;
			graphics.fill(rowRect.x(), rowRect.y(), rowRect.right(), rowRect.bottom(), fill);
			String detail = UiKit.fit(this.font, entry.detail(), Math.max(0, popupWidth / 3));
			int detailWidth = this.font.width(detail);
			int labelMax = Math.max(0, popupWidth - 12 - detailWidth - 6);
			String label = UiKit.fit(this.font, entry.label(), labelMax);
			int textColor = selected ? UiKit.COLOR_ACCENT : UiKit.COLOR_TEXT;
			graphics.drawString(this.font, label, popupX + 5, rowRect.y() + 3, textColor, false);
			if (detailWidth > 0 && detailWidth < popupWidth / 2) {
				graphics.drawString(this.font, detail, popupX + popupWidth - 5 - detailWidth, rowRect.y() + 3,
						UiKit.COLOR_MUTED, false);
			}
			final RowEntry choice = entry;
			registerHit(rowRect, false, () -> {
				if (choice.device() == null) {
					controller.selectMicrophoneDevice(null, null);
				} else {
					controller.selectMicrophoneDevice(controller.activeMicrophoneBackendId(), choice.device().id());
				}
				popupOpen = false;
				popupScroll = 0;
			});
		}
		if (needsIndicator) {
			int shownEnd = Math.min(entries.size(), popupScroll + maxRows);
			Component indicator = Component.translatable("voicesorcery.settings.device_list_range",
					popupScroll + 1, shownEnd, entries.size());
			String text = UiKit.fit(this.font, indicator, Math.max(0, popupWidth - 8));
			graphics.drawString(this.font, text, popupX + Math.max(4, (popupWidth - this.font.width(text)) / 2),
					popupY + maxRows * rowHeight + 1, UiKit.COLOR_MUTED, false);
		}
	}

	private void drawStatusRow(GuiGraphics graphics, int x, int y, int width, Component label, Badge badge) {
		String labelText = UiKit.fit(this.font, label, Math.max(0, width - 34));
		graphics.drawString(this.font, labelText, x, y, UiKit.COLOR_MUTED, false);
		int labelWidth = this.font.width(labelText);
		int maxValueWidth = Math.max(0, width - labelWidth - 6);
		String valueText = UiKit.fit(this.font, badge.text(), Math.max(0, maxValueWidth - 6));
		int badgeWidth = Math.min(width, this.font.width(valueText) + 6);
		int badgeX = x + width - badgeWidth;
		UiKit.box(graphics, badgeX, y - 1, badgeWidth, 10, UiKit.COLOR_CARD, badge.color());
		graphics.drawString(this.font, valueText, badgeX + 3, y, badge.color(), false);
	}

	private void drawButton(GuiGraphics graphics, int mouseX, int mouseY, int x, int y, int width, int height,
			Component label, boolean enabled, Runnable action, boolean clippedToContent) {
		if (width <= 0 || height <= 0) {
			return;
		}
		boolean hover = enabled && mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
		if (clippedToContent && !viewport.contains(mouseX, mouseY)) {
			hover = false;
		}
		int fill = !enabled ? UiKit.COLOR_CARD : hover ? UiKit.COLOR_CARD_HOVER : UiKit.COLOR_CARD;
		int border = !enabled ? UiKit.COLOR_BORDER_MUTED : hover ? UiKit.COLOR_ACCENT : UiKit.COLOR_BORDER;
		int textColor = !enabled ? UiKit.COLOR_MUTED : hover ? UiKit.COLOR_ACCENT : UiKit.COLOR_TEXT;
		UiKit.box(graphics, x, y, width, height, fill, border);
		String text = UiKit.fit(this.font, label, Math.max(0, width - 6));
		graphics.drawString(this.font, text, x + Math.max(0, (width - this.font.width(text)) / 2),
				y + Math.max(0, (height - 8) / 2), textColor, false);
		if (enabled) {
			registerHit(new Rect(x, y, width, height), clippedToContent, action);
		}
	}

	private void drawText(GuiGraphics graphics, int x, int y, int width, Component text, int color) {
		graphics.drawString(this.font, UiKit.fit(this.font, text, width), x, y, color, false);
	}

	private int drawWrapped(GuiGraphics graphics, int x, int y, int width, Component text, int color, int maxLines) {
		int next = UiKit.drawWrapped(graphics, this.font, text, x, y, Math.max(20, width), color, maxLines);
		return Math.max(0, (next - y) / 10);
	}

	private void registerHit(Rect rect, boolean clippedToContent, Runnable action) {
		if (rect.width() <= 0 || rect.height() <= 0) {
			return;
		}
		if (clippedToContent
				&& (rect.bottom() <= viewport.y() || rect.y() >= viewport.bottom())) {
			return;
		}
		hitRegions.add(new HitRegion(rect, clippedToContent, action));
	}
}
