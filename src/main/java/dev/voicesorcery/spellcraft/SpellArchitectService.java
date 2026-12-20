package dev.voicesorcery.spellcraft;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.RejectedExecutionException;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.balance.WandTier;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.network.SpellArchitectCancelC2S;
import dev.voicesorcery.network.SpellArchitectGenerateC2S;
import dev.voicesorcery.network.SpellArchitectResultS2C;
import dev.voicesorcery.network.SpellArchitectResultS2C.Status;
import dev.voicesorcery.network.SpellArchitectStatusC2S;
import dev.voicesorcery.network.SpellArchitectStatusS2C;
import dev.voicesorcery.progression.GrimoirePage;
import dev.voicesorcery.progression.PlayerProgress;
import dev.voicesorcery.progression.ProficiencyProfile;
import dev.voicesorcery.progression.ProficiencyService;
import dev.voicesorcery.progression.ProgressionService;
import dev.voicesorcery.registry.ModItems;
import dev.voicesorcery.table.TableSession;
import dev.voicesorcery.table.TableSessionManager;

import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

/**
 * Host-side spell architect coordinator. Mirrors the voice service lifecycle:
 * validates live table eligibility on the server thread, snapshots immutable
 * player/catalog state, hands work to {@link SpellArchitectRuntime}'s bounded
 * daemon pool, and re-checks online/session/authoring eligibility before
 * delivering a bounded result. Clients never contact the model endpoint.
 */
public final class SpellArchitectService {
	public static final String DETAIL_DISABLED = SpellArchitectRuntime.DETAIL_DISABLED;
	public static final String DETAIL_EMPTY_PROMPT = "voicesorcery.spellcraft.detail.empty_prompt";
	public static final String DETAIL_PROMPT_TOO_LONG = "voicesorcery.spellcraft.detail.prompt_too_long";
	public static final String DETAIL_NOT_ELIGIBLE = "voicesorcery.spellcraft.detail.not_eligible";

	private final SpellArchitectRuntime runtime;
	private volatile @Nullable MinecraftServer server;

	public SpellArchitectService() {
		this.runtime = new SpellArchitectRuntime(
				new SpellArchitectHttpClient(),
				VoiceSorcery::serverConfig,
				System::nanoTime,
				this::runOnServer,
				this::stillEligible,
				this::deliverResult
		);
		runtime.setStatusListener(this::broadcastStatus);
	}

	public void register() {
		ServerLifecycleEvents.SERVER_STARTED.register(this::start);
		ServerLifecycleEvents.SERVER_STOPPING.register(this::stop);
		ServerPlayerEvents.JOIN.register(player -> scheduleSendStatus(player));
		ServerPlayConnectionEvents.DISCONNECT.register((handler, disconnectServer) -> {
			if (handler != null && handler.getPlayer() != null) {
				runtime.onPlayerDisconnect(handler.getPlayer().getUUID());
			}
		});
	}

	private void start(MinecraftServer startedServer) {
		server = startedServer;
		runtime.start();
	}

	private void stop(MinecraftServer stoppingServer) {
		runtime.stop();
		server = null;
	}

	/** Called from {@code /voicesorcery reload}: endpoint/enabled/model and pool limits reconfigure. */
	public void onConfigReload() {
		MinecraftServer current = server;
		if (current == null) {
			return;
		}
		runOnServer(() -> {
			runtime.reload();
			broadcastStatus();
		});
	}

	public void handleGenerate(ServerPlayer player, SpellArchitectGenerateC2S payload) {
		if (player == null || payload == null) {
			return;
		}
		UUID playerId = player.getUUID();
		int requestId = payload.requestId();
		ServerConfig config = VoiceSorcery.serverConfig();
		ServerConfig.SpellcraftLlm llm = config == null ? null : config.spellcraftLlm;
		if (llm == null || !llm.enabled) {
			sendFailure(player, requestId, Status.UNAVAILABLE, DETAIL_DISABLED);
			return;
		}
		String prompt = payload.prompt() == null ? "" : payload.prompt();
		if (prompt.trim().isEmpty()) {
			sendFailure(player, requestId, Status.INVALID, DETAIL_EMPTY_PROMPT);
			return;
		}
		int maxPrompt = Math.max(100, Math.min(2000, llm.maxPromptChars));
		if (prompt.length() > maxPrompt) {
			sendFailure(player, requestId, Status.INVALID, DETAIL_PROMPT_TOO_LONG);
			return;
		}
		TableSession session = TableSessionManager.validSession(player);
		if (session == null || !authoringEligible(player)) {
			sendFailure(player, requestId, Status.NOT_ELIGIBLE, DETAIL_NOT_ELIGIBLE);
			return;
		}
		PlayerProgress progress = ProgressionService.progress(player);
		WandTier heldTier = ModItems.tierOf(player.getMainHandItem()).orElse(WandTier.APPRENTICE);
		ProficiencyProfile profile = ProficiencyService.profile(player, heldTier, progress, config);
		Set<String> pageNames = new LinkedHashSet<>();
		for (GrimoirePage page : progress.pages().values()) {
			if (page != null && page.displayName() != null) {
				pageNames.add(page.displayName());
			}
		}
		int paperHave = ProgressionService.countItem(player, Items.PAPER);
		SpellArchitectPlayerSnapshot snapshot = new SpellArchitectPlayerSnapshot(
				heldTier,
				progress.knownWords(),
				progress.codex().keySet(),
				profile,
				config,
				true,
				progress.isBlocked(),
				progress.firstAttunementComplete(),
				paperHave,
				progress.aether(),
				player.getMaxHealth(),
				player.getHealth(),
				pageNames
		);
		SpellArchitectContext context = SpellArchitectContext.create(
				prompt, progress.knownWords(), heldTier, profile, config);
		SpellArchitectRuntime.SubmitDecision decision = runtime.submit(new SpellArchitectRuntime.Request(
				playerId, requestId, session, context, snapshot));
		if (decision.accepted()) {
			return;
		}
		switch (decision.status()) {
			case DISABLED -> sendFailure(player, requestId, Status.UNAVAILABLE, DETAIL_DISABLED);
			case BUSY -> sendFailure(player, requestId, Status.BUSY, SpellArchitectRuntime.DETAIL_BUSY);
			case RATE_LIMITED -> sendFailure(player, requestId, Status.RATE_LIMITED,
					SpellArchitectRuntime.DETAIL_RATE_LIMITED);
			case UNAVAILABLE -> sendFailure(player, requestId, Status.UNAVAILABLE,
					SpellArchitectRuntime.DETAIL_UNAVAILABLE);
			default -> sendFailure(player, requestId, Status.FAILED, SpellArchitectProcessor.DETAIL_INVALID);
		}
	}

