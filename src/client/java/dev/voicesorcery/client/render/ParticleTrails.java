package dev.voicesorcery.client.render;

import dev.voicesorcery.network.SpellFeedbackS2C;
import dev.voicesorcery.registry.ModSounds;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/**
 * Client-only spell feedback audio cues plus legacy particle bursts for forms
 * not yet migrated to ActiveSpellVfxManager. Migrated Batch A/B cues (Flick,
 * Cone, Beam, Split, Pierce, Chain, Zone, Blink, Detonate and shared impact)
 * keep their localized audio here with no duplicate legacy particles; no
 * gameplay state is derived from visuals.
 */
public final class ParticleTrails {
	private ParticleTrails() {
	}

	/** Handles a server-broadcast cosmetic spell cue: audio + legacy particle bursts. */
	public static void showFeedback(SpellFeedbackS2C payload) {
		if (payload == null) {
			return;
		}
		Minecraft client = Minecraft.getInstance();
		if (client == null || client.level == null) {
			return;
		}
		ClientLevel level = client.level;
		Vec3 center = new Vec3(payload.x(), payload.y(), payload.z());
		String kind = payload.kind() == null ? "" : payload.kind();
		String effect = payload.effect() == null ? "" : payload.effect();
		switch (kind) {
			case "flick_cast" -> {
				// Projectile orb/wake visual is rendered by ActiveSpellVfxManager.
				playAt(level, ModSounds.FLICK_CAST, center, 0.65f, 1.0f);
			}
			case "impact" -> {
				// Impact burst visual is rendered by ActiveSpellVfxManager.
				playAt(level, impactSound(effect), center, 0.8f, 1.0f);
			}
			case "ward" -> {
				ring(level, ParticleTypes.END_ROD, center.add(0.0, 0.9, 0.0), 8, 0.75, 0.02);
				ring(level, ParticleTypes.ENCHANT, center.add(0.0, 0.9, 0.0), 6, 0.6, 0.05);
				playAt(level, ModSounds.WARD_SHIMMER, center, 0.8f, 1.0f);
			}
			case "ward_block" -> {
				for (int i = 0; i < 8; i++) {
					double angle = (Math.PI * 2.0 * i) / 8.0;
					level.addParticle(ParticleTypes.CRIT,
							center.x + Math.cos(angle) * 0.7, center.y + 1.0 + Math.sin(angle) * 0.5,
							center.z + Math.sin(angle) * 0.7,
							Math.cos(angle) * 0.12, 0.08, Math.sin(angle) * 0.12);
				}
				playAt(level, ModSounds.WARD_BLOCK, center, 0.9f, 1.0f);
			}
			case "blink" -> {
				// Departure/arrival teleport visuals are rendered by ActiveSpellVfxManager.
				playAt(level, ModSounds.BLINK_ARRIVAL, center, 0.8f, 1.0f);
			}
			case "shock_chain" -> {
				ring(level, ParticleTypes.ELECTRIC_SPARK, center, 6, 0.22, 0.06);
				playAt(level, ModSounds.SHOCK_IMPACT, center, 0.6f, 1.35f);
			}
			case "beam_cast" -> {
				// Beam muzzle/core visuals are rendered by ActiveSpellVfxManager.
				playAt(level, ModSounds.FLICK_CAST, center, 0.7f, 1.25f);
			}
			case "cone_cast" -> {
				// Cone volumetric mesh is rendered by ActiveSpellVfxManager.
				playAt(level, ModSounds.GALE_BURST, center, 0.65f, 1.15f);
			}
			case "quake_pulse" -> {
				// Expanding Zone ripple is rendered by ActiveSpellVfxManager.
				playAt(level, ModSounds.GALE_BURST, center, 0.85f, 0.7f);
			}
			case "modifier_chain" -> {
				// Visual arc is rendered by ActiveSpellVfxClient/ChainGeometryBuilder;
				// keep the existing localized impact audio unchanged.
				playAt(level, ModSounds.SHOCK_IMPACT, center, 0.6f, 1.35f);
			}
			case "modifier_detonate" -> {
				// Detonate blast visual is rendered by ActiveSpellVfxManager.
				playAt(level, impactSound(effect), center, 0.85f, 0.95f);
			}
			case "damage_immune" -> {
				ring(level, ParticleTypes.SMOKE, center, 4, 0.22, 0.02);
				playAt(level, ModSounds.WARD_BLOCK, center, 0.45f, 0.75f);
			}
			case "damage_resisted" -> {
				ring(level, ParticleTypes.CRIT, center, 4, 0.2, 0.02);
				playAt(level, ModSounds.FLICK_IMPACT, center, 0.5f, 0.7f);
			}
			default -> {
				// Unknown cue: ignore safely so a newer server cannot crash an older client.
			}
		}
	}

	private static SoundEvent impactSound(String effect) {
		return switch (effect) {
			case "ember" -> ModSounds.EMBER_IMPACT;
			case "gale" -> ModSounds.GALE_BURST;
			case "rime" -> ModSounds.RIME_FROST;
			case "shock" -> ModSounds.SHOCK_IMPACT;
			case "rend" -> ModSounds.REND_IMPACT;
			case "quake" -> ModSounds.GALE_BURST;
			default -> ModSounds.FLICK_IMPACT;
		};
	}

	private static void ring(ClientLevel level, ParticleOptions option, Vec3 center, int count, double radius,
			double speed) {
		int bounded = Math.max(1, Math.min(10, count));
		for (int i = 0; i < bounded; i++) {
			double angle = (Math.PI * 2.0 * i) / bounded;
			level.addParticle(option,
					center.x + Math.cos(angle) * radius,
					center.y + 0.1 + Math.sin(angle * 2.0) * 0.08,
					center.z + Math.sin(angle) * radius,
					Math.cos(angle) * speed,
					0.04,
					Math.sin(angle) * speed);
		}
	}

	private static void playAt(ClientLevel level, SoundEvent event, Vec3 center, float volume, float pitch) {
		if (event == null) {
			return;
		}
		try {
			level.playLocalSound(center.x, center.y, center.z, event, SoundSource.PLAYERS, volume, pitch, false);
		} catch (RuntimeException exception) {
			// Audio is cosmetic; never let a sound failure affect rendering or gameplay.
		}
	}
}
