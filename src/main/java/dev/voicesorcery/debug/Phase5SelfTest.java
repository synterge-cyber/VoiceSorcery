package dev.voicesorcery.debug;

import java.util.List;
import java.util.UUID;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.balance.BalanceDefaults;
import dev.voicesorcery.balance.CostModel;
import dev.voicesorcery.balance.PreviewMetrics;
import dev.voicesorcery.balance.SpellPower;
import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.network.ForgeConfirmC2S;
import dev.voicesorcery.network.ForgeDraftC2S;
import dev.voicesorcery.network.ForgePreviewS2C;
import dev.voicesorcery.network.PageActionC2S;
import dev.voicesorcery.network.ResearchC2S;
import dev.voicesorcery.network.TableSyncS2C;
import dev.voicesorcery.network.TableUpgradeC2S;
import dev.voicesorcery.progression.GrimoirePage;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.progression.PlayerProgress;
import dev.voicesorcery.progression.ProgressionService;
import dev.voicesorcery.progression.TrialService;
import dev.voicesorcery.registry.ModAttachments;
import dev.voicesorcery.registry.ModBlocks;
import dev.voicesorcery.registry.ModItems;
import dev.voicesorcery.spell.CastService;
import dev.voicesorcery.table.TableRequestHandler;
import dev.voicesorcery.table.TableSessionManager;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Dedicated-server Phase 5 selftest: drives the Arcane Table server request
 * handlers as a modified/ordinary client would (open, preview, forge,
 * re-inscribe, page actions, research, mutation, upgrade) and verifies that
 * invalid, unbound, out-of-range and unauthorised requests are rejected.
 */
public final class Phase5SelfTest {
	public static final String LOG_PREFIX = "[phase5-selftest]";
	private static final UUID CASTER_ID = UUID.fromString("00000000-0000-4000-8000-0000000005c1");
	private static final UUID OTHER_ID = UUID.fromString("00000000-0000-4000-8000-0000000005c2");
	private static final BlockPos TABLE_POS = new BlockPos(100, 150, 94);

	private static volatile String lastStatus = "idle";
	private static volatile boolean running;

	private Phase5SelfTest() {
	}

	public static int start(CommandSourceStack source) {
		if (running) {
			source.sendFailure(Component.literal("Phase5 selftest already running: " + lastStatus));
			return 0;
		}
		running = true;
		lastStatus = "running";
		VoiceSorcery.LOGGER.info("{} START", LOG_PREFIX);
		int checks = 0;
		try {
			checks = new Runner(source).run();
			final int passCount = checks;
			lastStatus = "done PASS checks=" + checks;
			VoiceSorcery.LOGGER.info("{} RESULT PASS checks={}", LOG_PREFIX, checks);
			source.sendSuccess(() -> Component.literal("Phase5 selftest PASS (" + passCount + " checks)"), true);
		} catch (Throwable throwable) {
			String message = throwable.getClass().getSimpleName() + ": " + throwable.getMessage();
			lastStatus = "done FAIL " + message;
			VoiceSorcery.LOGGER.error("{} RESULT FAIL {}", LOG_PREFIX, message, throwable);
			source.sendFailure(Component.literal("Phase5 selftest FAIL: " + message));
		} finally {
			running = false;
		}
		return 1;
	}

	public static int status(CommandSourceStack source) {
		source.sendSuccess(() -> Component.literal("Phase5 selftest status: " + lastStatus), false);
		return 1;
	}

	private static final class Runner {
		final CommandSourceStack source;
		final ServerLevel level;
		TestDummyPlayer caster;
		TestDummyPlayer other;
		ChunkPos ticketChunk;
		BlockState previousTableState;
		int passed;

		Runner(CommandSourceStack source) {
			this.source = source;
			this.level = source.getServer().overworld();
		}

		int run() {
			try {
				setup();
				openAndPreview();
				forgeAndCodex();
				pageActionsAndTrials();
				researchThroughHandler();
				shockAndRendMutations();
				mutationAndUpgrade();
				rejectionsAndBinding();
				return passed;
			} finally {
				cleanup();
			}
		}

		void setup() {
			CastService service = VoiceSorcery.castService();
			if (service != null) {
				service.reset();
				service.clearActiveSessionsForTest();
				service.wards().clear();
				service.scheduler().clear();
			}
			TableSessionManager.clearAll();
			ticketChunk = new ChunkPos(6, 5);
			level.getChunkSource().addTicketWithRadius(TicketType.PLAYER_LOADING, ticketChunk, 5);
			level.getChunkSource().addTicketWithRadius(TicketType.PLAYER_SIMULATION, ticketChunk, 5);
			previousTableState = level.getBlockState(TABLE_POS);
			level.setBlockAndUpdate(TABLE_POS, ModBlocks.ARCANE_TABLE.defaultBlockState());
			caster = new TestDummyPlayer(level, CASTER_ID, "[VS P5 Caster]");
			caster.setGameMode(GameType.SURVIVAL);
			caster.setPos(100.5, 150.0, 92.5);
			caster.setItemSlot(EquipmentSlot.MAINHAND, ModItems.apprenticeWand());
			caster.setAttached(ModAttachments.PLAYER_PROGRESS, new PlayerProgress());
			other = new TestDummyPlayer(level, OTHER_ID, "[VS P5 Other]");
			other.setGameMode(GameType.SURVIVAL);
			other.setPos(101.5, 150.0, 92.5);
			other.setItemSlot(EquipmentSlot.MAINHAND, ModItems.apprenticeWand());
			other.setAttached(ModAttachments.PLAYER_PROGRESS, new PlayerProgress());
			check("setup-table-block-and-fresh-players",
					level.getBlockState(TABLE_POS).is(ModBlocks.ARCANE_TABLE)
							&& !ProgressionService.progress(caster).firstAttunementComplete()
							&& !ProgressionService.progress(other).firstAttunementComplete());
		}

		void openAndPreview() {
			TableSyncS2C opened = TableRequestHandler.open(caster, TABLE_POS);
			PlayerProgress progress = ProgressionService.progress(caster);
			check("open-binds-session-and-completes-first-attunement",
					opened != null
							&& "first_attune".equals(opened.result().action())
							&& opened.result().success()
							&& TableRequestHandler.sessionValid(caster)
							&& progress.firstAttunementComplete()
							&& progress.cantripEnrolled()
							&& progress.knownWords().size() == 4
							&& progress.aether() == 100
							&& opened.aether() == 100
							&& opened.maxAether() == 100
							&& "apprentice".equals(opened.wandTier())
							&& opened.weightCap() == 6
							&& opened.attunedCap() == 3
							&& opened.rankCap() == 1
							&& opened.pages().isEmpty()
							&& opened.codex().isEmpty()
							&& opened.research().size() == 16
							&& opened.upgrade().hasRankOne() == false
							&& opened.upgrade().canUpgrade() == false);

			ForgePreviewS2C empty = TableRequestHandler.handleForgeDraft(caster,
					new ForgeDraftC2S(1, Blueprint.forged(null, null, List.of(), 0, 0), ""));
			check("preview-empty-draft-reports-missing-words-and-name",
					!empty.previewAvailable()
							&& !empty.canInscribe()
							&& hasError(empty, "missing_form")
							&& hasError(empty, "missing_effect")
							&& "invalid_name".equals(empty.nameError())
							&& empty.powerTier().isEmpty()
							&& empty.damageMultiplier() == 0.0
							&& empty.controlMultiplier() == 0.0
							&& empty.focusPoints() == 0
							&& empty.maxTargets() == 0
							&& empty.areaBlocks() == 0.0
							&& empty.expectedTotalDamage() == 0.0);

			Blueprint fireDart = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 1, 0);
			BalanceDefaults balance = VoiceSorcery.serverConfig().toBalanceDefaults();
			PreviewMetrics expectedFireDartMetrics = PreviewMetrics.compute(
					fireDart, VoiceSorcery.serverConfig(), WandTier.APPRENTICE);
			CostModel.Preview expectedFireDart = new CostModel(balance).preview(fireDart);
			SpellPower expectedApprenticePower = SpellPower.of(fireDart, WandTier.APPRENTICE, balance);
			ForgePreviewS2C noPaper = TableRequestHandler.handleForgeDraft(caster,
					new ForgeDraftC2S(2, fireDart, "Fire Dart"));
			check("preview-valid-draft-stats-and-missing-paper",
					noPaper.previewAvailable()
							&& noPaper.weight() == expectedFireDart.weight()
							&& noPaper.castAetherCost() == expectedFireDart.aetherCost()
							&& noPaper.channelTicks() == expectedFireDart.channelTicks()
							&& noPaper.cooldownTicks() == expectedFireDart.cooldownTicks()
							&& !noPaper.signature().isEmpty()
							&& !noPaper.knownSignature()
							&& noPaper.paperCost() == 2
							&& noPaper.inscriptionAetherCost() == 10
							&& noPaper.paperHave() == 0
							&& !noPaper.affordable()
							&& !noPaper.canInscribe()
							&& noPaper.maxTargets() == expectedFireDartMetrics.maxTargets()
							&& noPaper.areaBlocks() == expectedFireDartMetrics.areaBlocks()
							&& noPaper.expectedTotalDamage() == expectedFireDartMetrics.expectedTotalDamage()
							&& hasError(noPaper, "insufficient_materials"));

