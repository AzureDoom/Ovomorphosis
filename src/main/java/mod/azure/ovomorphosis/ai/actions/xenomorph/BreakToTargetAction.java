package mod.azure.ovomorphosis.ai.actions.xenomorph;

import com.azure.azurecortex.api.action.Action;
import com.azure.azurecortex.api.action.ActionOutcome;
import com.azure.azurecortex.api.action.ActionStatus;
import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.goap.PlanFailureReason;
import com.azure.azurecortex.goap.PlanFeedback;
import com.azure.azurecortex.runtime.CooldownTracker;
import com.azure.azurecortex.util.McCompat;
import net.minecraft.block.BlockDoor;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;

import mod.azure.ovomorphosis.ai.core.AiKeys;
import mod.azure.ovomorphosis.ai.goap.AiGoalType;
import mod.azure.ovomorphosis.ai.hive.HiveStorage;
import mod.azure.ovomorphosis.compat.block.ProtectedBlocks;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.entities.CargoCarrier;
import mod.azure.ovomorphosis.util.BlockCompat;
import mod.azure.ovomorphosis.util.GriefingRules;
import mod.azure.ovomorphosis.util.ModTags;
import mod.azure.ovomorphosis.util.VecCompat;

public class BreakToTargetAction<E extends AbstractAlienEntity> implements Action<E, AiGoalType> {

    private static final int DOOR_SEARCH_RADIUS = 6;

    private static final int MAX_TUNNEL_LAYERS = 4;

    private BlockPos targetBlock = null;

    private float breakProgress = 0f;

    private int breakId = -1;

    private int layersTunneled = 0;

    private int tunnelStepX = 0;

    private int tunnelStepZ = 0;

    private int tunnelStepY = 0;

    public BreakToTargetAction() {}

    @Override
    public void start(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        targetBlock = null;
        breakProgress = 0f;
        breakId = mob.getEntityId() ^ 0x3A7F_0000;
        layersTunneled = 0;
        tunnelStepX = 0;
        tunnelStepZ = 0;
        tunnelStepY = 0;

        AiGoalType activeGoal = (AiGoalType) blackboard.get(CommonBlackboardKeys.ACTIVE_GOAL_TYPE);
        if (
            activeGoal == AiGoalType.BREAK_OBSTACLE
                && !blackboard.has(AiKeys.BREAK_TO_TARGET_TRIGGER)
                && !blackboard.has(AiKeys.BREAK_TO_TARGET_EXHAUSTED)
        ) {
            blackboard.set(AiKeys.BREAK_TO_TARGET_TRIGGER, Boolean.TRUE);
        }
    }

