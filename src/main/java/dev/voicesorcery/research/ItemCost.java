package dev.voicesorcery.research;

import java.util.Objects;

import net.minecraft.world.item.Item;

/** One material requirement: an item and a positive count. */
public record ItemCost(Item item, int count) {
	public ItemCost {
		Objects.requireNonNull(item, "item");
		if (count <= 0) {
			throw new IllegalArgumentException("Item count must be positive");
		}
	}
}
