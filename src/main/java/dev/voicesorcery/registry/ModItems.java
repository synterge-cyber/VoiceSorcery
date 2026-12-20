package dev.voicesorcery.registry;

import java.util.Optional;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.balance.WandTier;

import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** Wand items for the two v0.1 tiers. Player progress never lives on the item. */
public final class ModItems {
	public static final ResourceKey<Item> APPRENTICE_WAND_KEY = ResourceKey.create(Registries.ITEM,
			VoiceSorcery.id("apprentice_wand"));
	public static final ResourceKey<Item> ADEPT_WAND_KEY = ResourceKey.create(Registries.ITEM,
			VoiceSorcery.id("adept_wand"));
	public static final ResourceKey<Item> MASTERS_WAND_KEY = ResourceKey.create(Registries.ITEM,
			VoiceSorcery.id("masters_wand"));
	/** Visual-only item sprite rendered by the Flick projectile entity; not obtainable in survival. */
	public static final ResourceKey<Item> FLICK_PROJECTILE_ITEM_KEY = ResourceKey.create(Registries.ITEM,
			VoiceSorcery.id("flick_projectile"));

	public static final Item APPRENTICE_WAND = Registry.register(BuiltInRegistries.ITEM, APPRENTICE_WAND_KEY,
			new Item(new Item.Properties().stacksTo(1).setId(APPRENTICE_WAND_KEY)));
	public static final Item ADEPT_WAND = Registry.register(BuiltInRegistries.ITEM, ADEPT_WAND_KEY,
			new Item(new Item.Properties().stacksTo(1).setId(ADEPT_WAND_KEY)));
	public static final Item MASTERS_WAND = Registry.register(BuiltInRegistries.ITEM, MASTERS_WAND_KEY,
			new Item(new Item.Properties().stacksTo(1)
					.component(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true)
					.setId(MASTERS_WAND_KEY)));
	public static final Item FLICK_PROJECTILE_ITEM = Registry.register(BuiltInRegistries.ITEM,
			FLICK_PROJECTILE_ITEM_KEY,
			new Item(new Item.Properties().setId(FLICK_PROJECTILE_ITEM_KEY)));

	private ModItems() {
	}

	public static void init() {
		// Class initialization performs the registrations above.
	}

	public static ItemStack apprenticeWand() {
		return new ItemStack(APPRENTICE_WAND);
	}

	public static ItemStack adeptWand() {
		return new ItemStack(ADEPT_WAND);
	}

	public static ItemStack mastersWand() {
		return new ItemStack(MASTERS_WAND);
	}

	public static Optional<WandTier> tierOf(ItemStack stack) {
		if (stack == null || stack.isEmpty()) {
			return Optional.empty();
		}
		if (stack.is(APPRENTICE_WAND)) {
			return Optional.of(WandTier.APPRENTICE);
		}
		if (stack.is(ADEPT_WAND)) {
			return Optional.of(WandTier.ADEPT);
		}
		if (stack.is(MASTERS_WAND)) {
			return Optional.of(WandTier.MASTERS);
		}
		return Optional.empty();
	}

	public static ItemStack wandFor(WandTier tier) {
		if (tier == WandTier.MASTERS) {
			return mastersWand();
		}
		return tier == WandTier.ADEPT ? adeptWand() : apprenticeWand();
	}
}
