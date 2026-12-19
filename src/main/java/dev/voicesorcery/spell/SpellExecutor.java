package dev.voicesorcery.spell;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.balance.BalanceDefaults;
import dev.voicesorcery.balance.SpellPower;
import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.spell.forms.BeamForm;
import dev.voicesorcery.spell.forms.BlinkForm;
import dev.voicesorcery.spell.forms.ConeForm;
import dev.voicesorcery.spell.forms.FlickForm;
import dev.voicesorcery.spell.forms.WardForm;
import dev.voicesorcery.word.WordRegistry;

import java.util.UUID;

import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

/** Dispatches a completed cast to its Form implementation. */
public final class SpellExecutor {
	private final FlickForm flickForm = new FlickForm();
	private final WardForm wardForm = new WardForm();
	private final BlinkForm blinkForm = new BlinkForm();
	private final BeamForm beamForm = new BeamForm();
	private final ConeForm coneForm = new ConeForm();

	public SpellExecutor(CastService service) {
	}

	/** Explicit Apprentice convenience overload for callers without a cast tier. */
	public void execute(ServerPlayer caster, Blueprint blueprint) {
		execute(caster, blueprint, WandTier.APPRENTICE, null, null);
	}

	public void execute(
			ServerPlayer caster,
			Blueprint blueprint,
			WandTier tier,
			@Nullable UUID pageId,
			@Nullable UUID castId
	) {
		ServerConfig config = VoiceSorcery.serverConfig();
		BalanceDefaults balance = config.toBalanceDefaults();
		Blueprint canonical = blueprint.canonical();
		SpellPower power = SpellPower.of(canonical, tier, balance);
		SpellContext context = new SpellContext(
				caster.level(),
				caster,
				canonical,
				balance,
				config,
				caster.getEyePosition(),
				caster.getLookAngle(),
				power,
				pageId,
				castId,
				new CastHits()
		);
		execute(context);
	}

	public void execute(SpellContext context) {
		Blueprint blueprint = context.blueprint().canonical();
		if (WordRegistry.FLICK.equals(blueprint.form())) {
			flickForm.cast(context);
		} else if (WordRegistry.WARD.equals(blueprint.form())) {
			wardForm.cast(context);
		} else if (WordRegistry.BLINK.equals(blueprint.form())) {
			blinkForm.cast(context);
		} else if (WordRegistry.BEAM.equals(blueprint.form())) {
			beamForm.cast(context);
		} else if (WordRegistry.CONE.equals(blueprint.form())) {
			coneForm.cast(context);
		} else {
			VoiceSorcery.LOGGER.warn("Cannot execute unknown Form {}", blueprint.form());
		}
	}
}
