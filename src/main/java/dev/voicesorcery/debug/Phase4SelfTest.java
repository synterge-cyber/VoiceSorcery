package dev.voicesorcery.debug;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.DataResult;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.balance.BalanceDefaults;
import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.blueprint.Blueprint;
import dev.voicesorcery.blueprint.BlueprintCodec;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.progression.CodexEntry;
import dev.voicesorcery.progression.GrimoirePage;
import dev.voicesorcery.progression.MutationRegistry;
import dev.voicesorcery.progression.MutationService;
import dev.voicesorcery.progression.PlayerProgress;
import dev.voicesorcery.progression.ProgressCodec;
import dev.voicesorcery.progression.ProgressionService;
import dev.voicesorcery.progression.TrialDefinition;
import dev.voicesorcery.progression.TrialService;
import dev.voicesorcery.registry.ModAttachments;
import dev.voicesorcery.registry.ModItems;
import dev.voicesorcery.research.ResearchService;
import dev.voicesorcery.spell.CastService;
import dev.voicesorcery.spell.EffectApplier;
import dev.voicesorcery.spell.SpellContext;
import dev.voicesorcery.word.WordRegistry;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.phys.Vec3;

/**
 * Dedicated-server Phase 4 selftest: drives the complete progression loop on
 * fresh dummy players through the real services, verifies trial hooks and
 * persistence round-trips, and logs PASS/FAIL checks.
 */
public final class Phase4SelfTest {
	public static final String LOG_PREFIX = "[phase4-selftest]";
	private static final UUID CASTER_ID = UUID.fromString("00000000-0000-4000-8000-0000000004c1");
	private static final UUID OTHER_ID = UUID.fromString("00000000-0000-4000-8000-0000000004c2");

	private static volatile String lastStatus = "idle";
	private static volatile boolean running;

	private Phase4SelfTest() {
	}

	public static int start(CommandSourceStack source) {
		if (running) {
			source.sendFailure(Component.literal("Phase4 selftest already running: " + lastStatus));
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
			source.sendSuccess(() -> Component.literal("Phase4 selftest PASS (" + passCount + " checks)"), true);
		} catch (Throwable throwable) {
			String message = throwable.getClass().getSimpleName() + ": " + throwable.getMessage();
			lastStatus = "done FAIL " + message;
			VoiceSorcery.LOGGER.error("{} RESULT FAIL {}", LOG_PREFIX, message, throwable);
			source.sendFailure(Component.literal("Phase4 selftest FAIL: " + message));
		} finally {
			running = false;
		}
		return 1;
	}

	public static int status(CommandSourceStack source) {
		source.sendSuccess(() -> Component.literal("Phase4 selftest status: " + lastStatus), false);
		return 1;
	}

	private static final class Runner {
		final CommandSourceStack source;
		final ServerLevel level;
		TestDummyPlayer caster;
		TestDummyPlayer other;
		TestDummyPlayer reloaded;
		int passed;
		ChunkPos ticketChunk;
		TestZombie zombie;

		Runner(CommandSourceStack source) {
			this.source = source;
			this.level = source.getServer().overworld();
		}

		int run() {
			try {
				setup();
				firstAttunement();
				research();
				forgeAndCodex();
				attunementAndTrials();
				mutationAndUpgrade();
				secondPlayerIsolation();
				persistenceAndRelog();
				return passed;
			} finally {
				cleanup();
			}
		}

		void setup() {
			CastService service = VoiceSorcery.castService();
			service.reset();
			service.clearActiveSessionsForTest();
			service.wards().clear();
			service.scheduler().clear();
			ticketChunk = new ChunkPos(6, 5);
			level.getChunkSource().addTicketWithRadius(
					net.minecraft.server.level.TicketType.PLAYER_LOADING, ticketChunk, 5);
			level.getChunkSource().addTicketWithRadius(
					net.minecraft.server.level.TicketType.PLAYER_SIMULATION, ticketChunk, 5);
			caster = new TestDummyPlayer(level, CASTER_ID, "[VS P4 Caster]");
			caster.setGameMode(GameType.SURVIVAL);
			caster.setPos(100.5, 150.0, 92.5);
			caster.setItemSlot(EquipmentSlot.MAINHAND, ModItems.apprenticeWand());
			caster.setAttached(ModAttachments.PLAYER_PROGRESS, new PlayerProgress());
			other = new TestDummyPlayer(level, OTHER_ID, "[VS P4 Other]");
			other.setGameMode(GameType.SURVIVAL);
			other.setPos(100.5, 150.0, 94.5);
			other.setAttached(ModAttachments.PLAYER_PROGRESS, new PlayerProgress());
			check("setup-fresh-progress-empty",
					!ProgressionService.progress(caster).firstAttunementComplete()
							&& ProgressionService.progress(caster).aether() == 0
							&& ProgressionService.progress(caster).pages().isEmpty());
		}

