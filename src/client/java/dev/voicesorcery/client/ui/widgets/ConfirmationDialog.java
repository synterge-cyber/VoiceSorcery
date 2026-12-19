package dev.voicesorcery.client.ui.widgets;

import java.util.function.Consumer;

import dev.voicesorcery.client.ui.ArcaneTableScreen;
import dev.voicesorcery.client.ui.layout.TableStyle;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.layouts.FrameLayout;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/** Modal confirmation/rename/name dialog rendered inside the Arcane Table screen. */
public final class ConfirmationDialog {
	private final Component title;
	private final Component message;
	private final Component confirmLabel;
	private final boolean withNameInput;
	private final String initialName;
	private final Component nameHint;
	private final Consumer<String> onConfirm;
	private @Nullable EditBox nameBox;
	private @Nullable Button confirmButton;

	public ConfirmationDialog(Component title, Component message, Component confirmLabel, Consumer<String> onConfirm) {
		this(title, message, confirmLabel, false, "", Component.empty(), onConfirm);
	}

	public ConfirmationDialog(
			Component title,
			Component message,
			Component confirmLabel,
			boolean withNameInput,
			String initialName,
			Component nameHint,
			Consumer<String> onConfirm
	) {
		this.title = title;
		this.message = message;
		this.confirmLabel = confirmLabel;
		this.withNameInput = withNameInput;
		this.initialName = initialName == null ? "" : initialName;
		this.nameHint = nameHint == null ? Component.empty() : nameHint;
		this.onConfirm = onConfirm;
	}

	public void build(ArcaneTableScreen screen) {
		Font font = screen.getFont();
		int panelWidth = Math.min(TableStyle.DIALOG_MAX_WIDTH,
				Math.max(0, screen.width - 2 * TableStyle.PAD));
		int contentWidth = Math.max(0, panelWidth - 2 * TableStyle.CARD_PAD);

		TableTextWidget titleWidget = TableTextWidget.singleLine(font, title, contentWidth, UiKit.COLOR_ACCENT);
		TableTextWidget messageWidget = TableTextWidget.wrapped(font, message, contentWidth, UiKit.COLOR_TEXT, 3);

		LinearLayout content = LinearLayout.vertical().spacing(TableStyle.GAP);
		content.addChild(titleWidget);
		content.addChild(messageWidget);

		TableTextWidget hintWidget = null;
		if (withNameInput) {
			nameBox = new EditBox(font, 0, 0, contentWidth, TableStyle.FIELD_HEIGHT,
					Component.translatable("voicesorcery.table.dialog.name"));
			nameBox.setMaxLength(32);
			nameBox.setValue(initialName);
			nameBox.setHint(nameHint);
			nameBox.setResponder(value -> updateConfirmState());
			content.addChild(nameBox);
			if (!nameHint.getString().isEmpty()) {
				hintWidget = TableTextWidget.singleLine(font, nameHint, contentWidth, UiKit.COLOR_MUTED);
				content.addChild(hintWidget);
			}
		} else {
			nameBox = null;
		}

		int buttonWidth = Math.max(0, (contentWidth - TableStyle.GAP) / 2);
		LinearLayout actionRow = LinearLayout.horizontal().spacing(TableStyle.GAP);
		confirmButton = Button.builder(confirmLabel, button -> {
			String value = nameBox == null ? "" : nameBox.getValue();
			Consumer<String> action = onConfirm;
			screen.closeDialog();
			if (action != null) {
				action.accept(value);
			}
		}).bounds(0, 0, buttonWidth, TableStyle.FIELD_HEIGHT).build();
		Button cancelButton = Button.builder(Component.translatable("voicesorcery.table.dialog.cancel"),
				button -> screen.closeDialog())
				.bounds(0, 0, buttonWidth, TableStyle.FIELD_HEIGHT).build();
		actionRow.addChild(confirmButton);
		actionRow.addChild(cancelButton);
		actionRow.arrangeElements();
		content.addChild(actionRow);
		content.arrangeElements();

		int panelHeight = Math.min(content.getHeight() + 2 * TableStyle.CARD_PAD,
				Math.max(0, screen.height - 2 * TableStyle.PAD));
		TableCardWidget background = new TableCardWidget(0, 0, panelWidth, panelHeight,
				Component.translatable("voicesorcery.table.title"),
				(graphics, renderFont, x, y, w, h) -> {
				});
		background.setColors(UiKit.COLOR_BG, UiKit.COLOR_ACCENT);

		FrameLayout panel = new FrameLayout();
		panel.setMinDimensions(panelWidth, panelHeight);
		panel.addChild(background);
		panel.addChild(content);
		panel.arrangeElements();
		FrameLayout.centerInRectangle(panel, 0, 0, screen.width, screen.height);
		screen.setDialogPanel(panel.getX(), panel.getY(), panel.getWidth(), panel.getHeight());

		screen.addTableWidget(background);
		screen.addTableWidget(titleWidget);
		screen.addTableWidget(messageWidget);
		if (nameBox != null) {
			screen.addTableWidget(nameBox);
		}
		if (hintWidget != null) {
			screen.addTableWidget(hintWidget);
		}
		screen.addTableWidget(cancelButton);
		screen.addTableWidget(confirmButton);
		updateConfirmState();
		if (nameBox != null) {
			screen.focusWidget(nameBox);
			nameBox.setCursorPosition(initialName.length());
		} else {
			screen.focusWidget(confirmButton);
		}
	}

	private void updateConfirmState() {
		if (confirmButton == null) {
			return;
		}
		if (withNameInput) {
			confirmButton.active = nameBox != null && !nameBox.getValue().trim().isEmpty();
		}
	}

	/** Legacy direct-card renderer retained for callers outside the normal screen path. */
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta, int panelLeft, int panelTop,
			int panelWidth, int panelHeight) {
		UiKit.box(graphics, panelLeft, panelTop, panelWidth, panelHeight, UiKit.COLOR_BG, UiKit.COLOR_ACCENT);
		Font font = net.minecraft.client.Minecraft.getInstance().font;
		graphics.drawString(font, UiKit.fit(font, title, panelWidth - 24), panelLeft + 12, panelTop + 12,
				UiKit.COLOR_ACCENT, false);
		UiKit.drawWrapped(graphics, font, message, panelLeft + 12, panelTop + 28, panelWidth - 24,
				UiKit.COLOR_TEXT, 3);
		if (withNameInput && !nameHint.getString().isEmpty()) {
			graphics.drawString(font, UiKit.fit(font, nameHint, panelWidth - 40), panelLeft + 20, panelTop + 99,
					UiKit.COLOR_MUTED, false);
		}
	}
}
