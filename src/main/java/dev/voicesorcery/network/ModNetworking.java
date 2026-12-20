package dev.voicesorcery.network;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.spellcraft.SpellArchitectService;
import dev.voicesorcery.table.TableRequestHandler;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;

/** Registers payload codecs on both sides and server receivers. */
public final class ModNetworking {
	private ModNetworking() {
	}

	public static void registerPayloadTypes() {
		PayloadTypeRegistry.playC2S().register(CastBeginC2S.TYPE, CastBeginC2S.STREAM_CODEC);
		PayloadTypeRegistry.playC2S().register(CastCancelC2S.TYPE, CastCancelC2S.STREAM_CODEC);
		PayloadTypeRegistry.playC2S().register(CastModeChangeC2S.TYPE, CastModeChangeC2S.STREAM_CODEC);
		PayloadTypeRegistry.playC2S().register(ForgeDraftC2S.TYPE, ForgeDraftC2S.STREAM_CODEC);
		PayloadTypeRegistry.playC2S().register(ForgeConfirmC2S.TYPE, ForgeConfirmC2S.STREAM_CODEC);
		PayloadTypeRegistry.playC2S().register(AdvancedForgeDraftC2S.TYPE, AdvancedForgeDraftC2S.STREAM_CODEC);
		PayloadTypeRegistry.playC2S().register(AdvancedForgeConfirmC2S.TYPE, AdvancedForgeConfirmC2S.STREAM_CODEC);
		PayloadTypeRegistry.playC2S().register(PageActionC2S.TYPE, PageActionC2S.STREAM_CODEC);
		PayloadTypeRegistry.playC2S().register(ResearchC2S.TYPE, ResearchC2S.STREAM_CODEC);
		PayloadTypeRegistry.playC2S().register(TableUpgradeC2S.TYPE, TableUpgradeC2S.STREAM_CODEC);
		PayloadTypeRegistry.playC2S().register(WandUpgradeC2S.TYPE, WandUpgradeC2S.STREAM_CODEC);
		PayloadTypeRegistry.playC2S().register(VoiceAudioC2S.TYPE, VoiceAudioC2S.STREAM_CODEC);
		PayloadTypeRegistry.playC2S().register(VoiceAliasC2S.TYPE, VoiceAliasC2S.STREAM_CODEC);
		PayloadTypeRegistry.playC2S().register(SpellArchitectGenerateC2S.TYPE, SpellArchitectGenerateC2S.STREAM_CODEC);
		PayloadTypeRegistry.playC2S().register(SpellArchitectCancelC2S.TYPE, SpellArchitectCancelC2S.STREAM_CODEC);
		PayloadTypeRegistry.playC2S().register(SpellArchitectStatusC2S.TYPE, SpellArchitectStatusC2S.STREAM_CODEC);
		PayloadTypeRegistry.playS2C().register(CastSyncS2C.TYPE, CastSyncS2C.STREAM_CODEC);
		PayloadTypeRegistry.playS2C().register(ProgressSyncS2C.TYPE, ProgressSyncS2C.STREAM_CODEC);
		PayloadTypeRegistry.playS2C().register(GrimoireSyncS2C.TYPE, GrimoireSyncS2C.STREAM_CODEC);
		PayloadTypeRegistry.playS2C().register(TableSyncS2C.TYPE, TableSyncS2C.STREAM_CODEC);
		PayloadTypeRegistry.playS2C().register(ForgePreviewS2C.TYPE, ForgePreviewS2C.STREAM_CODEC);
		PayloadTypeRegistry.playS2C().register(AdvancedForgePreviewS2C.TYPE, AdvancedForgePreviewS2C.STREAM_CODEC);
		PayloadTypeRegistry.playS2C().register(SpellFeedbackS2C.TYPE, SpellFeedbackS2C.STREAM_CODEC);
		PayloadTypeRegistry.playS2C().register(FormVisualS2C.TYPE, FormVisualS2C.STREAM_CODEC);
		PayloadTypeRegistry.playS2C().register(VoiceResultS2C.TYPE, VoiceResultS2C.STREAM_CODEC);
		PayloadTypeRegistry.playS2C().register(VoiceStateS2C.TYPE, VoiceStateS2C.STREAM_CODEC);
		PayloadTypeRegistry.playS2C().register(VoiceAliasResultS2C.TYPE, VoiceAliasResultS2C.STREAM_CODEC);
		PayloadTypeRegistry.playS2C().register(SpellArchitectStatusS2C.TYPE, SpellArchitectStatusS2C.STREAM_CODEC);
		PayloadTypeRegistry.playS2C().register(SpellArchitectResultS2C.TYPE, SpellArchitectResultS2C.STREAM_CODEC);
	}