		void firstAttunement() {
			caster.getInventory().clearContent();
			ProgressionService.Result noWand = ProgressionService.firstAttune(caster);
			check("first-attunement-requires-apprentice-wand",
					!noWand.success() && "wand_required".equals(noWand.reason())
							&& !ProgressionService.progress(caster).firstAttunementComplete());
			caster.setItemSlot(EquipmentSlot.MAINHAND, ModItems.apprenticeWand());
			ProgressionService.Result attuned = ProgressionService.firstAttune(caster);
			PlayerProgress progress = ProgressionService.progress(caster);
			check("first-attunement-grants-starters-cantrip-and-aether",
					attuned.success()
							&& progress.firstAttunementComplete()
							&& progress.cantripEnrolled()
							&& progress.knownWords().size() == 4
							&& progress.knowsWord(WordRegistry.FLICK)
							&& progress.knowsWord(WordRegistry.WARD)
							&& progress.knowsWord(WordRegistry.EMBER)
							&& progress.knowsWord(WordRegistry.GALE)
							&& progress.aether() == 100
							&& progress.pages().isEmpty()
							&& ProgressionService.hasItem(caster, ModItems.APPRENTICE_WAND));
			ProgressionService.Result again = ProgressionService.firstAttune(caster);
			check("first-attunement-idempotent-rejected", !again.success() && "already_attuned".equals(again.reason()));
		}

