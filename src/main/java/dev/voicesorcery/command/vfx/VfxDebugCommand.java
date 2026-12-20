package dev.voicesorcery.command.vfx;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.command.vfx.VfxDebugRegistry.ChainTargetLocator;
import dev.voicesorcery.command.vfx.VfxDebugRegistry.DebugContext;
import dev.voicesorcery.command.vfx.VfxDebugRegistry.DebugEmission;
import dev.voicesorcery.command.vfx.VfxDebugRegistry.FormHandler;
import dev.voicesorcery.command.vfx.VfxDebugRegistry.ModifierHandler;
import dev.voicesorcery.network.FormVisualS2C;
import dev.voicesorcery.spell.FormVisualEvents;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Operator-only VFX preview command registered as {@code /voicesorcery vfx}
 * inside the existing VoiceSorcery command tree. Gated by gamemaster
 * permission plus {@code debugCommandsEnabled} exactly like the debug subtree.
 * Emits purely cosmetic payloads through {@link FormVisualEvents} in front of
 * the player, ignoring mana/cooldowns and mutating no gameplay state.
 */
public final class VfxDebugCommand {
	private static final int CHAIN_CANDIDATE_SCAN_CAP = 64;

	private VfxDebugCommand() {
	}

	public record PlanResult(boolean success, String message, List<DebugEmission> emissions) {
		public PlanResult {
			message = message == null ? "" : message;
			emissions = emissions == null ? List.of() : List.copyOf(emissions);
		}

		static PlanResult failure(String message) {
			return new PlanResult(false, message, List.of());
		}
	}

	/** Pure gating check shared by command registration and execution. */
	public static boolean isGatingAllowed(boolean hasGamemasterPermission, boolean debugCommandsEnabled) {
		return hasGamemasterPermission && debugCommandsEnabled;
	}

