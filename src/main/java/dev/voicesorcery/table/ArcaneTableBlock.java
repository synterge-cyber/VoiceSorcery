package dev.voicesorcery.table;

import com.mojang.serialization.MapCodec;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Arcane Table block. Using it triggers First Attunement while unattuned and
 * is the anchor for later forge/research/upgrade actions. Phase 4 reports
 * state in chat; Phase 5 opens the table screen.
 */
public final class ArcaneTableBlock extends Block {
	public static final MapCodec<ArcaneTableBlock> CODEC = simpleCodec(ArcaneTableBlock::new);

	public ArcaneTableBlock(Properties properties) {
		super(properties);
	}

	@Override
	protected MapCodec<? extends Block> codec() {
		return CODEC;
	}

	@Override
	protected InteractionResult useWithoutItem(
			BlockState state,
			Level level,
			BlockPos pos,
			Player player,
			BlockHitResult hitResult
	) {
		if (level.isClientSide()) {
			return InteractionResult.SUCCESS;
		}
		if (player instanceof ServerPlayer serverPlayer) {
			TableRequestHandler.open(serverPlayer, pos);
			return InteractionResult.CONSUME;
		}
		return InteractionResult.PASS;
	}
}
