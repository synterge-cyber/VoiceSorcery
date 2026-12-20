package dev.voicesorcery.client.ui.widgets;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import dev.voicesorcery.client.ui.layout.TableStyle;
import dev.voicesorcery.network.AdvancedForgePreviewS2C;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

/** Server-authoritative Advanced Forge preview card with full budget/Shout/error data. */
public final class AdvancedPreviewPanel {
	private static final int TITLE_GAP = 2;
	private static final int MAX_ERROR_LINES = 32;

	private record RenderLine(Component text, int color, int maxLines, int gapAfter) {
	}

	private AdvancedPreviewPanel() {
	}

	public static int measureHeight(Font font, int cardWidth, @Nullable AdvancedForgePreviewS2C preview) {
		int contentWidth = Math.max(0, cardWidth - 2 * TableStyle.CARD_PAD);
		return 2 * TableStyle.CARD_PAD + measureContentHeight(font, contentWidth, preview);
	}

	private static int measureContentHeight(Font font, int contentWidth, @Nullable AdvancedForgePreviewS2C preview) {
		int width = Math.max(0, contentWidth);
		int cursorY = TableStyle.LINE_HEIGHT + TITLE_GAP;
		List<RenderLine> lines = buildLines(preview);
		if (preview == null) {
			cursorY += TableStyle.LINE_HEIGHT;
			return cursorY;
		}
		for (RenderLine line : lines) {
			int count = Math.min(line.maxLines(), UiKit.wrappedLineCount(font, line.text(), width));
			cursorY += count * TableStyle.LINE_HEIGHT + line.gapAfter();
		}
		return Math.max(0, cursorY);
	}

	public static void renderContent(GuiGraphics graphics, Font font, int x, int y, int width, int height,
			@Nullable AdvancedForgePreviewS2C preview) {
		int bottom = y + height;
		if (!fits(y, bottom)) {
			return;
		}
		graphics.drawString(font, Component.translatable("voicesorcery.advanced.preview"), x, y,
				UiKit.COLOR_ACCENT, false);
		int cursorY = y + TableStyle.LINE_HEIGHT + TITLE_GAP;
		int maxWidth = Math.max(0, width);
		if (preview == null) {
			if (fits(cursorY, bottom)) {
				graphics.drawString(font, Component.translatable("voicesorcery.table.preview.loading"), x,
						cursorY, UiKit.COLOR_MUTED, false);
			}
			return;
		}
		for (RenderLine line : buildLines(preview)) {
			int lines = Math.min(line.maxLines(), UiKit.wrappedLineCount(font, line.text(), maxWidth));
			if (fits(cursorY, bottom) && lines > 0) {
				int available = Math.min(bottom - cursorY, Math.min(lines, line.maxLines()) * TableStyle.LINE_HEIGHT);
				UiKit.drawWrappedBounded(graphics, font, line.text(), x, cursorY, maxWidth, available, line.color());
			}
			cursorY += lines * TableStyle.LINE_HEIGHT + line.gapAfter();
		}
	}

	private static boolean fits(int y, int bottom) {
		return y + TableStyle.LINE_HEIGHT <= bottom;
	}

