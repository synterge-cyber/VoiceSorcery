package dev.voicesorcery;

import dev.voicesorcery.command.DebugCommands;
import dev.voicesorcery.config.ServerConfig;
import dev.voicesorcery.debug.CastStressTest;
import dev.voicesorcery.debug.Phase3SelfTest;
import dev.voicesorcery.debug.Phase6SelfTest;
import dev.voicesorcery.debug.Phase8SelfTest;
import dev.voicesorcery.debug.Phase9SelfTest;
import dev.voicesorcery.debug.Phase10SelfTest;
import dev.voicesorcery.debug.Phase11SelfTest;
import dev.voicesorcery.network.ModNetworking;
import dev.voicesorcery.progression.ProgressionService;
import dev.voicesorcery.registry.ModBlocks;
import dev.voicesorcery.registry.ModItems;
import dev.voicesorcery.registry.ModRegistration;
import dev.voicesorcery.spell.CastService;
import dev.voicesorcery.spellcraft.SpellArchitectService;
import dev.voicesorcery.table.TableRequestHandler;
import dev.voicesorcery.voice.VoiceRecognitionService;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;

import net.minecraft.resources.Identifier;
import net.minecraft.world.item.CreativeModeTabs;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class VoiceSorcery implements ModInitializer {
	public static final String MOD_ID = "voicesorcery";

	// This logger is used to write text to the console and the log file.
	// It is considered best practice to use your mod id as the logger's name.
	// That way, it's clear which mod wrote info, warnings, and errors.
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	// Lazily initialized: constructing ServerConfig touches WordRegistry, which
	// resolves ids through VoiceSorcery.id and must not re-enter this class init.
	private static volatile ServerConfig serverConfig;
	private static volatile CastService castService;
	private static volatile VoiceRecognitionService voiceService;
	private static volatile SpellArchitectService spellArchitectService;

	@Override
	public void onInitialize() {
		// This code runs as soon as Minecraft is in a mod-load-ready state.
		// However, some things (like resources) may still be uninitialized.
		// Proceed with mild caution.

		LOGGER.info("VoiceSorcery common initializing");
		ModRegistration.init();
		ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.TOOLS_AND_UTILITIES).register(entries -> {
			entries.accept(ModItems.APPRENTICE_WAND);
			entries.accept(ModItems.ADEPT_WAND);
			entries.accept(ModItems.MASTERS_WAND);
		});
		ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.FUNCTIONAL_BLOCKS).register(entries ->
				entries.accept(ModBlocks.ARCANE_TABLE_ITEM));
		reloadServerConfig();
		castService = new CastService();
		voiceService = new VoiceRecognitionService();
		voiceService.register();
		spellArchitectService = new SpellArchitectService();
		spellArchitectService.register();
		ModNetworking.registerPayloadTypes();
		ModNetworking.registerServerReceivers();
		CastService.registerEvents();
		ProgressionService.registerEvents();
		TableRequestHandler.register();
		Phase3SelfTest.register();
		Phase6SelfTest.register();
		Phase8SelfTest.register();
		Phase9SelfTest.register();
		Phase10SelfTest.register();
		Phase11SelfTest.register();
		CastStressTest.register();
		DebugCommands.register();
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}

	public static ServerConfig serverConfig() {
		ServerConfig config = serverConfig;
		if (config == null) {
			config = new ServerConfig();
			serverConfig = config;
		}
		return config;
	}

	public static void reloadServerConfig() {
		serverConfig = ServerConfig.loadOrCreate();
		LOGGER.info("VoiceSorcery server config loaded (pvp={}, pvpDamageScale={}, pvpControlScale={}, debugCommands={})",
				serverConfig.pvp.enabled, serverConfig.pvp.damageScale, serverConfig.pvp.controlScale,
				serverConfig.debugCommandsEnabled);
		VoiceRecognitionService service = voiceService;
		if (service != null) {
			service.onConfigReload();
		}
		SpellArchitectService architect = spellArchitectService;
		if (architect != null) {
			architect.onConfigReload();
		}
	}

	public static CastService castService() {
		return castService;
	}

	public static VoiceRecognitionService voiceService() {
		return voiceService;
	}

	public static SpellArchitectService spellArchitectService() {
		return spellArchitectService;
	}
}
