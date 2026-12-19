package dev.voicesorcery.client.ui;

import java.util.List;

import dev.voicesorcery.client.VoiceClientState;
import dev.voicesorcery.client.input.CastInputController;
import dev.voicesorcery.client.input.CastInputMode;
import dev.voicesorcery.client.ui.layout.TableLayout;
import dev.voicesorcery.client.ui.layout.TableStyle;
import dev.voicesorcery.client.ui.widgets.TableCardRow;
import dev.voicesorcery.client.ui.widgets.TableScrollArea;
import dev.voicesorcery.client.ui.widgets.TableTextBlock;
import dev.voicesorcery.client.ui.widgets.TableTextWidget;
import dev.voicesorcery.client.ui.widgets.UiKit;
import dev.voicesorcery.network.TableSyncS2C;
import dev.voicesorcery.progression.PlayerProgress;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.layouts.Layout;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * Minimal onboarding checklist at the Arcane Table: First Attunement, first
 * forge, assigning a spoken name, and casting by voice or switching to keyboard
 * mode. Server state comes from TableSyncS2C; spoken names come from the
 * server's voice-state sync.
 */
public final class GuideTab extends TableTab {
	private enum Status {
		DONE,
		NEXT,
		PENDING,
		READY
	}

	private @Nullable TableScrollArea scrollArea;
	private double scrollOffset;
	private boolean resetScrollOnBuild = true;

	public GuideTab(ArcaneTableScreen screen) {
		super(screen);
	}

	@Override
	String titleKey() {
		return "voicesorcery.table.tab.guide";
	}

	@Override
	void onSync() {
		scrollOffset = 0;
		resetScrollOnBuild = true;
	}

	@Override
	Layout buildContent(int contentWidth, int contentHeight) {
		if (scrollArea != null && !resetScrollOnBuild) {
			scrollOffset = scrollArea.scrollAmount();
		}
		resetScrollOnBuild = false;
		scrollArea = null;

		TableSyncS2C sync = screen.sync();
		if (sync == null || sync.blocked()) {
			return null;
		}
		Font font = screen.getFont();
		int innerWidth = TableLayout.scrollContentWidth(contentWidth);
		LinearLayout content = LinearLayout.vertical().spacing(TableStyle.GAP);
		Component title = Component.translatable("voicesorcery.table.guide.title");
		content.addChild(TableTextWidget.singleLine(font, title, innerWidth, UiKit.COLOR_ACCENT));

		Status step1 = sync.firstAttunementComplete() ? Status.DONE : Status.NEXT;
		boolean hasForged = !sync.pages().isEmpty() || !sync.codex().isEmpty();
		Status step2 = hasForged ? Status.DONE : (sync.firstAttunementComplete() ? Status.NEXT : Status.PENDING);
		boolean hasProfile = hasCompatibleProfile(sync);
		boolean canHaveProfile = sync.cantripEnrolled() || !sync.pages().isEmpty();
		Status step3 = hasProfile ? Status.DONE : (hasForged && canHaveProfile ? Status.NEXT : Status.PENDING);
		boolean canCast = sync.firstAttunementComplete() && canHaveProfile;
		Status step4 = canCast ? Status.READY : Status.PENDING;

		content.addChild(stepCard(font, innerWidth, 1, step1,
				Component.translatable("voicesorcery.table.guide.step1.title"),
				Component.translatable(step1 == Status.DONE
						? "voicesorcery.table.guide.step1.done"
						: "voicesorcery.table.guide.step1.next")));
		content.addChild(stepCard(font, innerWidth, 2, step2,
				Component.translatable("voicesorcery.table.guide.step2.title"),
				Component.translatable(step2 == Status.DONE
						? "voicesorcery.table.guide.step2.done"
						: step2 == Status.NEXT
								? "voicesorcery.table.guide.step2.next"
								: "voicesorcery.table.guide.step2.pending")));
		content.addChild(stepCard(font, innerWidth, 3, step3,
				Component.translatable("voicesorcery.table.guide.step3.title"),
				Component.translatable(step3 == Status.DONE
						? "voicesorcery.table.guide.step3.done"
						: step3 == Status.NEXT
								? "voicesorcery.table.guide.step3.next"
								: "voicesorcery.table.guide.step3.pending")));
		boolean keyboard = currentMode() == CastInputMode.KEYBOARD;
		content.addChild(stepCard(font, innerWidth, 4, step4,
				Component.translatable("voicesorcery.table.guide.step4.title"),
				Component.translatable(step4 == Status.READY
						? (keyboard ? "voicesorcery.table.guide.step4.keyboard"
								: "voicesorcery.table.guide.step4.voice")
						: "voicesorcery.table.guide.step4.pending")));
		boolean advancedUnlocked = "adept".equals(sync.wandTier()) || "masters".equals(sync.wandTier());
		Status step5 = advancedUnlocked ? Status.READY : Status.PENDING;
		content.addChild(stepCard(font, innerWidth, 5, step5,
				Component.translatable("voicesorcery.table.guide.step5.title"),
				Component.translatable(step5 == Status.READY
						? "voicesorcery.table.guide.step5.ready"
						: "voicesorcery.table.guide.step5.pending")));

		scrollArea = new TableScrollArea(Minecraft.getInstance(), content, contentWidth, contentHeight);
		topLevelWidgets.add(scrollArea.container());
		return scrollArea.scrollLayout();
	}

