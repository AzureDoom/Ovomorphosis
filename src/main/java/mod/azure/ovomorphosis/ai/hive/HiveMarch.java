package mod.azure.ovomorphosis.ai.hive;

import mod.azure.azurelib.util.math.Mth;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;

import java.util.List;
import javax.annotation.Nullable;

import mod.azure.ovomorphosis.ai.util.HiveMemory;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.util.WorldCompat;

public final class HiveMarch {

    public enum Progress {
        MOVING,
        ARRIVED,
        LOST
    }

    private static final double LEG_LENGTH = 40.0D;

    private static final double FOLLOW_RANGE_SQR = 12.0D * 12.0D;

    private static final double LEG_RADIUS = 3.0D;

    private static final double DETOUR_ANGLE = 0.5D;

    private static final double AVOID_RANGE = 12.0D;

    private static final int MAX_LEG_TICKS = 900;

    private static final int MAX_FAILURES = 6;

    private static final int MAX_DETOURS = 6;

    private final HiveTravel travel = new HiveTravel();

    private @Nullable BlockPos leg;

    private boolean finalLeg;

    private int legTicks;

    private int failures;

    private int detours;

    public void reset() {
        leg = null;
        detours = 0;
        travel.reset();
    }

    public boolean isInVent() {
        return travel.isInVent();
    }

    public void crawl(AbstractAlienEntity mob) {
        travel.crawl(mob);
    }

    public void leaveVent(AbstractAlienEntity mob) {
        travel.leaveVent(mob);
    }

    public Progress advance(
        AbstractAlienEntity mob,
        WorldServer level,
        HiveMemory hive,
        BlockPos goal,
        double speed,
        List<BlockPos> avoided
    ) {
        if (leg != null && finalLeg && leg.distanceSq(goal) > FOLLOW_RANGE_SQR) {
            leg = null;
        }

        if (leg == null) {
            leg = pickLeg(mob, level, goal, avoided);
            legTicks = 0;
            failures = 0;
            travel.reset();
        }

        boolean abandoned = ++legTicks > MAX_LEG_TICKS;

        switch (travel.moveTo(mob, hive, leg, LEG_RADIUS, speed, null)) {
            case ARRIVED:
                leg = null;

                if (finalLeg) {
                    return Progress.ARRIVED;
                }

                abandoned = false;
                detours = 0;
                break;
            case UNREACHABLE:
            case STUCK:
                abandoned |= ++failures >= MAX_FAILURES;
                break;
            case MOVING:
                break;
        }

        if (abandoned) {
            leg = null;

            if (++detours > MAX_DETOURS) {
                return Progress.LOST;
            }
        }

        return Progress.MOVING;
    }

    public static BlockPos onSurface(WorldServer level, BlockPos column) {
        if (!level.isBlockLoaded(column) || WorldCompat.hasCeiling(level)) {
            return column;
        }

        return new BlockPos(
            column.getX(),
            WorldCompat.getGroundHeight(level, column.getX(), column.getZ()),
            column.getZ()
        );
    }

    private BlockPos pickLeg(AbstractAlienEntity mob, WorldServer level, BlockPos goal, List<BlockPos> avoided) {
        double offsetX = goal.getX() + 0.5D - mob.posX;
        double offsetZ = goal.getZ() + 0.5D - mob.posZ;
        finalLeg = offsetX * offsetX + offsetZ * offsetZ <= LEG_LENGTH * LEG_LENGTH;

        if (finalLeg) {
            return goal;
        }

        double bearing = Math.atan2(offsetZ, offsetX);
        double heading = bearing + turn(detours);

        for (int attempt = detours; attempt <= detours + 4; attempt++) {
            if (isClear(mob, bearing + turn(attempt), avoided)) {
                heading = bearing + turn(attempt);
                break;
            }
        }

        return onSurface(
            level,
            new BlockPos(
                Mth.floor(mob.posX + Math.cos(heading) * LEG_LENGTH),
                new BlockPos(mob).getY(),
                Mth.floor(mob.posZ + Math.sin(heading) * LEG_LENGTH)
            )
        );
    }

    private static double turn(int attempt) {
        return (attempt % 2 == 0 ? 1.0D : -1.0D) * DETOUR_ANGLE * ((attempt + 1) / 2);
    }

    private static boolean isClear(AbstractAlienEntity mob, double heading, List<BlockPos> avoided) {
        for (BlockPos place : avoided) {
            double offsetX = place.getX() + 0.5D - mob.posX;
            double offsetZ = place.getZ() + 0.5D - mob.posZ;
            double along = offsetX * Math.cos(heading) + offsetZ * Math.sin(heading);
            double aside = Math.abs(offsetZ * Math.cos(heading) - offsetX * Math.sin(heading));

            if (along > 0.0D && along < LEG_LENGTH + AVOID_RANGE && aside < AVOID_RANGE) {
                return false;
            }
        }

        return true;
    }
}