	private static List<RenderLine> buildLines(@Nullable AdvancedForgePreviewS2C preview) {
		List<RenderLine> lines = new ArrayList<>();
		if (preview == null) {
			return lines;
		}
		if (preview.previewAvailable()) {
			Component requiredName = preview.requiredTier().isEmpty()
					? Component.translatable("voicesorcery.wand.none")
					: UiKit.wandName(preview.requiredTier());
			lines.add(line(Component.translatable("voicesorcery.advanced.preview.stats",
					preview.weight(), preview.castAetherCost(), requiredName), UiKit.COLOR_TEXT, 2, 0));
			if (!preview.requiredTier().isEmpty() || !preview.heldTier().isEmpty()) {
				lines.add(line(tierRequirementText(preview),
						tierRequirementMet(preview) ? UiKit.COLOR_GOOD : UiKit.COLOR_WARNING, 2, 0));
			}
			lines.add(line(Component.translatable("voicesorcery.table.preview.scaling",
					Component.translatableWithFallback("voicesorcery.wand." + preview.powerTier(),
							preview.powerTier()),
					String.format(Locale.ROOT, "%.2f", preview.damageMultiplier()),
					String.format(Locale.ROOT, "%.2f", preview.controlMultiplier()),
					preview.focusPoints()), UiKit.COLOR_INFO, 2, 0));
			lines.add(line(Component.translatable("voicesorcery.table.preview.channel_voice_value",
					UiKit.seconds(preview.channelTicks()),
					UiKit.seconds(preview.voiceChannelTicks() > 0 ? preview.voiceChannelTicks()
							: preview.channelTicks())), UiKit.COLOR_MUTED, 2, 0));
			lines.add(line(Component.translatable("voicesorcery.table.preview.cooldown_voice_value",
					UiKit.seconds(preview.cooldownTicks()),
					UiKit.seconds(preview.voiceCooldownTicks() > 0 ? preview.voiceCooldownTicks()
							: preview.cooldownTicks())), UiKit.COLOR_MUTED, 2, 0));
			lines.add(line(Component.translatable("voicesorcery.table.preview.charge_duration",
					preview.chargeTicks(), preview.durationTicks()), UiKit.COLOR_MUTED, 2, 0));
			if (preview.healthToll() > 0.0) {
				lines.add(line(Component.translatable("voicesorcery.table.preview.toll",
						String.format(Locale.ROOT, "%.1f", preview.healthToll()), "0.5"), UiKit.COLOR_WARNING, 2, 0));
			}
			lines.add(line(Component.translatable("voicesorcery.table.preview.metrics",
					preview.maxTargets(),
					String.format(Locale.ROOT, "%.1f", preview.areaBlocks()),
					String.format(Locale.ROOT, "%.1f", preview.expectedTotalDamage())), UiKit.COLOR_INFO, 2, 0));
			lines.add(line(Component.translatable("voicesorcery.table.preview.effect",
					preview.effectSummary()), UiKit.COLOR_INFO, 3, 2));
			if (!preview.controlNote().isEmpty()) {
				lines.add(line(Component.literal(preview.controlNote()), UiKit.COLOR_MUTED, 2, 2));
			}
			lines.add(line(Component.translatable("voicesorcery.advanced.preview.budget",
					preview.complexityUsed(), preview.complexityLimit(),
					preview.powerUsed(), preview.powerLimit(),
					preview.basePowerLimit(), preview.chargeAllowance(), preview.tollAllowance()),
					preview.budgetWithin() ? UiKit.COLOR_MUTED : UiKit.COLOR_WARNING, 3, 0));
			lines.add(line(Component.translatable(preview.shoutAvailable()
					? "voicesorcery.advanced.preview.shout"
					: "voicesorcery.advanced.preview.shout_unavailable",
					preview.shoutAetherCost(), preview.shoutCooldownTicks(), preview.shoutChannelTicks(),
					String.format(Locale.ROOT, "%.1f", preview.shoutAreaBlocks()),
					String.format(Locale.ROOT, "%.1f", preview.shoutExpectedDamage()),
					preview.shoutReason()),
					preview.shoutAvailable() ? UiKit.COLOR_INFO : UiKit.COLOR_MUTED, 3, 2));
			lines.add(line(Component.translatable("voicesorcery.table.preview.inscription_cost",
					preview.paperCost(), preview.inscriptionAetherCost(),
					preview.paperHave(), preview.aetherHave()), UiKit.COLOR_TEXT, 2, 0));
			lines.add(line(Component.translatable(preview.affordable()
					? "voicesorcery.table.preview.affordable"
					: "voicesorcery.table.preview.not_affordable"),
					preview.affordable() ? UiKit.COLOR_GOOD : UiKit.COLOR_BAD, 1, 2));
			lines.add(line(Component.translatable(preview.knownSignature()
					? "voicesorcery.table.preview.known_blueprint"
					: "voicesorcery.table.preview.new_blueprint"),
					preview.knownSignature() ? UiKit.COLOR_INFO : UiKit.COLOR_MUTED, 1, 0));
			if (!preview.trials().isEmpty()) {
				lines.add(line(Component.translatable("voicesorcery.advanced.preview.trials",
						String.join(", ", preview.trials())), UiKit.COLOR_MUTED, 2, 0));
			}
			if (!preview.shareCode().isEmpty()) {
				lines.add(line(Component.translatable("voicesorcery.advanced.preview.share_code",
						preview.shareCode()), UiKit.COLOR_MUTED, 3, 0));
			}
			if (!preview.signature().isEmpty()) {
				lines.add(line(Component.translatable("voicesorcery.advanced.preview.signature",
						preview.signature()), UiKit.COLOR_MUTED, 2, 2));
			}
		} else {
			lines.add(line(Component.translatable("voicesorcery.table.preview.unavailable"), UiKit.COLOR_MUTED, 2, 0));
			if (!preview.canInscribe()) {
				lines.add(line(Component.translatable("voicesorcery.table.preview.not_ready"), UiKit.COLOR_BAD, 2, 2));
			}
		}
		if (!preview.missingWords().isEmpty()) {
			lines.add(line(missingWordsText(preview), UiKit.COLOR_BAD, 3, 0));
			lines.add(line(Component.translatable("voicesorcery.table.preview.missing_words_hint"),
					UiKit.COLOR_MUTED, 2, 2));
		}
		if (!preview.nameError().isEmpty()) {
			lines.add(line(UiKit.errorText(preview.nameError(), ""), UiKit.COLOR_BAD, 2, 0));
		}
		if (!preview.errors().isEmpty()) {
			lines.add(line(Component.translatable("voicesorcery.table.preview.fix_errors"),
					UiKit.COLOR_WARNING, 1, 0));
			Set<String> seen = new HashSet<>();
			int rendered = 0;
			for (AdvancedForgePreviewS2C.PreviewError error : preview.errors()) {
				if (rendered >= MAX_ERROR_LINES) {
					break;
				}
				String key = error.code() + "|" + error.detail();
				if (!seen.add(key)) {
					continue;
				}
				lines.add(line(errorText(error), UiKit.COLOR_BAD, 2, 0));
				rendered++;
			}
		}
		return lines;
	}

