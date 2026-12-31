package mod.azure.ovomorphosis.ai.actions.xenomorph;

import com.azure.azurecortex.api.action.Action;
import com.azure.azurecortex.api.action.ActionOutcome;
import com.azure.azurecortex.api.action.ActionStatus;
import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.runtime.CooldownTracker;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.function.Consumer;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.ai.core.AiKeys;
import mod.azure.ovomorphosis.ai.crawl.SurfaceRouteStyle;
import mod.azure.ovomorphosis.ai.hive.VentCrawl;
import mod.azure.ovomorphosis.ai.util.HiveMemory;
import mod.azure.ovomorphosis.ai.util.HuntingGroup;
import mod.azure.ovomorphosis.ai.util.PackTactics;
import mod.azure.ovomorphosis.ai.util.TargetingUtils;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.registry.SoundRegistry;
import mod.azure.ovomorphosis.util.ModTags;

public final class SnatchAction<E extends AbstractAlienEntity, G> implements Action<E, G> {

    private static final double VENT_RANGE = 10.0D;

    private static final double GIVE_UP_RANGE_SQR = 18.0D * 18.0D;

    private static final double STRIKE_RANGE_SQR = 5.0D * 5.0D;

    private static final double GRAB_RANGE = 2.0D;

    private static final double OVERHEAD_RANGE_SQR = 2.0D * 2.0D;

    private static final double MAX_DROP = 10.0D;

    private static final double MIN_EXIT_DISTANCE_SQR = 6.0D * 6.0D;

    private static final double DROP_STEER = 0.25D;

    private static final double SPEED = 0.3D;

    private static final int APPROACH_TICKS = 300;

    private static final int LURK_TICKS = 400;

    private static final int DROP_TICKS = 40;

    private static final int STRUGGLE_TICKS = 14;

    private static final int DRAG_TICKS = 160;

    private static final int REST_TICKS = 900;

    private static final int CHECK_TICKS = 20;

    private final int priority;

    private final Consumer<E> onGrab;

    private final Consumer<E> onStop;

    private Phase phase = Phase.APPROACH;

    private int phaseTicks;

    private @Nullable LivingEntity victim;

    private @Nullable BlockPos vent;

    private @Nullable BlockPos exit;

    private @Nullable BlockPos opening;

    private @Nullable VentCrawl crawl;

    private long nextCheck;

    private long nextSnatch;

    public SnatchAction(int priority, Consumer<E> onGrab, Consumer<E> onStop) {
        this.priority = priority;
        this.onGrab = onGrab;
        this.onStop = onStop;
    }

    public boolean canSnatch(E mob, LivingEntity target, Blackboard blackboard) {
        var tick = mob.level().getGameTime();

        if (tick < nextCheck || tick < nextSnatch || !CommonMod.getConfig().aliensSnatchVictims) {
            return false;
        }

        nextCheck = tick + CHECK_TICKS;

        if (
            mob.getSurfaceNavigator() == null || !mob.getPassengers().isEmpty() || mob.hasEscaped(target)
                || !isSnatchable(target)
        ) {
            return false;
        }

        if (isOverhead(mob, target)) {
            chooseVent(mob, target, blackboard.get(AiKeys.HIVE_MEMORY));
            return true;
        }

        return !PackTactics.isWatching(target, mob) && chooseVent(mob, target, blackboard.get(AiKeys.HIVE_MEMORY));
    }

    @Override
    public void start(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        cooldowns.set(CommonBlackboardKeys.PASSIVE_DECISION, 1);
        victim = blackboard.get(CommonBlackboardKeys.TARGET);
        crawl = null;
        mob.setAggressive(true);
        enter(Phase.APPROACH);
    }

    @Override
    public ActionOutcome<G> tick(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        if (mob.getHealth() <= 0 || mob.getSurfaceNavigator() == null || victim == null || !victim.isAlive()) {
            return ActionOutcome.failed();
        }

        phaseTicks++;

        return switch (phase) {
            case APPROACH -> approach(mob);
            case LURK -> lurk(mob);
            case DROP -> drop(mob);
            case STRUGGLE -> struggle(mob);
            case DRAG -> drag(mob);
            case VANISH -> vanish(mob);
        };
    }

