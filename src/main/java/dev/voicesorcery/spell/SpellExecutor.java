package dev.voicesorcery.spell;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.balance.BalanceDefaults;
import dev.voicesorcery.balance.SpellPower;
import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.program.compile.CompileContext;
import dev.voicesorcery.program.compile.CompileResult;
import dev.voicesorcery.program.compile.SpellCompiler;
import dev.voicesorcery.spell.forms.BeamForm;
import dev.voicesorcery.spell.forms.BlinkForm;
import dev.voicesorcery.spell.forms.ConeForm;
import dev.voicesorcery.spell.forms.FlickForm;
import dev.voicesorcery.spell.forms.WardForm;
import dev.voicesorcery.word.WordRegistry;

import java.util.UUID;

import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

/**
 * Compatibility cast entry point. Compiles the schema-1 Blueprint through the
 * shared migrator/compiler and starts a bounded CastInstance; legacy form
 * behavior is selected from the compiled emitter kind, never a spell name.
 */
public final class SpellExecutor {
	private final FlickForm flickForm = new FlickForm();
	private final WardForm wardForm = new WardForm();
	private final BlinkForm blinkForm = new BlinkForm();
	private final BeamForm beamForm = new BeamForm();
	private final ConeForm coneForm = new ConeForm();
	private final CastService service;

	public SpellExecutor(CastService service) {
		this.service = service;
	}

	public void execute(ServerPlayer caster, Blueprint blueprint) {
		execute(caster, blueprint, WandTier.APPRENTICE, null, null);
	}

	public void executeCompiled(ServerPlayer caster, dev.voicesorcery.program.compile.CompiledSpell compiled,
			WandTier tier, @Nullable UUID pageId, @Nullable UUID castId, CastMode mode,
			@Nullable dev.voicesorcery.program.compile.ShoutProfile shoutProfile) {
		if (service != null && service.instances() != null) {
			service.instances().start(caster, compiled, tier, pageId, castId, mode, shoutProfile);
		}
	}

	public void execute(ServerPlayer caster, Blueprint blueprint, WandTier tier,
			@Nullable UUID pageId, @Nullable UUID castId) {
		ServerConfig config = VoiceSorcery.serverConfig();
		BalanceDefaults balance = config.toBalanceDefaults();
		CompileResult result = SpellCompiler.compile(blueprint.canonical(),
				new CompileContext(balance, config, null));
		if (!result.success()) {
			VoiceSorcery.LOGGER.warn("Cannot compile legacy blueprint for cast: {}", result.errors());
			return;
		}
		CastInstanceServiceAccess.start(service, caster, result.orThrow(), tier, pageId, castId);
	}

	/** Compatibility direct-context entry for unit/debug callers that bypass casting. */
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
		}
	}

	/** Small indirection keeps SpellExecutor independent of runtime package cycles. */
	private static final class CastInstanceServiceAccess {
		static void start(CastService service, ServerPlayer caster,
				dev.voicesorcery.program.compile.CompiledSpell compiled, WandTier tier,
				@Nullable UUID pageId, @Nullable UUID castId) {
			if (service != null && service.instances() != null) {
				service.instances().start(caster, compiled, tier, pageId, castId);
			}
		}
	}
}
