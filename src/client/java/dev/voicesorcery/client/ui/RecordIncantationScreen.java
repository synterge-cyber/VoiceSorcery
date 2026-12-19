package dev.voicesorcery.client.ui;

import java.util.UUID;

import dev.voicesorcery.client.VoiceClientState;
import dev.voicesorcery.client.ui.widgets.UiKit;
import dev.voicesorcery.network.VoiceAliasC2S;
import dev.voicesorcery.network.VoiceAliasResultS2C;
import dev.voicesorcery.voice.SpokenNames;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * Edits a page's spoken name. The display name stays free text; the spoken
 * name is one to three real dictionary words validated by the server and is
 * what the host speech service listens for. No microphone recording is needed.
 */
public final class RecordIncantationScreen extends Screen {
	private static final int COLOR_ERROR = 0xFFE05A5A;

	private final @Nullable Screen parent;
	private final UUID pageId;
	private final String pageName;
	private @Nullable EditBox aliasField;
	private @Nullable String draftAlias;
	private @Nullable Component statusMessage;
	private boolean statusGood;
	private boolean pending;

	public RecordIncantationScreen(@Nullable Screen parent, UUID pageId, String pageName) {
		super(Component.translatable("voicesorcery.alias.title"));
		this.parent = parent;
		this.pageId = pageId;
		this.pageName = pageName == null ? "" : pageName;
	}

	@Override
	protected void init() {
		int panelWidth = Math.min(this.width - 20, 390);
		int panelHeight = Math.min(this.height - 20, 210);
		int panelLeft = (this.width - panelWidth) / 2;
		int panelTop = (this.height - panelHeight) / 2;
		int contentLeft = panelLeft + 14;
		int contentWidth = panelWidth - 28;
		clearWidgets();
		if (draftAlias == null) {
			String current = VoiceClientState.alias(pageId);
			draftAlias = current == null ? "" : current;
		}
		EditBox field = new EditBox(this.font, contentLeft, panelTop + 72, contentWidth, 20,
				Component.translatable("voicesorcery.alias.field"));
		field.setMaxLength(SpokenNames.MAX_LENGTH);
		field.setValue(draftAlias);
		field.setHint(Component.translatable("voicesorcery.alias.hint"));
		field.setEditable(!pending);
		field.setResponder(value -> draftAlias = value);
		addRenderableWidget(field);
		this.aliasField = field;

		int buttonY = panelTop + panelHeight - 26;
		int half = (contentWidth - 6) / 2;
		Button save = Button.builder(Component.translatable("voicesorcery.alias.save"), button -> saveAlias())
				.bounds(contentLeft, buttonY, half, 20).build();
		save.active = !pending;
		addRenderableWidget(save);
		Button done = Button.builder(Component.translatable("voicesorcery.alias.done"), button -> returnToParent())
				.bounds(contentLeft + half + 6, buttonY, half, 20).build();
		addRenderableWidget(done);
	}

	private void saveAlias() {
		if (pending) {
			return;
		}
		String value = aliasField == null ? "" : aliasField.getValue();
		draftAlias = value == null ? "" : value.trim();
		pending = true;
		statusMessage = null;
		try {
			net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(
					new VoiceAliasC2S(pageId, draftAlias));
		} catch (RuntimeException exception) {
			pending = false;
			statusGood = false;
			statusMessage = Component.translatable("voicesorcery.alias.error.send_failed");
		}
		init();
	}

	/** Called by the client network receiver with the server's validation result. */
	public void onAliasResult(VoiceAliasResultS2C payload) {
		if (payload == null || pageId == null || !pageId.equals(payload.pageId())) {
			return;
		}
		pending = false;
		statusGood = payload.success();
		if (payload.success()) {
			draftAlias = payload.alias();
			statusMessage = draftAlias.isBlank()
					? Component.translatable("voicesorcery.alias.cleared")
					: Component.translatable("voicesorcery.alias.saved", draftAlias);
		} else {
			statusMessage = errorMessage(payload);
		}
		init();
	}

	private static Component errorMessage(VoiceAliasResultS2C payload) {
		String reason = payload.reason() == null ? "" : payload.reason();
		if ("conflict".equals(reason)) {
			return Component.translatable("voicesorcery.alias.error.conflict",
					payload.conflictName().isBlank() ? "?" : payload.conflictName());
		}
		return Component.translatableWithFallback("voicesorcery.alias.error." + reason,
				"Spoken name rejected: " + reason);
	}

	private void returnToParent() {
		if (this.minecraft != null) {
			this.minecraft.setScreen(parent);
		}
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
		int panelWidth = Math.min(this.width - 20, 390);
		int panelHeight = Math.min(this.height - 20, 210);
		int panelLeft = (this.width - panelWidth) / 2;
		int panelTop = (this.height - panelHeight) / 2;
		UiKit.box(graphics, panelLeft, panelTop, panelWidth, panelHeight, UiKit.COLOR_BG, UiKit.COLOR_BORDER);
		int x = panelLeft + 14;
		int width = panelWidth - 28;
		int y = panelTop + 9;
		graphics.drawString(this.font, this.title, x, y, UiKit.COLOR_ACCENT, false);
		y += 14;
		graphics.drawString(this.font, UiKit.fit(this.font,
				Component.translatable("voicesorcery.alias.page", pageName), width), x, y, UiKit.COLOR_TEXT, false);
		y += 15;
		y = UiKit.drawWrapped(graphics, this.font, Component.translatable("voicesorcery.alias.explanation"),
				x, y, width, UiKit.COLOR_MUTED, 3);
		graphics.drawString(this.font, Component.translatable("voicesorcery.alias.field"), x, panelTop + 61,
				UiKit.COLOR_MUTED, false);
		y = panelTop + 98;
		if (pending) {
			UiKit.drawWrapped(graphics, this.font, Component.translatable("voicesorcery.alias.saving"),
					x, y, width, UiKit.COLOR_ACCENT, 2);
		} else if (statusMessage != null) {
			UiKit.drawWrapped(graphics, this.font, statusMessage, x, y, width,
					statusGood ? UiKit.COLOR_GOOD : COLOR_ERROR, 3);
		} else {
			UiKit.drawWrapped(graphics, this.font, Component.translatable("voicesorcery.alias.help"),
					x, y, width, UiKit.COLOR_MUTED, 3);
		}
		super.render(graphics, mouseX, mouseY, delta);
	}

	@Override
	public void onClose() {
		returnToParent();
	}
}