		void research() {
			caster.getInventory().clearContent();
			caster.setItemSlot(EquipmentSlot.MAINHAND, ModItems.apprenticeWand());
			caster.getInventory().add(new ItemStack(Items.POWDER_SNOW_BUCKET, 1));
			// Missing lapis: must fail atomically without consuming powder snow or Aether.
			ProgressionService.Result missing = ResearchService.research(caster, WordRegistry.RIME);
			check("research-fails-atomically-without-materials",
					!missing.success() && "insufficient_materials".equals(missing.reason())
							&& ProgressionService.progress(caster).aether() == 100
							&& !ProgressionService.progress(caster).knowsWord(WordRegistry.RIME)
							&& ProgressionService.countItem(caster, Items.POWDER_SNOW_BUCKET) == 1);
			caster.getInventory().add(new ItemStack(Items.LAPIS_LAZULI, 1));
			caster.getInventory().add(new ItemStack(Items.SLIME_BALL, 1));
			caster.getInventory().add(new ItemStack(Items.AMETHYST_SHARD, 3));
			caster.getInventory().add(new ItemStack(Items.ENDER_PEARL, 1));
			caster.getInventory().add(new ItemStack(Items.PHANTOM_MEMBRANE, 1));
			caster.getInventory().add(new ItemStack(Items.LIGHTNING_ROD, 1));
			caster.getInventory().add(new ItemStack(Items.IRON_INGOT, 1));
			caster.getInventory().add(new ItemStack(Items.FLINT, 2));
			ProgressionService.Result rime = ResearchService.research(caster, WordRegistry.RIME);
			PlayerProgress progress = ProgressionService.progress(caster);
			check("research-rime-consumes-materials-and-aether",
					rime.success() && progress.knowsWord(WordRegistry.RIME)
							&& progress.aether() == 80
							&& ProgressionService.countItem(caster, Items.POWDER_SNOW_BUCKET) == 0
							&& ProgressionService.countItem(caster, Items.LAPIS_LAZULI) == 0);
			ProgressionService.Result split = ResearchService.research(caster, WordRegistry.SPLIT);
			check("research-split-consumes-materials-and-aether",
					split.success() && progress.knowsWord(WordRegistry.SPLIT)
							&& progress.aether() == 60
							&& ProgressionService.countItem(caster, Items.SLIME_BALL) == 0
							&& ProgressionService.countItem(caster, Items.AMETHYST_SHARD) == 2);
			ProgressionService.Result blink = ResearchService.research(caster, WordRegistry.BLINK);
			check("research-blink-consumes-materials-and-aether",
					blink.success() && progress.knowsWord(WordRegistry.BLINK)
							&& progress.aether() == 40
							&& progress.knownWords().size() == 7
							&& ProgressionService.countItem(caster, Items.ENDER_PEARL) == 0
							&& ProgressionService.countItem(caster, Items.PHANTOM_MEMBRANE) == 0);
			// Restore Aether (as if regenerated) so both 25-cost v0.1.3 recipes are affordable.
			progress.setAether(100);
			ProgressionService.Result shock = ResearchService.research(caster, WordRegistry.SHOCK);
			check("research-shock-consumes-materials-and-aether",
					shock.success() && progress.knowsWord(WordRegistry.SHOCK)
							&& progress.aether() == 75
							&& progress.knownWords().size() == 8
							&& ProgressionService.countItem(caster, Items.LIGHTNING_ROD) == 0
							&& ProgressionService.countItem(caster, Items.AMETHYST_SHARD) == 0);
			ProgressionService.Result rend = ResearchService.research(caster, WordRegistry.REND);
			check("research-rend-consumes-materials-and-aether",
					rend.success() && progress.knowsWord(WordRegistry.REND)
							&& progress.aether() == 50
							&& progress.knownWords().size() == 9
							&& ProgressionService.countItem(caster, Items.IRON_INGOT) == 0
							&& ProgressionService.countItem(caster, Items.FLINT) == 0);
			check("research-defaults-expose-sixteen-recipes",
					ResearchService.recipes().size() == 16);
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
			progress.setAether(100);
			ProgressionService.Result beam = ResearchService.research(caster, WordRegistry.BEAM);
			check("research-beam-consumes-materials-and-aether",
					beam.success() && progress.knowsWord(WordRegistry.BEAM)
							&& progress.aether() == 75 && progress.knownWords().size() == 10
							&& ProgressionService.countItem(caster, Items.SPYGLASS) == 0
							&& ProgressionService.countItem(caster, Items.PRISMARINE_CRYSTALS) == 0);
			ProgressionService.Result cone = ResearchService.research(caster, WordRegistry.CONE);
			check("research-cone-consumes-materials-and-aether",
					cone.success() && progress.knowsWord(WordRegistry.CONE)
							&& progress.aether() == 50 && progress.knownWords().size() == 11
							&& ProgressionService.countItem(caster, Items.WIND_CHARGE) == 0
							&& ProgressionService.countItem(caster, Items.FEATHER) == 0);
			ProgressionService.Result quake = ResearchService.research(caster, WordRegistry.QUAKE);
			check("research-quake-consumes-materials-and-aether",
					quake.success() && progress.knowsWord(WordRegistry.QUAKE)
							&& progress.aether() == 20 && progress.knownWords().size() == 12
							&& ProgressionService.countItem(caster, Items.GUNPOWDER) == 2
							&& ProgressionService.countItem(caster, Items.IRON_INGOT) == 1);
			progress.setAether(100);
			ProgressionService.Result chain = ResearchService.research(caster, WordRegistry.CHAIN);
			check("research-chain-consumes-materials-and-aether",
					chain.success() && progress.knowsWord(WordRegistry.CHAIN)
							&& progress.aether() == 75 && progress.knownWords().size() == 13
							&& ProgressionService.countItem(caster, Items.IRON_CHAIN) == 0
							&& ProgressionService.countItem(caster, Items.AMETHYST_SHARD) == 0);
			ProgressionService.Result pierce = ResearchService.research(caster, WordRegistry.PIERCE);
			check("research-pierce-consumes-materials-and-aether",
					pierce.success() && progress.knowsWord(WordRegistry.PIERCE)
							&& progress.aether() == 55 && progress.knownWords().size() == 14
							&& ProgressionService.countItem(caster, Items.ARROW) == 0
							&& ProgressionService.countItem(caster, Items.IRON_INGOT) == 0);
			ProgressionService.Result detonate = ResearchService.research(caster, WordRegistry.DETONATE);
			check("research-detonate-consumes-materials-and-aether",
					detonate.success() && progress.knowsWord(WordRegistry.DETONATE)
							&& progress.aether() == 30 && progress.knownWords().size() == 15
							&& ProgressionService.countItem(caster, Items.GUNPOWDER) == 0
							&& ProgressionService.countItem(caster, Items.FIRE_CHARGE) == 0);
			progress.setAether(50);
			ProgressionService.Result repeat = ResearchService.research(caster, WordRegistry.RIME);
			check("research-already-known-rejected", !repeat.success() && "already_known".equals(repeat.reason())
					&& progress.aether() == 50);
		}

