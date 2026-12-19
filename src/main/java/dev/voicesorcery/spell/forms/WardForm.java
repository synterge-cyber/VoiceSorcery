package dev.voicesorcery.spell.forms;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.spell.SpellContext;

/** Ward Form: self-shield that retaliates with its Effect when a melee attacker hits. */
public final class WardForm {
	public void cast(SpellContext context) {
		VoiceSorcery.castService().wards().activate(context);
	}
}
