package mod.azure.ovomorphosis.util;

import mod.azure.azurelib.util.math.Mth;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import java.util.HashMap;
import java.util.Map;

import mod.azure.ovomorphosis.compat.block.ProtectedBlocks;

public class BlockBreakProgressManager {

    private static final float MIN_EFFECTIVE_HARDNESS = 0.05F;

    private static final long ENTRY_LIFETIME_TICKS = 20L * 60L * 5L;

    private static final Map<Integer, Map<BlockPos, Progress>> PROGRESS = new HashMap<>();

    private static final class Progress {

        private final long lastUpdatedGameTime;

        private final float value;

        private Progress(long lastUpdatedGameTime, float value) {
            this.lastUpdatedGameTime = lastUpdatedGameTime;
            this.value = value;
        }

        public long lastUpdatedGameTime() {
            return lastUpdatedGameTime;
        }

        public float value() {
            return value;
        }
    }

    public static void tick(World level) {
        long gameTime = level.getTotalWorldTime();

        if (gameTime % (20 * 20) != 0) {
            return;
        }

        Map<BlockPos, Progress> dimensionProgress = PROGRESS.get(level.provider.getDimension());
        if (dimensionProgress == null) {
            return;
        }

        dimensionProgress.entrySet().removeIf(entry -> {
            boolean expired = gameTime - entry.getValue().lastUpdatedGameTime() > ENTRY_LIFETIME_TICKS;
            if (expired) {
                level.sendBlockBreakProgress(computeBreakerId(entry.getKey()), entry.getKey(), -1);
            }
            return expired;
        });

        if (dimensionProgress.isEmpty()) {
            PROGRESS.remove(level.provider.getDimension());
        }
    }

    public static void clearAll() {
        PROGRESS.clear();
    }

    public static void resetProgress(World level, BlockPos pos) {
        Map<BlockPos, Progress> dimensionProgress = PROGRESS.get(level.provider.getDimension());
        if (dimensionProgress != null) {
            dimensionProgress.remove(pos);
        }
        level.sendBlockBreakProgress(computeBreakerId(pos), pos, -1);
    }

    public static Result damage(World level, BlockPos blockPos, float damage) {
        if (damage <= 0F) {
            return Result.NOT_DAMAGED;
        }

        BlockPos pos = blockPos.toImmutable();
        IBlockState blockState = level.getBlockState(pos);

        if (BlockCompat.isAir(blockState) || (blockState.getBlock() == Blocks.FIRE)) {
            return Result.NOT_DAMAGED;
        }

        float hardness = ProtectedBlocks.hardness(blockState, level, pos);
        if (hardness < 0F) {

            return Result.NOT_DAMAGED;
        }

        Map<BlockPos, Progress> dimensionProgress = PROGRESS.computeIfAbsent(
            level.provider.getDimension(),
            key -> new HashMap<>()
        );
        Progress existing = dimensionProgress.get(pos);
        float current = existing == null ? 0F : existing.value();
        float updated = current + damage / Math.max(hardness, MIN_EFFECTIVE_HARDNESS);

        if (updated >= 1F) {
            resetProgress(level, pos);
            level.destroyBlock(pos, false);
            return Result.DESTROYED;
        }

        dimensionProgress.put(pos, new Progress(level.getTotalWorldTime(), updated));
        level.sendBlockBreakProgress(computeBreakerId(pos), pos, toCrackStage(updated));

        return Result.DAMAGED;
    }

    private static int toCrackStage(float progress) {
        return (int) Mth.clamp(progress * 10F, 0F, 9F);
    }

    private static int computeBreakerId(BlockPos pos) {
        return -1 - (Long.hashCode(pos.toLong()) & Integer.MAX_VALUE);
    }

    private BlockBreakProgressManager() {
        throw new UnsupportedOperationException();
    }

    public enum Result {
        DAMAGED,
        DESTROYED,
        NOT_DAMAGED
    }
}
