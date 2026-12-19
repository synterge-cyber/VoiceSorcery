package dev.voicesorcery.registry;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.progression.PlayerProgress;
import dev.voicesorcery.progression.ProgressCodec;

import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;

/** Fabric attachment types used for server-authoritative persistent player state. */
public final class ModAttachments {
	public static final AttachmentType<PlayerProgress> PLAYER_PROGRESS = AttachmentRegistry.create(
			VoiceSorcery.id("player_progress"),
			builder -> builder
					.persistent(ProgressCodec.CODEC)
					.copyOnDeath()
					.initializer(PlayerProgress::new)
	);

	private ModAttachments() {
	}

	public static void init() {
		// Class initialization performs the registration above.
	}
}
