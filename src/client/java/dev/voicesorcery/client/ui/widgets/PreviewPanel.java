package dev.voicesorcery.client.ui.widgets;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import dev.voicesorcery.client.ui.layout.TableStyle;
import dev.voicesorcery.network.ForgePreviewS2C;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/** Server-authoritative Forge preview panel: stats, cost, affordability and error text. */
public final class PreviewPanel {
	private static final int TITLE_GAP = 2;

	private PreviewPanel() {
	}

	public static int measureHeight(Font font, int cardWidth, @Nullable ForgePreviewS2C preview) {
		int contentWidth = Math.max(0, cardWidth - 2 * TableStyle.CARD_PAD);
		return 2 * TableStyle.CARD_PAD + measureContentHeight(font, contentWidth, preview);
	}

	public static int measureContentHeight(Font font, int contentWidth, @Nullable ForgePreviewS2C preview) {
		int width = Math.max(0, contentWidth);
		int cursorY = TableStyle.LINE_HEIGHT + TITLE_GAP;
		if (preview == null) {
			return cursorY + TableStyle.LINE_HEIGHT;
		}
		if (preview.previewAvailable()) {
			cursorY += TableStyle.LINE_HEIGHT * 2;
			if (!preview.powerTier().isEmpty()) {
				cursorY += UiKit.wrappedHeight(font, scalingComponent(preview), width, 2);
			}
			cursorY += TableStyle.LINE_HEIGHT * 2;
			cursorY += UiKit.wrappedHeight(font, timingComponent(preview), width, 2);
			cursorY += UiKit.wrappedHeight(font, effectComponent(preview), width, 3);
			cursorY += UiKit.wrappedHeight(font, metricsComponent(preview), width, 2);
			cursorY += 2;
			cursorY += TableStyle.LINE_HEIGHT;
			cursorY += UiKit.wrappedHeight(font, costComponent(preview), width, 2);
			cursorY += UiKit.wrappedHeight(font, budgetComponent(preview), width, 2);
			cursorY += UiKit.wrappedHeight(font, shoutComponent(preview), width, 2);
			cursorY += TableStyle.LINE_HEIGHT;
			cursorY += 2;
		} else {
			cursorY += 12;
			if (!preview.canInscribe()) {
				cursorY += 12;
			}
		}
		if (!preview.nameError().isEmpty()) {
			cursorY += 11;
		}
		if (!preview.errors().isEmpty()) {
			cursorY += 11;
			Set<String> seen = new HashSet<>();
			for (ForgePreviewS2C.PreviewError error : preview.errors()) {
				if (seen.size() >= 4) {
					break;
				}
				String key = error.code() + "|" + error.detail();
				if (seen.add(key)) {
					cursorY += TableStyle.LINE_HEIGHT;
				}
			}
		}
		return Math.max(0, cursorY);
	}

	/** Bounded full-card renderer kept for callers that draw the panel directly. */
	public static void render(GuiGraphics graphics, Font font, int x, int y, int width, int height,
			@Nullable ForgePreviewS2C preview) {
		UiKit.box(graphics, x, y, width, height, 0x99181624, UiKit.COLOR_BORDER_MUTED);
		int contentWidth = width - 2 * TableStyle.CARD_PAD;
		int contentHeight = height - 2 * TableStyle.CARD_PAD;
		if (contentWidth <= 0 || contentHeight <= 0) {
			return;
		}
		graphics.enableScissor(x, y, x + width, y + height);
		try {
			renderContent(graphics, font, x + TableStyle.CARD_PAD, y + TableStyle.CARD_PAD,
					contentWidth, contentHeight, preview);
		} finally {
			graphics.disableScissor();
		}
	}

