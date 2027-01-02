package mod.azure.ovomorphosis.ai.actions.xenomorph;

import com.azure.azurecortex.api.action.Action;
import com.azure.azurecortex.api.action.ActionOutcome;
import com.azure.azurecortex.api.action.ActionStatus;
import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.runtime.CooldownTracker;
import com.azure.azurecortex.runtime.InterruptCategory;
import com.azure.azurecortex.util.McCompat;
import net.minecraft.entity.Entity;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.SoundEvent;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.function.Consumer;
import java.util.function.Supplier;

import mod.azure.ovomorphosis.ai.actions.FleeFireAction;
import mod.azure.ovomorphosis.ai.core.AiKeys;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.util.EntityCompat;

public final class WritheAction<E extends AbstractAlienEntity, G> implements Action<E, G> {

    private static final int GROWL_INTERVAL = 45;

    private static final int GROWL_VARIANCE = 25;

    private static final double GROUND_FRICTION = 0.4D;

    private static final double CLEAR_OF_FIRE_SQR = 2.0D * 2.0D;

    private final int priority;

    private final Supplier<SoundEvent> cry;

    private final float pitch;

    private final Consumer<E> onCollapse;

    private int growlTicks;

    public WritheAction(int priority, Supplier<SoundEvent> cry, float pitch, Consumer<E> onCollapse) {
        this.priority = priority;
        this.cry = cry;
        this.pitch = pitch;
        this.onCollapse = onCollapse;
    }

    public static <E extends AbstractAlienEntity> boolean shouldWrithe(
        E mob,
        Blackboard blackboard,
        CooldownTracker cooldowns
    ) {
        if (!mob.isBurning() || mob.isInLava()) {
            return false;
        }

        if (!FleeFireAction.shouldFleefire(mob, blackboard, cooldowns)) {
            return true;
        }

        BlockPos fire = blackboard.get(AiKeys.FIRE_SCAN_RESULT);
        return fire == null
            || mob.getDistanceSq(fire.getX() + 0.5D, fire.getY() + 0.5D, fire.getZ() + 0.5D) > CLEAR_OF_FIRE_SQR;
    }

    @Override
    public void start(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        growlTicks = 0;
        mob.setWrithing(true);
        EntityCompat.setAggressive(mob, false);

        for (Entity victim : mob.getPassengers()) {
            victim.setNoGravity(false);
        }

        mob.removePassengers();

        if (mob.getSurfaceNavigator() != null) {
            mob.getSurfaceNavigator().release();
        }

        onCollapse.accept(mob);
    }

    @Override
    public ActionOutcome<G> tick(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        if (mob.getHealth() <= 0) {
            return ActionOutcome.failed();
        }

        if (!mob.isBurning()) {
            return ActionOutcome.success();
        }

        Vec3d movement = McCompat.motion(mob);
        McCompat.setMotion(mob, movement.x * GROUND_FRICTION, movement.y, movement.z * GROUND_FRICTION);

        if (--growlTicks <= 0) {
            growlTicks = GROWL_INTERVAL + mob.getRNG().nextInt(GROWL_VARIANCE);
            mob.world
                .playSound(
                    null,
                    new BlockPos(mob),
                    cry.get(),
                    SoundCategory.HOSTILE,
                    1.4F,
                    pitch + mob.getRNG().nextFloat() * 0.25F
                );
        }

        return ActionOutcome.running();
    }

    @Override
    public void stop(E mob, Blackboard blackboard, CooldownTracker cooldowns, ActionStatus reason) {
        if (mob.isEntityAlive()) {
            mob.setWrithing(false);
        }
    }

    @Override
    public boolean isInterruptible() {
        return true;
    }

    @Override
    public InterruptCategory interruptCategory() {
        return InterruptCategory.EMERGENCY;
    }

    @Override
    public int priority() {
        return priority;
    }
}
