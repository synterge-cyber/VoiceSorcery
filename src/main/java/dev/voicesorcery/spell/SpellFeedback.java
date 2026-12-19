package dev.voicesorcery.spell;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.network.SpellFeedbackS2C;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Sends bounded, local visual/audio cues for spell events to players within 64
 * blocks. Cues are cosmetic; failure to send never affects spell resolution.
 */
public final class SpellFeedback {
	private static final double RANGE_SQR = 64.0 * 64.0;

	private SpellFeedback() {
	}

	/** Shows a translatable action-bar line to the caster only; cosmetic feedback. */
	public static void actionBar(@Nullable ServerPlayer player, @Nullable String translationKey) {
		if (player == null || translationKey == null || translationKey.isBlank()) {
			return;
		}
		try {
			player.displayClientMessage(Component.translatable(translationKey), true);
		} catch (RuntimeException exception) {
			VoiceSorcery.LOGGER.debug("Could not send combat action-bar feedback to {}: {}",
					player.getUUID(), exception.getMessage());
		}
	}

	public static void send(Level level, @Nullable Vec3 position, String kind, @Nullable Identifier effect) {
		if (!(level instanceof ServerLevel serverLevel) || position == null || kind == null) {
			return;
		}
		String effectPath = effect == null ? "" : effect.getPath();
		SpellFeedbackS2C payload = new SpellFeedbackS2C(kind, effectPath, position.x, position.y, position.z);
		for (ServerPlayer player : serverLevel.players()) {
			if (player == null || player.isRemoved()) {
				continue;
			}
			if (player.position().distanceToSqr(position) > RANGE_SQR) {
				continue;
			}
			try {
				ServerPlayNetworking.send(player, payload);
			} catch (RuntimeException exception) {
				VoiceSorcery.LOGGER.debug("Could not send spell feedback to {}: {}",
						player.getUUID(), exception.getMessage());
			}
		}
	}
}