	/** Draws only inside the supplied content rectangle and height. */
	public static void renderContent(GuiGraphics graphics, Font font, int x, int y, int width, int height,
			@Nullable ForgePreviewS2C preview) {
		int bottom = y + height;
		int cursorX = x;
		int cursorY = y;
		if (!fits(cursorY, bottom)) {
			return;
		}
		graphics.drawString(font, Component.translatable("voicesorcery.table.forge.preview"), cursorX, cursorY,
				UiKit.COLOR_ACCENT, false);
		cursorY += TableStyle.LINE_HEIGHT + TITLE_GAP;
		if (preview == null) {
			if (fits(cursorY, bottom)) {
				graphics.drawString(font, Component.translatable("voicesorcery.table.preview.loading"), cursorX,
						cursorY, UiKit.COLOR_MUTED, false);
			}
			return;
		}
		int maxWidth = Math.max(0, width);
		if (preview.previewAvailable()) {
			if (fits(cursorY, bottom)) {
				cursorY = StatRow.draw(graphics, font, cursorX, cursorY, maxWidth,
						Component.translatable("voicesorcery.table.preview.weight"),
						String.valueOf(preview.weight()), UiKit.COLOR_MUTED, UiKit.COLOR_TEXT);
			} else {
				cursorY += TableStyle.LINE_HEIGHT;
			}
			if (fits(cursorY, bottom)) {
				cursorY = StatRow.draw(graphics, font, cursorX, cursorY, maxWidth,
						Component.translatable("voicesorcery.table.preview.cast_aether"),
						String.valueOf(preview.castAetherCost()), UiKit.COLOR_MUTED, UiKit.COLOR_TEXT);
			} else {
				cursorY += TableStyle.LINE_HEIGHT;
			}
			if (!preview.powerTier().isEmpty()) {
				Component scaling = scalingComponent(preview);
				int lines = Math.min(2, UiKit.wrappedLineCount(font, scaling, maxWidth));
				if (fits(cursorY, bottom) && lines > 0) {
					int available = Math.min(bottom - cursorY, 2 * TableStyle.LINE_HEIGHT);
					UiKit.drawWrappedBounded(graphics, font, scaling, cursorX, cursorY, maxWidth, available,
							UiKit.COLOR_INFO);
				}
				cursorY += lines * TableStyle.LINE_HEIGHT;
			}
			int voiceChannel = preview.voiceChannelTicks() > 0
					? preview.voiceChannelTicks()
					: preview.channelTicks();
			int voiceCooldown = preview.voiceCooldownTicks() > 0
					? preview.voiceCooldownTicks()
					: preview.cooldownTicks();
			Component channelValue = Component.translatable("voicesorcery.table.preview.channel_voice_value",
					UiKit.seconds(preview.channelTicks()), UiKit.seconds(voiceChannel));
			if (fits(cursorY, bottom)) {
				cursorY = StatRow.draw(graphics, font, cursorX, cursorY, maxWidth,
						Component.translatable("voicesorcery.table.preview.channel"),
						channelValue.getString(), UiKit.COLOR_MUTED, UiKit.COLOR_TEXT);
			} else {
				cursorY += TableStyle.LINE_HEIGHT;
			}
			Component cooldownValue = Component.translatable("voicesorcery.table.preview.cooldown_voice_value",
					UiKit.seconds(preview.cooldownTicks()), UiKit.seconds(voiceCooldown));
			if (fits(cursorY, bottom)) {
				cursorY = StatRow.draw(graphics, font, cursorX, cursorY, maxWidth,
						Component.translatable("voicesorcery.table.preview.cooldown"),
						cooldownValue.getString(), UiKit.COLOR_MUTED, UiKit.COLOR_TEXT);
			} else {
				cursorY += TableStyle.LINE_HEIGHT;
			}
			Component timing = timingComponent(preview);
			int timingLines = Math.min(2, UiKit.wrappedLineCount(font, timing, maxWidth));
			if (fits(cursorY, bottom) && timingLines > 0) {
				int available = Math.min(bottom - cursorY, 2 * TableStyle.LINE_HEIGHT);
				UiKit.drawWrappedBounded(graphics, font, timing, cursorX, cursorY, maxWidth, available,
						UiKit.COLOR_MUTED);
			}
			cursorY += timingLines * TableStyle.LINE_HEIGHT;
			Component summary = effectComponent(preview);
			int summaryLines = Math.min(3, UiKit.wrappedLineCount(font, summary, maxWidth));
			if (fits(cursorY, bottom) && summaryLines > 0) {
				int available = Math.min(bottom - cursorY, 3 * TableStyle.LINE_HEIGHT);
				UiKit.drawWrappedBounded(graphics, font, summary, cursorX, cursorY, maxWidth, available,
						UiKit.COLOR_INFO);
			}
			cursorY += summaryLines * TableStyle.LINE_HEIGHT;
			Component metrics = metricsComponent(preview);
			int metricLines = Math.min(2, UiKit.wrappedLineCount(font, metrics, maxWidth));
			if (fits(cursorY, bottom) && metricLines > 0) {
				int available = Math.min(bottom - cursorY, 2 * TableStyle.LINE_HEIGHT);
				UiKit.drawWrappedBounded(graphics, font, metrics, cursorX, cursorY, maxWidth, available,
						UiKit.COLOR_INFO);
			}
			cursorY += metricLines * TableStyle.LINE_HEIGHT;
			cursorY += 2;
			Component kind = preview.knownSignature()
					? Component.translatable("voicesorcery.table.preview.known_blueprint")
					: Component.translatable("voicesorcery.table.preview.new_blueprint");
			if (fits(cursorY, bottom)) {
				graphics.drawString(font, UiKit.fit(font, kind, maxWidth), cursorX, cursorY,
						preview.knownSignature() ? UiKit.COLOR_INFO : UiKit.COLOR_MUTED, false);
			}
			cursorY += TableStyle.LINE_HEIGHT;
			Component cost = costComponent(preview);
			int costLines = Math.min(2, UiKit.wrappedLineCount(font, cost, maxWidth));
			if (fits(cursorY, bottom) && costLines > 0) {
				int available = Math.min(bottom - cursorY, 2 * TableStyle.LINE_HEIGHT);
				UiKit.drawWrappedBounded(graphics, font, cost, cursorX, cursorY, maxWidth, available,
						UiKit.COLOR_TEXT);
			}
			cursorY += costLines * TableStyle.LINE_HEIGHT;
			Component budget = budgetComponent(preview);
			int budgetLines = Math.min(2, UiKit.wrappedLineCount(font, budget, maxWidth));
			if (fits(cursorY, bottom) && budgetLines > 0) {
				int available = Math.min(bottom - cursorY, 2 * TableStyle.LINE_HEIGHT);
				UiKit.drawWrappedBounded(graphics, font, budget, cursorX, cursorY, maxWidth, available,
						preview.budgetWithin() ? UiKit.COLOR_MUTED : UiKit.COLOR_WARNING);
			}
			cursorY += budgetLines * TableStyle.LINE_HEIGHT;
			Component shout = shoutComponent(preview);
			int shoutLines = Math.min(2, UiKit.wrappedLineCount(font, shout, maxWidth));
			if (fits(cursorY, bottom) && shoutLines > 0) {
				int available = Math.min(bottom - cursorY, 2 * TableStyle.LINE_HEIGHT);
				UiKit.drawWrappedBounded(graphics, font, shout, cursorX, cursorY, maxWidth, available,
						preview.shoutAvailable() ? UiKit.COLOR_INFO : UiKit.COLOR_MUTED);
			}
			cursorY += shoutLines * TableStyle.LINE_HEIGHT;
			Component affordability = preview.affordable()
					? Component.translatable("voicesorcery.table.preview.affordable")
					: Component.translatable("voicesorcery.table.preview.not_affordable");
			if (fits(cursorY, bottom)) {
				graphics.drawString(font, UiKit.fit(font, affordability, maxWidth), cursorX, cursorY,
						preview.affordable() ? UiKit.COLOR_GOOD : UiKit.COLOR_BAD, false);
			}
			cursorY += TableStyle.LINE_HEIGHT + 2;
		} else {
			if (fits(cursorY, bottom)) {
				graphics.drawString(font, UiKit.fit(font, Component.translatable("voicesorcery.table.preview.unavailable"),
						maxWidth), cursorX, cursorY, UiKit.COLOR_MUTED, false);
			}
			cursorY += 12;
			if (!preview.canInscribe()) {
				if (fits(cursorY, bottom)) {
					graphics.drawString(font, UiKit.fit(font,
							Component.translatable("voicesorcery.table.preview.not_ready"), maxWidth), cursorX,
							cursorY, UiKit.COLOR_BAD, false);
				}
				cursorY += 12;
			}
		}

		if (!preview.nameError().isEmpty()) {
			if (fits(cursorY, bottom)) {
				graphics.drawString(font, UiKit.fit(font, UiKit.errorText(preview.nameError(), ""), maxWidth),
						cursorX, cursorY, UiKit.COLOR_BAD, false);
			}
			cursorY += 11;
		}

		if (!preview.errors().isEmpty()) {
			if (fits(cursorY, bottom)) {
				graphics.drawString(font, Component.translatable("voicesorcery.table.preview.fix_errors"), cursorX,
						cursorY, UiKit.COLOR_WARNING, false);
			}
			cursorY += 11;
			Set<String> seen = new HashSet<>();
			for (ForgePreviewS2C.PreviewError error : preview.errors()) {
				if (seen.size() >= 4) {
					break;
				}
				String key = error.code() + "|" + error.detail();
				if (!seen.add(key)) {
					continue;
				}
				if (fits(cursorY, bottom)) {
					String text = "- " + UiKit.errorText(error.code(), error.detail()).getString();
					graphics.drawString(font, UiKit.fit(font, text, maxWidth), cursorX, cursorY, UiKit.COLOR_BAD,
							false);
				}
				cursorY += TableStyle.LINE_HEIGHT;
			}
		}
	}

