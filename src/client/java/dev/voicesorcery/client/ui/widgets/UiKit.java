package dev.voicesorcery.client.ui.widgets;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.blueprint.BlueprintError;
import dev.voicesorcery.network.TableSyncS2C;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/** Shared visual tokens and text helpers for the Arcane Table screens. */
public final class UiKit {
	public static final int COLOR_TEXT = 0xFFF2ECFF;
	public static final int COLOR_MUTED = 0xFFB9AFD0;
	public static final int COLOR_ACCENT = 0xFFFFE08A;
	public static final int COLOR_GOOD = 0xFF8CE99A;
	public static final int COLOR_BAD = 0xFFFF8A8A;
	public static final int COLOR_INFO = 0xFF9CCFFF;
	public static final int COLOR_BG = 0xE614121C;
	public static final int COLOR_CARD = 0xCC1E1A2A;
	public static final int COLOR_CARD_HOVER = 0xCC2A2440;
	public static final int COLOR_BORDER = 0xFF6D5AA8;
	public static final int COLOR_BORDER_MUTED = 0xFF3D3558;
	public static final int COLOR_SELECTED = 0xFF4A3C70;
	public static final int COLOR_FIELD = 0xFF141220;
	public static final int COLOR_WARNING = 0xFFFFC66D;

	private UiKit() {
	}

	public static void box(GuiGraphics graphics, int x, int y, int width, int height, int fill, int border) {
		if (width <= 0 || height <= 0) {
			return;
		}
		graphics.fill(x, y, x + width, y + height, fill);
		graphics.fill(x, y, x + width, y + 1, border);
		graphics.fill(x, y + height - 1, x + width, y + height, border);
		graphics.fill(x, y, x + 1, y + height, border);
		graphics.fill(x + width - 1, y, x + width, y + height, border);
	}

	public static String fit(Font font, String text, int maxWidth) {
		if (text == null) {
			return "";
		}
		if (maxWidth <= 0) {
			return "";
		}
		if (font.width(text) <= maxWidth) {
			return text;
		}
		String ellipsis = "...";
		int ellipsisWidth = font.width(ellipsis);
		if (ellipsisWidth >= maxWidth) {
			return font.plainSubstrByWidth(text, maxWidth);
		}
		return font.plainSubstrByWidth(text, maxWidth - ellipsisWidth) + ellipsis;
	}

	public static String fit(Font font, Component text, int maxWidth) {
		return fit(font, text == null ? "" : text.getString(), maxWidth);
	}

	public static int drawWrapped(GuiGraphics graphics, Font font, Component text, int x, int y, int maxWidth,
			int color, int maxLines) {
		if (text == null) {
			return y;
		}
		List<net.minecraft.util.FormattedCharSequence> lines = font.split(text, Math.max(20, maxWidth));
		int drawn = 0;
		for (net.minecraft.util.FormattedCharSequence line : lines) {
			if (drawn >= maxLines) {
				break;
			}
			graphics.drawString(font, line, x, y, color, false);
			y += 10;
			drawn++;
		}
		return y;
	}

	/** Measured wrapped line count; width <= 0 yields zero lines. */
	public static int wrappedLineCount(Font font, Component text, int maxWidth) {
		if (font == null || text == null || maxWidth <= 0) {
			return 0;
		}
		return font.split(text, maxWidth).size();
	}

	/** Measured wrapped height, optionally capped to maxLines. */
	public static int wrappedHeight(Font font, Component text, int maxWidth, int maxLines) {
		if (maxLines <= 0) {
			return 0;
		}
		return Math.min(maxLines, wrappedLineCount(font, text, maxWidth)) * dev.voicesorcery.client.ui.layout.TableStyle.LINE_HEIGHT;
	}

	public static int wrappedHeight(Font font, Component text, int maxWidth) {
		return wrappedLineCount(font, text, maxWidth) * dev.voicesorcery.client.ui.layout.TableStyle.LINE_HEIGHT;
	}

	/** Draws only complete wrapped lines that fit within maxHeight. */
	public static int drawWrappedBounded(GuiGraphics graphics, Font font, Component text, int x, int y,
			int maxWidth, int maxHeight, int color) {
		if (text == null || maxWidth <= 0 || maxHeight <= 0) {
			return y;
		}
		int maxLines = Math.max(0, maxHeight / dev.voicesorcery.client.ui.layout.TableStyle.LINE_HEIGHT);
		if (maxLines <= 0) {
			return y;
		}
		List<net.minecraft.util.FormattedCharSequence> lines = font.split(text, maxWidth);
		int drawn = 0;
		for (net.minecraft.util.FormattedCharSequence line : lines) {
			if (drawn >= maxLines) {
				break;
			}
			graphics.drawString(font, line, x, y, color, false);
			y += dev.voicesorcery.client.ui.layout.TableStyle.LINE_HEIGHT;
			drawn++;
		}
		return y;
	}

	private static String prettify(String path) {
		if (path == null || path.isEmpty()) {
			return "";
		}
		String[] parts = path.split("_");
		StringBuilder builder = new StringBuilder();
		for (String part : parts) {
			if (part.isEmpty()) {
				continue;
			}
			if (!builder.isEmpty()) {
				builder.append(' ');
			}
			builder.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
		}
		return builder.toString();
	}

	public static Component wordName(Identifier id) {
		if (id == null) {
			return Component.empty();
		}
		return Component.translatableWithFallback("voicesorcery.word." + id.getPath(), prettify(id.getPath()));
	}

	public static Component wordDescription(Identifier id) {
		if (id == null) {
			return Component.empty();
		}
		return Component.translatableWithFallback("voicesorcery.word." + id.getPath() + ".description", "");
	}

