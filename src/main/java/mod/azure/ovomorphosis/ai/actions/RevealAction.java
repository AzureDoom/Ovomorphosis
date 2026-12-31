package mod.azure.ovomorphosis.ai.actions;

import com.azure.azurecortex.api.action.Action;
import com.azure.azurecortex.api.action.ActionOutcome;
import com.azure.azurecortex.api.action.ActionStatus;
import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.runtime.CooldownTracker;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.math.BlockPos;

import java.util.function.Consumer;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.ai.util.PackTactics;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.registry.SoundRegistry;
import mod.azure.ovomorphosis.util.EntityCompat;

public final class RevealAction<E extends AbstractAlienEntity, G> implements Action<E, G> {

    private static final int DURATION = 55;

    private static final int HISS_TICK = 12;

    private static final int REST_TICKS = 1200;

    private static final int DECISION_TICKS = 100;

    private static final double MIN_RANGE_SQR = 7.0D * 7.0D;

    private static final double MAX_RANGE_SQR = 24.0D * 24.0D;

    private static final double BREAK_RANGE_SQR = 4.0D * 4.0D;

    private static final double PACK_RANGE = 24.0D;

    private final int priority;

    private final Consumer<E> onUnfold;

    private final Consumer<E> onFinish;

    private EntityLivingBase considered;

    private long decisionDeadline;

    private long nextReveal;

    private boolean willing;

    private int age;

    private float startHealth;

    public RevealAction(int priority, Consumer<E> onUnfold, Consumer<E> onFinish) {
        this.priority = priority;
        this.onUnfold = onUnfold;
        this.onFinish = onFinish;
    }

    public boolean shouldReveal(E mob, EntityLivingBase target, boolean defending) {
        long tick = mob.world.getTotalWorldTime();

        if (target != considered) {
            considered = target;
            decisionDeadline = tick + DECISION_TICKS;
            willing = target instanceof EntityPlayer && tick >= nextReveal
                && mob.getRNG().nextFloat() < CommonMod.getConfig().slowRevealChance;
        }

        if (!willing || defending) {
            return false;
        }

        if (tick > decisionDeadline || mob.hurtTime > 0) {
            willing = false;
            return false;
        }

        double distance = mob.getDistanceSq(target);

        if (
            distance < MIN_RANGE_SQR || distance > MAX_RANGE_SQR || mob.isInAirBetweenSurfaces()
                || !PackTactics.isWatching(target, mob)
        ) {
            return false;
        }

        willing = false;

        if (hasCompany(mob, target)) {
            return false;
        }

        nextReveal = tick + REST_TICKS;
        return true;
    }

    @Override
    public void start(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        age = 0;
        startHealth = mob.getHealth();
        EntityCompat.setAggressive(mob, false);

        if (mob.getSurfaceNavigator() != null) {
            mob.getSurfaceNavigator().stop();
        }
    }

    @Override
    public ActionOutcome<G> tick(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        EntityLivingBase target = blackboard.get(CommonBlackboardKeys.TARGET);

        if (mob.getHealth() <= 0) {
            return ActionOutcome.failed();
        }

        if (
            target == null || !target.isEntityAlive() || mob.getHealth() < startHealth
                || mob.getDistanceSq(target) < BREAK_RANGE_SQR || ++age >= DURATION
        ) {
            return ActionOutcome.success();
        }

        mob.faceTarget(target, 6.0F);

        if (age == HISS_TICK) {
            onUnfold.accept(mob);
            mob.world
                .playSound(
                    null,
                    new BlockPos(mob),
                    SoundRegistry.XENOMORPH_IDLE,
                    SoundCategory.HOSTILE,
                    1.6F,
                    0.55F
                );
        }

        return ActionOutcome.running();
    }

    @Override
    public void stop(E mob, Blackboard blackboard, CooldownTracker cooldowns, ActionStatus reason) {
        if (age >= HISS_TICK) {
            onFinish.accept(mob);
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

    private static boolean hasCompany(AbstractAlienEntity mob, EntityLivingBase target) {
        return !mob.world.getEntitiesWithinAABB(
            AbstractAlienEntity.class,
            mob.getEntityBoundingBox().grow(PACK_RANGE),
            ally -> ally != mob && ally.canJoinPack() && ally.getHuntTarget() == target
        )
            .isEmpty();
    }
}
