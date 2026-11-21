package dev.upgears.arena.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.server.level.ServerLevel;
import dev.upgears.arena.game.ArenaSpawnData;
import dev.upgears.arena.game.TeamSide;

public final class SpawnMarkerBlock extends Block {
    public static final MapCodec<SpawnMarkerBlock> CODEC = simpleCodec(SpawnMarkerBlock::new);

    public SpawnMarkerBlock(BlockBehaviour.Properties properties) { super(properties); }

    @Override
    protected MapCodec<? extends Block> codec() { return CODEC; }

    @Override
    protected RenderShape getRenderShape(BlockState state) { return RenderShape.INVISIBLE; }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        // Selectable only while the aiming player holds one of the two marker items; otherwise the crosshair passes through.
        return context.isHoldingItem(SpawnMarkerBlocks.BLUE_SPAWN_ITEM.get())
                || context.isHoldingItem(SpawnMarkerBlocks.RED_SPAWN_ITEM.get())
                ? Shapes.block()
                : Shapes.empty();
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        // Keep collision empty so markers do not block movement while serving only as setup markers.
        return Shapes.empty();
    }

    @Override
    protected void onPlace(BlockState state, net.minecraft.world.level.Level level, BlockPos pos,
                           BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (level instanceof ServerLevel serverLevel && oldState.getBlock() != this) {
            ArenaSpawnData.get(serverLevel.getServer()).add(team(), serverLevel, pos, true);
        }
    }

    @Override
    protected void onRemove(BlockState state, net.minecraft.world.level.Level level, BlockPos pos,
                            BlockState newState, boolean movedByPiston) {
        super.onRemove(state, level, pos, newState, movedByPiston);
        if (level instanceof ServerLevel serverLevel && newState.getBlock() != this) {
            ArenaSpawnData.get(serverLevel.getServer()).remove(team(), serverLevel, pos, true);
        }
    }

    private TeamSide team() {
        return this == SpawnMarkerBlocks.BLUE_SPAWN.get() ? TeamSide.BLUE : TeamSide.RED;
    }
}