    @Override
    public void stop(E mob, Blackboard blackboard, CooldownTracker cooldowns, ActionStatus reason) {
        if (crawl != null) {
            crawl.cancel(mob);
            crawl = null;
        }

        mob.getSurfaceNavigator().stop();
        nextSnatch = mob.level().getGameTime() + REST_TICKS;

        if (mob.getPassengers().isEmpty()) {
            onStop.accept(mob);
        }
    }

    @Override
    public boolean isInterruptible() {
        return crawl == null;
    }

    @Override
    public int priority() {
        return priority;
    }

    private ActionOutcome<G> approach(E mob) {
        if (phaseTicks > APPROACH_TICKS || mob.distanceToSqr(victim) > GIVE_UP_RANGE_SQR || !isStillAlone()) {
            return ActionOutcome.failed();
        }

        if (isOverhead(mob, victim)) {
            mob.getSurfaceNavigator().release();
            hiss(mob);
            enter(Phase.DROP);
            return ActionOutcome.running();
        }

        if (vent == null || opening == null) {
            return ActionOutcome.failed();
        }

        if (
            TargetingUtils.isInAttackRange(mob, victim, 1.0D) && TargetingUtils.hasMeleeLineOfSight(mob, victim)
        ) {
            return grab(mob);
        }

        return switch (mob.getSurfaceNavigator().moveTo(opening, 1.0D, SPEED, SurfaceRouteStyle.CEILING)) {
            case ARRIVED -> {
                crawl = VentCrawl.lurk(mob, vent);
                enter(Phase.LURK);
                yield ActionOutcome.running();
            }
            case UNREACHABLE, STUCK -> ActionOutcome.failed();
            case MOVING -> ActionOutcome.running();
        };
    }

    private ActionOutcome<G> lurk(E mob) {
        crawl.waitInside(mob);

        var gap = Vec3.atBottomCenterOf(opening).distanceToSqr(victim.position());

        if (phaseTicks > LURK_TICKS || gap > GIVE_UP_RANGE_SQR || !VentCrawl.isOpening(mob.level(), vent, opening)) {
            crawl.cancel(mob);
            crawl = null;
            return ActionOutcome.success();
        }

        if (
            gap > STRIKE_RANGE_SQR || phaseTicks % 4 != 0 || !isStillAlone()
                || !isClearPath(mob, Vec3.atBottomCenterOf(opening).add(0.0D, 1.0D, 0.0D), victim.getEyePosition())
        ) {
            return ActionOutcome.running();
        }

        crawl.cancel(mob);
        crawl = null;
        hiss(mob);
        return grab(mob);
    }

    private ActionOutcome<G> drop(E mob) {
        if (TargetingUtils.isInAttackRange(mob, victim, GRAB_RANGE)) {
            return grab(mob);
        }

        if (phaseTicks > DROP_TICKS || phaseTicks > 5 && mob.onGround()) {
            return ActionOutcome.failed();
        }

        mob.faceTarget(victim, 30.0F);

        var offset = victim.position().subtract(mob.position());
        mob.setDeltaMovement(
            Math.max(-DROP_STEER, Math.min(DROP_STEER, offset.x)),
            mob.getDeltaMovement().y,
            Math.max(-DROP_STEER, Math.min(DROP_STEER, offset.z))
        );
        return ActionOutcome.running();
    }

    private ActionOutcome<G> grab(E mob) {
        mob.getSurfaceNavigator().stop();

        mob.faceTarget(victim, 180.0F);

        if (!isSnatchable(victim) || !victim.startRiding(mob, true, true)) {
            return ActionOutcome.failed();
        }

        onGrab.accept(mob);
        enter(Phase.STRUGGLE);
        return ActionOutcome.running();
    }

    private ActionOutcome<G> struggle(E mob) {
        if (victim.getVehicle() != mob) {
            return ActionOutcome.failed();
        }

        if (phaseTicks < STRUGGLE_TICKS) {
            return ActionOutcome.running();
        }

        if (vent == null || exit == null || opening == null) {
            return ActionOutcome.success();
        }

        enter(Phase.DRAG);
        return ActionOutcome.running();
    }

