package dev.voicesorcery.registry;

import dev.voicesorcery.VoiceSorcery;
import dev.voicesorcery.table.ArcaneTableBlock;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;

/** Block and block-item registrations. */
public final class ModBlocks {
	public static final ResourceKey<Block> ARCANE_TABLE_KEY = ResourceKey.create(
			Registries.BLOCK,
			VoiceSorcery.id("arcane_table")
	);
	public static final ResourceKey<Item> ARCANE_TABLE_ITEM_KEY = ResourceKey.create(
			Registries.ITEM,
			VoiceSorcery.id("arcane_table")
	);

	public static final ArcaneTableBlock ARCANE_TABLE = Registry.register(
			BuiltInRegistries.BLOCK,
			ARCANE_TABLE_KEY,
			new ArcaneTableBlock(BlockBehaviour.Properties.of()
					.mapColor(MapColor.WOOD)
					.strength(2.5f)
					.sound(SoundType.WOOD)
					.setId(ARCANE_TABLE_KEY))
	);

	public static final Item ARCANE_TABLE_ITEM = Registry.register(
			BuiltInRegistries.ITEM,
			ARCANE_TABLE_ITEM_KEY,
			new BlockItem(ARCANE_TABLE, new Item.Properties().setId(ARCANE_TABLE_ITEM_KEY))
	);

	private ModBlocks() {
	}

	public static void init() {
		// Class initialization performs the registrations above.
	}

	public static net.minecraft.world.item.ItemStack arcaneTableItem() {
		return new net.minecraft.world.item.ItemStack(ARCANE_TABLE_ITEM);
	}
}
