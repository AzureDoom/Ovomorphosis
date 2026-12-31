package mod.azure.ovomorphosis.entities.facehugger;

import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.api.goal.GoalUrgency;
import com.azure.azurecortex.goap.*;
import com.azure.azurecortex.goap.GoalFailureCooldowns;
import com.azure.azurecortex.goap.PlanFailureReason;
import com.azure.azurecortex.goap.PlanFeedback;
import com.azure.azurecortex.runtime.CooldownTracker;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import java.util.Random;

import mod.azure.ovomorphosis.ai.goap.AiGoalType;
import mod.azure.ovomorphosis.ai.util.TargetingUtils;
import mod.azure.ovomorphosis.util.BlockCompat;
import mod.azure.ovomorphosis.util.VecCompat;

public final class FacehuggerGoalPlanner implements GoalPlanner<FacehuggerEntity, AiGoalType> {

    private static final int MIN_COMMIT_TICKS = 40;

    private static final int MAX_COMMIT_TICKS = 200;

    private static final double INFECT_RANGE_SQ = 10.0 * 10.0;

    private static final float RETREAT_HEALTH_FRACTION = 0.35f;

    private static final float BOOST_INVESTIGATE = 45f;

    private static final float BOOST_RETREAT = 55f;

    private static final float PENALTY_FAILED_GOAL = 40f;

    private static final float HYSTERESIS_BONUS = 15f;