    private ActionOutcome<G> drag(E mob) {
        if (victim.getVehicle() != mob) {
            return ActionOutcome.failed();
        }

        if (phaseTicks > DRAG_TICKS) {
            return ActionOutcome.success();
        }

        return switch (mob.getSurfaceNavigator().moveTo(opening, 1.0D, SPEED, SurfaceRouteStyle.CARRYING)) {
            case ARRIVED -> {
                crawl = VentCrawl.enter(mob, vent, exit);
                enter(Phase.VANISH);
                yield ActionOutcome.running();
            }
            case UNREACHABLE, STUCK -> ActionOutcome.success();
            case MOVING -> ActionOutcome.running();
        };
    }

    private ActionOutcome<G> vanish(E mob) {
        if (crawl.tick(mob)) {
            return ActionOutcome.running();
        }

        crawl = null;
        return ActionOutcome.success();
    }

    private void enter(Phase next) {
        phase = next;
        phaseTicks = 0;
    }

    private boolean isStillAlone() {
        return phaseTicks % CHECK_TICKS != 0 || HuntingGroup.isAlone(victim);
    }

    private boolean chooseVent(E mob, LivingEntity target, @Nullable HiveMemory hive) {
        vent = null;
        exit = null;
        opening = null;

        if (hive == null) {
            return false;
        }

        var level = mob.level();
        var bestDistance = Double.MAX_VALUE;

        for (var candidate : hive.getVentPositionsNear(target.blockPosition(), VENT_RANGE)) {
            var distance = candidate.distSqr(target.blockPosition());
            var way = distance < bestDistance
                ? VentCrawl.findOpeningFacing(level, candidate, target.blockPosition())
                : null;

            if (way == null) {
                continue;
            }

            var out = findExit(mob, hive, candidate);

            if (out != null) {
                bestDistance = distance;
                vent = candidate;
                opening = way;
                exit = out;
            }
        }

        return vent != null;
    }

    private @Nullable BlockPos findExit(E mob, HiveMemory hive, BlockPos entrance) {
        BlockPos best = null;
        var bestScore = Double.MAX_VALUE;
        var home = hive.getDomeCenter().orElse(null);

        for (var candidate : hive.getVentExits(entrance)) {
            if (
                candidate.distSqr(entrance) < MIN_EXIT_DISTANCE_SQR
                    || VentCrawl.findOpening(mob.level(), candidate) == null
            ) {
                continue;
            }

            var score = home == null ? -candidate.distSqr(entrance) : candidate.distSqr(home);

            if (score < bestScore) {
                bestScore = score;
                best = candidate;
            }
        }

        return best;
    }

    private static boolean isSnatchable(LivingEntity target) {
        return target.isAlive() && TargetingUtils.isWeakEnoughToGrab(target) && TargetingUtils.isFacehuggerHost(target)
            && !target.getType().builtInRegistryHolder().is(ModTags.DANGER_ENTITIES)
            && !target.getType().builtInRegistryHolder().is(ModTags.XENO_GRAB_BLACKLIST) && HuntingGroup.isAlone(
                target
            );
    }

    private static boolean isOverhead(AbstractAlienEntity mob, LivingEntity target) {
        if (!mob.isClinging() || mob.getAttachFace() != Direction.UP) {
            return false;
        }

        var offset = mob.position().subtract(target.position());

        return offset.x * offset.x + offset.z * offset.z <= OVERHEAD_RANGE_SQR && offset.y > 1.0D
            && offset.y <= MAX_DROP && isClearPath(mob, mob.position(), target.getEyePosition());
    }

    private static boolean isClearPath(AbstractAlienEntity mob, Vec3 from, Vec3 to) {
        return mob.level()
            .clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mob))
            .getType() == HitResult.Type.MISS;
    }

    private static void hiss(AbstractAlienEntity mob) {
        mob.level()
            .playSound(
                null,
                mob.blockPosition(),
                SoundRegistry.XENOMORPH_IDLE.get(),
                SoundSource.HOSTILE,
                1.5F,
                1.3F
            );
    }

    private enum Phase {
        APPROACH,
        LURK,
        DROP,
        STRUGGLE,
        DRAG,
        VANISH
    }
}
