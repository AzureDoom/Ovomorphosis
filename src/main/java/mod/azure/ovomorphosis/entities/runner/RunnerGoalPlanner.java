package mod.azure.ovomorphosis.entities.runner;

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
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.EnumSkyBlock;

import java.util.Optional;

import mod.azure.ovomorphosis.ai.actions.FleeFireAction;
import mod.azure.ovomorphosis.ai.actions.RecoverAction;
import mod.azure.ovomorphosis.ai.core.AiKeys;
import mod.azure.ovomorphosis.ai.goap.AiGoalType;
import mod.azure.ovomorphosis.ai.roles.XenoRole;
import mod.azure.ovomorphosis.ai.util.HiveMemory;
import mod.azure.ovomorphosis.ai.util.TargetClassifier;
import mod.azure.ovomorphosis.util.LightLevels;

public final class RunnerGoalPlanner implements GoalPlanner<RunnerEntity, AiGoalType> {

    private static final float RETREAT_HEALTH_FRACTION = 0.30f;

    private static final float BOOST_BREAK = 55f;

    private static final float BOOST_INVEST = 40f;

    private static final float BOOST_LIGHTS = 50f;

    private static final float BOOST_RETREAT = 60f;

    private static final float PENALTY_FAILED = 40f;

    private static final float HYSTERESIS_BONUS = 20f;

    private static final float EMERGENCY_SCORE_THRESHOLD = 85f;

    private static final float RAID_SCORE = 110f;

    private static final float MIGRATE_SCORE = 150f;

    private static final int RETALIATION_WINDOW_TICKS = 60;

    private static final float RETALIATION_HUNT_BONUS = 30f;

    private static final float RETALIATION_INVESTIGATE_BONUS = 40f;

    private static final float RETALIATION_DARKNESS_PENALTY = 20f;

