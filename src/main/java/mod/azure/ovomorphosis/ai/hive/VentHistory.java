package mod.azure.ovomorphosis.ai.hive;

import net.minecraft.util.math.BlockPos;

import javax.annotation.Nullable;

public final class VentHistory {

    private static final int REPEAT_TICKS = 600;

    private static final double SAME_VENT_RANGE_SQR = 8.0D * 8.0D;

    private @Nullable BlockPos entrance;

    private @Nullable BlockPos exit;

    private long usedAt;

    public void record(BlockPos usedEntrance, BlockPos usedExit, long now) {
        entrance = usedEntrance;
        exit = usedExit;
        usedAt = now;
    }

    public boolean isRepeat(BlockPos nextEntrance, BlockPos nextExit, long now) {
        if (entrance == null || exit == null || now - usedAt > REPEAT_TICKS) {
            return false;
        }

        return isSame(nextEntrance, entrance) || isSame(nextExit, entrance) || isSame(nextExit, exit);
    }

    private static boolean isSame(BlockPos vent, BlockPos previous) {
        return vent.distanceSq(previous) <= SAME_VENT_RANGE_SQR;
    }
}