	private static boolean fits(int y, int bottom) {
		return y + TableStyle.LINE_HEIGHT <= bottom;
	}

	private static Component scalingComponent(ForgePreviewS2C preview) {
		Component tierName = Component.translatableWithFallback(
				"voicesorcery.wand." + preview.powerTier(), preview.powerTier());
		return Component.translatable("voicesorcery.table.preview.scaling",
				tierName,
				String.format(Locale.ROOT, "%.2f", preview.damageMultiplier()),
				String.format(Locale.ROOT, "%.2f", preview.controlMultiplier()),
				preview.focusPoints());
	}

	private static Component timingComponent(ForgePreviewS2C preview) {
		return Component.translatable("voicesorcery.table.preview.charge_duration",
				preview.chargeTicks(), preview.durationTicks());
	}

	private static Component effectComponent(ForgePreviewS2C preview) {
		return Component.translatable("voicesorcery.table.preview.effect", preview.effectSummary());
	}

	private static Component costComponent(ForgePreviewS2C preview) {
		return Component.translatable("voicesorcery.table.preview.inscription_cost",
				preview.paperCost(), preview.inscriptionAetherCost(), preview.paperHave(), preview.aetherHave());
	}

	private static Component budgetComponent(ForgePreviewS2C preview) {
		return Component.translatable("voicesorcery.table.preview.budget",
				preview.complexityUsed(), preview.complexityLimit(),
				preview.powerUsed(), preview.powerLimit());
	}

	private static Component shoutComponent(ForgePreviewS2C preview) {
		if (!preview.shoutAvailable()) {
			return Component.translatable("voicesorcery.table.preview.shout_unavailable");
		}
		return Component.translatable("voicesorcery.table.preview.shout_compare",
				preview.shoutAetherCost(), preview.shoutCooldownTicks(),
				String.format(Locale.ROOT, "%.1f", preview.shoutAreaBlocks()),
				String.format(Locale.ROOT, "%.1f", preview.shoutExpectedDamage()),
				preview.castAetherCost(), preview.cooldownTicks(),
				String.format(Locale.ROOT, "%.1f", preview.areaBlocks()),
				String.format(Locale.ROOT, "%.1f", preview.expectedTotalDamage()));
	}

	private static Component metricsComponent(ForgePreviewS2C preview) {
		String area = String.format(Locale.ROOT, "%.1f", preview.areaBlocks());
		String damage = String.format(Locale.ROOT, "%.1f", preview.expectedTotalDamage());
		return Component.translatable("voicesorcery.table.preview.metrics",
				preview.maxTargets(), area, damage);
	}
}