	public static void registerServerReceivers() {
		// Fabric invokes these handlers on the server thread.
		ServerPlayNetworking.registerGlobalReceiver(CastBeginC2S.TYPE, (payload, context) -> {
			if (VoiceSorcery.castService() != null) {
				VoiceSorcery.castService().begin(context.player(), payload.pageId(), payload.source(), payload.mode());
			}
		});
		ServerPlayNetworking.registerGlobalReceiver(CastCancelC2S.TYPE, (payload, context) -> {
			if (VoiceSorcery.castService() != null) {
				VoiceSorcery.castService().cancel(context.player(), payload.sessionId());
			}
		});
		ServerPlayNetworking.registerGlobalReceiver(CastModeChangeC2S.TYPE, (payload, context) -> {
			if (VoiceSorcery.castService() != null) {
				VoiceSorcery.castService().changeMode(context.player(), payload.sessionId(), payload.mode());
			}
		});
		ServerPlayNetworking.registerGlobalReceiver(ForgeDraftC2S.TYPE, (payload, context) -> {
			guard("forge_draft", context.player(), () -> TableRequestHandler.handleForgeDraft(context.player(), payload));
		});
		ServerPlayNetworking.registerGlobalReceiver(ForgeConfirmC2S.TYPE, (payload, context) -> {
			guard("forge_confirm", context.player(), () -> TableRequestHandler.handleForgeConfirm(context.player(), payload));
		});
		ServerPlayNetworking.registerGlobalReceiver(AdvancedForgeDraftC2S.TYPE, (payload, context) -> {
			guard("advanced_forge_draft", context.player(),
					() -> TableRequestHandler.handleAdvancedForgeDraft(context.player(), payload));
		});
		ServerPlayNetworking.registerGlobalReceiver(AdvancedForgeConfirmC2S.TYPE, (payload, context) -> {
			guard("advanced_forge_confirm", context.player(),
					() -> TableRequestHandler.handleAdvancedForgeConfirm(context.player(), payload));
		});
		ServerPlayNetworking.registerGlobalReceiver(PageActionC2S.TYPE, (payload, context) -> {
			guard("page_action", context.player(), () -> TableRequestHandler.handlePageAction(context.player(), payload));
		});
		ServerPlayNetworking.registerGlobalReceiver(ResearchC2S.TYPE, (payload, context) -> {
			guard("research", context.player(), () -> TableRequestHandler.handleResearch(context.player(), payload));
		});
		ServerPlayNetworking.registerGlobalReceiver(TableUpgradeC2S.TYPE, (payload, context) -> {
			guard("table_upgrade", context.player(), () -> TableRequestHandler.handleUpgrade(context.player()));
		});
		ServerPlayNetworking.registerGlobalReceiver(WandUpgradeC2S.TYPE, (payload, context) -> {
			guard("wand_upgrade", context.player(),
					() -> TableRequestHandler.handleUpgrade(context.player(), payload.target()));
		});
		ServerPlayNetworking.registerGlobalReceiver(VoiceAudioC2S.TYPE, (payload, context) -> {
			if (VoiceSorcery.voiceService() != null) {
				VoiceSorcery.voiceService().handleAudio(context.player(), payload);
			}
		});
		ServerPlayNetworking.registerGlobalReceiver(VoiceAliasC2S.TYPE, (payload, context) -> {
			if (VoiceSorcery.voiceService() != null) {
				VoiceSorcery.voiceService().handleAlias(context.player(), payload);
			}
		});
		ServerPlayNetworking.registerGlobalReceiver(SpellArchitectGenerateC2S.TYPE, (payload, context) -> {
			if (VoiceSorcery.spellArchitectService() != null) {
				guard("spell_architect_generate", context.player(),
						() -> VoiceSorcery.spellArchitectService().handleGenerate(context.player(), payload));
			}
		});
		ServerPlayNetworking.registerGlobalReceiver(SpellArchitectCancelC2S.TYPE, (payload, context) -> {
			if (VoiceSorcery.spellArchitectService() != null) {
				guard("spell_architect_cancel", context.player(),
						() -> VoiceSorcery.spellArchitectService().handleCancel(context.player(), payload));
			}
		});
		ServerPlayNetworking.registerGlobalReceiver(SpellArchitectStatusC2S.TYPE, (payload, context) -> {
			if (VoiceSorcery.spellArchitectService() != null) {
				guard("spell_architect_status", context.player(),
						() -> VoiceSorcery.spellArchitectService().handleStatus(context.player(), payload));
			}
		});
	}

	private static void guard(String action, net.minecraft.server.level.ServerPlayer player, Runnable handler) {
		try {
			handler.run();
		} catch (RuntimeException exception) {
			VoiceSorcery.LOGGER.warn("Rejected {} request from {}: {}",
					action, player == null ? "unknown" : player.getUUID(), exception.getMessage());
		}
	}
}
