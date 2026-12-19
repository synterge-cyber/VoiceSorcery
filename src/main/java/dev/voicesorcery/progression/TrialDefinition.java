package dev.voicesorcery.progression;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.resources.Identifier;

/** The ten server-observed trial events listed in section 6.8 of the plan. */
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
	BLEED_HOSTILE("bleed_hostile", true);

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
		boolean ember = WordRegistry.EMBER.equals(effect);
		boolean gale = WordRegistry.GALE.equals(effect);
		boolean rime = WordRegistry.RIME.equals(effect);
		boolean shock = WordRegistry.SHOCK.equals(effect);
		boolean rend = WordRegistry.REND.equals(effect);
		boolean split = blueprint.modifiers().contains(WordRegistry.SPLIT);

		return switch (this) {
			case AFFECT_HOSTILE -> true;
			case KILL_HOSTILE -> ember || rime || shock || rend;
			case LONG_RANGE_AFFECT -> flick;
			case AFFECT_TWO_IN_ONE_CAST ->
					(flick && split)
							|| ((flick || blink) && blueprint.sizeLevel() >= 1);
			case CAST_LOW_HEALTH -> true;
			case CAST_IN_NEW_BIOME -> true;
			case IGNITE_HOSTILE -> ember;
			case SLOW_HOSTILE -> rime;
			case KNOCKBACK_HOSTILE -> gale;
			case WARD_BLOCK -> ward;
			case SHOCK_HOSTILE -> shock;
			case BLEED_HOSTILE -> rend;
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