	public static LiteralArgumentBuilder<CommandSourceStack> command() {
		return Commands.literal("vfx")
				.requires(source -> source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)
						&& VoiceSorcery.serverConfig().debugCommandsEnabled)
				.then(Commands.argument("form", StringArgumentType.word())
						.suggests((context, builder) -> {
							for (String id : VfxDebugRegistry.formIds()) {
								builder.suggest(id);
							}
							return builder.buildFuture();
						})
						.then(Commands.argument("effect", StringArgumentType.word())
								.suggests((context, builder) -> {
									for (var effect : WordRegistry.effects()) {
										builder.suggest(effect.id().getPath());
									}
									return builder.buildFuture();
								})
								.executes(context -> execute(context, ""))
								.then(Commands.argument("args", StringArgumentType.greedyString())
										.executes(context -> execute(context,
												StringArgumentType.getString(context, "args"))))));
	}

	/**
	 * Pure planning core: validates gating, parses optional arguments, dispatches
	 * through the form/modifier registries, and returns only cosmetic payloads.
	 */
	public static PlanResult plan(
			boolean hasGamemasterPermission,
			boolean debugCommandsEnabled,
			String rawForm,
			String rawEffect,
			String rawArgs,
			Vec3 origin,
			Vec3 lookDirection,
			ChainTargetLocator chainTargets
	) {
		if (!isGatingAllowed(hasGamemasterPermission, debugCommandsEnabled)) {
			return PlanResult.failure(!hasGamemasterPermission
					? "VoiceSorcery VFX debug command requires gamemaster permission"
					: "VoiceSorcery debug commands are disabled in server config");
		}
		VfxDebugSpec.ParseResult parsed = VfxDebugSpec.parse(rawForm, rawEffect, rawArgs);
		if (!parsed.success()) {
			return PlanResult.failure(parsed.error() == null ? "Invalid VFX debug arguments" : parsed.error());
		}
		VfxDebugSpec spec = parsed.spec();
		FormHandler handler = VfxDebugRegistry.form(spec.form());
		if (handler == null) {
			return PlanResult.failure("Unknown or unimplemented VFX form: " + spec.form()
					+ " (available: " + String.join(", ", VfxDebugRegistry.formIds()) + ")");
		}
		ModifierHandler modifierHandler = null;
		if (spec.modifier() != null) {
			modifierHandler = VfxDebugRegistry.modifier(spec.modifier());
			if (modifierHandler == null) {
				return PlanResult.failure("Unknown or unimplemented VFX modifier: " + spec.modifier()
						+ " (available: " + String.join(", ", VfxDebugRegistry.modifierIds()) + ")");
			}
			if (!handler.supportsModifier(spec.modifier()) || !modifierHandler.supportsForm(spec.form())) {
				return PlanResult.failure("Modifier '" + spec.modifier()
						+ "' is not supported on VFX form '" + spec.form() + "'");
			}
		}
		DebugContext context = new DebugContext(origin, lookDirection, chainTargets);
		try {
			List<DebugEmission> emissions = new ArrayList<>(handler.emit(spec, context));
			if (modifierHandler != null) {
				emissions = new ArrayList<>(modifierHandler.decorate(List.copyOf(emissions), spec, context));
			}
			String modifierText = spec.modifier() == null ? "none" : spec.modifier();
			String message = "VFX debug form=" + spec.form()
					+ " effect=" + spec.effect()
					+ " modifier=" + modifierText
					+ " radius=" + format(spec.radius())
					+ " range=" + format(spec.range())
					+ " weight=" + spec.weight()
					+ " visualMagnitude=" + String.format(Locale.ROOT, "%.2f", spec.visualMagnitude())
					+ " payloads=" + emissions.size();
			return new PlanResult(true, message, emissions);
		} catch (RuntimeException exception) {
			return PlanResult.failure("Could not build VFX debug payload: " + exception.getMessage());
		}
	}

	private static int execute(CommandContext<CommandSourceStack> context, String rawArgs) {
		CommandSourceStack source = context.getSource();
		boolean hasPermission = source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
		boolean debugEnabled = VoiceSorcery.serverConfig().debugCommandsEnabled;
		if (!isGatingAllowed(hasPermission, debugEnabled)) {
			source.sendFailure(Component.literal(!hasPermission
					? "VoiceSorcery VFX debug command requires gamemaster permission"
					: "VoiceSorcery debug commands are disabled in server config"));
			return 0;
		}
		ServerPlayer player;
		try {
			player = source.getPlayerOrException();
		} catch (Exception exception) {
			source.sendFailure(Component.literal("VFX debug command requires a player source"));
			return 0;
		}
		if (!(player.level() instanceof ServerLevel level)) {
			source.sendFailure(Component.literal("VFX debug command requires a server level"));
			return 0;
		}
		String rawForm = StringArgumentType.getString(context, "form");
		String rawEffect = StringArgumentType.getString(context, "effect");
		ChainTargetLocator locator = (endpoint, radius, maxTargets) ->
				nearbyEntityTargets(level, player, endpoint, radius, maxTargets);
		PlanResult result = plan(hasPermission, debugEnabled, rawForm, rawEffect, rawArgs,
				player.getEyePosition(), player.getLookAngle(), locator);
		if (!result.success()) {
			source.sendFailure(Component.literal(result.message()));
			return 0;
		}
		int sent = 0;
		for (DebugEmission emission : result.emissions()) {
			sent += sendEmission(level, emission);
		}
		String text = result.message() + " sent=" + sent;
		source.sendSuccess(() -> Component.literal(text), false);
		return 1;
	}

	private static int sendEmission(ServerLevel level, DebugEmission emission) {
		if (emission == null || emission.payload() == null) {
			return 0;
		}
		FormVisualS2C payload = emission.payload();
		String form = VfxDebugRegistry.normalizeId(payload.form());
		if (VfxDebugRegistry.FORM_BEAM.equals(form)) {
			return FormVisualEvents.sendBeam(level, emission.from(), emission.to(), () -> payload, emission.extent());
		}
		if (VfxDebugRegistry.MODIFIER_CHAIN.equals(form)) {
			return FormVisualEvents.sendChain(level, emission.from(), emission.to(), () -> payload, emission.extent());
		}
		return FormVisualEvents.sendNearby(level, emission.from(), payload, emission.extent());
	}

	private static List<Vec3> nearbyEntityTargets(ServerLevel level, ServerPlayer caster, Vec3 endpoint,
			double radius, int maxTargets) {
		if (level == null || endpoint == null || maxTargets <= 0) {
			return List.of();
		}
		double safeRadius = Double.isFinite(radius)
				? Math.max(0.0, Math.min(FormVisualS2C.MAX_RADIUS, radius)) : 0.0;
		if (safeRadius <= 0.0) {
			return List.of();
		}
		AABB box = new AABB(endpoint, endpoint).inflate(safeRadius);
		int[] evaluated = { 0 };
		List<Entity> found = level.getEntities(caster, box, entity -> {
			if (evaluated[0] >= CHAIN_CANDIDATE_SCAN_CAP) {
				return false;
			}
			evaluated[0]++;
			if (!(entity instanceof LivingEntity living)) {
				return false;
			}
			return !living.isRemoved() && living.isAlive() && !living.isSpectator();
		});
		List<LivingEntity> livingTargets = new ArrayList<>();
		for (Entity entity : found) {
			if (entity instanceof LivingEntity living) {
				livingTargets.add(living);
			}
		}
		livingTargets.sort(Comparator
				.comparingDouble((LivingEntity living) -> living.position().distanceToSqr(endpoint))
				.thenComparing(Entity::getUUID));
		List<Vec3> targets = new ArrayList<>();
		for (LivingEntity living : livingTargets) {
			if (targets.size() >= maxTargets) {
				break;
			}
			targets.add(living.position().add(0.0, living.getBbHeight() * 0.5, 0.0));
		}
		return targets;
	}

	private static String format(double value) {
		if (!Double.isFinite(value)) {
			return "0";
		}
		if (value == Math.rint(value) && Math.abs(value) < 1.0E15) {
			return String.valueOf((long) value);
		}
		return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
	}
}