	public void handleCancel(ServerPlayer player, SpellArchitectCancelC2S payload) {
		if (player == null || payload == null) {
			return;
		}
		if (runtime.cancel(player.getUUID(), payload.requestId())) {
			ServerPlayNetworking.send(player, new SpellArchitectResultS2C(
					payload.requestId(), Status.CANCELLED, Status.CANCELLED.messageKey(), List.of(),
					SpellArchitectProcessor.DETAIL_CANCELLED));
		}
	}

	public void handleStatus(ServerPlayer player, SpellArchitectStatusC2S payload) {
		if (player == null) {
			return;
		}
		sendStatus(player);
	}

	public SpellArchitectStatusS2C statusPayload() {
		ServerConfig config = VoiceSorcery.serverConfig();
		ServerConfig.SpellcraftLlm llm = config == null ? null : config.spellcraftLlm;
		boolean enabled = llm != null && llm.enabled;
		boolean reachable = enabled && runtime.isReachable();
		String detail = !enabled ? DETAIL_DISABLED
				: (reachable ? SpellArchitectRuntime.DETAIL_READY : runtime.statusDetailKey());
		return new SpellArchitectStatusS2C(enabled, reachable, true, detail);
	}

	private boolean authoringEligible(@Nullable ServerPlayer player) {
		if (player == null || !player.isAlive() || player.isSpectator()) {
			return false;
		}
		PlayerProgress progress = ProgressionService.progress(player);
		if (progress.isBlocked() || !progress.firstAttunementComplete()) {
			return false;
		}
		WandTier tier = ModItems.tierOf(player.getMainHandItem()).orElse(WandTier.APPRENTICE);
		return tier == WandTier.ADEPT || tier == WandTier.MASTERS;
	}

	private boolean stillEligible(UUID playerId, Object sessionToken) {
		MinecraftServer current = server;
		if (current == null || playerId == null) {
			return false;
		}
		ServerPlayer player = current.getPlayerList().getPlayer(playerId);
		if (player == null || !player.isAlive() || player.isSpectator()) {
			return false;
		}
		TableSession session = TableSessionManager.validSession(player);
		if (session == null || !session.equals(sessionToken)) {
			return false;
		}
		return authoringEligible(player);
	}

	private void deliverResult(UUID playerId, int requestId, SpellArchitectProcessor.Result result) {
		MinecraftServer current = server;
		if (current == null || playerId == null || result == null) {
			return;
		}
		ServerPlayer player = current.getPlayerList().getPlayer(playerId);
		if (player == null) {
			return;
		}
		ServerPlayNetworking.send(player, new SpellArchitectResultS2C(
				requestId, result.status(), result.messageKey(), result.candidates(), result.detailKey()));
	}

	private void sendFailure(ServerPlayer player, int requestId, Status status, String detailKey) {
		ServerPlayNetworking.send(player, new SpellArchitectResultS2C(
				requestId, status, status.messageKey(), List.of(), detailKey));
	}

	private void scheduleSendStatus(ServerPlayer player) {
		MinecraftServer current = server;
		if (current == null || player == null) {
			return;
		}
		UUID playerId = player.getUUID();
		runOnServer(() -> {
			MinecraftServer now = server;
			if (now == null) {
				return;
			}
			ServerPlayer online = now.getPlayerList().getPlayer(playerId);
			if (online != null) {
				sendStatus(online);
			}
		});
	}

	private void sendStatus(ServerPlayer player) {
		if (player == null) {
			return;
		}
		ServerPlayNetworking.send(player, statusPayload());
	}

	private void broadcastStatus() {
		MinecraftServer current = server;
		if (current == null) {
			return;
		}
		SpellArchitectStatusS2C payload = statusPayload();
		for (ServerPlayer player : current.getPlayerList().getPlayers()) {
			ServerPlayNetworking.send(player, payload);
		}
	}

	private void runOnServer(Runnable task) {
		MinecraftServer current = server;
		if (current == null) {
			return;
		}
		try {
			current.execute(task);
		} catch (RejectedExecutionException ignored) {
		}
	}
}
