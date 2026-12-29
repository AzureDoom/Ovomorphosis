package mod.azure.ovomorphosis.ai.actions;

import com.azure.azurecortex.api.action.Action;
import com.azure.azurecortex.api.action.ActionOutcome;
import com.azure.azurecortex.api.action.ActionStatus;
import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.runtime.CooldownTracker;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.Set;

import mod.azure.ovomorphosis.ai.util.PackTactics;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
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
        mob.setAggressive(true);
    }

    @Override
    public ActionOutcome<G> tick(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        var target = blackboard.get(CommonBlackboardKeys.TARGET);
        var navigator = mob.getSurfaceNavigator();

        if (mob.getHealth() <= 0 || navigator == null) {
            return ActionOutcome.failed();
        }

        if (target == null || !target.isAlive()) {
            return ActionOutcome.success();
        }

        tactics.isHoldingBack(mob, target, false);

        if (!tactics.isCuttingLights()) {
            return ActionOutcome.success();
        }

        if (light == null || !isCuttable(mob.level(), light, mob.isFireHardened())) {
            light = findLight(mob, target);
            smashTicks = 0;

            if (light == null) {
                tactics.giveUpOnLights();
                return ActionOutcome.success();
            }
        }

        if (Vec3.atCenterOf(light).distanceToSqr(mob.getX(), mob.getY(0.5D), mob.getZ()) <= SMASH_RANGE_SQR) {
            navigator.stop();
            mob.getLookControl().setLookAt(Vec3.atCenterOf(light));

            if (++smashTicks >= SMASH_TICKS) {
                mob.level().destroyBlock(light, true, mob);
                light = null;
            }

            return ActionOutcome.running();
        }

        switch (navigator.moveTo(light, 2.0D, speed)) {
            case ARRIVED, UNREACHABLE, STUCK -> {
                skipped.add(light);
                light = null;
            }
            case MOVING -> {}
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

    private @Nullable BlockPos findLight(E mob, LivingEntity target) {
        var level = mob.level();
        var center = target.blockPosition();
        var hardened = mob.isFireHardened();
        BlockPos best = null;
        var bestDistance = Double.MAX_VALUE;

        for (
            var pos : BlockPos.betweenClosed(
                center.offset(-HORIZONTAL_REACH, -VERTICAL_REACH, -HORIZONTAL_REACH),
                center.offset(HORIZONTAL_REACH, VERTICAL_REACH, HORIZONTAL_REACH)
            )
        ) {
            var distance = pos.distSqr(mob.blockPosition());

            if (distance < bestDistance && isCuttable(level, pos, hardened) && !skipped.contains(pos)) {
                bestDistance = distance;
                best = pos.immutable();
            }
        }

        return best;
    }

    private static boolean isCuttable(Level level, BlockPos pos, boolean fireHardened) {
        if (!level.isLoaded(pos)) {
            return false;
        }

        var state = level.getBlockState(pos);

        return state.getLightEmission() >= PackTactics.LIT_LEVEL && state.getFluidState().isEmpty()
            && state.getDestroySpeed(level, pos) >= 0.0F && !state.is(Blocks.MAGMA_BLOCK)
            && !state.is(Blocks.LAVA_CAULDRON) && (fireHardened || !isFire(state));
    }

    private static boolean isFire(BlockState state) {
        return state.is(ModTags.FIRE_BLOCKS) || state.is(Blocks.CAMPFIRE) || state.is(Blocks.SOUL_CAMPFIRE);
    }
}