    @Override
    public PlannedGoal<RunnerEntity, AiGoalType> chooseGoal(
        RunnerEntity mob,
        Blackboard blackboard,
        CooldownTracker cooldowns
    ) {
        int tick = (int) mob.world.getTotalWorldTime();

        GoalFailureCooldowns<Object> gfc = GoalFailureCooldowns.getOrCreate(blackboard);
        gfc.evictExpired(tick);

        PlanFeedback<AiGoalType> feedback = readFeedback(blackboard, tick);

        EntityLivingBase target = blackboard.get(CommonBlackboardKeys.TARGET);
        boolean hasTarget = target != null && target.isEntityAlive();

        float healthFraction = mob.getHealth() / mob.getMaxHealth();
        boolean lowHealth = healthFraction <= RETREAT_HEALTH_FRACTION;
        boolean canRest = RecoverAction.canRest(mob, cooldowns);
        boolean recovering = canRest
            && blackboard.get(CommonBlackboardKeys.ACTIVE_GOAL_TYPE) == AiGoalType.RETREAT_TO_RESIN;

        HiveMemory memory = blackboard.get(AiKeys.HIVE_MEMORY);
        boolean nearWeb = memory != null
            && memory.findNearestOwnedWebCross(mob.world, new BlockPos(mob), 20.0D).isPresent();
        boolean hasWebInRange = memory != null
            && memory.findNearestOwnedWebCross(mob.world, new BlockPos(mob), 128.0D).isPresent();

        int ambientLight = LightLevels.at(mob.world, new BlockPos(mob));
        boolean tooBright = ambientLight > 4;

        boolean nearbyLightBlock = mob.world.getLightFor(EnumSkyBlock.BLOCK, new BlockPos(mob)) > 4;

        TargetClassifier.classify(mob, blackboard);
        boolean targetIsRanged = Boolean.TRUE.equals(blackboard.get(CommonBlackboardKeys.TARGET_IS_RANGED));
        boolean targetIsNearHive = Boolean.TRUE.equals(blackboard.get(AiKeys.TARGET_IS_NEAR_HIVE));

        float huntScore = 0f;
        float ambushScore = 0f;
        float breakScore = 0f;
        float lightsScore = tooBright && nearbyLightBlock ? 35f : 0f;
        float defendScore = 0f;
        float retreatScore = 0f;
        float investigateScore = 0f;
        float seekDarknessScore = 0f;
        float ambushFromDarknessScore = 0f;
        float wanderScore = 5f;

        if (hasTarget) {
            double distSq = mob.getDistanceSq(target);
            boolean targetFacingMob = isTargetFacingMob(target, mob);

            huntScore = 70f + (targetFacingMob ? 20f : 0f);

            if (targetIsRanged) {
                huntScore -= 20f;
                ambushScore += 25f;
            }
            if (targetIsNearHive || nearWeb) {
                defendScore = 85f;
            }
            if (!targetFacingMob && distSq > 8.0 * 8.0) {
                ambushScore += 25f;
                huntScore -= 15f;
            }
            if (distSq <= 12.0 * 12.0) {
                breakScore = 20f;
            }
        }

        if (tooBright && !hasTarget) {
            seekDarknessScore = 30f + ambientLight * 2f;
        }
        if (lowHealth && !hasWebInRange && ambientLight > 2) {
            seekDarknessScore += 25f;
        }
        if (hasTarget && tooBright) {
            ambushFromDarknessScore = 45f + ambientLight * 2f;
            huntScore -= 20f;
        }
        if (tooBright && nearbyLightBlock) {
            lightsScore = 20f + ambientLight * 3f;
        }

        if (recovering) {
            retreatScore = 95f;
            huntScore = Math.max(0f, huntScore - 40f);
        } else if (lowHealth) {
            retreatScore = 80f;
        }

        BlockPos lastSeenPos = blackboard.get(CommonBlackboardKeys.LAST_SEEN_POS);
        if (lastSeenPos != null && !hasTarget) {
            investigateScore = 35f;
        }

        if (feedback != null && feedback.isFresh(tick)) {
            PlanFailureReason reason = feedback.reason();
            AiGoalType failedGoal = feedback.failedGoalType();

            switch (reason) {
                case FAILED_NO_PATH:
                case FAILED_STUCK:
                case FAILED_BLOCKED:
                    breakScore += BOOST_BREAK;
                    investigateScore += BOOST_INVEST * 0.5f;
                    if (failedGoal == AiGoalType.HUNT_TARGET) {
                        huntScore -= PENALTY_FAILED;
                        gfc.recordFailure(AiGoalType.HUNT_TARGET, tick, 160);
                    }
                    if (failedGoal == AiGoalType.AMBUSH_TARGET) {
                        ambushScore -= PENALTY_FAILED;
                        gfc.recordFailure(AiGoalType.AMBUSH_TARGET, tick, 120);
                    }
                    break;
                case FAILED_TARGET_LOST:
                    investigateScore += BOOST_INVEST;
                    huntScore -= PENALTY_FAILED * 0.5f;
                    gfc.recordFailure(AiGoalType.HUNT_TARGET, tick, 80);
                    break;
                case FAILED_UNSUITABLE_CONDITIONS:
                    lightsScore += BOOST_LIGHTS;
                    huntScore -= PENALTY_FAILED * 0.5f;
                    gfc.recordFailure(AiGoalType.HUNT_TARGET, tick, 60);
                    break;
                case FAILED_DANGER:
                    retreatScore += BOOST_RETREAT;
                    huntScore -= PENALTY_FAILED;
                    ambushScore -= PENALTY_FAILED;
                    gfc.recordFailure(AiGoalType.HUNT_TARGET, tick, 200);
                    gfc.recordFailure(AiGoalType.AMBUSH_TARGET, tick, 200);
                    break;
                case FAILED_COOLDOWN:
                    if (failedGoal == AiGoalType.HUNT_TARGET) {
                        huntScore -= PENALTY_FAILED * 0.5f;
                        gfc.recordFailure(AiGoalType.HUNT_TARGET, tick, 40);
                    }
                    break;
                case FAILED_PRECONDITION:
                    if (failedGoal == AiGoalType.KILL_LIGHTS) {
                        lightsScore -= PENALTY_FAILED;
                        gfc.recordFailure(AiGoalType.KILL_LIGHTS, tick, 200);
                    }
                    if (failedGoal == AiGoalType.BREAK_OBSTACLE) {
                        breakScore -= PENALTY_FAILED;
                        gfc.recordFailure(AiGoalType.BREAK_OBSTACLE, tick, 200);
                    }
                    break;
                case FAILED_OBSTACLE_UNBREAKABLE:
                    investigateScore += BOOST_INVEST;
                    ambushScore += 20f;
                    seekDarknessScore += 25f;
                    breakScore -= PENALTY_FAILED;
                    gfc.recordFailure(AiGoalType.BREAK_OBSTACLE, tick, 200);
                    if (failedGoal == AiGoalType.HUNT_TARGET) {
                        huntScore -= PENALTY_FAILED;
                        gfc.recordFailure(AiGoalType.HUNT_TARGET, tick, 120);
                    }
                    break;
                default:
                    break;
            }
        }

        huntScore -= gfc.getPenalty(AiGoalType.HUNT_TARGET, tick);
        ambushScore -= gfc.getPenalty(AiGoalType.AMBUSH_TARGET, tick);
        breakScore -= gfc.getPenalty(AiGoalType.BREAK_OBSTACLE, tick);
        lightsScore -= gfc.getPenalty(AiGoalType.KILL_LIGHTS, tick);
        retreatScore -= gfc.getPenalty(AiGoalType.RETREAT_TO_RESIN, tick);
        investigateScore -= gfc.getPenalty(AiGoalType.INVESTIGATE, tick);
        seekDarknessScore -= gfc.getPenalty(AiGoalType.SEEK_DARKNESS, tick);
        ambushFromDarknessScore -= gfc.getPenalty(AiGoalType.AMBUSH_FROM_DARKNESS, tick);

        FleeFireAction.tickFireAttackerMemory(blackboard, tick);

        EntityLivingBase fireAttacker = blackboard.get(CommonBlackboardKeys.LAST_FIRE_ATTACKER);
        boolean fireUserIsTarget = Boolean.TRUE.equals(blackboard.get(CommonBlackboardKeys.TARGET_IS_FIRE_USER));
        boolean fireDangerActive = FleeFireAction.isFireDangerActive(blackboard, tick);

        if (fireAttacker != null && target != null) {
            boolean isSame = fireAttacker == target;
            blackboard.set(CommonBlackboardKeys.TARGET_IS_FIRE_USER, isSame);
            fireUserIsTarget = isSame;
        }

        if (fireDangerActive && hasTarget) {
            if (fireUserIsTarget) {
                huntScore -= 25f;
                ambushScore += 35f;
                lightsScore += 15f;
                if (nearWeb) {
                    defendScore = Math.max(0f, defendScore - 20f);
                    retreatScore += 20f;
                }
            } else {
                retreatScore += 15f;
                ambushScore += 10f;
            }
        }

        EntityLivingBase attacker = mob.getRevengeTarget();
        boolean recentlyHurt = attacker != null
            && attacker.isEntityAlive()
            && mob.ticksExisted - mob.getRevengeTimer() < RETALIATION_WINDOW_TICKS;

        if (recentlyHurt && hasTarget && attacker == target) {
            huntScore += RETALIATION_HUNT_BONUS;
            ambushFromDarknessScore -= RETALIATION_DARKNESS_PENALTY;
            seekDarknessScore -= RETALIATION_DARKNESS_PENALTY;
        } else if (recentlyHurt && !hasTarget && lastSeenPos != null) {
            investigateScore += RETALIATION_INVESTIGATE_BONUS;
            seekDarknessScore -= RETALIATION_DARKNESS_PENALTY;
        }

        huntScore = Math.max(0f, huntScore);
        ambushScore = Math.max(0f, ambushScore);
        breakScore = Math.max(0f, breakScore);
        lightsScore = Math.max(0f, lightsScore);
        defendScore = Math.max(0f, defendScore);
        retreatScore = canRest ? Math.max(0f, retreatScore) : 0f;
        investigateScore = Math.max(0f, investigateScore);
        seekDarknessScore = Math.max(0f, seekDarknessScore);
        ambushFromDarknessScore = Math.max(0f, ambushFromDarknessScore);

        Object activeGoalType = blackboard.get(CommonBlackboardKeys.ACTIVE_GOAL_TYPE);
        if (activeGoalType != null) {
            if (activeGoalType.equals(AiGoalType.HUNT_TARGET)) {
                huntScore += HYSTERESIS_BONUS;
            } else if (activeGoalType.equals(AiGoalType.AMBUSH_TARGET)) {
                ambushScore += HYSTERESIS_BONUS;
            } else if (activeGoalType.equals(AiGoalType.BREAK_OBSTACLE)) {
                breakScore += HYSTERESIS_BONUS;
            } else if (activeGoalType.equals(AiGoalType.KILL_LIGHTS)) {
                lightsScore += HYSTERESIS_BONUS;
            } else if (activeGoalType.equals(AiGoalType.DEFEND_HIVE)) {
                defendScore += HYSTERESIS_BONUS;
            } else if (activeGoalType.equals(AiGoalType.RETREAT_TO_RESIN)) {
                retreatScore += HYSTERESIS_BONUS;
            } else if (activeGoalType.equals(AiGoalType.INVESTIGATE)) {
                investigateScore += HYSTERESIS_BONUS;
            } else if (activeGoalType.equals(AiGoalType.WANDER)) {
                wanderScore += HYSTERESIS_BONUS;
            } else if (activeGoalType.equals(AiGoalType.SEEK_DARKNESS)) {
                seekDarknessScore += HYSTERESIS_BONUS;
            } else if (activeGoalType.equals(AiGoalType.AMBUSH_FROM_DARKNESS)) {
                ambushFromDarknessScore += HYSTERESIS_BONUS;
            }
        }

        final class Candidate {

            private final AiGoalType type;

            private final float score;

            private Candidate(AiGoalType type, float score) {
                this.type = type;
                this.score = score;
            }

            public AiGoalType type() {
                return type;
            }

            public float score() {
                return score;
            }
        }

        float raidScore = hasTarget || lowHealth || mob.getRaid() == null ? 0f : RAID_SCORE;
        float migrateScore = hasTarget || lowHealth || !mob.isMigrating() ? 0f : MIGRATE_SCORE;

        Candidate best = new Candidate(AiGoalType.WANDER, wanderScore);
        for (
            Candidate c : new Candidate[] {
                new Candidate(AiGoalType.HUNT_TARGET, huntScore),
                new Candidate(AiGoalType.AMBUSH_TARGET, ambushScore),
                new Candidate(AiGoalType.BREAK_OBSTACLE, breakScore),
                new Candidate(AiGoalType.KILL_LIGHTS, lightsScore),
                new Candidate(AiGoalType.DEFEND_HIVE, defendScore),
                new Candidate(AiGoalType.RETREAT_TO_RESIN, retreatScore),
                new Candidate(AiGoalType.INVESTIGATE, investigateScore),
                new Candidate(AiGoalType.SEEK_DARKNESS, seekDarknessScore),
                new Candidate(AiGoalType.AMBUSH_FROM_DARKNESS, ambushFromDarknessScore),
                new Candidate(AiGoalType.RAID, raidScore),
                new Candidate(AiGoalType.MIGRATE, migrateScore),
            }
        ) {
            if (c.score() > best.score())
                best = c;
        }

        AiGoalType chosen = best.type();
        float chosenScore = best.score();

        GoalUrgency urgency;
        boolean interruptible;
        String reason;
        EntityLivingBase chosenTarget = hasTarget ? target : null;
        BlockPos chosenDest = null;

        switch (chosen) {
            case HUNT_TARGET:
                urgency = chosenScore >= EMERGENCY_SCORE_THRESHOLD ? GoalUrgency.EMERGENCY : GoalUrgency.HIGH;
                interruptible = false;
                reason = buildReason("Hunting target", feedback);
                break;
            case AMBUSH_TARGET:
                urgency = GoalUrgency.NORMAL;
                interruptible = true;
                reason = "Ambushing — target unaware";
                break;
            case BREAK_OBSTACLE:
                urgency = GoalUrgency.HIGH;
                interruptible = true;
                reason = buildReason("Breaking obstacle to reach target", feedback);
                break;
            case KILL_LIGHTS:
                urgency = GoalUrgency.NORMAL;
                interruptible = true;
                reason = "Destroying light sources";
                chosenTarget = null;
                break;
            case RAID:
                urgency = GoalUrgency.HIGH;
                interruptible = true;
                reason = "Raiding a player with the pack";
                chosenTarget = null;
                break;
            case MIGRATE:
                urgency = GoalUrgency.HIGH;
                interruptible = true;
                reason = "Following the hive to a new nest";
                chosenTarget = null;
                break;
            case DEFEND_HIVE:
                urgency = GoalUrgency.EMERGENCY;
                interruptible = false;
                reason = "Target in hive — defending";
                break;
            case RETREAT_TO_RESIN:
                urgency = lowHealth ? GoalUrgency.EMERGENCY : GoalUrgency.HIGH;
                interruptible = false;
                reason = "Low health, retreating to resin";
                chosenTarget = null;
                if (memory != null) {
                    Optional<BlockPos> nearest = memory.findNearestOwnedWebCross(mob.world, new BlockPos(mob), 128.0D);
                    chosenDest = nearest.orElse(null);
                }
                break;
            case INVESTIGATE:
                urgency = GoalUrgency.NORMAL;
                interruptible = true;
                chosenDest = lastSeenPos != null
                    ? lastSeenPos
                    : (feedback != null ? feedback.failurePos() : null);
                reason = buildReason("Investigating last known position", feedback);
                chosenTarget = null;
                break;
            case SEEK_DARKNESS:
                urgency = GoalUrgency.NORMAL;
                interruptible = true;
                reason = "Exposed or hurt — seeking darkness";
                chosenTarget = null;
                break;
            case AMBUSH_FROM_DARKNESS:
                urgency = GoalUrgency.NORMAL;
                interruptible = true;
                reason = "Repositioning to dark ambush position before engaging";
                break;
            default:
                urgency = GoalUrgency.LOW;
                interruptible = true;
                reason = "Idle wandering";
                chosenTarget = null;
                break;
        }

        XenoRole role = deriveRole(chosen, hasTarget);
        blackboard.set(AiKeys.XENO_ROLE, role);

        return PlannedGoal.of(
            chosen,
            chosenScore,
            tick,
            40,
            200,
            chosenTarget,
            chosenDest,
            urgency,
            interruptible,
            reason
        );
    }