	public static Component wandName(String tierId) {
		if (tierId == null || tierId.isBlank()) {
			return Component.translatable("voicesorcery.wand.none");
		}
		String normalized = tierId.trim().toLowerCase(Locale.ROOT);
		return Component.translatableWithFallback("voicesorcery.wand." + normalized, prettify(normalized));
	}

	public static Component categoryName(String categoryKey) {
		return Component.translatable("voicesorcery.table.category." + categoryKey);
	}

	public static Component mutationName(Identifier id) {
		if (id == null) {
			return Component.empty();
		}
		return Component.translatableWithFallback("voicesorcery.mutation." + id.getPath(), prettify(id.getPath()));
	}

	public static Component mutationName(String idString) {
		Identifier id = parseIdentifier(idString);
		return id == null ? Component.literal(idString == null ? "" : idString) : mutationName(id);
	}

	public static Component mutationDescription(Identifier id) {
		if (id == null) {
			return Component.empty();
		}
		return Component.translatableWithFallback("voicesorcery.mutation." + id.getPath() + ".description", "");
	}

	public static Component mutationDescription(String idString) {
		Identifier id = parseIdentifier(idString);
		return id == null ? Component.empty() : mutationDescription(id);
	}

	public static Component trialName(String idString) {
		Identifier id = parseIdentifier(idString);
		String path = id == null ? String.valueOf(idString) : id.getPath();
		return Component.translatableWithFallback("voicesorcery.trial." + path, prettify(path));
	}

	public static Component itemName(String itemId) {
		Identifier id = parseIdentifier(itemId);
		if (id == null) {
			return Component.literal(String.valueOf(itemId));
		}
		return BuiltInRegistries.ITEM.getOptional(id)
				.map(item -> (Component) new ItemStack(item).getHoverName())
				.orElseGet(() -> Component.literal(prettify(id.getPath())));
	}

	public static Component blueprintTitle(Blueprint blueprint) {
		if (blueprint == null) {
			return Component.translatable("voicesorcery.table.blueprint.empty");
		}
		MutableComponent title = Component.empty();
		boolean first = true;
		if (blueprint.form() != null) {
			title.append(wordName(blueprint.form()));
			first = false;
		}
		if (blueprint.effect() != null) {
			if (!first) {
				title.append(" + ");
			}
			title.append(wordName(blueprint.effect()));
			first = false;
		}
		for (Identifier modifier : blueprint.modifiers()) {
			if (!first) {
				title.append(" + ");
			}
			title.append(wordName(modifier));
			first = false;
		}
		if (first) {
			return Component.translatable("voicesorcery.table.blueprint.empty");
		}
		return title;
	}

	public static Component errorText(String code, String detail) {
		if (code == null || code.isEmpty()) {
			return Component.empty();
		}
		for (BlueprintError error : BlueprintError.values()) {
			if (error.code().equals(code)) {
				return Component.translatableWithFallback(error.translationKey(), prettify(code));
			}
		}
		if ("insufficient_materials".equals(code) && "paper".equals(detail)) {
			return Component.translatable("voicesorcery.table.reason.insufficient_paper");
		}
		return Component.translatableWithFallback("voicesorcery.table.reason." + code, prettify(code));
	}

	public static Component reasonText(String reason, boolean adeptRequired, String detail) {
		if (reason == null || reason.isEmpty()) {
			return Component.empty();
		}
		if ("weight_cap".equals(reason) && adeptRequired) {
			return Component.translatable("voicesorcery.table.reason.weight_cap_adept");
		}
		if ("insufficient_materials".equals(reason) && "paper".equals(detail)) {
			return Component.translatable("voicesorcery.table.reason.insufficient_paper");
		}
		return Component.translatableWithFallback("voicesorcery.table.reason." + reason, prettify(reason));
	}

	/** Compact contextual table status lines shown inside scroll content where relevant. */
	public static Component tableStatusLine(TableSyncS2C sync) {
		Component wandName = Component.translatable(sync.wandTier().isEmpty()
				? "voicesorcery.wand.none"
				: "voicesorcery.wand." + sync.wandTier());
		return Component.translatable("voicesorcery.table.header.line", sync.aether(), sync.maxAether(), wandName);
	}

	public static Component tableCapsLine(TableSyncS2C sync) {
		return Component.translatable("voicesorcery.table.header.caps", sync.weightCap(), sync.attunedCap(),
				sync.rankCap());
	}

	public static @Nullable Component resultLine(TableSyncS2C.ActionResult result) {
		if (result == null || result.action().isEmpty()) {
			return null;
		}
		if ("open".equals(result.action()) && result.success()) {
			return null;
		}
		Component reason = reasonText(result.reason(), result.adeptRequired(), result.detail());
		if (result.success()) {
			return Component.translatable("voicesorcery.table.result.success", reason);
		}
		return Component.translatable("voicesorcery.table.result.error", reason);
	}

	public static String seconds(int ticks) {
		return String.format(Locale.ROOT, "%.2f", ticks / 20.0);
	}

	public static @Nullable Identifier parseIdentifier(String raw) {
		if (raw == null || raw.isBlank()) {
			return null;
		}
		try {
			return Identifier.parse(raw.trim());
		} catch (RuntimeException exception) {
			return null;
		}
	}

	public static String uuidString(UUID id) {
		return id == null ? "" : id.toString();
	}

	public static String materialLine(Font font, String itemId, int need, int have) {
		return itemName(itemId).getString() + ": " + have + " / " + need;
	}
}
