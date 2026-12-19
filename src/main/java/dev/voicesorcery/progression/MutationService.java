package dev.voicesorcery.progression;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.balance.BalanceDefaults;
import dev.voicesorcery.balance.CostModel;
import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.blueprint.BlueprintError;
import dev.voicesorcery.blueprint.BlueprintValidator;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.registry.ModItems;

import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

/** Rank 1 mutation offer and selection rules (section 6.7). */
public final class MutationService {
	public record Option(MutationRegistry.Definition definition, int weight, boolean fitsCurrentWand, boolean fitsAdeptWand) {
	}

	public record Result(
			boolean success,
			String reason,
			GrimoirePage page,
			Identifier mutation,
			boolean adeptRequired
	) {
	}

	private MutationService() {
	}

	public static List<Option> options(ServerPlayer player, GrimoirePage page) {
		List<Option> result = new ArrayList<>();
		if (page == null || page.blueprint() == null || page.blueprint().effect() == null) {
			return result;
		}
		ServerConfig config = VoiceSorcery.serverConfig();
		BalanceDefaults balance = config.toBalanceDefaults();
		WandTier heldTier = ModItems.tierOf(player.getMainHandItem()).orElse(WandTier.APPRENTICE);
		int currentCap = balance.caps(heldTier).weightCap();
		int adeptCap = balance.caps(WandTier.ADEPT).weightCap();
		CostModel model = new CostModel(balance);
		for (MutationRegistry.Definition definition : MutationRegistry.optionsFor(page.blueprint().effect())) {
			Blueprint candidate = page.blueprint().withMutation(definition.id()).canonical();
			int weight;
			try {
				weight = model.weight(candidate);
			} catch (RuntimeException exception) {
				continue;
			}
			result.add(new Option(definition, weight, weight <= currentCap, weight <= adeptCap));
		}
		return result;
	}

	/** True if no offered mutation fits the held wand's Weight cap. */
	public static boolean bothOptionsBlocked(ServerPlayer player, GrimoirePage page) {
		List<Option> options = options(player, page);
		if (options.isEmpty()) {
			return false;
		}
		for (Option option : options) {
			if (option.fitsCurrentWand()) {
				return false;
			}
		}
		return true;
	}

	public static Result choose(ServerPlayer player, UUID pageId, Identifier mutationId) {
		if (player == null) {
			return new Result(false, "player_required", null, mutationId, false);
		}
		PlayerProgress progress = ProgressionService.progress(player);
		if (progress.isBlocked()) {
			return new Result(false, "progress_unavailable", null, mutationId, false);
		}
		GrimoirePage page = progress.page(pageId);
		if (page == null) {
			return new Result(false, "page_not_found", null, mutationId, false);
		}
		if (!page.isLegacyBlueprint() || page.blueprint() == null) {
			return new Result(false, "invalid_mutation", page, mutationId, false);
		}
		if (page.rank() >= 1 || page.isMutated()) {
			return new Result(false, "already_mutated", page, mutationId, false);
		}
		if (!page.hasCompletedTrialRequirement()) {
			return new Result(false, "trials_incomplete", page, mutationId, false);
		}
		ServerConfig config = VoiceSorcery.serverConfig();
		BalanceDefaults balance = config.toBalanceDefaults();
		WandTier heldTier = ModItems.tierOf(player.getMainHandItem()).orElse(null);
		if (heldTier == null) {
			return new Result(false, "wand_required", page, mutationId, false);
		}
		WandTier.Caps caps = balance.caps(heldTier);
		if (caps.rankCap() < 1) {
			return new Result(false, "rank_cap", page, mutationId, false);
		}
		MutationRegistry.Definition definition = MutationRegistry.get(mutationId).orElse(null);
		if (definition == null
				|| page.blueprint().effect() == null
				|| !definition.primaryEffect().equals(page.blueprint().effect())
				|| !MutationRegistry.optionsFor(page.blueprint().effect()).contains(definition)) {
			return new Result(false, "invalid_mutation", page, mutationId, false);
		}
		Blueprint evolved = page.blueprint().withMutation(mutationId).canonical();
		BlueprintValidator validator = new BlueprintValidator(balance, config.caps.maxModifiersPerBlueprint);
		BlueprintValidator.Result validation = validator.validate(
				evolved,
				BlueprintValidator.ValidationContext.forPlayer(progress.knownWords(), heldTier)
		);
		if (!validation.valid()) {
			if (validation.has(BlueprintError.WEIGHT_CAP_EXCEEDED)) {
				boolean adeptRequired = bothOptionsBlocked(player, page);
				return new Result(false, "weight_cap", page, mutationId, adeptRequired);
			}
			return new Result(false, "invalid_blueprint", page, mutationId, false);
		}
		Blueprint canonical = validation.canonical();
		page.applyMutation(mutationId, canonical, 1);
		ProgressionService.sync(player);
		return new Result(true, "mutated", page, mutationId, false);
	}
}
