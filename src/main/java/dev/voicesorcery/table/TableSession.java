package dev.voicesorcery.table;

import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/** Server-side binding of an open Arcane Table UI to one player and table block position. */
public record TableSession(UUID playerId, ResourceKey<Level> dimension, BlockPos pos, long openedGameTick) {
}