			caster.getInventory().add(new ItemStack(Items.PAPER, 5));
			ForgePreviewS2C ready = TableRequestHandler.handleForgeDraft(caster,
					new ForgeDraftC2S(3, fireDart, "Fire Dart"));
			check("preview-affordable-and-inscribable",
					ready.previewAvailable()
							&& ready.affordable()
							&& ready.canInscribe()
							&& ready.paperHave() == 5
							&& ready.aetherHave() == 100
							&& ready.nameError().isEmpty()
							&& ready.errors().isEmpty()
							&& WandTier.APPRENTICE.id().equals(ready.powerTier())
							&& ready.damageMultiplier() == expectedApprenticePower.damage()
							&& ready.controlMultiplier() == expectedApprenticePower.control()
							&& ready.focusPoints() == expectedApprenticePower.focusPoints()
							&& ready.maxTargets() == 1
							&& ready.areaBlocks() == 0.0
							&& Math.abs(ready.expectedTotalDamage()
									- expectedFireDartMetrics.expectedTotalDamage()) < 1.0E-9);

			Blueprint focusedDraft = fireDart.withSizeLevel(2);
			caster.setItemSlot(EquipmentSlot.MAINHAND, ModItems.adeptWand());
			ForgePreviewS2C focusedPreview = TableRequestHandler.handleForgeDraft(caster,
					new ForgeDraftC2S(30, focusedDraft, "Focused Fire Dart"));
			caster.setItemSlot(EquipmentSlot.MAINHAND, ModItems.apprenticeWand());
			SpellPower expectedAdeptPower = SpellPower.of(focusedDraft, WandTier.ADEPT, balance);
			check("preview-power-tracks-held-tier-and-focus",
					focusedPreview.previewAvailable()
							&& WandTier.ADEPT.id().equals(focusedPreview.powerTier())
							&& focusedPreview.damageMultiplier() == expectedAdeptPower.damage()
							&& focusedPreview.controlMultiplier() == expectedAdeptPower.control()
							&& focusedPreview.focusPoints() == 2
							&& Math.abs(expectedAdeptPower.damage() - expectedApprenticePower.damage()) < 1.0E-9
							&& expectedAdeptPower.control() > expectedApprenticePower.control());

