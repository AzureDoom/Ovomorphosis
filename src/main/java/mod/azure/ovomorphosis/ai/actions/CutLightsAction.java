package mod.azure.ovomorphosis.ai.actions;

import com.azure.azurecortex.api.action.Action;
import com.azure.azurecortex.api.action.ActionOutcome;
import com.azure.azurecortex.api.action.ActionStatus;
import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.runtime.CooldownTracker;
import com.azure.azurecortex.util.McCompat;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.init.Blocks;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.HashSet;
import java.util.Set;
import javax.annotation.Nullable;

import mod.azure.ovomorphosis.ai.crawl.SurfaceNavigator;
import mod.azure.ovomorphosis.ai.util.PackTactics;
import mod.azure.ovomorphosis.compat.block.ProtectedBlocks;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.util.EntityCompat;
import mod.azure.ovomorphosis.util.ModTags;

public final class CutLightsAction<E extends AbstractAlienEntity, G> implements Action<E, G> {

    private static final int HORIZONTAL_REACH = 10;

    private static final int VERTICAL_REACH = 6;

    private static final int SMASH_TICKS = 8;

    private static final double SMASH_RANGE_SQR = 3.2D * 3.2D;

    private final int priority;

    private final double speed;

    private final PackTactics tactics;

    private final Set<BlockPos> skipped = new HashSet<>();

    private @Nullable BlockPos light;

    private int smashTicks;

    public CutLightsAction(int priority, double speed, PackTactics tactics) {
        this.priority = priority;
        this.speed = speed;
        this.tactics = tactics;
    }

    @Override
    public void start(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        cooldowns.set(CommonBlackboardKeys.PASSIVE_DECISION, 1);
        skipped.clear();
        light = null;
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

        tactics.isHoldingBack(mob, target, false);

        if (!tactics.isCuttingLights()) {
            return ActionOutcome.success();
        }

        if (light == null || !isCuttable(mob.world, light, mob.isFireHardened())) {
            light = findLight(mob, target);
            smashTicks = 0;

            if (light == null) {
                tactics.giveUpOnLights();
                return ActionOutcome.success();
            }
        }

        if (
            McCompat.atCenterOf(light)
                .squareDistanceTo(new Vec3d(mob.posX, (mob.posY + mob.height * 0.5D), mob.posZ)) <= SMASH_RANGE_SQR
        ) {
            navigator.stop();
            mob.getLookHelper()
                .setLookPosition(
                    McCompat.atCenterOf(light).x,
                    McCompat.atCenterOf(light).y,
                    McCompat.atCenterOf(light).z,
                    30.0F,
                    30.0F
                );

            if (++smashTicks >= SMASH_TICKS) {
                mob.world.destroyBlock(light, true);
                light = null;
            }

            return ActionOutcome.running();
        }

        switch (navigator.moveTo(light, 2.0D, speed)) {
            case ARRIVED:
            case UNREACHABLE:
            case STUCK:
                skipped.add(light);
                light = null;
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

        light = null;
    }

    @Override
    public boolean isInterruptible() {
        return true;
    }

    @Override
    public int priority() {
        return priority;
    }

    private @Nullable BlockPos findLight(E mob, EntityLivingBase target) {
        World level = mob.world;
        BlockPos center = new BlockPos(target);
        boolean hardened = mob.isFireHardened();
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;

        for (
            BlockPos.MutableBlockPos pos : BlockPos.getAllInBoxMutable(
                center.add(-HORIZONTAL_REACH, -VERTICAL_REACH, -HORIZONTAL_REACH),
                center.add(HORIZONTAL_REACH, VERTICAL_REACH, HORIZONTAL_REACH)
            )
        ) {
            double distance = pos.distanceSq(new BlockPos(mob));

            if (distance < bestDistance && isCuttable(level, pos, hardened) && !skipped.contains(pos)) {
                bestDistance = distance;
                best = pos.toImmutable();
            }
        }

        return best;
    }

    private static boolean isCuttable(World level, BlockPos pos, boolean fireHardened) {
        if (!level.isBlockLoaded(pos)) {
            return false;
        }

        IBlockState state = level.getBlockState(pos);

        return state.getLightValue() >= PackTactics.LIT_LEVEL && !state.getMaterial().isLiquid()
            && ProtectedBlocks.hardness(state, level, pos) >= 0.0F && !(state.getBlock() == Blocks.MAGMA)
            && (fireHardened || !isFire(state));
    }

    private static boolean isFire(IBlockState state) {
        return ModTags.FIRE_BLOCKS.contains(state);
    }
}