    @Override
    public ActionOutcome<AiGoalType> tick(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        EntityLivingBase target = blackboard.get(CommonBlackboardKeys.TARGET);
        if (target == null || !target.isEntityAlive()) {
            return ActionOutcome.failed(PlanFailureReason.FAILED_TARGET_LOST);
        }

        if (
            !(mob.world instanceof WorldServer)
                || !GriefingRules.canEntityGrief(((WorldServer) mob.world), mob)
        ) {
            return ActionOutcome.failed(PlanFailureReason.FAILED_PRECONDITION, AiGoalType.BREAK_OBSTACLE);
        }

        WorldServer serverLevel = (WorldServer) mob.world;

        if (!blackboard.has(AiKeys.BREAK_TO_TARGET_TRIGGER)) {
            return ActionOutcome.success();
        }

        World level = mob.world;

        if (targetBlock == null) {
            if (cooldowns.isOnCooldown(AiKeys.BREAK_TO_TARGET_SCAN_COOLDOWN)) {
                return ActionOutcome.running();
            }
            cooldowns.set(AiKeys.BREAK_TO_TARGET_SCAN_COOLDOWN, 10);

            BlockPos hint = blackboard.get(AiKeys.BREAK_TO_TARGET_SCAN);
            if (hint != null && isWithinReach(mob, hint) && isBreakable(level, hint, level.getBlockState(hint))) {
                targetBlock = hint;
            } else {
                targetBlock = pickFromFeedback(mob, blackboard);
            }
            if (targetBlock == null) {
                targetBlock = findObstructingBlockViaRay(mob, target);
            }
            if (targetBlock == null) {
                targetBlock = findObstructingBlock(mob, target);
            }

            if (targetBlock != null && !ModTags.SEE_THROUGH.contains(level.getBlockState(targetBlock))) {
                BlockPos doorNearby = preferNearbyDoor(mob, level, targetBlock);
                if (doorNearby != null) {
                    targetBlock = doorNearby;
                }
            }

            if (targetBlock == null) {
                blackboard.remove(AiKeys.BREAK_TO_TARGET_TRIGGER);
                return ActionOutcome.failed(PlanFailureReason.FAILED_OBSTACLE_UNBREAKABLE, AiGoalType.BREAK_OBSTACLE);
            }

            BlockPos mobFeet = new BlockPos(mob);
            if (targetBlock.getX() == mobFeet.getX() && targetBlock.getZ() == mobFeet.getZ()) {
                tunnelStepX = 0;
                tunnelStepZ = 0;
                tunnelStepY = targetBlock.getY() >= mobFeet.getY() ? 1 : -1;
            } else {
                double centerX = targetBlock.getX() + 0.5D;
                double centerZ = targetBlock.getZ() + 0.5D;
                double dx = centerX - mob.posX;
                double dz = centerZ - mob.posZ;
                if (Math.abs(dx) >= Math.abs(dz)) {
                    tunnelStepX = dx >= 0 ? 1 : -1;
                    tunnelStepZ = 0;
                } else {
                    tunnelStepX = 0;
                    tunnelStepZ = dz >= 0 ? 1 : -1;
                }
                tunnelStepY = 0;
            }

            breakProgress = 0f;
        }

        if (!isWithinReach(mob, targetBlock)) {
            level.sendBlockBreakProgress(breakId, targetBlock, -1);
            targetBlock = null;
            blackboard.remove(AiKeys.BREAK_TO_TARGET_TRIGGER);
            blackboard.remove(AiKeys.BREAK_TO_TARGET_SCAN);
            return ActionOutcome.success();
        }

        IBlockState state = level.getBlockState(targetBlock);

        if (BlockCompat.isAir(state) || McCompat.hasNoCollision(level, targetBlock, state)) {
            level.sendBlockBreakProgress(breakId, targetBlock, -1);
            targetBlock = null;
            blackboard.remove(AiKeys.BREAK_TO_TARGET_TRIGGER);
            return ActionOutcome.success();
        }

        Vec3d center = McCompat.atCenterOf(targetBlock);
        mob.facePoint(center, 20.0F);
        mob.getLookHelper().setLookPosition(center.x, center.y, center.z, 30f, 30f);

        float hardness = ProtectedBlocks.hardness(state, level, targetBlock);
        float tickProgress = hardness <= 0f
            ? 0.035f * 4f
            : 0.035f / Math.max(hardness, 0.1f);
        breakProgress += tickProgress;

        int stage = (int) Math.min(breakProgress * 10f, 9f);
        level.sendBlockBreakProgress(breakId, targetBlock, stage);

        if (breakProgress >= 1f) {
            level.sendBlockBreakProgress(breakId, targetBlock, -1);

            if (mob instanceof CargoCarrier) {
                HiveStorage.collect(serverLevel, mob, targetBlock, state);
                level.destroyBlock(targetBlock, false);
            } else {
                level.destroyBlock(targetBlock, true);
            }
            breakProgress = 0f;
            blackboard.remove(AiKeys.BREAK_TO_TARGET_TRIGGER);

            if (layersTunneled < MAX_TUNNEL_LAYERS) {
                BlockPos nextLayer = targetBlock.add(tunnelStepX, tunnelStepY, tunnelStepZ);
                IBlockState nextState = level.getBlockState(nextLayer);
                if (isBreakable(level, nextLayer, nextState) && isWithinReach(mob, nextLayer)) {
                    targetBlock = nextLayer;
                    layersTunneled++;
                    return ActionOutcome.running();
                }
            }

            targetBlock = null;
            return ActionOutcome.success();
        }

        return ActionOutcome.running();
    }

    @Override
    public void stop(E mob, Blackboard blackboard, CooldownTracker cooldowns, ActionStatus reason) {
        if (targetBlock != null) {
            mob.world.sendBlockBreakProgress(breakId, targetBlock, -1);
        }
        targetBlock = null;
        breakProgress = 0f;

        blackboard.set(AiKeys.BREAK_TO_TARGET_EXHAUSTED, Boolean.TRUE);
    }

    @Override
    public boolean isInterruptible() {
        return breakProgress <= 0f;
    }

    @Override
    public int priority() {
        return 15;
    }

    private static boolean isWithinReach(AbstractAlienEntity mob, BlockPos pos) {
        Vec3d center = McCompat.atCenterOf(pos);
        double dx = center.x - mob.posX;
        double dy = center.y - (mob.posY + mob.height * 0.5D);
        double dz = center.z - mob.posZ;
        double reach = (mob.width / 2.0D) + 2.0D;
        return dx * dx + dy * dy + dz * dz <= reach * reach;
    }