			Blueprint unlearned = Blueprint.forged(WordRegistry.FLICK, WordRegistry.RIME, List.of(), 0, 0);
			ForgePreviewS2C unlearnedPreview = TableRequestHandler.handleForgeDraft(caster,
					new ForgeDraftC2S(4, unlearned, "Frost Dart"));
			Blueprint overweight = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 2, 2);
			ForgePreviewS2C overweightPreview = TableRequestHandler.handleForgeDraft(caster,
					new ForgeDraftC2S(5, overweight, "Too Heavy"));
			Blueprint badSplit = Blueprint.forged(WordRegistry.WARD, WordRegistry.EMBER,
					List.of(WordRegistry.SPLIT), 0, 0);
			ForgePreviewS2C badSplitPreview = TableRequestHandler.handleForgeDraft(caster,
					new ForgeDraftC2S(6, badSplit, "Bad Split"));
			Blueprint mutatedDraft = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 1, 0)
					.withMutation(MutationRegistry.CINDER);
			ForgePreviewS2C mutatedPreview = TableRequestHandler.handleForgeDraft(caster,
					new ForgeDraftC2S(7, mutatedDraft, "Pre-Mutated"));
			check("preview-rejects-unlearned-overweight-incompatible-and-mutation",
					hasError(unlearnedPreview, "word_not_known") && !unlearnedPreview.canInscribe()
							&& hasError(overweightPreview, "weight_cap_exceeded") && !overweightPreview.canInscribe()
							&& hasError(badSplitPreview, "incompatible_modifier") && !badSplitPreview.canInscribe()
							&& hasError(mutatedPreview, "mutation_not_allowed") && !mutatedPreview.canInscribe());
		}

		void forgeAndCodex() {
			PlayerProgress progress = ProgressionService.progress(caster);
			Blueprint fireDart = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 1, 0);
			CostModel.Preview expectedFireDart = new CostModel(
					VoiceSorcery.serverConfig().toBalanceDefaults()).preview(fireDart);
			TableSyncS2C forged = TableRequestHandler.handleForgeConfirm(caster,
					new ForgeConfirmC2S(ForgeConfirmC2S.Mode.FORGE, fireDart, "", "Fire Dart"));
			GrimoirePage page = progress.pages().isEmpty() ? null : progress.pages().values().iterator().next();
			check("forge-confirm-creates-page-and-codex-through-handler",
					forged != null
							&& "forge".equals(forged.result().action())
							&& forged.result().success()
							&& "forged".equals(forged.result().reason())
							&& "first_inscription".equals(forged.result().detail())
							&& page != null
							&& forged.result().pageId().equals(page.id().toString())
							&& "Fire Dart".equals(forged.result().pageName())
							&& forged.pages().size() == 1
							&& forged.codex().size() == 1
							&& forged.aether() == 90
							&& ProgressionService.countItem(caster, Items.PAPER) == 3
							&& forged.pages().get(0).attuned() == false
							&& forged.pages().get(0).trials().size() == 3
							&& forged.pages().get(0).mutationOptions().size() == 2);
			TableSyncS2C.PageView pageView = forged.pages().get(0);
			TableSyncS2C.MutationOptionView cinder = option(pageView, MutationRegistry.CINDER);
			TableSyncS2C.MutationOptionView flare = option(pageView, MutationRegistry.FLARE);
			check("page-view-has-stats-and-mutation-weight-impacts",
					pageView.weight() == expectedFireDart.weight()
							&& pageView.castAetherCost() == expectedFireDart.aetherCost()
							&& pageView.channelTicks() == expectedFireDart.channelTicks()
							&& pageView.cooldownTicks() == expectedFireDart.cooldownTicks()
							&& cinder != null && cinder.weightDelta() == 1 && cinder.totalWeight() == 5
							&& cinder.fitsCurrentWand()
							&& flare != null && flare.weightDelta() == 2 && flare.totalWeight() == 6
							&& flare.fitsCurrentWand());
			TableSyncS2C.CodexView codexEntry = forged.codex().get(0);
			check("codex-view-shows-source-count-affordability-and-forget-gate",
					codexEntry.pageCount() == 1
							&& codexEntry.inscriptionCount() == 1
							&& codexEntry.canReinscribe()
							&& !codexEntry.forgetAllowed()
							&& codexEntry.weight() == expectedFireDart.weight()
							&& codexEntry.castAetherCost() == expectedFireDart.aetherCost());

			ForgePreviewS2C duplicatePreview = TableRequestHandler.handleForgeDraft(caster,
					new ForgeDraftC2S(8, Blueprint.forged(WordRegistry.FLICK, WordRegistry.GALE, List.of(), 0, 0),
							"fire dart"));
			check("preview-duplicate-name-case-insensitive",
					"name_taken".equals(duplicatePreview.nameError()) && !duplicatePreview.canInscribe());
			TableSyncS2C duplicateConfirm = TableRequestHandler.handleForgeConfirm(caster,
					new ForgeConfirmC2S(ForgeConfirmC2S.Mode.FORGE,
							Blueprint.forged(WordRegistry.FLICK, WordRegistry.GALE, List.of(), 0, 0), "", "fire dart"));
			check("forge-confirm-rejects-duplicate-name-without-charge",
					!duplicateConfirm.result().success()
							&& "name_taken".equals(duplicateConfirm.result().reason())
							&& progress.aether() == 90
							&& ProgressionService.countItem(caster, Items.PAPER) == 3
							&& progress.pages().size() == 1);

			ForgePreviewS2C knownPreview = TableRequestHandler.handleForgeDraft(caster,
					new ForgeDraftC2S(9, fireDart, "Fire Dart Copy"));
			check("preview-known-signature-shows-cheap-reinscription",
					knownPreview.knownSignature()
							&& knownPreview.paperCost() == 1
							&& knownPreview.inscriptionAetherCost() == 0
							&& knownPreview.canInscribe()
							&& knownPreview.signature().equals(page.baseSignature()));

			TableSyncS2C reinscribed = TableRequestHandler.handleForgeConfirm(caster,
					new ForgeConfirmC2S(ForgeConfirmC2S.Mode.REINSCRIBE, null, page.baseSignature(), "Fire Dart II"));
			GrimoirePage page2 = findPage(progress, "Fire Dart II");
			check("codex-reinscribe-through-handler-costs-one-paper-no-aether",
					reinscribed.result().success()
							&& "reinscribed".equals(reinscribed.result().reason())
							&& page2 != null && !page2.id().equals(page.id())
							&& reinscribed.aether() == 90
							&& ProgressionService.countItem(caster, Items.PAPER) == 2
							&& reinscribed.codex().get(0).inscriptionCount() == 2
							&& reinscribed.codex().get(0).pageCount() == 2
							&& !reinscribed.codex().get(0).forgetAllowed());
		}

		void pageActionsAndTrials() {
			PlayerProgress progress = ProgressionService.progress(caster);
			GrimoirePage page1 = findPage(progress, "Fire Dart");
			GrimoirePage page2 = findPage(progress, "Fire Dart II");
			check("pages-found-for-actions", page1 != null && page2 != null);
			TableSyncS2C renamed = TableRequestHandler.handlePageAction(caster,
					new PageActionC2S(PageActionC2S.Action.RENAME, page1.id(), "", "Fire Dart Prime", "", false));
			check("page-action-rename-updates-name",
					renamed.result().success()
							&& "renamed".equals(renamed.result().reason())
							&& "Fire Dart Prime".equals(page1.displayName()));
			TableSyncS2C renameConflict = TableRequestHandler.handlePageAction(caster,
					new PageActionC2S(PageActionC2S.Action.RENAME, page1.id(), "", "Fire Dart II", "", false));
			check("page-action-rename-rejects-case-insensitive-conflict",
					!renameConflict.result().success()
							&& "name_taken".equals(renameConflict.result().reason())
							&& "Fire Dart Prime".equals(page1.displayName()));

			TableSyncS2C attuned = TableRequestHandler.handlePageAction(caster,
					new PageActionC2S(PageActionC2S.Action.ATTUNE, page1.id(), "", "", "", false));
			TableSyncS2C.PageView attunedView = pageView(attuned, page1.id());
			check("page-action-attune-marks-active-and-ordered",
					attuned.result().success()
							&& attunedView != null
							&& attunedView.attuned()
							&& attunedView.activeAttuned()
							&& attunedView.attunedIndex() == 0);
			TableSyncS2C detached = TableRequestHandler.handlePageAction(caster,
					new PageActionC2S(PageActionC2S.Action.DETACH, page1.id(), "", "", "", false));
			TableSyncS2C.PageView detachedView = pageView(detached, page1.id());
			check("page-action-detach-removes-attunement",
					detached.result().success()
							&& detachedView != null
							&& !detachedView.attuned()
							&& detachedView.attunedIndex() == -1);

			GrimoirePage extra1 = ProgressionService.debugCreatePage(caster,
					Blueprint.forged(WordRegistry.FLICK, WordRegistry.GALE, List.of(), 0, 0), false, false, "Extra One");
			GrimoirePage extra2 = ProgressionService.debugCreatePage(caster,
					Blueprint.forged(WordRegistry.WARD, WordRegistry.GALE, List.of(), 0, 0), false, false, "Extra Two");
			GrimoirePage extra3 = ProgressionService.debugCreatePage(caster,
					Blueprint.forged(WordRegistry.FLICK, WordRegistry.GALE, List.of(), 1, 0), false, false, "Extra Three");
			TableRequestHandler.handlePageAction(caster,
					new PageActionC2S(PageActionC2S.Action.ATTUNE, page1.id(), "", "", "", false));
			TableRequestHandler.handlePageAction(caster,
					new PageActionC2S(PageActionC2S.Action.ATTUNE, extra1.id(), "", "", "", false));
			TableRequestHandler.handlePageAction(caster,
					new PageActionC2S(PageActionC2S.Action.ATTUNE, extra2.id(), "", "", "", false));
			TableSyncS2C third = TableRequestHandler.handlePageAction(caster,
					new PageActionC2S(PageActionC2S.Action.ATTUNE, extra3.id(), "", "", "", false));
			check("apprentice-attunement-cap-three-enforced-through-handler",
					!third.result().success()
							&& "attunement_full".equals(third.result().reason())
							&& progress.attunedOrder().size() == 3);

			// Delete Fire Dart II, then forget the Fire Dart blueprint only after both pages are gone.
			TableSyncS2C deleted2 = TableRequestHandler.handlePageAction(caster,
					new PageActionC2S(PageActionC2S.Action.DELETE, page2.id(), "", "", "", false));
			TableSyncS2C unconfirmed = TableRequestHandler.handlePageAction(caster,
					new PageActionC2S(PageActionC2S.Action.FORGET_CODEX, null, page1.baseSignature(), "", "", false));
			TableSyncS2C blockedForget = TableRequestHandler.handlePageAction(caster,
					new PageActionC2S(PageActionC2S.Action.FORGET_CODEX, null, page1.baseSignature(), "", "", true));
			TableSyncS2C deleted1 = TableRequestHandler.handlePageAction(caster,
					new PageActionC2S(PageActionC2S.Action.DELETE, page1.id(), "", "", "", false));
			TableSyncS2C forgotten = TableRequestHandler.handlePageAction(caster,
					new PageActionC2S(PageActionC2S.Action.FORGET_CODEX, null, page1.baseSignature(), "", "", true));
			check("delete-keeps-codex-and-forget-needs-confirmation-after-pages-gone",
					deleted2.result().success()
							&& !unconfirmed.result().success() && "confirmation_required".equals(unconfirmed.result().reason())
							&& !blockedForget.result().success() && "page_exists".equals(blockedForget.result().reason())
							&& deleted1.result().success()
							&& forgotten.result().success()
							&& "forgotten".equals(forgotten.result().reason())
							&& progress.codexEntry(page1.baseSignature()) == null);

			// Complete two trials on Extra One so later mutation UI has an eligible page.
			GrimoirePage eligible = findPage(progress, "Extra One");
			List<Identifier> trials = eligible.trials();
			boolean first = TrialService.recordEvent(caster, eligible.id(), trials.get(0));
			boolean second = TrialService.recordEvent(caster, eligible.id(), trials.get(1));
			check("trials-recorded-for-mutation-render",
					first && second && eligible.hasCompletedTrialRequirement());
		}

		void researchThroughHandler() {
			PlayerProgress progress = ProgressionService.progress(caster);
			// Missing materials must fail atomically.
			TableSyncS2C missing = TableRequestHandler.handleResearch(caster, new ResearchC2S(WordRegistry.RIME.toString()));
			check("research-handler-rejects-missing-materials-atomically",
					!missing.result().success()
							&& "insufficient_materials".equals(missing.result().reason())
							&& !progress.knowsWord(WordRegistry.RIME)
							&& progress.aether() == 90);

			caster.getInventory().add(new ItemStack(Items.POWDER_SNOW_BUCKET, 1));
			caster.getInventory().add(new ItemStack(Items.LAPIS_LAZULI, 1));
			caster.getInventory().add(new ItemStack(Items.SLIME_BALL, 1));
			caster.getInventory().add(new ItemStack(Items.AMETHYST_SHARD, 3));
			caster.getInventory().add(new ItemStack(Items.ENDER_PEARL, 1));
			caster.getInventory().add(new ItemStack(Items.PHANTOM_MEMBRANE, 1));
			caster.getInventory().add(new ItemStack(Items.LIGHTNING_ROD, 1));
			caster.getInventory().add(new ItemStack(Items.IRON_INGOT, 1));
			caster.getInventory().add(new ItemStack(Items.FLINT, 2));
			TableSyncS2C ready = TableRequestHandler.buildSync(caster, progress, TableSyncS2C.ActionResult.none());
			long readyCount = ready.research().stream().filter(TableSyncS2C.ResearchView::canResearch).count();
			check("research-sync-shows-sixteen-recipes-materials-and-readiness",
					ready.research().size() == 16
							&& readyCount == 6
							&& ready.research().stream().filter(TableSyncS2C.ResearchView::parentKnown).count() == 13
							&& ready.research().stream().flatMap(view -> view.materials().stream())
									.anyMatch(material -> material.itemId().equals("minecraft:lapis_lazuli")
											&& material.need() == 1 && material.have() == 1)
							&& ready.research().stream().flatMap(view -> view.materials().stream())
									.anyMatch(material -> material.itemId().equals("minecraft:lightning_rod")
											&& material.need() == 1 && material.have() == 1)
							&& ready.research().stream().flatMap(view -> view.materials().stream())
									.anyMatch(material -> material.itemId().equals("minecraft:flint")
											&& material.need() == 2 && material.have() == 2)
							&& ready.research().stream().flatMap(view -> view.materials().stream())
									.anyMatch(material -> material.itemId().equals("minecraft:spyglass")
											&& material.need() == 1 && material.have() == 0));

			TableSyncS2C rime = TableRequestHandler.handleResearch(caster, new ResearchC2S(WordRegistry.RIME.toString()));
			TableSyncS2C split = TableRequestHandler.handleResearch(caster, new ResearchC2S(WordRegistry.SPLIT.toString()));
			TableSyncS2C blink = TableRequestHandler.handleResearch(caster, new ResearchC2S(WordRegistry.BLINK.toString()));
			// Regenerate Aether before the two 25-cost recipes so all five are affordable here.
			progress.setAether(100);
			TableSyncS2C shock = TableRequestHandler.handleResearch(caster, new ResearchC2S(WordRegistry.SHOCK.toString()));
			TableSyncS2C rend = TableRequestHandler.handleResearch(caster, new ResearchC2S(WordRegistry.REND.toString()));
			boolean oldWordsCheck = rime.result().success() && split.result().success() && blink.result().success()
					&& shock.result().success() && rend.result().success()
					&& progress.knownWords().size() == 9
					&& progress.aether() == 50
					&& ProgressionService.countItem(caster, Items.POWDER_SNOW_BUCKET) == 0
					&& ProgressionService.countItem(caster, Items.LAPIS_LAZULI) == 0
					&& ProgressionService.countItem(caster, Items.SLIME_BALL) == 0
					&& ProgressionService.countItem(caster, Items.AMETHYST_SHARD) == 0
					&& ProgressionService.countItem(caster, Items.ENDER_PEARL) == 0
					&& ProgressionService.countItem(caster, Items.PHANTOM_MEMBRANE) == 0
					&& ProgressionService.countItem(caster, Items.LIGHTNING_ROD) == 0
					&& ProgressionService.countItem(caster, Items.IRON_INGOT) == 0
					&& ProgressionService.countItem(caster, Items.FLINT) == 0
					&& rend.research().stream().filter(TableSyncS2C.ResearchView::known).count() == 5;
			check("research-handler-learns-all-five-v013-words-and-consumes-materials", oldWordsCheck,
					"rime=" + rime.result().reason() + " split=" + split.result().reason()
							+ " blink=" + blink.result().reason() + " shock=" + shock.result().reason()
							+ " rend=" + rend.result().reason()
							+ " known=" + progress.knownWords().size() + " aether=" + progress.aether()
							+ " powder=" + ProgressionService.countItem(caster, Items.POWDER_SNOW_BUCKET)
							+ " lapis=" + ProgressionService.countItem(caster, Items.LAPIS_LAZULI)
							+ " slime=" + ProgressionService.countItem(caster, Items.SLIME_BALL)
							+ " amethyst=" + ProgressionService.countItem(caster, Items.AMETHYST_SHARD)
							+ " pearl=" + ProgressionService.countItem(caster, Items.ENDER_PEARL)
							+ " membrane=" + ProgressionService.countItem(caster, Items.PHANTOM_MEMBRANE)
							+ " rod=" + ProgressionService.countItem(caster, Items.LIGHTNING_ROD)
							+ " iron=" + ProgressionService.countItem(caster, Items.IRON_INGOT)
							+ " flint=" + ProgressionService.countItem(caster, Items.FLINT)
							+ " knownViews=" + rend.research().stream()
									.filter(TableSyncS2C.ResearchView::known).count());

			caster.getInventory().add(new ItemStack(Items.SPYGLASS, 1));
			caster.getInventory().add(new ItemStack(Items.PRISMARINE_CRYSTALS, 2));
			caster.getInventory().add(new ItemStack(Items.WIND_CHARGE, 1));
			caster.getInventory().add(new ItemStack(Items.FEATHER, 2));
			caster.getInventory().add(new ItemStack(Items.IRON_INGOT, 3));
			caster.getInventory().add(new ItemStack(Items.GUNPOWDER, 4));
			caster.getInventory().add(new ItemStack(Items.IRON_CHAIN, 1));
			caster.getInventory().add(new ItemStack(Items.AMETHYST_SHARD, 2));
			caster.getInventory().add(new ItemStack(Items.ARROW, 2));
			caster.getInventory().add(new ItemStack(Items.FIRE_CHARGE, 1));
			TableSyncS2C allReady = TableRequestHandler.buildSync(caster, progress, TableSyncS2C.ActionResult.none());
			check("research-sync-shows-all-v014-recipes-ready-after-parents",
					allReady.research().stream().allMatch(TableSyncS2C.ResearchView::parentKnown)
							&& allReady.research().stream().filter(TableSyncS2C.ResearchView::canResearch).count() == 6);
			progress.setAether(100);
			TableSyncS2C beam = TableRequestHandler.handleResearch(caster, new ResearchC2S(WordRegistry.BEAM.toString()));
			TableSyncS2C cone = TableRequestHandler.handleResearch(caster, new ResearchC2S(WordRegistry.CONE.toString()));
			TableSyncS2C quake = TableRequestHandler.handleResearch(caster, new ResearchC2S(WordRegistry.QUAKE.toString()));
			check("research-handler-learns-beam-cone-and-quake",
					beam.result().success() && cone.result().success() && quake.result().success()
							&& progress.knowsWord(WordRegistry.BEAM)
							&& progress.knowsWord(WordRegistry.CONE)
							&& progress.knowsWord(WordRegistry.QUAKE)
							&& progress.knownWords().size() == 12
							&& progress.aether() == 20
							&& ProgressionService.countItem(caster, Items.SPYGLASS) == 0
							&& ProgressionService.countItem(caster, Items.PRISMARINE_CRYSTALS) == 0
							&& ProgressionService.countItem(caster, Items.WIND_CHARGE) == 0
							&& ProgressionService.countItem(caster, Items.FEATHER) == 0
							&& ProgressionService.countItem(caster, Items.GUNPOWDER) == 2
							&& ProgressionService.countItem(caster, Items.IRON_INGOT) == 1);
			progress.setAether(100);
			TableSyncS2C chain = TableRequestHandler.handleResearch(caster, new ResearchC2S(WordRegistry.CHAIN.toString()));
			TableSyncS2C pierce = TableRequestHandler.handleResearch(caster, new ResearchC2S(WordRegistry.PIERCE.toString()));
			TableSyncS2C detonate = TableRequestHandler.handleResearch(caster, new ResearchC2S(WordRegistry.DETONATE.toString()));
			check("research-handler-learns-chain-pierce-and-detonate",
					chain.result().success() && pierce.result().success() && detonate.result().success()
							&& progress.knowsWord(WordRegistry.CHAIN)
							&& progress.knowsWord(WordRegistry.PIERCE)
							&& progress.knowsWord(WordRegistry.DETONATE)
							&& progress.knownWords().size() == 15
							&& progress.aether() == 30
							&& ProgressionService.countItem(caster, Items.IRON_CHAIN) == 0
							&& ProgressionService.countItem(caster, Items.AMETHYST_SHARD) == 0
							&& ProgressionService.countItem(caster, Items.ARROW) == 0
							&& ProgressionService.countItem(caster, Items.IRON_INGOT) == 0
							&& ProgressionService.countItem(caster, Items.GUNPOWDER) == 0
							&& ProgressionService.countItem(caster, Items.FIRE_CHARGE) == 0
							&& detonate.research().stream().filter(TableSyncS2C.ResearchView::known).count() == 11);

			caster.setItemSlot(EquipmentSlot.MAINHAND, ModItems.adeptWand());
			Blueprint multiDraft = Blueprint.forged(WordRegistry.BEAM, WordRegistry.EMBER,
					List.of(WordRegistry.PIERCE, WordRegistry.CHAIN), 0, 0);
			ForgePreviewS2C multiPreview = TableRequestHandler.handleForgeDraft(caster,
					new ForgeDraftC2S(91, multiDraft, "Multi Modifier"));
			caster.setItemSlot(EquipmentSlot.MAINHAND, ModItems.apprenticeWand());
			ServerConfig previewConfig = VoiceSorcery.serverConfig();
			PreviewMetrics multiMetrics = PreviewMetrics.compute(
					multiDraft, previewConfig, WandTier.ADEPT);
			double multiEmber = previewConfig.spells.emberDamage
					* SpellPower.of(multiDraft, WandTier.ADEPT, previewConfig.toBalanceDefaults()).damage();
			double multiPierce = previewConfig.spells.pierceFalloff;
			double multiChain = previewConfig.spells.chainFalloff;
			double expectedMultiDamage = multiEmber * (1.0 + multiPierce
					+ multiPierce * multiPierce + multiChain + multiChain * multiChain);
			check("forge-preview-supports-selected-modifier-list-and-metric-fields",
					multiPreview.previewAvailable()
							&& multiPreview.maxTargets() == 5
							&& multiPreview.maxTargets() == multiMetrics.maxTargets()
							&& multiPreview.areaBlocks() == multiMetrics.areaBlocks()
							&& Math.abs(multiPreview.expectedTotalDamage() - multiMetrics.expectedTotalDamage()) < 1.0E-9
							&& Math.abs(multiPreview.expectedTotalDamage() - expectedMultiDamage) < 1.0E-6);
			Blueprint conflictDraft = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER,
					List.of(WordRegistry.SPLIT, WordRegistry.PIERCE), 0, 0);
			Blueprint limitDraft = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER,
					List.of(WordRegistry.CHAIN, WordRegistry.PIERCE, WordRegistry.DETONATE), 0, 0);
			ForgePreviewS2C conflictPreview = TableRequestHandler.handleForgeDraft(caster,
					new ForgeDraftC2S(92, conflictDraft, "Conflict Draft"));
			ForgePreviewS2C limitPreview = TableRequestHandler.handleForgeDraft(caster,
					new ForgeDraftC2S(93, limitDraft, "Limit Draft"));
			check("forge-preview-surfaces-modifier-conflict-and-limit-errors",
					hasError(conflictPreview, "modifier_conflict")
							&& hasError(limitPreview, "modifier_limit_exceeded"));
			progress.setAether(50);
			TableSyncS2C repeat = TableRequestHandler.handleResearch(caster, new ResearchC2S(WordRegistry.RIME.toString()));
			TableSyncS2C unknown = TableRequestHandler.handleResearch(caster, new ResearchC2S("voicesorcery:no_such_word"));
			check("research-handler-rejects-known-and-unknown-recipes",
					!repeat.result().success() && "already_known".equals(repeat.result().reason())
							&& !unknown.result().success() && "unknown_recipe".equals(unknown.result().reason()));
		}

		void shockAndRendMutations() {
			PlayerProgress progress = ProgressionService.progress(caster);
			progress.setAether(100);
			caster.getInventory().add(new ItemStack(Items.PAPER, 4));
			TableSyncS2C shockForged = TableRequestHandler.handleForgeConfirm(caster,
					new ForgeConfirmC2S(ForgeConfirmC2S.Mode.FORGE,
							Blueprint.forged(WordRegistry.FLICK, WordRegistry.SHOCK, List.of(), 0, 0), "", "Shock Dart"));
			TableSyncS2C rendForged = TableRequestHandler.handleForgeConfirm(caster,
					new ForgeConfirmC2S(ForgeConfirmC2S.Mode.FORGE,
							Blueprint.forged(WordRegistry.FLICK, WordRegistry.REND, List.of(), 0, 0), "", "Rend Dart"));
			GrimoirePage shockPage = findPage(progress, "Shock Dart");
			GrimoirePage rendPage = findPage(progress, "Rend Dart");
			check("research-enables-shock-and-rend-forge-through-handler",
					shockForged.result().success() && rendForged.result().success()
							&& shockPage != null && rendPage != null
							&& shockPage.trials().size() == 3 && rendPage.trials().size() == 3);

			TrialService.recordEvent(caster, shockPage.id(), shockPage.trials().get(0));
			TrialService.recordEvent(caster, shockPage.id(), shockPage.trials().get(1));
			TrialService.recordEvent(caster, rendPage.id(), rendPage.trials().get(0));
			TrialService.recordEvent(caster, rendPage.id(), rendPage.trials().get(1));
			TableSyncS2C before = TableRequestHandler.buildSync(caster, progress, TableSyncS2C.ActionResult.none());
			TableSyncS2C.PageView shockView = pageView(before, shockPage.id());
			TableSyncS2C.PageView rendView = pageView(before, rendPage.id());
			TableSyncS2C.MutationOptionView chain = shockView == null ? null : option(shockView, MutationRegistry.SHOCK_CHAIN);
			TableSyncS2C.MutationOptionView overload = shockView == null ? null : option(shockView, MutationRegistry.OVERLOAD);
			TableSyncS2C.MutationOptionView deepCut = rendView == null ? null : option(rendView, MutationRegistry.DEEP_CUT);
			TableSyncS2C.MutationOptionView sunder = rendView == null ? null : option(rendView, MutationRegistry.SUNDER);
			check("shock-and-rend-pages-offer-both-mutations-after-trials",
					shockView != null && rendView != null
							&& shockView.mutationOptions().size() == 2
							&& rendView.mutationOptions().size() == 2
							&& chain != null && chain.weightDelta() == 1 && chain.totalWeight() == 5
							&& chain.fitsCurrentWand()
							&& overload != null && overload.weightDelta() == 2 && overload.totalWeight() == 6
							&& overload.fitsCurrentWand()
							&& deepCut != null && deepCut.weightDelta() == 2 && deepCut.totalWeight() == 5
							&& deepCut.fitsCurrentWand()
							&& sunder != null && sunder.weightDelta() == 1 && sunder.totalWeight() == 4
							&& sunder.fitsCurrentWand());

			TableSyncS2C shockMutated = TableRequestHandler.handlePageAction(caster,
					new PageActionC2S(PageActionC2S.Action.CHOOSE_MUTATION, shockPage.id(), "", "",
							MutationRegistry.OVERLOAD.toString(), false));
			TableSyncS2C rendMutated = TableRequestHandler.handlePageAction(caster,
					new PageActionC2S(PageActionC2S.Action.CHOOSE_MUTATION, rendPage.id(), "", "",
							MutationRegistry.SUNDER.toString(), false));
			check("shock-overload-and-rend-sunder-apply-through-handler",
					shockMutated.result().success() && "mutated".equals(shockMutated.result().reason())
							&& shockPage.rank() == 1 && MutationRegistry.OVERLOAD.equals(shockPage.mutation())
							&& rendMutated.result().success() && "mutated".equals(rendMutated.result().reason())
							&& rendPage.rank() == 1 && MutationRegistry.SUNDER.equals(rendPage.mutation()));

			// A Weight-6 Shock page reaches the Apprentice cap; both mutations exceed it until Adept.
			GrimoirePage heavyShock = ProgressionService.debugCreatePage(caster,
					Blueprint.forged(WordRegistry.FLICK, WordRegistry.SHOCK, List.of(), 0, 2), false, false, "Heavy Shock");
			TrialService.recordEvent(caster, heavyShock.id(), heavyShock.trials().get(0));
			TrialService.recordEvent(caster, heavyShock.id(), heavyShock.trials().get(1));
			TableSyncS2C beforeHeavy = TableRequestHandler.buildSync(caster, progress, TableSyncS2C.ActionResult.none());
			TableSyncS2C.PageView heavyView = pageView(beforeHeavy, heavyShock.id());
			boolean heavyBlocked = heavyView != null
					&& heavyView.mutationOptions().stream().noneMatch(TableSyncS2C.MutationOptionView::fitsCurrentWand)
					&& heavyView.mutationOptions().stream().allMatch(TableSyncS2C.MutationOptionView::fitsAdeptWand);
			TableSyncS2C blockedShockMutation = TableRequestHandler.handlePageAction(caster,
					new PageActionC2S(PageActionC2S.Action.CHOOSE_MUTATION, heavyShock.id(), "", "",
							MutationRegistry.SHOCK_CHAIN.toString(), false));
			check("shock-page-weight-cap-blocks-mutation-until-adept",
					heavyBlocked
							&& !blockedShockMutation.result().success()
							&& "weight_cap".equals(blockedShockMutation.result().reason())
							&& blockedShockMutation.result().adeptRequired()
							&& heavyShock.rank() == 0 && heavyShock.mutation() == null);
		}

		void mutationAndUpgrade() {
			PlayerProgress progress = ProgressionService.progress(caster);
			// Heavy page: weight 6 before mutation, so both Rank 1 options exceed Apprentice cap 6.
			GrimoirePage heavy = ProgressionService.debugCreatePage(caster,
					Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 2, 1), false, false, "Heavy UI");
			TrialService.recordEvent(caster, heavy.id(), heavy.trials().get(0));
			TrialService.recordEvent(caster, heavy.id(), heavy.trials().get(1));
			TableSyncS2C before = TableRequestHandler.buildSync(caster, progress, TableSyncS2C.ActionResult.none());
			TableSyncS2C.PageView heavyView = pageView(before, heavy.id());
			boolean bothBlocked = heavyView != null
					&& heavyView.mutationOptions().stream().noneMatch(TableSyncS2C.MutationOptionView::fitsCurrentWand)
					&& heavyView.mutationOptions().stream().allMatch(TableSyncS2C.MutationOptionView::fitsAdeptWand);
			TableSyncS2C blockedMutation = TableRequestHandler.handlePageAction(caster,
					new PageActionC2S(PageActionC2S.Action.CHOOSE_MUTATION, heavy.id(), "", "",
							MutationRegistry.CINDER.toString(), false));
			check("mutation-choice-blocked-over-apprentice-cap-lists-adept-options",
					bothBlocked
							&& !blockedMutation.result().success()
							&& "weight_cap".equals(blockedMutation.result().reason())
							&& blockedMutation.result().adeptRequired()
							&& heavy.rank() == 0
							&& heavy.mutation() == null);

			// Invalid mutation for the page's Effect is rejected.
			TableSyncS2C wrongMutation = TableRequestHandler.handlePageAction(caster,
					new PageActionC2S(PageActionC2S.Action.CHOOSE_MUTATION, heavy.id(), "", "",
							MutationRegistry.GUST.toString(), false));
			check("mutation-choice-rejects-wrong-effect-option",
					!wrongMutation.result().success()
							&& "invalid_mutation".equals(wrongMutation.result().reason()));

			// Upgrade before any Rank 1 page (fresh other player bound at the table) fails without consuming.
			TableRequestHandler.open(other, TABLE_POS);
			other.getInventory().add(new ItemStack(Items.GOLD_INGOT, 1));
			other.getInventory().add(new ItemStack(Items.LAPIS_BLOCK, 1));
			other.getInventory().add(new ItemStack(Items.AMETHYST_CLUSTER, 1));
			TableSyncS2C otherUpgradeView = TableRequestHandler.buildSync(other, ProgressionService.progress(other),
					TableSyncS2C.ActionResult.none());
			TableSyncS2C earlyUpgrade = TableRequestHandler.handleUpgrade(other);
			check("upgrade-handler-requires-rank1-deed-without-consuming-materials",
					otherUpgradeView.upgrade().materials().stream().allMatch(material -> material.have() >= material.need())
							&& !otherUpgradeView.upgrade().hasRankOne()
							&& !otherUpgradeView.upgrade().canUpgrade()
							&& !earlyUpgrade.result().success()
							&& "rank1_page_required".equals(earlyUpgrade.result().reason())
							&& ModItems.tierOf(other.getMainHandItem()).orElse(null) == WandTier.APPRENTICE
							&& ProgressionService.countItem(other, Items.GOLD_INGOT) == 1
							&& ProgressionService.countItem(other, Items.LAPIS_BLOCK) == 1
							&& ProgressionService.countItem(other, Items.AMETHYST_CLUSTER) == 1);

			// Forge a fresh page through the handler now that all Words are known and paper is available.
			caster.getInventory().add(new ItemStack(Items.PAPER, 4));
			Blueprint emberDart = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 1, 0);
			TableSyncS2C emberForged = TableRequestHandler.handleForgeConfirm(caster,
					new ForgeConfirmC2S(ForgeConfirmC2S.Mode.FORGE, emberDart, "", "Ember Dart"));
			GrimoirePage emberPage = findPage(progress, "Ember Dart");
			check("forge-second-blueprint-after-research-through-handler",
					emberForged.result().success() && emberPage != null && progress.knownWords().size() == 15);
			TrialService.recordEvent(caster, emberPage.id(), emberPage.trials().get(0));
			TrialService.recordEvent(caster, emberPage.id(), emberPage.trials().get(1));
			TableSyncS2C mutated = TableRequestHandler.handlePageAction(caster,
					new PageActionC2S(PageActionC2S.Action.CHOOSE_MUTATION, emberPage.id(), "", "",
							MutationRegistry.CINDER.toString(), false));
			TableSyncS2C.PageView mutatedView = pageView(mutated, emberPage.id());
			check("mutation-choice-applies-cinder-and-updates-effective-stats",
					mutated.result().success()
							&& "mutated".equals(mutated.result().reason())
							&& emberPage.rank() == 1
							&& MutationRegistry.CINDER.equals(emberPage.mutation())
							&& mutatedView != null
							&& mutatedView.rank() == 1
							&& "voicesorcery:cinder".equals(mutatedView.mutation())
							&& mutatedView.weight() == 5
							&& mutatedView.mutationOptions().isEmpty());
			TableSyncS2C twice = TableRequestHandler.handlePageAction(caster,
					new PageActionC2S(PageActionC2S.Action.CHOOSE_MUTATION, emberPage.id(), "", "",
							MutationRegistry.FLARE.toString(), false));
			check("second-mutation-choice-rejected",
					!twice.result().success() && "already_mutated".equals(twice.result().reason()));

			caster.getInventory().add(new ItemStack(Items.GOLD_INGOT, 1));
			caster.getInventory().add(new ItemStack(Items.LAPIS_BLOCK, 1));
			caster.getInventory().add(new ItemStack(Items.AMETHYST_CLUSTER, 1));
			TableSyncS2C upgradeReady = TableRequestHandler.buildSync(caster, progress,
					TableSyncS2C.ActionResult.none());
			TableSyncS2C upgraded = TableRequestHandler.handleUpgrade(caster);
			check("upgrade-handler-consumes-materials-and-applies-adept-caps",
					upgradeReady.upgrade().hasRankOne()
							&& upgradeReady.upgrade().canUpgrade()
							&& !upgradeReady.upgrade().alreadyAdept()
							&& upgraded.result().success()
							&& "upgraded".equals(upgraded.result().reason())
							&& "adept".equals(upgraded.wandTier())
							&& upgraded.weightCap() == 10
							&& upgraded.maxAether() == 160
							&& upgraded.attunedCap() == 4
							&& upgraded.upgrade().alreadyAdept()
							&& !upgraded.upgrade().canUpgrade()
							&& ModItems.tierOf(caster.getMainHandItem()).orElse(null) == WandTier.ADEPT
							&& ProgressionService.countItem(caster, ModItems.APPRENTICE_WAND) == 0
							&& ProgressionService.countItem(caster, Items.GOLD_INGOT) == 0
							&& ProgressionService.countItem(caster, Items.LAPIS_BLOCK) == 0
							&& ProgressionService.countItem(caster, Items.AMETHYST_CLUSTER) == 0
							&& progress.page(emberPage.id()) != null
							&& !progress.codex().isEmpty());
			TableSyncS2C heavyAfterUpgrade = TableRequestHandler.handlePageAction(caster,
					new PageActionC2S(PageActionC2S.Action.CHOOSE_MUTATION, heavy.id(), "", "",
							MutationRegistry.CINDER.toString(), false));
			check("heavy-mutation-fits-after-adept-upgrade",
					heavyAfterUpgrade.result().success()
							&& heavy.rank() == 1
							&& MutationRegistry.CINDER.equals(heavy.mutation()));
			TableSyncS2C again = TableRequestHandler.handleUpgrade(caster);
			check("second-upgrade-rejected-already-adept",
					!again.result().success() && "already_adept".equals(again.result().reason()));
		}

		void rejectionsAndBinding() {
			PlayerProgress progress = ProgressionService.progress(caster);
			GrimoirePage target = findPage(progress, "Ember Dart");
			int pagesBefore = progress.pages().size();
			int aetherBefore = progress.aether();
			int paperBefore = ProgressionService.countItem(caster, Items.PAPER);

			// Modified client sends an incompatible confirm directly without preview.
			Blueprint badSplit = Blueprint.forged(WordRegistry.WARD, WordRegistry.EMBER,
					List.of(WordRegistry.SPLIT), 0, 0);
			TableSyncS2C cheatBlueprint = TableRequestHandler.handleForgeConfirm(caster,
					new ForgeConfirmC2S(ForgeConfirmC2S.Mode.FORGE, badSplit, "", "Cheat Bad Split"));
			// Modified client sends re-inscribe for unknown signature.
			TableSyncS2C cheatSignature = TableRequestHandler.handleForgeConfirm(caster,
					new ForgeConfirmC2S(ForgeConfirmC2S.Mode.REINSCRIBE, null, "deadbeef", "Cheat Codex"));
			// Modified client deletes/renames/chooses mutation for unknown page or invalid mutation.
			TableSyncS2C unknownDelete = TableRequestHandler.handlePageAction(caster,
					new PageActionC2S(PageActionC2S.Action.DELETE, UUID.randomUUID(), "", "", "", false));
			TableSyncS2C invalidMutation = TableRequestHandler.handlePageAction(caster,
					new PageActionC2S(PageActionC2S.Action.CHOOSE_MUTATION, target.id(), "", "",
							"voicesorcery:not_a_mutation", false));
			TableSyncS2C agentNullAction = TableRequestHandler.handlePageAction(caster,
					new PageActionC2S(null, target.id(), "", "", "", false));
			check("modified-client-invalid-requests-rejected-no-mutation",
					!cheatBlueprint.result().success()
							&& "incompatible_modifier".equals(cheatBlueprint.result().reason())
							&& !cheatSignature.result().success()
							&& "codex_not_found".equals(cheatSignature.result().reason())
							&& !unknownDelete.result().success()
							&& "page_not_found".equals(unknownDelete.result().reason())
							&& !invalidMutation.result().success()
							&& "already_mutated".equals(invalidMutation.result().reason())
							&& !agentNullAction.result().success()
							&& "unknown_action".equals(agentNullAction.result().reason())
							&& progress.pages().size() == pagesBefore
							&& progress.aether() == aetherBefore
							&& ProgressionService.countItem(caster, Items.PAPER) == paperBefore);

			// Other player bound to its own session cannot touch the caster's pages.
			TableSyncS2C otherAction = TableRequestHandler.handlePageAction(other,
					new PageActionC2S(PageActionC2S.Action.ATTUNE, target.id(), "", "", "", false));
			TableSyncS2C otherRename = TableRequestHandler.handlePageAction(other,
					new PageActionC2S(PageActionC2S.Action.RENAME, target.id(), "", "Stolen", "", false));
			check("bound-other-player-cannot-act-on-foreign-page",
					!otherAction.result().success()
							&& "page_not_found".equals(otherAction.result().reason())
							&& !otherRename.result().success()
							&& "page_not_found".equals(otherRename.result().reason())
							&& !"Stolen".equals(target.displayName()));

			// Other player (Apprentice) cannot confirm an overweight draft even if preview is bypassed.
			Blueprint otherOverweight = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 2, 2);
			TableSyncS2C otherCheat = TableRequestHandler.handleForgeConfirm(other,
					new ForgeConfirmC2S(ForgeConfirmC2S.Mode.FORGE, otherOverweight, "", "Other Heavy"));
			check("other-player-overweight-confirm-rejected",
					!otherCheat.result().success()
							&& "weight_cap_exceeded".equals(otherCheat.result().reason())
							&& ProgressionService.progress(other).pages().isEmpty());

			// Other player cannot forge a Word it has not learned even with a valid bound session.
			ForgePreviewS2C otherPreview = TableRequestHandler.handleForgeDraft(other,
					new ForgeDraftC2S(20, Blueprint.forged(WordRegistry.FLICK, WordRegistry.RIME, List.of(), 0, 0),
							"Other Frost"));
			TableSyncS2C otherForge = TableRequestHandler.handleForgeConfirm(other,
					new ForgeConfirmC2S(ForgeConfirmC2S.Mode.FORGE,
							Blueprint.forged(WordRegistry.FLICK, WordRegistry.RIME, List.of(), 0, 0), "", "Other Frost"));
			check("other-player-unlearned-word-rejected-through-preview-and-confirm",
					hasError(otherPreview, "word_not_known")
							&& !otherPreview.canInscribe()
							&& !otherForge.result().success()
							&& "word_not_known".equals(otherForge.result().reason())
							&& ProgressionService.progress(other).pages().isEmpty());

			// Unbound player request has no table session at all.
			TableSessionManager.clear(other);
			TableSyncS2C unboundResearch = TableRequestHandler.handleResearch(other,
					new ResearchC2S(WordRegistry.RIME.toString()));
			TableSyncS2C unboundUpgrade = TableRequestHandler.handleUpgrade(other);
			ForgePreviewS2C unboundPreview = TableRequestHandler.handleForgeDraft(other,
					new ForgeDraftC2S(21, Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 0, 0),
							"Unbound"));
			check("unbound-session-requests-rejected",
					!unboundResearch.result().success()
							&& "table_unbound".equals(unboundResearch.result().reason())
							&& !unboundUpgrade.result().success()
							&& "table_unbound".equals(unboundUpgrade.result().reason())
							&& hasError(unboundPreview, "table_unbound")
							&& !unboundPreview.canInscribe());

			// Moving out of reach invalidates the binding; breaking the table block also invalidates it.
			TableRequestHandler.open(caster, TABLE_POS);
			Vec3 originalPos = caster.position();
			caster.setPos(originalPos.x + 12.0, originalPos.y, originalPos.z);
			TableSyncS2C tooFar = TableRequestHandler.handlePageAction(caster,
					new PageActionC2S(PageActionC2S.Action.RENAME, target.id(), "", "Too Far", "", false));
			caster.setPos(originalPos);
			boolean validBackInRange = TableRequestHandler.sessionValid(caster);
			level.setBlockAndUpdate(TABLE_POS, previousTableState);
			boolean validAfterBreak = TableRequestHandler.sessionValid(caster);
			TableSyncS2C afterBreak = TableRequestHandler.handlePageAction(caster,
					new PageActionC2S(PageActionC2S.Action.RENAME, target.id(), "", "After Break", "", false));
			TableSyncS2C afterBreakResearch = TableRequestHandler.handleResearch(caster,
					new ResearchC2S(WordRegistry.RIME.toString()));
			TableSyncS2C afterBreakUpgrade = TableRequestHandler.handleUpgrade(caster);
			level.setBlockAndUpdate(TABLE_POS, ModBlocks.ARCANE_TABLE.defaultBlockState());
			check("binding-rechecks-distance-and-table-block-on-every-action",
					!tooFar.result().success()
							&& "table_unbound".equals(tooFar.result().reason())
							&& validBackInRange
							&& !validAfterBreak
							&& !afterBreak.result().success()
							&& "table_unbound".equals(afterBreak.result().reason())
							&& !afterBreakResearch.result().success()
							&& "table_unbound".equals(afterBreakResearch.result().reason())
							&& !afterBreakUpgrade.result().success()
							&& "table_unbound".equals(afterBreakUpgrade.result().reason())
							&& "Ember Dart".equals(target.displayName()));

			// Progress survives the table session being cleared and relog-like sync rebuild.
			TableRequestHandler.open(caster, TABLE_POS);
			TableSyncS2C resync = TableRequestHandler.buildSync(caster, progress, TableSyncS2C.ActionResult.none());
			check("resync-keeps-progression-and-reports-adept-tier",
					"adept".equals(resync.wandTier())
							&& resync.pages().size() == progress.pages().size()
							&& resync.codex().size() == progress.codex().size()
							&& resync.upgrade().alreadyAdept()
							&& resync.firstAttunementComplete()
							&& resync.cantripEnrolled());
		}

		void cleanup() {
			try {
				TableSessionManager.clearAll();
				CastService service = VoiceSorcery.castService();
				if (service != null) {
					service.clearActiveSessionsForTest();
					service.wards().clear();
					service.scheduler().clear();
					service.statuses().clear();
				}
				if (previousTableState != null) {
					level.setBlockAndUpdate(TABLE_POS, previousTableState);
				}
				for (TestDummyPlayer player : List.of(caster, other)) {
					if (player != null) {
						player.removeAttached(ModAttachments.PLAYER_PROGRESS);
					}
				}
				if (ticketChunk != null) {
					level.getChunkSource().removeTicketWithRadius(TicketType.PLAYER_LOADING, ticketChunk, 5);
					level.getChunkSource().removeTicketWithRadius(TicketType.PLAYER_SIMULATION, ticketChunk, 5);
					ticketChunk = null;
				}
			} catch (RuntimeException exception) {
				VoiceSorcery.LOGGER.warn("{} cleanup issue: {}", LOG_PREFIX, exception.getMessage());
			}
		}

		void check(String name, boolean condition) {
			check(name, condition, "");
		}

		void check(String name, boolean condition, String failureDetail) {
			if (!condition) {
				throw new IllegalStateException("check failed: " + name
						+ (failureDetail == null || failureDetail.isEmpty() ? "" : " (" + failureDetail + ")"));
			}
			passed++;
			VoiceSorcery.LOGGER.info("{} PASS {}", LOG_PREFIX, name);
		}

		static boolean hasError(ForgePreviewS2C preview, String code) {
			return preview.errors().stream().anyMatch(error -> code.equals(error.code()));
		}

		static GrimoirePage findPage(PlayerProgress progress, String name) {
			for (GrimoirePage page : progress.pages().values()) {
				if (name.equals(page.displayName())) {
					return page;
				}
			}
			return null;
		}

		static TableSyncS2C.PageView pageView(TableSyncS2C sync, UUID pageId) {
			for (TableSyncS2C.PageView view : sync.pages()) {
				if (view.id().equals(pageId)) {
					return view;
				}
			}
			return null;
		}

		static TableSyncS2C.MutationOptionView option(TableSyncS2C.PageView page, Identifier mutationId) {
			for (TableSyncS2C.MutationOptionView option : page.mutationOptions()) {
				if (mutationId.toString().equals(option.id())) {
					return option;
				}
			}
			return null;
		}
	}
}
