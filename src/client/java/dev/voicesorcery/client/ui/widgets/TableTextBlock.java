package dev.voicesorcery.client.ui.widgets;

import java.util.ArrayList;
import java.util.List;

import dev.voicesorcery.client.ui.layout.TableStyle;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.jetbrains.annotations.Nullable;

/**
 * Pre-measured multi-line text block shared by card rows. Every line is
 * wrapped/fitted once at build time, and the same stored result is used for
 * both row height calculation and rendering.
 */
public final class TableTextBlock {
	private sealed interface Entry permits SingleEntry, WrappedEntry, GapEntry {
		int height();

		void render(GuiGraphics graphics, Font font, int x, int y);
	}

	private record SingleEntry(String text, int color) implements Entry {
		@Override
		public int height() {
			return TableStyle.LINE_HEIGHT;
		}

		@Override
		public void render(GuiGraphics graphics, Font font, int x, int y) {
			graphics.drawString(font, text, x, y, color, false);
		}
	}

	private record WrappedEntry(List<FormattedCharSequence> lines, int color) implements Entry {
		@Override
		public int height() {
			return lines.size() * TableStyle.LINE_HEIGHT;
		}

		@Override
		public void render(GuiGraphics graphics, Font font, int x, int y) {
			int lineY = y;
			for (FormattedCharSequence line : lines) {
				graphics.drawString(font, line, x, lineY, color, false);
				lineY += TableStyle.LINE_HEIGHT;
			}
		}
	}

	private record GapEntry(int pixels) implements Entry {
		@Override
		public int height() {
			return pixels;
		}

		@Override
		public void render(GuiGraphics graphics, Font font, int x, int y) {
		}
	}

	private final Font font;
	private final int width;
	private final List<Entry> entries = new ArrayList<>();
	private int height;

	public TableTextBlock(Font font, int width) {
		this.font = font;
		this.width = Math.max(0, width);
	}

	/** Single measured line, ellipsized to the block width. */
	public TableTextBlock line(@Nullable Component text, int color) {
		String fitted = width <= 0 ? "" : UiKit.fit(font, text == null ? Component.empty() : text, width);
		entries.add(new SingleEntry(fitted, color));
		height += TableStyle.LINE_HEIGHT;
		return this;
	}

	/** Wrapped lines capped to {@code maxLines}; actual wrapped count determines height. */
	public TableTextBlock wrapped(@Nullable Component text, int color, int maxLines) {
		if (text == null || maxLines <= 0 || width <= 0) {
			return this;
		}
		List<FormattedCharSequence> split = font.split(text, width);
		int count = Math.min(maxLines, split.size());
		if (count <= 0) {
			return this;
		}
		List<FormattedCharSequence> stored = List.copyOf(split.subList(0, count));
		entries.add(new WrappedEntry(stored, color));
		height += stored.size() * TableStyle.LINE_HEIGHT;
		return this;
	}

	/** Wrapped lines with no fixed line cap; the measured height grows with content. */
	public TableTextBlock wrapped(@Nullable Component text, int color) {
		return wrapped(text, color, Integer.MAX_VALUE);
	}

	public TableTextBlock gap(int pixels) {
		if (pixels > 0) {
			entries.add(new GapEntry(pixels));
			height += pixels;
		}
		return this;
	}

	public int height() {
		return height;
	}

	public void render(GuiGraphics graphics, int x, int y) {
		int cursorY = y;
		for (Entry entry : entries) {
			entry.render(graphics, font, x, cursorY);
			cursorY += entry.height();
		}
	}

	/** Renderer-shaped overload for direct use as a {@code TableCardWidget.Renderer}. */
	public void render(GuiGraphics graphics, Font ignoredFont, int x, int y, int width, int height) {
		render(graphics, x, y);
	}
}
