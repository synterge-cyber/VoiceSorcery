package dev.voicesorcery.table;

import java.util.List;

import com.mojang.serialization.MapCodec;

import dev.voicesorcery.VoiceSorcery;

import net.minecraft.core.HolderLookup;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.PlacementInfo;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeBookCategory;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.display.RecipeDisplay;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.level.Level;

/**
 * Non-craftable data entry documenting the Adept's Wand upgrade recipe under
 * {@code data/voicesorcery/recipe/adept_wand_upgrade.json}. The actual upgrade
 * is validated and performed by {@link ArcaneTableService} at the Arcane
 * Table (rank-1 page deed, material consumption), never by the crafting grid.
 */
public final class ArcaneUpgradeRecipe implements Recipe<CraftingInput> {
	public static final ArcaneUpgradeRecipe INSTANCE = new ArcaneUpgradeRecipe();
	public static final RecipeType<ArcaneUpgradeRecipe> TYPE = new RecipeType<>() {
	};
	public static final RecipeSerializer<ArcaneUpgradeRecipe> SERIALIZER = new RecipeSerializer<>() {
		@Override
		public MapCodec<ArcaneUpgradeRecipe> codec() {
			return MapCodec.unit(INSTANCE);
		}

		@Override
		public StreamCodec<RegistryFriendlyByteBuf, ArcaneUpgradeRecipe> streamCodec() {
			return StreamCodec.unit(INSTANCE);
		}
	};

	private ArcaneUpgradeRecipe() {
	}

	@Override
	public boolean matches(CraftingInput input, Level level) {
		return false;
	}

	@Override
	public ItemStack assemble(CraftingInput input, HolderLookup.Provider registries) {
		return ItemStack.EMPTY;
	}

	@Override
	public boolean isSpecial() {
		return true;
	}

	@Override
	public boolean showNotification() {
		return false;
	}

	@Override
	public RecipeSerializer<? extends Recipe<CraftingInput>> getSerializer() {
		return SERIALIZER;
	}

	@Override
	public RecipeType<? extends Recipe<CraftingInput>> getType() {
		return TYPE;
	}

	@Override
	public PlacementInfo placementInfo() {
		return PlacementInfo.NOT_PLACEABLE;
	}

	@Override
	public List<RecipeDisplay> display() {
		return List.of();
	}

	@Override
	public RecipeBookCategory recipeBookCategory() {
		return new RecipeBookCategory();
	}

	public static void init() {
		// Class initialization registers the custom recipe type and serializer.
	}
}