		void forgeAndCodex() {
			caster.getInventory().clearContent();
			caster.setItemSlot(EquipmentSlot.MAINHAND, ModItems.apprenticeWand());
			caster.getInventory().add(new ItemStack(Items.PAPER, 8));
			PlayerProgress progress = ProgressionService.progress(caster);
			Blueprint fireDart = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 1, 0);
			ProgressionService.Result forged = ProgressionService.forge(caster, fireDart, "Fire Dart");
			GrimoirePage page = forged.page();
			check("forge-first-inscription-costs-paper-and-aether",
					forged.success() && page != null
							&& "first_inscription".equals(forged.detail())
							&& progress.pages().size() == 1
							&& progress.codex().size() == 1
							&& progress.aether() == 40
							&& ProgressionService.countItem(caster, Items.PAPER) == 6
							&& page.rank() == 0
							&& !progress.isAttuned(page.id())
							&& page.trials().size() == 3
							&& page.forgeBiome() != null
							&& page.createdAt() > 0
							&& BlueprintCodec.encode(page.blueprint()).equals(BlueprintCodec.encode(fireDart)));
			CodexEntry entry = progress.codexEntry(page.baseSignature());
			check("forge-adds-codex-entry",
					entry != null && entry.inscriptionCount() == 1
							&& BlueprintCodec.encode(entry.blueprint()).equals(BlueprintCodec.encode(fireDart)));
			ProgressionService.Result duplicateName = ProgressionService.forge(
					caster, Blueprint.forged(WordRegistry.FLICK, WordRegistry.RIME, List.of(), 1, 0), "fire dart");
			check("forge-rejects-duplicate-name-no-charge",
					!duplicateName.success() && "name_taken".equals(duplicateName.reason())
							&& progress.aether() == 40
							&& ProgressionService.countItem(caster, Items.PAPER) == 6
							&& progress.pages().size() == 1);
			ProgressionService.Result re = ProgressionService.reinscribe(
					caster, page.baseSignature(), "Fire Dart II");
			GrimoirePage page2 = re.page();
			check("reinscribe-known-signature-costs-one-paper-no-aether",
					re.success() && page2 != null && !page2.id().equals(page.id())
							&& progress.aether() == 40
							&& ProgressionService.countItem(caster, Items.PAPER) == 5
							&& progress.codexEntry(page.baseSignature()).inscriptionCount() == 2
							&& page2.rank() == 0
							&& page2.signature().equals(page.signature()));
			ProgressionService.Result delete = ProgressionService.deletePage(caster, page.id());
			check("delete-page-free-keeps-codex",
					delete.success() && progress.page(page.id()) == null
							&& progress.pages().containsKey(page2.id())
							&& progress.codexEntry(page.baseSignature()) != null
							&& progress.aether() == 40
							&& ProgressionService.countItem(caster, Items.PAPER) == 5);
			// Forget flow on a separate transient page/signature.
			ProgressionService.Result tempForge = ProgressionService.forge(
					caster, Blueprint.forged(WordRegistry.WARD, WordRegistry.GALE, List.of(), 0, 0), "Temp Gale");
			GrimoirePage temp = tempForge.page();
			String tempSignature = temp == null ? null : temp.baseSignature();
			ProgressionService.forgetCodexEntry(caster, tempSignature, false);
			ProgressionService.deletePage(caster, temp.id());
			ProgressionService.Result unconfirmed = ProgressionService.forgetCodexEntry(caster, tempSignature, false);
			ProgressionService.Result forgotten = ProgressionService.forgetCodexEntry(caster, tempSignature, true);
			check("forget-codex-confirmed-only-after-page-deleted",
					unconfirmed.reason() != null && "confirmation_required".equals(unconfirmed.reason())
							&& forgotten.success() && progress.codexEntry(tempSignature) == null);
			ProgressionService.Result forgetWhilePage = ProgressionService.forgetCodexEntry(
					caster, page2.baseSignature(), true);
			check("forget-codex-blocked-while-page-remains",
					!forgetWhilePage.success() && "page_exists".equals(forgetWhilePage.reason()));
		}

