package mod.azure.ovomorphosis.blocks;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CarpetBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.NotNull;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.registry.BlockRegistry;
import mod.azure.ovomorphosis.registry.SoundRegistry;

public class ShedHuskBlock extends CarpetBlock {

    private static final VoxelShape OUTLINE = Block.box(1.0D, 0.0D, 1.0D, 15.0D, 3.0D, 15.0D);

    private static final int DECAY_CHANCE = 24;

    public ShedHuskBlock(Properties properties) {
        super(properties);
    }

    public static void shed(Level level, BlockPos pos) {
        if (level.isClientSide() || !CommonMod.getConfig().chestburstersShedSkin || !level.getBlockState(pos).isAir()) {
            return;
        }

        var below = pos.below();
        var husk = BlockRegistry.SHED_HUSK.get().defaultBlockState();

        if (!level.getBlockState(below).isCollisionShapeFullBlock(level, below) || !husk.canSurvive(level, pos)) {
            return;
        }

        level.setBlockAndUpdate(pos, husk);
        level.playSound(null, pos, SoundRegistry.CHESTBUSTER_IDLE.get(), SoundSource.HOSTILE, 0.6F, 0.7F);
    }

    @Override
    public @NotNull VoxelShape getShape(
        @NotNull BlockState state,
        @NotNull BlockGetter level,
        @NotNull BlockPos pos,
        @NotNull CollisionContext context
    ) {
        return OUTLINE;
    }

    @Override
    public void randomTick(
        @NotNull BlockState state,
        @NotNull ServerLevel level,
        @NotNull BlockPos pos,
        @NotNull RandomSource random
    ) {
        if (random.nextInt(DECAY_CHANCE) == 0) {
            level.removeBlock(pos, false);
        }
    }
}
