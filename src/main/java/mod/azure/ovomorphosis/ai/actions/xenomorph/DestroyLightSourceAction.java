package mod.azure.ovomorphosis.ai.actions.xenomorph;

import com.azure.azurecortex.api.action.Action;
import com.azure.azurecortex.api.action.ActionOutcome;
import com.azure.azurecortex.api.action.ActionStatus;
import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.goap.PlanFailureReason;
import com.azure.azurecortex.runtime.CooldownTracker;
import com.azure.azurecortex.util.McCompat;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;

import java.util.HashSet;
import java.util.Set;

import mod.azure.ovomorphosis.ai.core.AiKeys;
import mod.azure.ovomorphosis.compat.block.ProtectedBlocks;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.util.BlockCompat;
import mod.azure.ovomorphosis.util.GriefingRules;
import mod.azure.ovomorphosis.util.ModTags;

public class DestroyLightSourceAction<E extends AbstractAlienEntity, G> implements Action<E, G> {

    private final int postBreakCooldownTicks;

    private BlockPos lightBlock = null;

    private float breakProgress = 0f;

    private int breakId = -1;

    private int stuckTimer = 0;

    private double lastHorizDistSq = Double.MAX_VALUE;

    private final Set<BlockPos> unreachableLights = new HashSet<>();

    private static final int MAX_BLACKLIST = 64;

    public DestroyLightSourceAction(int postBreakCooldownTicks) {
        this.postBreakCooldownTicks = postBreakCooldownTicks;
    }

    @Override
    public void start(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        lightBlock = null;
        breakProgress = 0f;
        breakId = mob.getEntityId() ^ 0x11AC_0000;
        stuckTimer = 0;
        lastHorizDistSq = Double.MAX_VALUE;
    }

    @Override
    public ActionOutcome<G> tick(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        World level = mob.world;

        if (
            !(mob.world instanceof WorldServer)
                || !GriefingRules.canEntityGrief(((WorldServer) mob.world), mob)
        ) {
            return ActionOutcome.failed(PlanFailureReason.FAILED_PRECONDITION);
        }

        if (lightBlock == null) {
            lightBlock = findBrightestLightBlock(mob);

            cooldowns.set(AiKeys.LIGHT_SCAN_COOLDOWN, 40);

            if (lightBlock == null) {
                return ActionOutcome.failed(PlanFailureReason.FAILED_PRECONDITION);
            }
            breakProgress = 0f;
            stuckTimer = 0;
            lastHorizDistSq = Double.MAX_VALUE;
        }

        IBlockState state = level.getBlockState(lightBlock);
        if (BlockCompat.isAir(state) || getLightEmission(state) < 8) {
            level.sendBlockBreakProgress(breakId, lightBlock, -1);
            lightBlock = null;
            return ActionOutcome.success();
        }

        if (isFireBlock(state) && !mob.isFireHardened()) {
            level.sendBlockBreakProgress(breakId, lightBlock, -1);
            lightBlock = null;
            return ActionOutcome.failed(PlanFailureReason.FAILED_DANGER);
        }

        Vec3d target = McCompat.atCenterOf(lightBlock);
        double distSq = mob.getDistanceSq(target.x, target.y, target.z);

        if (distSq > 6.25D) {
            double horizDistSq = (target.x - mob.posX) * (target.x - mob.posX)
                + (target.z - mob.posZ) * (target.z - mob.posZ);

            if (horizDistSq < lastHorizDistSq - 0.02D) {
                lastHorizDistSq = horizDistSq;
                stuckTimer = 0;
            } else {
                stuckTimer++;
            }

            if (stuckTimer > 40) {
                markUnreachable(lightBlock);
                level.sendBlockBreakProgress(breakId, lightBlock, -1);
                lightBlock = null;
                stuckTimer = 0;
                return ActionOutcome.failed(PlanFailureReason.FAILED_STUCK);
            }

            Vec3d direction = target.subtract(mob.getPositionVector());
            Vec3d horizontal = new Vec3d(direction.x, 0.0D, direction.z);

            if (McCompat.lengthSqr(horizontal) > 0.0001D) {
                Vec3d move = horizontal.normalize().scale(0.32D);

                double yErr = target.y - mob.posY;
                double yVel = mob.onGround
                    ? (yErr > 1.0D ? 0.35D : McCompat.motion(mob).y)
                    : McCompat.motion(mob).y;

                McCompat.setMotion(mob, move.x, yVel, move.z);
                mob.isAirBorne = true;

                float yaw = (float) (Math.atan2(move.z, move.x) * (180.0D / Math.PI)) - 90.0F;
                mob.rotationYaw = yaw;
                mob.renderYawOffset = yaw;
                mob.rotationYawHead = yaw;
            }

            mob.getLookHelper().setLookPosition(target.x, target.y, target.z, 30f, 30f);
            return ActionOutcome.running();
        }

        McCompat.setMotion(mob, McCompat.motion(mob).x * 0.4D, McCompat.motion(mob).y, McCompat.motion(mob).z * 0.4D);
        mob.getLookHelper().setLookPosition(target.x, target.y, target.z, 30f, 30f);

        float hardness = ProtectedBlocks.hardness(state, level, lightBlock);
        float tickProgress = hardness <= 0f
            ? 0.05f * 4f
            : 0.05f / Math.max(hardness, 0.1f);
        breakProgress += tickProgress;

        int stage = (int) Math.min(breakProgress * 10f, 9f);
        level.sendBlockBreakProgress(breakId, lightBlock, stage);

        if (breakProgress >= 1f) {
            level.sendBlockBreakProgress(breakId, lightBlock, -1);
            level.destroyBlock(lightBlock, true);
            lightBlock = null;
            breakProgress = 0f;
            cooldowns.set(AiKeys.LIGHT_SCAN_COOLDOWN, postBreakCooldownTicks);
            return ActionOutcome.success();
        }

        return ActionOutcome.running();
    }

