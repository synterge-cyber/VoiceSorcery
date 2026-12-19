package dev.voicesorcery.client;

import dev.voicesorcery.network.AdvancedForgePreviewS2C;
import dev.voicesorcery.network.ForgePreviewS2C;
import dev.voicesorcery.network.TableSyncS2C;

import org.jetbrains.annotations.Nullable;

/** Latest Arcane Table snapshot and forge preview received by the client. */
public final class TableClientState {
	private static volatile @Nullable TableSyncS2C sync;
	private static volatile @Nullable ForgePreviewS2C preview;
	private static volatile @Nullable AdvancedForgePreviewS2C advancedPreview;

	private TableClientState() {
	}

	public static void accept(TableSyncS2C payload) {
		sync = payload;
	}

	public static void accept(ForgePreviewS2C payload) {
		preview = payload;
	}

	public static @Nullable TableSyncS2C sync() {
		return sync;
	}

	public static @Nullable ForgePreviewS2C preview() {
		return preview;
	}

	public static void accept(AdvancedForgePreviewS2C payload) {
		advancedPreview = payload;
	}

	public static @Nullable AdvancedForgePreviewS2C advancedPreview() {
		return advancedPreview;
	}

	public static void clear() {
		sync = null;
		preview = null;
		advancedPreview = null;
	}
}
