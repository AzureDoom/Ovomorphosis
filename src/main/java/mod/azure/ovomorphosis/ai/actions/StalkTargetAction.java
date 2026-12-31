package mod.azure.ovomorphosis.ai.actions;

import com.azure.azurecortex.api.action.Action;
import com.azure.azurecortex.api.action.ActionOutcome;
import com.azure.azurecortex.api.action.ActionStatus;
import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.runtime.CooldownTracker;
import com.azure.azurecortex.util.McCompat;
import mod.azure.azurelib.util.math.Mth;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import javax.annotation.Nullable;

import mod.azure.ovomorphosis.ai.core.AiKeys;
import mod.azure.ovomorphosis.ai.crawl.SurfaceNavigator;
import mod.azure.ovomorphosis.ai.goap.AiGoalType;
import mod.azure.ovomorphosis.ai.util.PackTactics;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.util.EntityCompat;

public final class StalkTargetAction<E extends AbstractAlienEntity, G> implements Action<E, G> {

    private static final double MIN_DISTANCE = 14.0D;

    private static final double MAX_DISTANCE = 20.0D;

    private static final double MAX_ARC = 0.7D;

    private static final double[] ARC_SCALES = { 1.0D, 0.6D, 0.3D, 0.0D };

    private static final double[] DISTANCE_OFFSETS = { 0.0D, 3.0D, -2.0D, 6.0D };

    private static final int VERTICAL_SEARCH = 6;

    private static final int SPOT_TICKS = 50;

    private final int priority;

    private final double speed;

    private final PackTactics tactics;

    private BlockPos spot;

    private int spotTicks;

    private int turnSide;

    public StalkTargetAction(int priority, double speed, PackTactics tactics) {
        this.priority = priority;
        this.speed = speed;
        this.tactics = tactics;
    }

    @Override
    public void start(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        cooldowns.set(CommonBlackboardKeys.PASSIVE_DECISION, 1);
        blackboard.remove(AiKeys.BREAK_TO_TARGET_TRIGGER);
        spot = null;
        spotTicks = 0;
        turnSide = 0;
        EntityCompat.setAggressive(mob, true);
    }

    @Override
    public ActionOutcome<G> tick(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        EntityLivingBase target = blackboard.get(CommonBlackboardKeys.TARGET);
        SurfaceNavigator navigator = mob.getSurfaceNavigator();

        if (mob.getHealth() <= 0 || navigator == null) {
            return ActionOutcome.failed();
        }

        if (target == null || !target.isEntityAlive()) {
            return ActionOutcome.success();
        }

        boolean defending = blackboard.get(CommonBlackboardKeys.ACTIVE_GOAL_TYPE) == AiGoalType.DEFEND_HIVE;

        if (!tactics.isHoldingBack(mob, target, defending)) {
            return ActionOutcome.success();
        }

        if (spot == null || --spotTicks <= 0) {
            spot = chooseSpot(mob, target);
            spotTicks = SPOT_TICKS;
        }

        if (spot == null) {
            navigator.stop();
            mob.faceTarget(target, 15.0F);
            return ActionOutcome.running();
        }

        switch (navigator.moveTo(spot, 1.0D, speed)) {
            case ARRIVED:
                spot = null;
                break;
            case UNREACHABLE:
            case STUCK:
                spot = null;
                turnSide = -turnSide;
                break;
            case MOVING:
                break;
        }

        return ActionOutcome.running();
    }

    @Override
    public void stop(E mob, Blackboard blackboard, CooldownTracker cooldowns, ActionStatus reason) {
        if (mob.getSurfaceNavigator() != null) {
            mob.getSurfaceNavigator().stop();
        }
    }

    @Override
    public boolean isInterruptible() {
        return true;
    }

    @Override
    public int priority() {
        return priority;
    }

    private @Nullable BlockPos chooseSpot(E mob, EntityLivingBase target) {
        double offsetX = mob.posX - target.posX;
        double offsetZ = mob.posZ - target.posZ;
        double bearing = Math.atan2(offsetZ, offsetX);
        Vec3d look = target.getLookVec();
        double turn = wrap(Math.atan2(-look.z, -look.x) - bearing);

        if (turnSide == 0) {
            turnSide = turn < 0.0D ? -1 : 1;
        }

        if (Math.abs(turn) < Math.PI * 0.5D) {
            turnSide = turn < 0.0D ? -1 : 1;
        }

        double arc = Math.min(MAX_ARC, Math.abs(turn)) * turnSide;
        double distance = Mth.clamp(Math.sqrt(offsetX * offsetX + offsetZ * offsetZ), MIN_DISTANCE, MAX_DISTANCE);

        for (double scale : ARC_SCALES) {
            for (double stretch : DISTANCE_OFFSETS) {
                double angle = bearing + arc * scale;
                BlockPos ground = findGround(
                    mob.world,
                    Mth.floor(target.posX + Math.cos(angle) * (distance + stretch)),
                    Mth.floor(target.posY),
                    Mth.floor(target.posZ + Math.sin(angle) * (distance + stretch))
                );

                if (ground != null) {
                    return ground;
                }
            }
        }

        return null;
    }

    private static double wrap(double angle) {
        return Math.atan2(Math.sin(angle), Math.cos(angle));
    }

    private static @Nullable BlockPos findGround(World level, int x, int y, int z) {
        for (int step = 0; step <= VERTICAL_SEARCH * 2; step++) {
            BlockPos pos = new BlockPos(x, y + (step % 2 == 0 ? -step / 2 : (step + 1) / 2), z);
            BlockPos below = pos.down();

            if (
                level.isBlockLoaded(pos)
                    && !level.getBlockState(pos).getMaterial().isLiquid()
                    && McCompat.hasNoCollision(level, pos)
                    && !McCompat.hasNoCollision(level, below)
            ) {
                return pos;
            }
        }

        return null;
    }
}