    @Override
    public PlannedGoal<FacehuggerEntity, AiGoalType> chooseGoal(
        FacehuggerEntity mob,
        Blackboard blackboard,
        CooldownTracker cooldowns
    ) {
        int tick = (int) mob.world.getTotalWorldTime();

        if (mob.isAttachedToHost()) {
            return PlannedGoal.of(
                AiGoalType.INFECT_HOST,
                100f,
                tick,
                MIN_COMMIT_TICKS,
                MAX_COMMIT_TICKS,
                null,
                null,
                GoalUrgency.EMERGENCY,
                false,
                "Already attached to host"
            );
        }

        GoalFailureCooldowns<Object> gfc = GoalFailureCooldowns.getOrCreate(blackboard);
        gfc.evictExpired(tick);

        PlanFeedback<AiGoalType> feedback = readFeedback(blackboard, tick);

        EntityLivingBase target = blackboard.get(CommonBlackboardKeys.TARGET);
        if (target != null && (!target.isEntityAlive() || !TargetingUtils.faceHuggerTest(mob, target))) {
            target = null;
            blackboard.set(CommonBlackboardKeys.TARGET, null);
            mob.setAttackTarget(null);
        }

        float healthFraction = mob.getHealth() / mob.getMaxHealth();
        boolean lowHealth = healthFraction <= RETREAT_HEALTH_FRACTION;

        if (!lowHealth) {
            Integer staleFailCount = blackboard.get(CommonBlackboardKeys.FAILED_GOAL_COUNT);
            if (staleFailCount != null && staleFailCount != 0) {
                blackboard.set(CommonBlackboardKeys.FAILED_GOAL_COUNT, 0);
            }
        }

        float infectScore = 0f;
        float stalkScore = 0f;
        float retreatScore = 0f;
        float investigateScore = 0f;
        float wanderScore = 1f;

        EntityLivingBase infectTarget = null;
        EntityLivingBase stalkTarget = null;
        BlockPos stalkDest = null;
        BlockPos retreatDest = null;
        BlockPos investigateDest = null;

        if (target != null) {
            double distSq = mob.getDistanceSq(target);
            boolean hasLos = mob.canEntityBeSeen(target);

            if (hasLos && distSq <= INFECT_RANGE_SQ) {
                infectScore = 80f + (float) (INFECT_RANGE_SQ - distSq) / (float) INFECT_RANGE_SQ * 15f;
                infectTarget = target;
            } else {
                stalkScore = 60f;
                stalkTarget = target;
                stalkDest = new BlockPos(target);
            }
        }

        if (lowHealth) {
            retreatScore = target != null ? 90f : 50f;
            retreatDest = findHidePosition(mob);
        }

        BlockPos lastSeenPos = blackboard.get(CommonBlackboardKeys.LAST_SEEN_POS);
        if (lastSeenPos != null && target == null) {
            investigateScore = 30f;
            investigateDest = lastSeenPos;
        }

        if (feedback != null && feedback.isFresh(tick)) {
            PlanFailureReason reason = feedback.reason();
            AiGoalType failedGoal = feedback.failedGoalType();

            switch (reason) {
                case FAILED_TARGET_LOST:
                    investigateScore += BOOST_INVESTIGATE;
                    if (feedback.failurePos() != null)
                        investigateDest = feedback.failurePos();
                    break;
                case FAILED_NO_PATH:
                case FAILED_STUCK:
                case FAILED_BLOCKED:
                    if (failedGoal == AiGoalType.INFECT_HOST) {
                        infectScore -= PENALTY_FAILED_GOAL;
                        gfc.recordFailure(AiGoalType.INFECT_HOST, tick, 160);
                    }
                    if (failedGoal == AiGoalType.STALK_HOST) {
                        stalkScore -= PENALTY_FAILED_GOAL;
                        gfc.recordFailure(AiGoalType.STALK_HOST, tick, 100);
                    }
                    if (failedGoal == AiGoalType.RETREAT_AND_HIDE) {
                        retreatScore -= PENALTY_FAILED_GOAL;
                        Integer failCount = blackboard.get(CommonBlackboardKeys.FAILED_GOAL_COUNT);
                        int count = failCount != null ? Math.max(1, failCount) : 1;
                        int suppressDuration = Math.min(80 * count, 600);
                        gfc.recordFailure(AiGoalType.RETREAT_AND_HIDE, tick, suppressDuration);
                    }
                    investigateScore += BOOST_INVESTIGATE * 0.5f;
                    break;
                case FAILED_DANGER:
                    retreatScore += BOOST_RETREAT;
                    retreatDest = retreatDest != null ? retreatDest : findHidePosition(mob);
                    infectScore -= PENALTY_FAILED_GOAL;
                    stalkScore -= PENALTY_FAILED_GOAL;
                    gfc.recordFailure(AiGoalType.INFECT_HOST, tick, 200);
                    gfc.recordFailure(AiGoalType.STALK_HOST, tick, 200);
                    break;
                case FAILED_COOLDOWN:
                    if (failedGoal == AiGoalType.INFECT_HOST) {
                        infectScore -= PENALTY_FAILED_GOAL;
                        gfc.recordFailure(AiGoalType.INFECT_HOST, tick, 40);
                    }
                    if (failedGoal == AiGoalType.STALK_HOST) {
                        stalkScore -= PENALTY_FAILED_GOAL;
                        gfc.recordFailure(AiGoalType.STALK_HOST, tick, 40);
                    }
                    break;
                default:
                    break;
            }
        }

        infectScore -= gfc.getPenalty(AiGoalType.INFECT_HOST, tick);
        stalkScore -= gfc.getPenalty(AiGoalType.STALK_HOST, tick);
        retreatScore -= gfc.getPenalty(AiGoalType.RETREAT_AND_HIDE, tick);
        investigateScore -= gfc.getPenalty(AiGoalType.INVESTIGATE, tick);

        infectScore = Math.max(0f, infectScore);
        stalkScore = Math.max(0f, stalkScore);
        retreatScore = Math.max(0f, retreatScore);
        investigateScore = Math.max(0f, investigateScore);

        Object activeGoalType = blackboard.get(CommonBlackboardKeys.ACTIVE_GOAL_TYPE);
        if (activeGoalType != null) {
            if (activeGoalType.equals(AiGoalType.INFECT_HOST)) {
                infectScore += HYSTERESIS_BONUS;
            } else if (activeGoalType.equals(AiGoalType.STALK_HOST)) {
                stalkScore += HYSTERESIS_BONUS;
            } else if (activeGoalType.equals(AiGoalType.RETREAT_AND_HIDE)) {
                retreatScore += HYSTERESIS_BONUS;
            } else if (activeGoalType.equals(AiGoalType.INVESTIGATE)) {
                investigateScore += HYSTERESIS_BONUS;
            } else if (activeGoalType.equals(AiGoalType.WANDER)) {
                wanderScore += HYSTERESIS_BONUS;
            }
        }

        AiGoalType chosen;
        float chosenScore;
        EntityLivingBase chosenTarget;
        BlockPos chosenDest;
        GoalUrgency chosenUrgency;
        boolean interruptible;
        String reason;

        if (
            retreatScore >= infectScore && retreatScore >= stalkScore
                && retreatScore >= investigateScore && retreatScore >= wanderScore
        ) {
            chosen = AiGoalType.RETREAT_AND_HIDE;
            chosenScore = retreatScore;
            chosenTarget = null;
            chosenDest = retreatDest;
            chosenUrgency = target != null ? GoalUrgency.EMERGENCY : GoalUrgency.HIGH;
            interruptible = false;
            reason = buildReason("Low health, retreating", feedback);
        } else if (infectScore >= stalkScore && infectScore >= investigateScore && infectScore >= wanderScore) {
            chosen = AiGoalType.INFECT_HOST;
            chosenScore = infectScore;
            chosenTarget = infectTarget;
            chosenDest = infectTarget != null ? new BlockPos(infectTarget) : null;
            chosenUrgency = GoalUrgency.HIGH;
            interruptible = false;
            reason = "Target in range, attempting infection";
        } else if (stalkScore >= investigateScore && stalkScore >= wanderScore) {
            chosen = AiGoalType.STALK_HOST;
            chosenScore = stalkScore;
            chosenTarget = stalkTarget;
            chosenDest = stalkDest;
            chosenUrgency = GoalUrgency.NORMAL;
            interruptible = true;
            reason = "Stalking visible target";
        } else if (investigateScore >= wanderScore) {
            chosen = AiGoalType.INVESTIGATE;
            chosenScore = investigateScore;
            chosenTarget = null;
            chosenDest = investigateDest;
            chosenUrgency = GoalUrgency.NORMAL;
            interruptible = true;
            reason = buildReason("Investigating last known position", feedback);
        } else {
            chosen = AiGoalType.WANDER;
            chosenScore = wanderScore;
            chosenTarget = null;
            chosenDest = null;
            chosenUrgency = GoalUrgency.LOW;
            interruptible = true;
            reason = "Nothing of interest";
        }

        return PlannedGoal.of(
            chosen,
            chosenScore,
            tick,
            MIN_COMMIT_TICKS,
            MAX_COMMIT_TICKS,
            chosenTarget,
            chosenDest,
            chosenUrgency,
            interruptible,
            reason
        );
    }

