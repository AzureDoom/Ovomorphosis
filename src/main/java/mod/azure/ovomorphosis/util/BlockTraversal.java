package mod.azure.ovomorphosis.util;

import mod.azure.azurelib.util.math.Mth;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.function.Predicate;

public final class BlockTraversal {

    private static final double NUDGE = -1.0E-7D;

    private BlockTraversal() {}

    public static boolean allMatch(Vec3d from, Vec3d to, Predicate<BlockPos> predicate) {
        if (from.equals(to)) {
            return true;
        }

        double endX = to.x + (from.x - to.x) * NUDGE;
        double endY = to.y + (from.y - to.y) * NUDGE;
        double endZ = to.z + (from.z - to.z) * NUDGE;
        double startX = from.x + (to.x - from.x) * NUDGE;
        double startY = from.y + (to.y - from.y) * NUDGE;
        double startZ = from.z + (to.z - from.z) * NUDGE;

        int x = Mth.floor(startX);
        int y = Mth.floor(startY);
        int z = Mth.floor(startZ);
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos(x, y, z);

        if (!predicate.test(cursor)) {
            return false;
        }

        double deltaX = endX - startX;
        double deltaY = endY - startY;
        double deltaZ = endZ - startZ;
        int stepX = (int) Math.signum(deltaX);
        int stepY = (int) Math.signum(deltaY);
        int stepZ = (int) Math.signum(deltaZ);
        double perX = stepX == 0 ? Double.MAX_VALUE : stepX / deltaX;
        double perY = stepY == 0 ? Double.MAX_VALUE : stepY / deltaY;
        double perZ = stepZ == 0 ? Double.MAX_VALUE : stepZ / deltaZ;
        double nextX = firstCrossing(startX, stepX, perX);
        double nextY = firstCrossing(startY, stepY, perY);
        double nextZ = firstCrossing(startZ, stepZ, perZ);

        while (nextX <= 1.0D || nextY <= 1.0D || nextZ <= 1.0D) {
            if (nextX < nextY && nextX < nextZ) {
                x += stepX;
                nextX += perX;
            } else if (nextY < nextZ) {
                y += stepY;
                nextY += perY;
            } else {
                z += stepZ;
                nextZ += perZ;
            }

            if (!predicate.test(cursor.setPos(x, y, z))) {
                return false;
            }
        }

        return true;
    }

    private static double firstCrossing(double start, int step, double perBlock) {
        if (step == 0) {
            return Double.MAX_VALUE;
        }
        double fraction = start - Math.floor(start);
        return perBlock * (step > 0 ? 1.0D - fraction : fraction);
    }
}
