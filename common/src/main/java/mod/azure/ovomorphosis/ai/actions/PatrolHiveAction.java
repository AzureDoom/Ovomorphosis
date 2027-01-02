package mod.azure.ovomorphosis.ai.actions;

import com.azure.azurecortex.api.action.Action;
import com.azure.azurecortex.api.action.ActionOutcome;
import com.azure.azurecortex.api.action.ActionStatus;
import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.runtime.CooldownTracker;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

import java.util.List;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.ai.core.AiKeys;
import mod.azure.ovomorphosis.ai.goap.AiGoalType;
import mod.azure.ovomorphosis.ai.hive.HiveRoost;
import mod.azure.ovomorphosis.ai.hive.HiveSection;
import mod.azure.ovomorphosis.ai.hive.HiveTravel;
import mod.azure.ovomorphosis.ai.util.HiveAlarm;
import mod.azure.ovomorphosis.ai.util.HiveMemory;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.entities.runner.RunnerEntity;
import mod.azure.ovomorphosis.entities.xenomorph.XenomorphEntity;

public final class PatrolHiveAction<E extends AbstractAlienEntity, G> implements Action<E, G> {

    private static final double HIVE_RANGE_SQR = 192.0D * 192.0D;

    private static final double HIVE_REACH = 80.0D;

    private static final double CROWD_RANGE_SQR = 7.0D * 7.0D;

    private static final double ELBOW_RANGE = 1.5D;

    private static final double MIN_TRIP_SQR = 8.0D * 8.0D;

    private static final double POST_RADIUS = 1.5D;

    private static final double ROOST_RADIUS = 0.6D;

    private static final int MAX_NEIGHBOURS = 1;

    private static final int SAMPLES = 24;

    private static final int CROWD_CHECK_INTERVAL = 40;

    private static final int MIN_REST_TICKS = 300;

    private static final int EXTRA_REST_TICKS = 900;

    private static final int MIN_HIDE_TICKS = 1200;

    private static final int EXTRA_HIDE_TICKS = 2400;

    private static final int MAX_TRIP_TICKS = 1200;

    private static final int MAX_FAILURES = 3;

    private final int priority;

    private final double speed;

    private final HiveTravel travel = new HiveTravel();

    private @Nullable BlockPos post;

    private boolean settled;

    private boolean roosting;

    private long deadline;

    private int failures;

    public PatrolHiveAction(int priority, double speed) {
        this.priority = priority;
        this.speed = speed;
    }

    public static boolean canPatrol(AbstractAlienEntity mob, Blackboard blackboard) {
        var hive = blackboard.get(AiKeys.HIVE_MEMORY);

        return hive != null && hive.isDomeComplete() && mob.getSurfaceNavigator() != null
            && hive.getDomeCenter().filter(center -> center.distSqr(mob.blockPosition()) <= HIVE_RANGE_SQR).isPresent();
    }

    @Override
    public void start(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        mob.setAggressive(false);
        travel.reset();
        failures = 0;
    }

    @Override
    public ActionOutcome<G> tick(E mob, Blackboard blackboard, CooldownTracker cooldowns) {
        var hive = blackboard.get(AiKeys.HIVE_MEMORY);

        if (mob.getHealth() <= 0 || hive == null || !mob.getPassengers().isEmpty()) {
            return ActionOutcome.failed();
        }

        if (travel.isInVent()) {
            travel.crawl(mob);
            return ActionOutcome.running();
        }

        var target = blackboard.get(CommonBlackboardKeys.TARGET);

        var goal = blackboard.get(CommonBlackboardKeys.ACTIVE_GOAL_TYPE);

        if (target != null && target.isAlive() && mob.isHiding()) {
            HiveAlarm.wakeNest(mob, target);
        }

        if (target != null && target.isAlive() || goal != null && goal != AiGoalType.WANDER) {
            return ActionOutcome.success();
        }

        var now = mob.level().getGameTime();

        if (post != null && now >= deadline) {
            post = null;
            return ActionOutcome.success();
        }

        if (post == null) {
            post = choosePost(mob, hive);
            settled = false;
            roosting = false;
            mob.setHiding(false);
            deadline = now + MAX_TRIP_TICKS;

            if (post == null) {
                return ActionOutcome.failed();
            }

            hive.posts().put(mob.getUUID(), post);
        }

        if (settled) {
            if (!mob.isHiding() && (now + mob.getId()) % CROWD_CHECK_INTERVAL == 0 && isElbowed(mob)) {
                post = null;
            }

            return ActionOutcome.running();
        }

        var radius = roosting ? ROOST_RADIUS : POST_RADIUS;

        switch (travel.moveTo(mob, hive, post, radius, speed, null)) {
            case ARRIVED -> {
                if (!roosting && moveToRoost(mob, hive, now)) {
                    return ActionOutcome.running();
                }

                settle(mob, now);
            }
            case UNREACHABLE, STUCK -> {
                if (roosting) {
                    settle(mob, now);
                } else if (++failures >= MAX_FAILURES) {
                    post = null;
                    failures = 0;
                }
            }
            case MOVING -> {}
        }

        return ActionOutcome.running();
    }