    @SuppressWarnings("unchecked")
    private static PlanFeedback<AiGoalType> readFeedback(Blackboard blackboard, int tick) {
        PlanFeedback<AiGoalType> full = (PlanFeedback<AiGoalType>) blackboard.get(
            CommonBlackboardKeys.LAST_PLAN_FEEDBACK
        );
        if (full != null)
            return full;

        PlanFailureReason raw = (PlanFailureReason) blackboard.get(CommonBlackboardKeys.LAST_FAILURE_REASON);
        if (raw != null && raw != PlanFailureReason.NONE) {
            AiGoalType activeGoal = (AiGoalType) blackboard.get(CommonBlackboardKeys.ACTIVE_GOAL_TYPE);
            return PlanFeedback.of(
                raw,
                tick,
                null,
                activeGoal != null ? activeGoal : AiGoalType.NONE
            );
        }
        return null;
    }

    private static String buildReason(String base, PlanFeedback<AiGoalType> feedback) {
        if (feedback == null || feedback.isNone())
            return base;
        return base + " [after " + feedback.reason().name() + "]";
    }

    static BlockPos findHidePosition(FacehuggerEntity mob) {
        BlockPos origin = new BlockPos(mob);
        World level = mob.world;
        Random rng = mob.getRNG();

        BlockPos best = null;
        int bestLight = Integer.MAX_VALUE;

        for (int i = 0; i < 12; i++) {
            int dx = VecCompat.nextInt(rng, -10, 10);
            int dy = VecCompat.nextInt(rng, -3, 3);
            int dz = VecCompat.nextInt(rng, -10, 10);
            BlockPos candidate = origin.add(dx, dy, dz);

            if (!BlockCompat.isAir(level.getBlockState(candidate)))
                continue;
            if (!level.getBlockState(candidate.down()).isOpaqueCube())
                continue;

            int light = level.getBlockState(candidate).getLightValue();
            if (light < bestLight) {
                bestLight = light;
                best = candidate;
            }
        }

        return best != null
            ? best
            : origin.add(VecCompat.nextInt(rng, -6, 6), 0, VecCompat.nextInt(rng, -6, 6));
    }
}