	private static RenderLine line(Component text, int color, int maxLines, int gapAfter) {
		return new RenderLine(text, color, Math.max(1, maxLines), Math.max(0, gapAfter));
	}

	public static Component errorText(AdvancedForgePreviewS2C.PreviewError error) {
		if (error == null) {
			return Component.empty();
		}
		if (!error.translationKey().isEmpty()) {
			Component fallback = UiKit.errorText(error.code(), error.detail());
			return Component.translatableWithFallback(error.translationKey(), fallback.getString());
		}
		return UiKit.errorText(error.code(), error.detail());
	}

	public static String missingWordNames(AdvancedForgePreviewS2C preview) {
		if (preview == null || preview.missingWords().isEmpty()) {
			return "";
		}
		List<String> names = new ArrayList<>();
		for (String raw : preview.missingWords()) {
			Identifier id = UiKit.parseIdentifier(raw);
			names.add(id == null ? raw : UiKit.wordName(id).getString());
		}
		return String.join(", ", names);
	}

	public static Component missingWordsText(AdvancedForgePreviewS2C preview) {
		return Component.translatable("voicesorcery.table.preview.missing_words", missingWordNames(preview));
	}

	public static Component tierRequirementText(AdvancedForgePreviewS2C preview) {
		if (preview == null) {
			return Component.empty();
		}
		Component required = UiKit.wandName(preview.requiredTier());
		Component held = UiKit.wandName(preview.heldTier());
		return Component.translatable("voicesorcery.table.preview.tier_requirement", required, held);
	}

	public static boolean tierRequirementMet(@Nullable AdvancedForgePreviewS2C preview) {
		if (preview == null) {
			return false;
		}
		String required = preview.requiredTier() == null ? "" : preview.requiredTier().trim().toLowerCase(Locale.ROOT);
		String held = preview.heldTier() == null ? "" : preview.heldTier().trim().toLowerCase(Locale.ROOT);
		if (required.isEmpty()) {
			return true;
		}
		if ("masters".equals(required)) {
			return "masters".equals(held);
		}
		if ("adept".equals(required)) {
			return "adept".equals(held) || "masters".equals(held);
		}
		return required.equals(held);
	}

	/**
	 * Primary structured blocker for the footer and Inscribe disabled reason.
	 * Returns null only when the preview is available and can be inscribed.
	 */
	public static @Nullable Component primaryBlocker(@Nullable AdvancedForgePreviewS2C preview) {
		if (preview == null) {
			return Component.translatable("voicesorcery.table.preview.loading");
		}
		if (!preview.tierOk()) {
			return Component.translatable("voicesorcery.table.reason.adept_required");
		}
		if (!preview.requiredTier().isEmpty() && !tierRequirementMet(preview)) {
			return Component.translatable("voicesorcery.table.reason.masters_required");
		}
		if (!preview.missingWords().isEmpty()) {
			return missingWordsText(preview);
		}
		if (!preview.nameError().isEmpty()) {
			return UiKit.errorText(preview.nameError(), "");
		}
		if (!preview.errors().isEmpty()) {
			return errorText(preview.errors().get(0));
		}
		if (!preview.ownershipOk()) {
			return Component.translatable("voicesorcery.table.reason.word_not_owned");
		}
		if (!preview.complexityOk() || !preview.powerOk() || !preview.budgetWithin()) {
			return Component.translatable("voicesorcery.table.reason.budget_exceeded");
		}
		if (!preview.affordable()) {
			return Component.translatable("voicesorcery.table.preview.not_affordable");
		}
		if (!preview.previewAvailable()) {
			return Component.translatable("voicesorcery.table.preview.unavailable");
		}
		if (!preview.canInscribe()) {
			return Component.translatable("voicesorcery.table.preview.not_ready");
		}
		return null;
	}
}
