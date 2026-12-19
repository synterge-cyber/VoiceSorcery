package dev.voicesorcery.progression;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.resources.Identifier;

/**
 * Server-observed trial events. v0.1.4 events are appended after the v0.1.3
 * definitions so existing pages keep the same eligible order and deterministic
 * selections.
 */
public enum TrialDefinition {
	AFFECT_HOSTILE("affect_hostile", true),
	KILL_HOSTILE("kill_hostile", false),
	LONG_RANGE_AFFECT("long_range_affect", false),
	AFFECT_TWO_IN_ONE_CAST("affect_two_in_one_cast", false),
	CAST_LOW_HEALTH("cast_low_health", true),
	CAST_IN_NEW_BIOME("cast_in_new_biome", true),
	IGNITE_HOSTILE("ignite_hostile", true),
	SLOW_HOSTILE("slow_hostile", true),
	KNOCKBACK_HOSTILE("knockback_hostile", true),
	WARD_BLOCK("ward_block", true),
	SHOCK_HOSTILE("shock_hostile", true),
	BLEED_HOSTILE("bleed_hostile", true),
	BEAM_HOSTILE("beam_hostile", true),
	CONE_HOSTILE("cone_hostile", true),
	QUAKE_HOSTILE("quake_hostile", true);

	private final Identifier id;
	private final boolean averageCompletable;

	TrialDefinition(String path, boolean averageCompletable) {
		this.id = VoiceSorcery.id(path);
		this.averageCompletable = averageCompletable;
	}

	public Identifier id() {
		return id;
	}

	public String translationKey() {
		return "voicesorcery.trial." + id.getPath();
	}

	/** Whether an average player can reasonably complete this trial with that page. */
	public boolean averageCompletable() {
		return averageCompletable;
	}

	public boolean isApplicable(Blueprint blueprint) {
		if (blueprint == null || blueprint.isCantrip() || blueprint.form() == null || blueprint.effect() == null) {
			return false;
		}
		Identifier form = blueprint.form();
		Identifier effect = blueprint.effect();
		boolean flick = WordRegistry.FLICK.equals(form);
		boolean ward = WordRegistry.WARD.equals(form);
		boolean blink = WordRegistry.BLINK.equals(form);
		boolean beam = WordRegistry.BEAM.equals(form);
		boolean cone = WordRegistry.CONE.equals(form);
		boolean ember = WordRegistry.EMBER.equals(effect);
		boolean gale = WordRegistry.GALE.equals(effect);
		boolean rime = WordRegistry.RIME.equals(effect);
		boolean shock = WordRegistry.SHOCK.equals(effect);
		boolean rend = WordRegistry.REND.equals(effect);
		boolean quake = WordRegistry.QUAKE.equals(effect);
		boolean split = blueprint.modifiers().contains(WordRegistry.SPLIT);
		boolean deliveryModifier = blueprint.modifiers().contains(WordRegistry.CHAIN)
				|| blueprint.modifiers().contains(WordRegistry.PIERCE)
				|| blueprint.modifiers().contains(WordRegistry.DETONATE);

		return switch (this) {
			case AFFECT_HOSTILE -> true;
			case KILL_HOSTILE -> ember || rime || shock || rend || quake;
			case LONG_RANGE_AFFECT -> flick || beam;
			case AFFECT_TWO_IN_ONE_CAST ->
					(flick && split)
							|| ((flick || blink) && blueprint.sizeLevel() >= 1)
							|| cone
							|| quake
							|| deliveryModifier;
			case CAST_LOW_HEALTH -> true;
			case CAST_IN_NEW_BIOME -> true;
			case IGNITE_HOSTILE -> ember;
			case SLOW_HOSTILE -> rime;
			case KNOCKBACK_HOSTILE -> gale || quake;
			case WARD_BLOCK -> ward;
			case SHOCK_HOSTILE -> shock;
			case BLEED_HOSTILE -> rend;
			case BEAM_HOSTILE -> beam;
			case CONE_HOSTILE -> cone;
			case QUAKE_HOSTILE -> quake;
		};
	}

	public static TrialDefinition byId(Identifier id) {
		if (id == null) {
			return null;
		}
		for (TrialDefinition definition : values()) {
			if (definition.id.equals(id)) {
				return definition;
			}
		}
		return null;
	}
}