    private static XenoRole deriveRole(AiGoalType chosen, boolean hasTarget) {
        switch (chosen) {
            case HUNT_TARGET:
            case RAID:
                return XenoRole.HUNTER;
            case AMBUSH_TARGET:
            case SEEK_DARKNESS:
            case AMBUSH_FROM_DARKNESS:
                return XenoRole.STALKER;
            case DEFEND_HIVE:
                return XenoRole.DEFENDER;
            case RETREAT_TO_RESIN:
                return XenoRole.RETREATER;
            case BREAK_OBSTACLE:
            case INVESTIGATE:
                return hasTarget ? XenoRole.HUNTER : XenoRole.STALKER;
            default:
                return XenoRole.IDLE;
        }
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
            return PlanFeedback.of(raw, tick, null, activeGoal != null ? activeGoal : AiGoalType.NONE);
        }
        return null;
    }

    private static boolean isTargetFacingMob(EntityLivingBase target, RunnerEntity mob) {
        Vec3d toMob = mob.getPositionVector().subtract(target.getPositionVector()).normalize();
        return target.getLookVec().dotProduct(toMob) > 0.5D;
    }

    private static String buildReason(String base, PlanFeedback<AiGoalType> feedback) {
        if (feedback == null || feedback.isNone())
            return base;
        return base + " [after " + feedback.reason().name() + "]";
    }
}