    private static BlockPos findObstructingBlockViaRay(AbstractAlienEntity mob, EntityLivingBase target) {
        World level = mob.world;
        Vec3d from = mob.getPositionVector();
        Vec3d to = target.getPositionVector();

        if (from.squareDistanceTo(to) > (double) (6 * 6)) {
            return null;
        }

        RayTraceResult hit = VecCompat.clip(level, from, to);

        if (hit == null) {
            return null;
        }

        BlockPos pos = hit.getBlockPos();
        if (pos.equals(new BlockPos(target))) {
            return null;
        }

        IBlockState state = level.getBlockState(pos);
        return isBreakable(level, pos, state) ? pos : null;
    }

    @SuppressWarnings("unchecked")
    private static BlockPos pickFromFeedback(AbstractAlienEntity mob, Blackboard blackboard) {
        PlanFeedback<AiGoalType> feedback = (PlanFeedback<AiGoalType>) blackboard.get(
            CommonBlackboardKeys.LAST_PLAN_FEEDBACK
        );
        if (feedback == null || feedback.reason() != PlanFailureReason.FAILED_BLOCKED)
            return null;

        int tick = (int) mob.world.getTotalWorldTime();
        if (!feedback.isFresh(tick))
            return null;

        World level = mob.world;
        for (BlockPos pos : feedback.blockingPositions()) {
            IBlockState state = level.getBlockState(pos);
            if (isWithinReach(mob, pos) && isBreakable(level, pos, state))
                return pos;
        }
        return null;
    }

    private static BlockPos findObstructingBlock(AbstractAlienEntity mob, EntityLivingBase target) {
        BlockPos from = new BlockPos(mob);
        BlockPos to = new BlockPos(target);

        double distSq = from.distanceSq(to);
        if (distSq > (double) (4 * 4)) {
            return null;
        }

        World level = mob.world;

        int x0 = from.getX();
        int z0 = from.getZ();
        int x1 = to.getX();
        int z1 = to.getZ();

        int yMin = from.getY();
        int yMax = from.getY() + 1;

        int dx = Math.abs(x1 - x0);
        int dz = Math.abs(z1 - z0);
        int sx = x0 < x1 ? 1 : -1;
        int sz = z0 < z1 ? 1 : -1;

        int x = x0;
        int z = z0;
        int err = dx - dz;

        int steps = dx + dz + 1;

        for (int i = 0; i < steps; i++) {
            if (x == x1 && z == z1)
                break;

            for (int y = yMin; y <= yMax; y++) {
                BlockPos check = new BlockPos(x, y, z);
                if (check.equals(from) || check.equals(to))
                    continue;
                IBlockState state = level.getBlockState(check);
                if (isBreakable(level, check, state)) {
                    return check;
                }
            }

            int e2 = 2 * err;
            if (e2 > -dz) {
                err -= dz;
                x += sx;
            }
            if (e2 < dx) {
                err += dx;
                z += sz;
            }
        }

        return null;
    }

    private static BlockPos preferNearbyDoor(AbstractAlienEntity mob, World level, BlockPos candidate) {
        BlockPos best = null;
        double bestDistSq = Double.MAX_VALUE;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

        for (int dx = -DOOR_SEARCH_RADIUS; dx <= DOOR_SEARCH_RADIUS; dx++) {
            for (int dy = -1; dy <= 2; dy++) {
                for (int dz = -DOOR_SEARCH_RADIUS; dz <= DOOR_SEARCH_RADIUS; dz++) {
                    cursor.setPos(candidate.getX() + dx, candidate.getY() + dy, candidate.getZ() + dz);
                    IBlockState state = level.getBlockState(cursor);

                    if (!(state.getBlock() instanceof BlockDoor) || !isBreakable(level, cursor, state)) {
                        continue;
                    }

                    if (!isWithinReach(mob, cursor)) {
                        continue;
                    }

                    double distSq = cursor.distanceSq(candidate);
                    if (distSq < bestDistSq) {
                        bestDistSq = distSq;
                        best = cursor.toImmutable();
                    }
                }
            }
        }

        return best;
    }

    private static boolean isBreakable(World level, BlockPos pos, IBlockState state) {
        if (BlockCompat.isAir(state))
            return false;

        if (!ModTags.WEAK_BLOCKS.contains(state))
            return false;

        float hardness = ProtectedBlocks.hardness(state, level, pos);
        if (hardness < 0f || hardness > 50f)
            return false;

        return !McCompat.hasNoCollision(level, pos, state);
    }
}