    @Override
    public void stop(E mob, Blackboard blackboard, CooldownTracker cooldowns, ActionStatus reason) {
        if (lightBlock != null) {
            mob.world.sendBlockBreakProgress(breakId, lightBlock, -1);
        }
        lightBlock = null;
        breakProgress = 0f;
    }

    @Override
    public boolean isInterruptible() {
        return true;
    }

    @Override
    public int priority() {
        return 10;
    }

    private void markUnreachable(BlockPos pos) {
        if (pos == null)
            return;
        if (unreachableLights.size() >= MAX_BLACKLIST)
            unreachableLights.clear();
        unreachableLights.add(pos.toImmutable());
    }

    private BlockPos findBrightestLightBlock(E mob) {
        World level = mob.world;
        BlockPos origin = new BlockPos(mob);
        boolean fireHardened = mob.isFireHardened();

        BlockPos best = null;
        int bestLight = 8 - 1;

        for (int x = -12; x <= 12; x++) {
            for (int y = -6; y <= 6; y++) {
                for (int z = -12; z <= 12; z++) {
                    BlockPos pos = origin.add(x, y, z);

                    if (unreachableLights.contains(pos))
                        continue;

                    IBlockState state = level.getBlockState(pos);

                    if (isLavaOrMagma(state))
                        continue;

                    if (isFireBlock(state) && !fireHardened)
                        continue;

                    int emission = getLightEmission(state);
                    if (emission > bestLight) {
                        bestLight = emission;
                        best = pos.toImmutable();
                    }
                }
            }
        }
        return best;
    }

    private static boolean isLavaOrMagma(IBlockState state) {
        return (state.getBlock() == Blocks.LAVA)
            || (state.getBlock() == Blocks.MAGMA);
    }

    private static boolean isFireBlock(IBlockState state) {
        return ModTags.FIRE_BLOCKS.contains(state);
    }

    private static int getLightEmission(IBlockState state) {
        return state.getLightValue();
    }
}
