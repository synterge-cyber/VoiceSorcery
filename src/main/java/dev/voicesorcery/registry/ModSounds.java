package dev.voicesorcery.registry;

import dev.voicesorcery.VoiceSorcery;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvent;

/** Custom spell feedback sounds (assets in {@code assets/voicesorcery/sounds}). */
public final class ModSounds {
	public static final SoundEvent FLICK_CAST = register("flick_cast");
	public static final SoundEvent FLICK_IMPACT = register("flick_impact");
	public static final SoundEvent EMBER_IMPACT = register("ember_impact");
	public static final SoundEvent GALE_BURST = register("gale_burst");
	public static final SoundEvent RIME_FROST = register("rime_frost");
	public static final SoundEvent SHOCK_IMPACT = register("shock_impact");
	public static final SoundEvent REND_IMPACT = register("rend_impact");
	public static final SoundEvent WARD_SHIMMER = register("ward_shimmer");
	public static final SoundEvent WARD_BLOCK = register("ward_block");
	public static final SoundEvent BLINK_ARRIVAL = register("blink_arrival");

	private ModSounds() {
	}

	private static SoundEvent register(String path) {
		ResourceKey<SoundEvent> key = ResourceKey.create(Registries.SOUND_EVENT, VoiceSorcery.id(path));
		return Registry.register(BuiltInRegistries.SOUND_EVENT, key,
				SoundEvent.createVariableRangeEvent(VoiceSorcery.id(path)));
	}

	public static void init() {
		// Class initialization performs the registrations above.
	}
}