	private TableCardRow stepCard(Font font, int rowWidth, int number, Status status, Component title,
			Component hint) {
		int bodyWidth = TableCardRow.bodyWidth(rowWidth, 0, false);
		Component header = Component.literal(number + ". ").append(title);
		Component statusText = Component.translatable(statusKey(status));
		int statusColor = switch (status) {
			case DONE -> UiKit.COLOR_GOOD;
			case NEXT -> UiKit.COLOR_ACCENT;
			case READY -> UiKit.COLOR_INFO;
			case PENDING -> UiKit.COLOR_MUTED;
		};
		int hintColor = status == Status.DONE ? UiKit.COLOR_MUTED : UiKit.COLOR_TEXT;
		TableTextBlock hintBlock = new TableTextBlock(font, bodyWidth).wrapped(hint, hintColor, 3);
		String statusValue = statusText.getString();
		int titleWidth = Math.max(0, bodyWidth - font.width(statusValue) - TableStyle.GAP);
		String titleValue = UiKit.fit(font, header, titleWidth);
		int bodyHeight = TableStyle.LINE_HEIGHT + 2 + Math.max(0, hintBlock.height());
		int cardHeight = bodyHeight + 2 * TableStyle.CARD_PAD;
		int border = status == Status.NEXT || status == Status.READY ? UiKit.COLOR_ACCENT
				: UiKit.COLOR_BORDER_MUTED;
		TableCardRow row = TableCardRow.create(0, 0, rowWidth, cardHeight, 0, header,
				(graphics, renderFont, x, y, width, height) -> {
					graphics.drawString(renderFont, titleValue, x, y, UiKit.COLOR_TEXT, false);
					graphics.drawString(renderFont, statusValue, x + width - renderFont.width(statusValue), y,
							statusColor, false);
					hintBlock.render(graphics, x, y + TableStyle.LINE_HEIGHT + 2);
				}, List.of());
		row.card().setColors(UiKit.COLOR_CARD, border);
		return row;
	}

	private static String statusKey(Status status) {
		return switch (status) {
			case DONE -> "voicesorcery.table.guide.status.done";
			case NEXT -> "voicesorcery.table.guide.status.next";
			case READY -> "voicesorcery.table.guide.status.ready";
			case PENDING -> "voicesorcery.table.guide.status.pending";
		};
	}

	private static boolean hasCompatibleProfile(@Nullable TableSyncS2C sync) {
		if (sync == null) {
			return false;
		}
		if (sync.cantripEnrolled() && VoiceClientState.hasAlias(PlayerProgress.CANTRIP_PAGE_ID)) {
			return true;
		}
		for (TableSyncS2C.PageView page : sync.pages()) {
			if (VoiceClientState.hasAlias(page.id())) {
				return true;
			}
		}
		return false;
	}

	private static CastInputMode currentMode() {
		CastInputController controller = CastInputController.instance();
		if (controller != null && controller.mode() != null) {
			return controller.mode();
		}
		return CastInputMode.KEYBOARD;
	}

	@Override
	public void doLayout(ScreenRectangle area) {
		if (scrollArea == null) {
			return;
		}
		TableLayout.Rect content = new TableLayout.Rect(area.left(), area.top(), area.width(), area.height());
		scrollArea.setBounds(content);
		scrollArea.setScrollAmount(scrollOffset);
	}
}