    @Override
    public void stop(E mob, Blackboard blackboard, CooldownTracker cooldowns, ActionStatus reason) {
        travel.leaveVent(mob);
        mob.setHiding(false);

        if (mob.getSurfaceNavigator() != null) {
            mob.getSurfaceNavigator().stop();
        }

        var hive = blackboard.get(AiKeys.HIVE_MEMORY);

        if (hive != null) {
            hive.posts().remove(mob.getUUID());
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

    private boolean moveToRoost(E mob, HiveMemory hive, long now) {
        if (!CommonMod.getConfig().aliensHideInHive) {
            return false;
        }

        hive.posts().remove(mob.getUUID());
        var roost = HiveRoost.find(mob, hive.posts().values());

        if (roost != null) {
            post = roost;
            roosting = true;
            deadline = now + MAX_TRIP_TICKS;
        }

        hive.posts().put(mob.getUUID(), post);
        return roost != null;
    }

    private void settle(E mob, long now) {
        settled = true;

        if (roosting && mob.getSurfaceNavigator().grabSurface() && mob.isOffFloor()) {
            mob.setHiding(true);
            deadline = now + MIN_HIDE_TICKS + mob.getRandom().nextInt(EXTRA_HIDE_TICKS);
            return;
        }

        deadline = now + MIN_REST_TICKS + mob.getRandom().nextInt(EXTRA_REST_TICKS);
    }

    private static @Nullable BlockPos choosePost(AbstractAlienEntity mob, HiveMemory hive) {
        var sections = hive.getSections().stream().filter(HiveSection::isFinished).toList();
        var center = hive.getDomeCenter().orElse(null);

        if (sections.isEmpty() || center == null) {
            return null;
        }

        var others = findHivemates(mob, new AABB(center).inflate(HIVE_REACH));
        var random = mob.getRandom();
        BlockPos best = null;
        var bestScore = Double.MAX_VALUE;

        for (var sample = 0; sample < SAMPLES; sample++) {
            var section = sections.get(random.nextInt(sections.size()));
            var candidate = section.path().get(random.nextInt(section.path().size()));

            if (section.kind().isHollow()) {
                var angle = random.nextDouble() * Math.PI * 2.0D;
                var reach = random.nextDouble() * (section.kind().radius() - 1);
                candidate = candidate.offset(
                    (int) Math.round(Math.cos(angle) * reach),
                    random.nextInt(section.kind().height() - 1),
                    (int) Math.round(Math.sin(angle) * reach)
                );
            }

            var score = countCrowd(hive, others, candidate) * 10.0D + random.nextDouble() * 6.0D;

            if (candidate.distSqr(mob.blockPosition()) < MIN_TRIP_SQR) {
                score += 5.0D;
            }

            if (score < bestScore) {
                bestScore = score;
                best = candidate;
            }
        }

        return best;
    }

    private static int countCrowd(HiveMemory hive, List<AbstractAlienEntity> others, BlockPos candidate) {
        var crowd = 0;

        for (var other : others) {
            var claimed = hive.posts().get(other.getUUID());
            var where = claimed == null ? other.blockPosition() : claimed;

            if (where.distSqr(candidate) <= CROWD_RANGE_SQR) {
                crowd++;
            }
        }

        return crowd;
    }

    private static boolean isElbowed(AbstractAlienEntity mob) {
        return findHivemates(mob, mob.getBoundingBox().inflate(ELBOW_RANGE)).size() > MAX_NEIGHBOURS;
    }

    private static List<AbstractAlienEntity> findHivemates(AbstractAlienEntity mob, AABB area) {
        return mob.level()
            .getEntitiesOfClass(
                AbstractAlienEntity.class,
                area,
                other -> other != mob && other.isAlive()
                    && (other instanceof XenomorphEntity || other instanceof RunnerEntity)
            );
    }
}
