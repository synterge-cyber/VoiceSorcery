package dev.voicesorcery.table;

import java.util.UUID;

import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.progression.MutationService;
import dev.voicesorcery.progression.PlayerProgress;
import dev.voicesorcery.progression.ProgressionService;
import dev.voicesorcery.research.ResearchService;

import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

/**
 * Server-side Arcane Table data facade. Phase 5's request handler validates
 * table sessions and delegates to these same progression/research/mutation
 * services; the block now opens the interactive Arcane Table screen.
 */
public final class ArcaneTableService {
	private ArcaneTableService() {
	}

	/** Right-click interaction without a UI: completes First Attunement, or reports readiness. */
	public static void interact(ServerPlayer player) {
		PlayerProgress progress = ProgressionService.progress(player);
		if (progress.isBlocked()) {
			ProgressionService.sendChat(player,
					"Arcane Table: progression data uses an unsupported schema version and is locked.");
			return;
		}
		if (!progress.firstAttunementComplete()) {
			ProgressionService.Result result = ProgressionService.firstAttune(player);
			if (result.success()) {
				ProgressionService.sendChat(player,
						"First Attunement complete. Starter Words learned; research unlocked; Flick cantrip enrolled.");
			} else if ("wand_required".equals(result.reason())) {
				ProgressionService.sendChat(player,
						"First Attunement requires carrying an Apprentice's Wand.");
			} else {
				ProgressionService.sendChat(player, "First Attunement failed: " + result.reason());
			}
			return;
		}
		ProgressionService.sendChat(player,
				"Arcane Table ready: " + progress.knownWords().size() + " Words known, "
						+ progress.pages().size() + " pages, " + progress.codex().size() + " Codex entries.");
	}

	public static ProgressionService.Result firstAttune(ServerPlayer player) {
		return ProgressionService.firstAttune(player);
	}

	public static ProgressionService.Result forge(ServerPlayer player, Blueprint draft, String name) {
		return ProgressionService.forge(player, draft, name);
	}

	public static ProgressionService.Result reinscribe(ServerPlayer player, String signature, String name) {
		return ProgressionService.reinscribe(player, signature, name);
	}

	public static ProgressionService.Result deletePage(ServerPlayer player, UUID pageId) {
		return ProgressionService.deletePage(player, pageId);
	}

	public static ProgressionService.Result forgetCodexEntry(ServerPlayer player, String signature, boolean confirmed) {
		return ProgressionService.forgetCodexEntry(player, signature, confirmed);
	}

	public static ProgressionService.Result attunePage(ServerPlayer player, UUID pageId, boolean attuned) {
		return ProgressionService.attunePage(player, pageId, attuned);
	}

	public static ProgressionService.Result research(ServerPlayer player, Identifier wordId) {
		return ResearchService.research(player, wordId);
	}

	public static MutationService.Result chooseMutation(ServerPlayer player, UUID pageId, Identifier mutationId) {
		return MutationService.choose(player, pageId, mutationId);
	}

	public static ProgressionService.Result upgradeToAdept(ServerPlayer player) {
		return ProgressionService.upgradeToAdept(player);
	}
}
