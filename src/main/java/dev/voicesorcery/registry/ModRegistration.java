package dev.voicesorcery.registry;

/** Single common-side registration entry point called from the mod initializer. */
public final class ModRegistration {
	private ModRegistration() {
	}

	public static void init() {
		ModItems.init();
		ModBlocks.init();
		ModAttachments.init();
		ModRecipes.init();
		ModEntities.init();
		ModDamageTypes.init();
		ModSounds.init();
	}
}
