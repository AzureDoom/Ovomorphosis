package mod.azure.ovomorphosis.ai.actions.xenomorph;

import com.azure.azurecortex.api.action.Action;
import com.azure.azurecortex.api.action.ActionOutcome;
import com.azure.azurecortex.api.action.ActionStatus;
import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.runtime.CooldownTracker;
import com.azure.azurecortex.runtime.InterruptCategory;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

import java.util.function.Consumer;
import java.util.function.Supplier;

import mod.azure.ovomorphosis.ai.actions.FleeFireAction;
import mod.azure.ovomorphosis.ai.core.AiKeys;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;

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
        if (!mob.isOnFire() || mob.isInLava()) {
            return false;
        }

        if (!FleeFireAction.shouldFleefire(mob, blackboard, cooldowns)) {
            return true;
        }

        var fire = blackboard.get(AiKeys.FIRE_SCAN_RESULT);
        return fire == null || mob.distanceToSqr(Vec3.atCenterOf(fire)) > CLEAR_OF_FIRE_SQR;
    }

    @Override
    public void start(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        growlTicks = 0;
        mob.setWrithing(true);
        mob.setAggressive(false);

        for (var victim : mob.getPassengers()) {
            victim.setNoGravity(false);
        }

        mob.ejectPassengers();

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

        if (!mob.isOnFire()) {
            return ActionOutcome.success();
        }

        var movement = mob.getDeltaMovement();
        mob.setDeltaMovement(movement.x * GROUND_FRICTION, movement.y, movement.z * GROUND_FRICTION);

        if (--growlTicks <= 0) {
            growlTicks = GROWL_INTERVAL + mob.getRandom().nextInt(GROWL_VARIANCE);
            mob.level()
                .playSound(
                    null,
                    mob.blockPosition(),
                    cry.get(),
                    SoundSource.HOSTILE,
                    1.4F,
                    pitch + mob.getRandom().nextFloat() * 0.25F
                );
        }

        return ActionOutcome.running();
    }

    @Override
    public void stop(E mob, Blackboard blackboard, CooldownTracker cooldowns, ActionStatus reason) {
        if (mob.isAlive()) {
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
