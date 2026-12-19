package dev.voicesorcery.client.voice;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Local client preferences JSON under the standard config directory:
 * voice/keyboard casting mode, selected keyboard page, and chosen microphone.
 * Never authoritative for costs or progression; never uploaded.
 */
public final class ClientConfig {
	private static final Logger LOGGER = LoggerFactory.getLogger("voicesorcery");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	private static final class Data {
		Boolean voiceCastingEnabled;
		String selectedPageId;
		String microphoneDevice;
		Boolean shoutToggle;
	}

	private final Path file;
	private Boolean voiceCastingEnabled;
	private @Nullable String selectedPageId;
	private @Nullable String microphoneDevice;
	private Boolean shoutToggle;

	public ClientConfig(Path file) {
		this.file = file;
		load();
	}

	public static ClientConfig at(Path configDir) {
		return new ClientConfig(configDir.resolve("voicesorcery").resolve("client.json"));
	}

	public Path file() {
		return file;
	}

	public synchronized void load() {
		voiceCastingEnabled = null;
		selectedPageId = null;
		microphoneDevice = null;
		shoutToggle = null;
		if (!Files.exists(file)) {
			return;
		}
		try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
			Data data = GSON.fromJson(reader, Data.class);
			if (data == null) {
				return;
			}
			voiceCastingEnabled = data.voiceCastingEnabled;
			selectedPageId = normalizeUuidString(data.selectedPageId);
			microphoneDevice = normalizeDeviceName(data.microphoneDevice);
			shoutToggle = data.shoutToggle;
		} catch (IOException | RuntimeException exception) {
			LOGGER.warn("Could not read client config from {}: {}", file, exception.getMessage());
		}
	}

	public synchronized void save() {
		try {
			Path parent = file.getParent();
			if (parent != null) {
				Files.createDirectories(parent);
			}
			Data data = new Data();
			data.voiceCastingEnabled = voiceCastingEnabled;
			data.selectedPageId = selectedPageId;
			data.microphoneDevice = microphoneDevice;
			data.shoutToggle = shoutToggle;
			Path temp = file.resolveSibling(file.getFileName() + ".tmp");
			try (Writer writer = Files.newBufferedWriter(temp, StandardCharsets.UTF_8)) {
				GSON.toJson(data, writer);
			}
			try {
				Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			} catch (AtomicMoveNotSupportedException exception) {
				Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
			}
		} catch (IOException | RuntimeException exception) {
			LOGGER.warn("Could not save client config to {}: {}", file, exception.getMessage());
		}
	}

	/** Null means no explicit preference yet: default to Voice when a microphone works. */
	public synchronized @Nullable Boolean explicitVoiceMode() {
		return voiceCastingEnabled;
	}

	public synchronized boolean voiceModeRequested() {
		return voiceCastingEnabled == null || voiceCastingEnabled;
	}

	public synchronized boolean hasExplicitMode() {
		return voiceCastingEnabled != null;
	}

	public synchronized void setVoiceCastingEnabled(boolean enabled) {
		this.voiceCastingEnabled = enabled;
		save();
	}

	public synchronized @Nullable UUID selectedPageId() {
		if (selectedPageId == null || selectedPageId.isBlank()) {
			return null;
		}
		try {
			return UUID.fromString(selectedPageId);
		} catch (IllegalArgumentException exception) {
			return null;
		}
	}

	public synchronized void setSelectedPageId(@Nullable UUID pageId) {
		this.selectedPageId = pageId == null ? null : pageId.toString();
		save();
	}

	/** Null or blank means automatic device selection. */
	public synchronized @Nullable String microphoneDevice() {
		return microphoneDevice;
	}

	public synchronized void setMicrophoneDevice(@Nullable String microphoneDevice) {
		this.microphoneDevice = normalizeDeviceName(microphoneDevice);
		save();
	}

	/** False (default): hold the Shout key. True: explicit toggle key/settings state. */
	public synchronized boolean shoutToggle() {
		return shoutToggle != null && shoutToggle;
	}

	public synchronized void setShoutToggle(boolean enabled) {
		this.shoutToggle = enabled;
		save();
	}

	private static @Nullable String normalizeDeviceName(@Nullable String raw) {
		if (raw == null) {
			return null;
		}
		String trimmed = raw.trim();
		return trimmed.isEmpty() ? null : trimmed;
	}

	private static @Nullable String normalizeUuidString(@Nullable String raw) {
		if (raw == null || raw.isBlank()) {
			return null;
		}
		try {
			return UUID.fromString(raw.trim()).toString();
		} catch (IllegalArgumentException exception) {
			return null;
		}
	}
}
