package dev.voicesorcery.client;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.client.input.CastInputController;
import dev.voicesorcery.client.input.Keybinds;
import dev.voicesorcery.client.render.CastHudRenderer;
import dev.voicesorcery.client.render.ParticleTrails;
import dev.voicesorcery.client.render.ProjectileRenderer;
import dev.voicesorcery.client.render.vfx.ActiveSpellVfxClient;
import dev.voicesorcery.client.render.vfx.EffectVfxReloadListener;
import dev.voicesorcery.client.render.vfx.EffectVfxRegistry;
import dev.voicesorcery.client.render.vfx.FormVisualClient;
import dev.voicesorcery.client.render.vfx.FormVisualRenderer;
import dev.voicesorcery.client.render.vfx.SpellBloomRenderer;
import dev.voicesorcery.client.render.vfx.SpellRenderPipelines;
import dev.voicesorcery.client.ui.ArcaneTableScreen;
import dev.voicesorcery.client.ui.RecordIncantationScreen;
import dev.voicesorcery.client.voice.ClientConfig;
import dev.voicesorcery.network.AdvancedForgePreviewS2C;
import dev.voicesorcery.network.CastSyncS2C;
import dev.voicesorcery.network.ForgePreviewS2C;
import dev.voicesorcery.network.FormVisualS2C;
import dev.voicesorcery.network.GrimoireSyncS2C;
import dev.voicesorcery.network.ProgressSyncS2C;
import dev.voicesorcery.network.SpellArchitectResultS2C;
import dev.voicesorcery.network.SpellArchitectStatusS2C;
import dev.voicesorcery.network.SpellFeedbackS2C;
import dev.voicesorcery.network.TableSyncS2C;
import dev.voicesorcery.network.VoiceAliasResultS2C;
import dev.voicesorcery.network.VoiceResultS2C;
import dev.voicesorcery.network.VoiceStateS2C;
import dev.voicesorcery.registry.ModEntities;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.fabricmc.loader.api.FabricLoader;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.PackType;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class VoiceSorceryClient implements ClientModInitializer {
	private static final Logger LOGGER = LoggerFactory.getLogger(VoiceSorcery.MOD_ID);

	private static CastInputController inputController;

	@Override
	public void onInitializeClient() {
		// This entrypoint is suitable for setting up client-specific logic, such as rendering.
		LOGGER.info("VoiceSorcery client initializing");
		Minecraft client = Minecraft.getInstance();
		Keybinds.init();
		java.nio.file.Path configDir = FabricLoader.getInstance().getConfigDir();
		ClientConfig clientConfig = ClientConfig.at(configDir);
		inputController = new CastInputController(client, clientConfig);
		FormVisualClient.init(clientConfig);
		SpellRenderPipelines.init();
		EffectVfxRegistry.reloadFromClasspath();
		ResourceLoader.get(PackType.CLIENT_RESOURCES).registerReloader(
				VoiceSorcery.id("effect_vfx"), new EffectVfxReloadListener());

		EntityRendererRegistry.register(ModEntities.FLICK_PROJECTILE, ProjectileRenderer::new);
		HudElementRegistry.addLast(VoiceSorcery.id("cast_hud"),
				(graphics, tickCounter) -> CastHudRenderer.render(graphics, tickCounter));
		ClientTickEvents.END_CLIENT_TICK.register(controllerClient -> {
			CastInputController controller = CastInputController.instance();
			if (controller != null) {
				controller.tick(controllerClient);
			}
			FormVisualClient.tick(controllerClient);
		});
		WorldRenderEvents.END_EXTRACTION.register(ActiveSpellVfxClient::extract);
		WorldRenderEvents.AFTER_ENTITIES.register(ActiveSpellVfxClient::captureFrameState);
		WorldRenderEvents.AFTER_ENTITIES.register(FormVisualRenderer::render);
		// ActiveSpellVfxClient.renderLatePass() and SpellBloomRenderer.renderLatePass()
		// run from the post-cloud late framegraph pass (client mixin), so clouds
		// never overlay spell geometry or bloom in vanilla/Iris.

		ClientPlayNetworking.registerGlobalReceiver(CastSyncS2C.TYPE, (payload, context) -> {
			context.client().execute(() -> {
				CastInputController controller = CastInputController.instance();
				long localTick = controller == null ? 0L : controller.localTick();
				CastClientState.accept(payload, localTick);
				if (controller != null) {
					controller.onCastSync(payload);
				}
			});
		});
		ClientPlayNetworking.registerGlobalReceiver(ProgressSyncS2C.TYPE, (payload, context) -> {
			context.client().execute(() -> {
				CastInputController controller = CastInputController.instance();
				long localTick = controller == null ? 0L : controller.localTick();
				ProgressClientState.accept(payload, localTick);
			});
		});
		ClientPlayNetworking.registerGlobalReceiver(GrimoireSyncS2C.TYPE, (payload, context) -> {
			context.client().execute(() -> {
				CastInputController controller = CastInputController.instance();
				long localTick = controller == null ? 0L : controller.localTick();
				ProgressClientState.accept(payload, localTick);
			});
		});
		ClientPlayNetworking.registerGlobalReceiver(TableSyncS2C.TYPE, (payload, context) -> {
			context.client().execute(() -> {
				Minecraft gameClient = context.client();
				TableClientState.accept(payload);
				Screen current = gameClient.screen;
				if (current instanceof ArcaneTableScreen tableScreen) {
					tableScreen.onServerSync(payload);
				} else if (!(current instanceof RecordIncantationScreen)) {
					gameClient.setScreen(new ArcaneTableScreen(payload));
				}
			});
		});
		ClientPlayNetworking.registerGlobalReceiver(ForgePreviewS2C.TYPE, (payload, context) -> {
			context.client().execute(() -> {
				TableClientState.accept(payload);
				if (context.client().screen instanceof ArcaneTableScreen tableScreen) {
					tableScreen.onPreview(payload);
				}
			});
		});
		ClientPlayNetworking.registerGlobalReceiver(AdvancedForgePreviewS2C.TYPE, (payload, context) ->
				context.client().execute(() -> {
					TableClientState.accept(payload);
					if (context.client().screen instanceof ArcaneTableScreen tableScreen) {
						tableScreen.onAdvancedPreview(payload);
					}
				}));
		ClientPlayNetworking.registerGlobalReceiver(SpellFeedbackS2C.TYPE, (payload, context) ->
				context.client().execute(() -> ParticleTrails.showFeedback(payload)));
		ClientPlayNetworking.registerGlobalReceiver(FormVisualS2C.TYPE, (payload, context) ->
				context.client().execute(() -> FormVisualClient.accept(payload)));
		ClientPlayNetworking.registerGlobalReceiver(VoiceResultS2C.TYPE, (payload, context) ->
				context.client().execute(() -> {
					CastInputController controller = CastInputController.instance();
					if (controller != null) {
						controller.onVoiceResult(payload);
					}
				}));
		ClientPlayNetworking.registerGlobalReceiver(VoiceStateS2C.TYPE, (payload, context) ->
				context.client().execute(() -> {
					VoiceClientState.accept(payload);
					CastInputController controller = CastInputController.instance();
					if (controller != null) {
						controller.onVoiceState(payload.available());
					}
				}));
		ClientPlayNetworking.registerGlobalReceiver(VoiceAliasResultS2C.TYPE, (payload, context) ->
				context.client().execute(() -> {
					if (context.client().screen instanceof RecordIncantationScreen screen) {
						screen.onAliasResult(payload);
					}
				}));
		ClientPlayNetworking.registerGlobalReceiver(SpellArchitectStatusS2C.TYPE, (payload, context) ->
				context.client().execute(() -> {
					if (context.client().screen instanceof ArcaneTableScreen screen) {
						screen.onSpellArchitectStatus(payload);
					}
				}));
		ClientPlayNetworking.registerGlobalReceiver(SpellArchitectResultS2C.TYPE, (payload, context) ->
				context.client().execute(() -> {
					if (context.client().screen instanceof ArcaneTableScreen screen) {
						screen.onSpellArchitectResult(payload);
					}
				}));
		ClientPlayConnectionEvents.DISCONNECT.register((handler, gameClient) -> {
			if (inputController != null) {
				inputController.onDisconnect();
			}
			CastClientState.clear();
			ProgressClientState.clear();
			VoiceClientState.clear();
			TableClientState.clear();
			FormVisualClient.onDisconnect();
		});
		ClientLifecycleEvents.CLIENT_STOPPING.register(gameClient -> {
			if (inputController != null) {
				inputController.shutdown();
			}
			FormVisualClient.onClientStop();
			SpellBloomRenderer.close();
		});
	}
}
