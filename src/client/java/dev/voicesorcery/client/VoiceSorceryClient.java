package dev.voicesorcery.client;

import dev.voicesorcery.VoiceSorcery;

import net.fabricmc.api.ClientModInitializer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class VoiceSorceryClient implements ClientModInitializer {
	private static final Logger LOGGER = LoggerFactory.getLogger(VoiceSorcery.MOD_ID);

	@Override
	public void onInitializeClient() {
		// This entrypoint is suitable for setting up client-specific logic, such as rendering.
		LOGGER.info("VoiceSorcery client initializing");
	}
}