		void attunementAndTrials() {
			PlayerProgress progress = ProgressionService.progress(caster);
			GrimoirePage page2 = progress.pages().values().iterator().next();
			ProgressionService.Result attune = ProgressionService.attunePage(caster, page2.id(), true);
			check("attune-page-immediate", attune.success() && progress.isAttuned(page2.id())
					&& progress.isAttunedActive(page2.id(), 3));
			// Fill 3 apprentice attuned slots and verify cap + downgrade inactive behavior later.
			GrimoirePage extra1 = ProgressionService.debugCreatePage(caster,
					Blueprint.forged(WordRegistry.FLICK, WordRegistry.GALE, List.of(), 0, 0), false, false, "Extra One");
			GrimoirePage extra2 = ProgressionService.debugCreatePage(caster,
					Blueprint.forged(WordRegistry.WARD, WordRegistry.RIME, List.of(), 0, 0), false, false, "Extra Two");
			GrimoirePage extra3 = ProgressionService.debugCreatePage(caster,
					Blueprint.forged(WordRegistry.FLICK, WordRegistry.RIME, List.of(), 0, 0), false, false, "Extra Three");
			ProgressionService.attunePage(caster, extra1.id(), true);
			ProgressionService.attunePage(caster, extra2.id(), true);
			ProgressionService.Result capped = ProgressionService.attunePage(caster, extra3.id(), true);
			check("apprentice-attunement-cap-three",
					"attunement_full".equals(capped.reason()) && progress.attunedOrder().size() == 3);
			// Complete two assigned trials on page2 through the server-observed event API.
			List<Identifier> trials = page2.trials();
			boolean first = TrialService.recordEvent(caster, page2.id(), trials.get(0));
			boolean second = TrialService.recordEvent(caster, page2.id(), trials.get(1));
			boolean again = TrialService.recordEvent(caster, page2.id(), trials.get(1));
			boolean unassigned = TrialService.recordEvent(caster, page2.id(), Identifier.fromNamespaceAndPath(
					"voicesorcery", "not_a_trial"));
			check("trials-complete-once-any-two-of-three",
					first && second && !again && !unassigned
							&& page2.completedTrialCount() == 2
							&& page2.hasCompletedTrialRequirement());
			// Verify real EffectApplier hook path on a dedicated hook page.
			GrimoirePage hookPage = ProgressionService.debugCreatePage(caster,
					Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 1, 0), false, false, "Hook Page");
			hookPage.setTrials(List.of(
					TrialDefinition.AFFECT_HOSTILE.id(),
					TrialDefinition.IGNITE_HOSTILE.id(),
					TrialDefinition.CAST_LOW_HEALTH.id(),
					TrialDefinition.CAST_IN_NEW_BIOME.id()));
			zombie = new TestZombie(level).disableAiGoals();
			zombie.setPos(100.5, 150.0, 96.5);
			level.addFreshEntity(zombie);
			ServerConfig config = VoiceSorcery.serverConfig();
			BalanceDefaults balance = config.toBalanceDefaults();
			Blueprint hookBlueprint = Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 1, 0);
			SpellContext context = new SpellContext(
					level,
					caster,
					hookBlueprint,
					balance,
					config,
					caster.getEyePosition(),
					new Vec3(0.0, 0.0, 1.0),
					dev.voicesorcery.balance.SpellPower.of(
							hookBlueprint, dev.voicesorcery.balance.WandTier.APPRENTICE, balance),
					hookPage.id(),
					UUID.randomUUID()
			);
			boolean applied = EffectApplier.applyTo(context, zombie);
			check("trial-hooks-record-affect-and-ignite-hostile",
					applied
							&& hookPage.isTrialCompleted(TrialDefinition.AFFECT_HOSTILE.id())
							&& hookPage.isTrialCompleted(TrialDefinition.IGNITE_HOSTILE.id()));
			caster.setHealth(10.0f);
			TrialService.recordCastCompleted(caster, hookPage.id(), level.getGameTime());
			boolean lowHealth = hookPage.isTrialCompleted(TrialDefinition.CAST_LOW_HEALTH.id());
			hookPage.setForgeBiome(Identifier.fromNamespaceAndPath("minecraft", "desert"));
			TrialService.recordCastCompleted(caster, hookPage.id(), level.getGameTime());
			caster.setHealth(20.0f);
			check("trial-hooks-record-low-health-and-biome",
					lowHealth && hookPage.isTrialCompleted(TrialDefinition.CAST_IN_NEW_BIOME.id()));
			if (zombie != null) {
				zombie.discard();
				zombie = null;
			}
		}

		void mutationAndUpgrade() {
			PlayerProgress progress = ProgressionService.progress(caster);
			GrimoirePage page2 = progress.pages().values().iterator().next();
			// Upgrade before a Rank 1 page must fail atomically without consuming materials.
			caster.getInventory().add(new ItemStack(Items.GOLD_INGOT, 1));
			caster.getInventory().add(new ItemStack(Items.LAPIS_BLOCK, 1));
			caster.getInventory().add(new ItemStack(Items.AMETHYST_CLUSTER, 1));
			ProgressionService.Result earlyUpgrade = ProgressionService.upgradeToAdept(caster);
			check("adept-upgrade-requires-rank1-page-no-consumption",
					!earlyUpgrade.success() && "rank1_page_required".equals(earlyUpgrade.reason())
							&& ProgressionService.hasItem(caster, ModItems.APPRENTICE_WAND)
							&& ProgressionService.countItem(caster, Items.GOLD_INGOT) == 1
							&& ProgressionService.countItem(caster, Items.LAPIS_BLOCK) == 1
							&& ProgressionService.countItem(caster, Items.AMETHYST_CLUSTER) == 1);
			MutationService.Result invalid = MutationService.choose(
					caster, page2.id(), MutationRegistry.GUST);
			check("mutation-rejects-option-for-other-effect",
					!invalid.success() && "invalid_mutation".equals(invalid.reason()) && page2.rank() == 0);
			String beforeSignature = page2.signature();
			MutationService.Result mutated = MutationService.choose(
					caster, page2.id(), MutationRegistry.CINDER);
			check("mutation-cinder-adds-weight-effective-blueprint-signature",
					mutated.success() && page2.rank() == 1
							&& MutationRegistry.CINDER.equals(page2.mutation())
							&& !beforeSignature.equals(page2.signature())
							&& page2.effectiveBlueprint().mutation() != null
							&& page2.effectiveBlueprint().mutation().equals(MutationRegistry.CINDER)
							&& new dev.voicesorcery.balance.CostModel(
									VoiceSorcery.serverConfig().toBalanceDefaults()).weight(page2.effectiveBlueprint()) == 5);
			MutationService.Result twice = MutationService.choose(
					caster, page2.id(), MutationRegistry.FLARE);
			check("mutation-second-choice-rejected",
					!twice.success() && "already_mutated".equals(twice.reason()));
			// Heavy page blocks both mutation options on Apprentice (weight 6 + mutation > 6).
			GrimoirePage heavy = ProgressionService.debugCreatePage(caster,
					Blueprint.forged(WordRegistry.FLICK, WordRegistry.EMBER, List.of(), 2, 1), false, false, "Heavy");
			TrialService.recordEvent(caster, heavy.id(), heavy.trials().get(0));
			TrialService.recordEvent(caster, heavy.id(), heavy.trials().get(1));
			MutationService.Result blocked = MutationService.choose(caster, heavy.id(), MutationRegistry.CINDER);
			check("mutation-blocked-over-weight-cap-until-adept",
					!blocked.success() && "weight_cap".equals(blocked.reason())
							&& blocked.adeptRequired() && heavy.rank() == 0
							&& MutationService.bothOptionsBlocked(caster, heavy));
			ProgressionService.Result upgrade = ProgressionService.upgradeToAdept(caster);
			check("adept-upgrade-consumes-materials-keeps-progress",
					upgrade.success()
							&& ModItems.tierOf(caster.getMainHandItem()).orElse(null) == WandTier.ADEPT
							&& ProgressionService.countItem(caster, ModItems.APPRENTICE_WAND) == 0
							&& ProgressionService.countItem(caster, Items.GOLD_INGOT) == 0
							&& ProgressionService.countItem(caster, Items.LAPIS_BLOCK) == 0
							&& ProgressionService.countItem(caster, Items.AMETHYST_CLUSTER) == 0
							&& progress.pages().containsKey(page2.id())
							&& progress.codexEntry(page2.baseSignature()) != null);
			MutationService.Result heavyMutated = MutationService.choose(caster, heavy.id(), MutationRegistry.CINDER);
			check("adept-weight-budget-allows-heavy-mutation",
					heavyMutated.success() && heavy.rank() == 1 && !heavyMutated.adeptRequired());
			// Attune 4th page as Adept, then verify stored-but-inactive on Apprentice downgrade.
			GrimoirePage extra3 = null;
			for (GrimoirePage candidate : progress.pages().values()) {
				if ("Extra Three".equals(candidate.displayName())) {
					extra3 = candidate;
				}
			}
			ProgressionService.attunePage(caster, extra3.id(), true);
			check("adept-attunement-cap-four", progress.attunedOrder().size() == 4
					&& progress.isAttunedActive(extra3.id(), 4));
			caster.setItemSlot(EquipmentSlot.MAINHAND, ModItems.apprenticeWand());
			boolean activeWithApprentice = progress.isAttunedActive(extra3.id(), 3);
			caster.setPos(100.5, 150.0, 92.5);
			caster.setYRot(0.0f);
			caster.setXRot(0.0f);
			progress.setAether(100);
			progress.clearCooldown(extra3.id());
			CastService.BeginResult downgradedBegin = VoiceSorcery.castService().begin(caster, extra3.id());
			check("extra-attuned-page-stored-inactive-with-lower-tier",
					progress.isAttuned(extra3.id()) && !activeWithApprentice
							&& !downgradedBegin.accepted() && "page_not_attuned".equals(downgradedBegin.reason()));
			caster.setItemSlot(EquipmentSlot.MAINHAND, ModItems.adeptWand());
			CastService.BeginResult adeptBegin = VoiceSorcery.castService().begin(caster, extra3.id());
			boolean accepted = adeptBegin.accepted();
			if (accepted) {
				VoiceSorcery.castService().cancel(caster);
			}
			check("adept-restores-extra-page-active", accepted);

			// v0.1.4 Quake mutation flow: both Aftershock and Concussion are offered
			// and choosing one evolves the page/signature/effective blueprint.
			GrimoirePage quakePage = ProgressionService.debugCreatePage(caster,
					Blueprint.forged(WordRegistry.BEAM, WordRegistry.QUAKE), false, false, "Quake Test");
			TrialService.recordEvent(caster, quakePage.id(), quakePage.trials().get(0));
			TrialService.recordEvent(caster, quakePage.id(), quakePage.trials().get(1));
			List<MutationService.Option> quakeOptions = MutationService.options(caster, quakePage);
			MutationService.Option aftershockOption = null;
			MutationService.Option concussionOption = null;
			for (MutationService.Option option : quakeOptions) {
				if (MutationRegistry.AFTERSHOCK.equals(option.definition().id())) {
					aftershockOption = option;
				}
				if (MutationRegistry.CONCUSSION.equals(option.definition().id())) {
					concussionOption = option;
				}
			}
			String quakeBeforeSignature = quakePage.signature();
			MutationService.Result quakeMutated = MutationService.choose(
					caster, quakePage.id(), MutationRegistry.AFTERSHOCK);
			check("quake-mutation-offers-aftershock-and-concussion-and-applies",
					quakeOptions.size() == 2
							&& aftershockOption != null && aftershockOption.weight() == 8
							&& aftershockOption.fitsCurrentWand()
							&& concussionOption != null && concussionOption.weight() == 7
							&& concussionOption.fitsCurrentWand()
							&& quakeMutated.success() && quakePage.rank() == 1
							&& MutationRegistry.AFTERSHOCK.equals(quakePage.mutation())
							&& MutationRegistry.AFTERSHOCK.equals(quakePage.effectiveBlueprint().mutation())
							&& !quakeBeforeSignature.equals(quakePage.signature()));
		}

		void secondPlayerIsolation() {
			PlayerProgress casterProgress = ProgressionService.progress(caster);
			int casterPages = casterProgress.pages().size();
			int casterAether = casterProgress.aether();
			other.setItemSlot(EquipmentSlot.MAINHAND, ModItems.apprenticeWand());
			other.setAttached(ModAttachments.PLAYER_PROGRESS, new PlayerProgress());
			ProgressionService.Result otherAttune = ProgressionService.firstAttune(other);
			PlayerProgress otherProgress = ProgressionService.progress(other);
			check("second-player-independent-progress",
					otherAttune.success() && otherProgress.pages().isEmpty()
							&& otherProgress.codex().isEmpty()
							&& otherProgress.aether() == 100
							&& otherProgress.knownWords().size() == 4
							&& casterProgress.pages().size() == casterPages
							&& casterProgress.aether() == casterAether);
			otherProgress.setAether(12);
			check("second-player-aether-change-isolated", casterProgress.aether() == casterAether);
		}

		void persistenceAndRelog() {
			PlayerProgress original = ProgressionService.progress(caster);
			GrimoirePage cooldownPage = null;
			for (GrimoirePage page : original.pages().values()) {
				if ("Fire Dart II".equals(page.displayName())) {
					cooldownPage = page;
					break;
				}
			}
			long now = level.getGameTime();
			long cooldownEnd = now + 200L;
			original.setCooldown(cooldownPage.id(), cooldownEnd);
			original.setLastCastActivityTick(now);
			original.setRegenAccumulator(0.5);
			original.setAether(77);

			CompoundTag encoded = encode(original);
			PlayerProgress decoded = decode(encoded);
			assertProgressEquals(original, decoded, "codec");
			check("codec-round-trip-preserves-every-field", true);

			// Verify the real Fabric attachment is serialized into player NBT.
			TagValueOutput output = TagValueOutput.createWithoutContext(ProblemReporter.DISCARDING);
			caster.saveWithoutId(output);
			CompoundTag playerTag = output.buildResult();
			boolean attachmentPresent = playerTag.contains("fabric:attachments")
					&& playerTag.getCompoundOrEmpty("fabric:attachments").contains("voicesorcery:player_progress");
			check("player-nbt-contains-progress-attachment", attachmentPresent);

			// Simulated relog/restart: fresh player entity loads the saved NBT attachment.
			reloaded = new TestDummyPlayer(level, CASTER_ID, "[VS P4 Reload]");
			reloaded.setGameMode(GameType.SURVIVAL);
			reloaded.setPos(100.5, 150.0, 92.5);
			reloaded.setItemSlot(EquipmentSlot.MAINHAND, ModItems.adeptWand());
			ValueInput input = TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), playerTag);
			reloaded.load(input);
			PlayerProgress loaded = ProgressionService.progressIfPresent(reloaded);
			check("relog-loads-attachment-from-player-nbt", loaded != null
					&& !loaded.isBlocked()
					&& loaded.aether() == 77
					&& loaded.page(cooldownPage.id()) != null
					&& loaded.cooldownEnd(cooldownPage.id()) == cooldownEnd);
			if (loaded == null) {
				loaded = decoded;
				ProgressionService.restore(reloaded, loaded);
			}
			assertProgressEquals(original, loaded, "relog");
			check("relog-preserves-every-field", true);

			VoiceSorcery.castService().cancel(caster);
			VoiceSorcery.castService().cancel(reloaded);
			CastService.BeginResult repeated = VoiceSorcery.castService().begin(reloaded, cooldownPage.id());
			check("cooldown-persists-across-relog",
					!repeated.accepted() && "cooldown".equals(repeated.reason())
							&& loaded.aether() == 77
							&& loaded.cooldownEnd(cooldownPage.id()) == cooldownEnd);
		}

		void assertProgressEquals(PlayerProgress expected, PlayerProgress actual, String label) {
			check(label + "-schema", expected.schemaVersion() == actual.schemaVersion()
					&& expected.isBlocked() == actual.isBlocked());
			check(label + "-known-words", expected.knownWords().equals(actual.knownWords()));
			check(label + "-attunement", expected.attunedOrder().equals(actual.attunedOrder())
					&& expected.cantripEnrolled() == actual.cantripEnrolled()
					&& expected.firstAttunementComplete() == actual.firstAttunementComplete());
			check(label + "-aether-and-tick", expected.aether() == actual.aether()
					&& expected.lastCastActivityTick() == actual.lastCastActivityTick()
					&& Math.abs(expected.regenAccumulator() - actual.regenAccumulator()) < 1.0E-9);
			check(label + "-cooldowns", expected.cooldownEndTicks().equals(actual.cooldownEndTicks()));
			check(label + "-codex-size", expected.codex().size() == actual.codex().size());
			for (Map.Entry<String, CodexEntry> entry : expected.codex().entrySet()) {
				CodexEntry other = actual.codexEntry(entry.getKey());
				check(label + "-codex-" + entry.getKey().substring(0, 8), other != null
						&& other.firstForgedAt() == entry.getValue().firstForgedAt()
						&& other.inscriptionCount() == entry.getValue().inscriptionCount()
						&& BlueprintCodec.encode(other.blueprint()).equals(
								BlueprintCodec.encode(entry.getValue().blueprint())));
			}
			check(label + "-page-count", expected.pages().size() == actual.pages().size());
			for (Map.Entry<UUID, GrimoirePage> entry : expected.pages().entrySet()) {
				GrimoirePage other = actual.page(entry.getKey());
				GrimoirePage page = entry.getValue();
				check(label + "-page-" + page.id().toString().substring(0, 8), other != null
						&& page.displayName().equals(other.displayName())
						&& page.rank() == other.rank()
						&& page.completedTrials().equals(other.completedTrials())
						&& page.trials().equals(other.trials())
						&& page.createdAt() == other.createdAt()
						&& java.util.Objects.equals(page.mutation(), other.mutation())
						&& java.util.Objects.equals(page.forgeBiome(), other.forgeBiome())
						&& page.baseSignature().equals(other.baseSignature())
						&& page.signature().equals(other.signature()));
			}
		}

		void cleanup() {
			try {
				if (zombie != null) {
					zombie.discard();
					zombie = null;
				}
				CastService service = VoiceSorcery.castService();
				if (service != null) {
					service.clearActiveSessionsForTest();
					service.wards().clear();
					service.scheduler().clear();
					service.statuses().clear();
				}
				for (TestDummyPlayer player : List.of(caster, other, reloaded)) {
					if (player != null) {
						player.removeAttached(ModAttachments.PLAYER_PROGRESS);
					}
				}
				if (ticketChunk != null) {
					level.getChunkSource().removeTicketWithRadius(
							net.minecraft.server.level.TicketType.PLAYER_LOADING, ticketChunk, 5);
					level.getChunkSource().removeTicketWithRadius(
							net.minecraft.server.level.TicketType.PLAYER_SIMULATION, ticketChunk, 5);
					ticketChunk = null;
				}
			} catch (RuntimeException exception) {
				VoiceSorcery.LOGGER.warn("{} cleanup issue: {}", LOG_PREFIX, exception.getMessage());
			}
		}

		void check(String name, boolean condition) {
			if (!condition) {
				throw new IllegalStateException("check failed: " + name);
			}
			passed++;
			VoiceSorcery.LOGGER.info("{} PASS {}", LOG_PREFIX, name);
		}

		CompoundTag encode(PlayerProgress progress) {
			DataResult<Tag> result = ProgressCodec.CODEC.encodeStart(NbtOps.INSTANCE, progress);
			Tag tag = result.getOrThrow();
			return ((CompoundTag) tag).copy();
		}

		PlayerProgress decode(CompoundTag tag) {
			DataResult<Pair<PlayerProgress, Tag>> result = ProgressCodec.CODEC.decode(NbtOps.INSTANCE, tag);
			return result.getOrThrow().getFirst();
		}
	}
}
