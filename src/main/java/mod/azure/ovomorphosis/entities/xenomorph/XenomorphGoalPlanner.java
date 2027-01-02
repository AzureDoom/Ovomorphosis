package mod.azure.ovomorphosis.entities.xenomorph;

import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.api.goal.GoalUrgency;
import com.azure.azurecortex.goap.*;
import com.azure.azurecortex.goap.GoalFailureCooldowns;
import com.azure.azurecortex.goap.PlanFailureReason;
import com.azure.azurecortex.goap.PlanFeedback;
import com.azure.azurecortex.runtime.CooldownTracker;
import com.azure.azurecortex.util.McCompat;
import mod.azure.azurelib.util.math.Mth;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;

import java.util.Optional;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.ai.actions.FleeFireAction;
import mod.azure.ovomorphosis.ai.actions.RecoverAction;
import mod.azure.ovomorphosis.ai.core.AiKeys;
import mod.azure.ovomorphosis.ai.goap.AiGoalType;
import mod.azure.ovomorphosis.ai.hive.HiveRaid;
import mod.azure.ovomorphosis.ai.hive.HiveStorage;
import mod.azure.ovomorphosis.ai.hive.HiveTravel;
import mod.azure.ovomorphosis.ai.hive.HostFinder;
import mod.azure.ovomorphosis.ai.hive.HostQuota;
import mod.azure.ovomorphosis.ai.roles.XenoRole;
import mod.azure.ovomorphosis.ai.util.HiveMemory;
import mod.azure.ovomorphosis.ai.util.TargetClassifier;
import mod.azure.ovomorphosis.data.OvomorphosisSavedData;
import mod.azure.ovomorphosis.util.GriefingRules;
import mod.azure.ovomorphosis.util.LightLevels;
import mod.azure.ovomorphosis.util.ModTags;

public final class XenomorphGoalPlanner implements GoalPlanner<XenomorphEntity, AiGoalType> {

    private static final float RETREAT_HEALTH_FRACTION = 0.30f;

    private static final float WOUNDED_HEALTH_FRACTION = 0.60f;

    private static final int DARK_HAVEN_MAX_LIGHT = 4;

    private static final int MAX_PREDICTION_STALENESS_TICKS = 60;

    private static final double MIN_PREDICTION_SPEED = 0.02D;

    private static final double MIN_PREDICTION_DISTANCE = 2.0D;

    private static final double MAX_PREDICTION_DISTANCE = 8.0D;

    private static final float LURE_CHANCE = 0.08f;

    private static final double LURE_MIN_PURSUIT_DIST_SQ = 3.0D * 3.0D;

    private static final double LURE_MAX_PURSUIT_DIST_SQ = 20.0D * 20.0D;

    private static final int LURE_COOLDOWN_TICKS = 600;

    private static final double VENT_MIN_TARGET_DIST = 15.0D;

    private static final int VENT_SYNC_RADIUS = 32;

    private static final int VENT_SYNC_COOLDOWN_TICKS = 150;

    private static final int VENT_TRAVERSAL_COOLDOWN_TICKS = 200;

    private static final int VENT_FAILURE_COOLDOWN_TICKS = 600;

    private static final double VENT_REPEAT_RANGE_SQR = 8.0D * 8.0D;

    private static final float RECOVER_SCORE = 80f;

    private static final float RECOVERING_SCORE = 95f;

    private static final double BREACH_AWARENESS_RANGE = 48.0D;

    private static final float NEST_SCORE = 70f;

    private static final float FOUNDING_SCORE = 130f;

    private static final float BREACH_SCORE = 70f;

    private static final float TUNNEL_SCORE = 50f;

    private static final float NEEDED_ROOM_BONUS = 10f;

    private static final float CAPTURE_SEARCH_SCORE = 68f;

    private static final float CAPTURE_COMMITTED_SCORE = 135f;

    private static final float RAID_SCORE = 110f;

    private static final float MIGRATE_SCORE = 150f;

    private static final int RECENT_ATTACK_TICKS = 100;

    private static final int LAST_SEEN_MEMORY_TICKS = 600;

    private static final double LAST_SEEN_REACHED_SQR = 3.0D * 3.0D;

    private static final double DARK_HAVEN_ARRIVAL_RANGE_SQR = 6.0 * 6.0;

    private static final float BOOST_BREAK = 55f;

    private static final float BOOST_INVEST = 40f;

    private static final float BOOST_LIGHTS = 50f;

    private static final float BOOST_RETREAT = 60f;

    private static final float PENALTY_FAILED = 40f;

    private static final float HYSTERESIS_BONUS = 20f;

    private static final float EMERGENCY_SCORE_THRESHOLD = 85f;

    private static final int HIVE_STUCK_BASE_COOLDOWN_TICKS = 100;

    private static final int HIVE_STUCK_MAX_COOLDOWN_TICKS = 1200;

    private static final int HIVE_STUCK_MAX_STREAK = HIVE_STUCK_MAX_COOLDOWN_TICKS / HIVE_STUCK_BASE_COOLDOWN_TICKS;

    private static final int HIVE_STUCK_STREAK_RESET_TICKS = 300;

    @Override
    public PlannedGoal<XenomorphEntity, AiGoalType> chooseGoal(
        XenomorphEntity mob,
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
        boolean criticalHealth = healthFraction <= RETREAT_HEALTH_FRACTION;
        boolean woundedHealth = !criticalHealth && healthFraction <= WOUNDED_HEALTH_FRACTION;
        boolean healthyAggressive = healthFraction > WOUNDED_HEALTH_FRACTION;
        boolean canRest = RecoverAction.canRest(mob, cooldowns);
        boolean recovering = canRest
            && blackboard.get(CommonBlackboardKeys.ACTIVE_GOAL_TYPE) == AiGoalType.RETREAT_TO_RESIN;

        HiveMemory memory = blackboard.get(AiKeys.HIVE_MEMORY);
        if (memory != null) {
            boolean centerRepaired = memory.recomputeNeedsIfDue(mob.world, tick, mob);
            if (centerRepaired && mob.world instanceof WorldServer) {
                WorldServer serverLevel = (WorldServer) mob.world;
                OvomorphosisSavedData.markHiveDirty(serverLevel);
            }
        }
        boolean nearWeb = memory != null
            && memory.findNearestOwnedWebCross(mob.world, new BlockPos(mob), 20.0D).isPresent();
        boolean hasWebInRange = memory != null
            && memory.findNearestOwnedWebCross(mob.world, new BlockPos(mob), 128.0D).isPresent();

        Optional<BlockPos> darkHaven = memory != null
            ? memory.findNearestDarkOwnedWebCross(mob.world, new BlockPos(mob), 128.0D, DARK_HAVEN_MAX_LIGHT)
            : Optional.<BlockPos>empty();
        boolean atDarkHaven = darkHaven.isPresent()
            && new BlockPos(mob).distanceSq(darkHaven.get()) <= DARK_HAVEN_ARRIVAL_RANGE_SQR;

        int ambientLight = LightLevels.at(mob.world, new BlockPos(mob));
        boolean tooBright = ambientLight > 4;

        boolean nearbyLightBlock = mob.world.getLightFor(EnumSkyBlock.BLOCK, new BlockPos(mob)) > 4;

        TargetClassifier.classify(mob, blackboard);
        boolean targetIsRanged = Boolean.TRUE.equals(blackboard.get(CommonBlackboardKeys.TARGET_IS_RANGED));
        boolean targetIsIsolated = Boolean.TRUE.equals(blackboard.get(CommonBlackboardKeys.TARGET_IS_ISOLATED));
        boolean targetIsNearHive = Boolean.TRUE.equals(blackboard.get(AiKeys.TARGET_IS_NEAR_HIVE));
        boolean targetIsValidHost = Boolean.TRUE.equals(blackboard.get(AiKeys.TARGET_IS_VALID_HOST));
        boolean targetTooDangerous = Boolean.TRUE.equals(
            blackboard.get(AiKeys.TARGET_IS_TOO_DANGEROUS_TO_GRAB)
        );

        float huntScore = 0f;
        float ambushScore = 0f;
        float breakScore = 0f;
        float lightsScore = tooBright && nearbyLightBlock ? 35f : 0f;
        float defendScore = 0f;
        float retreatScore = 0f;
        float investigateScore = 0f;
        float seekDarknessScore = 0f;
        float ambushFromDarknessScore = 0f;
        float wanderScore = 25f;
        boolean targetFacingMob = false;

        if (hasTarget) {
            double distSq = mob.getDistanceSq(target);
            targetFacingMob = isTargetFacingMob(target, mob);

            huntScore = 70f + (targetFacingMob ? 20f : 0f);

            if (targetIsRanged) {
                huntScore -= 20f;
                ambushScore += 25f;
            }
            if (targetIsNearHive || nearWeb) {
                defendScore = 85f;
                if (memory != null) {
                    memory.recordThreat(new BlockPos(target), tick);
                }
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
        if (hasTarget && tooBright) {
            ambushFromDarknessScore = 45f + ambientLight * 2f;
            huntScore -= 20f;
        }

        boolean opponentIsThreatening = hasTarget
            && (targetTooDangerous || targetIsRanged || ModTags.DANGER_ENTITIES.contains(target));
        boolean opponentIsWeak = hasTarget && targetIsIsolated && !opponentIsThreatening;

        if (healthyAggressive) {

        } else if (woundedHealth) {
            if (opponentIsThreatening) {
                retreatScore = hasWebInRange ? 55f : 30f;
                seekDarknessScore += ambientLight > 2 ? 20f : 10f;
                huntScore -= 15f;
            } else if (hasTarget && !opponentIsWeak) {
                retreatScore = hasWebInRange ? 20f : 10f;
            }
        } else if (criticalHealth) {
            retreatScore = darkHaven.isPresent() ? 95f : RECOVER_SCORE;
            if (!hasWebInRange) {
                seekDarknessScore += 35f + (ambientLight > 2 ? 15f : 0f);
            }
            huntScore = Math.max(0f, huntScore - 40f);
            ambushScore = Math.max(0f, ambushScore - 20f);

            if (atDarkHaven && hasTarget) {
                ambushFromDarknessScore += opponentIsWeak ? 60f : 25f;
            }
        }

        if (recovering) {
            retreatScore = Math.max(retreatScore, RECOVERING_SCORE);
            huntScore = Math.max(0f, huntScore - 40f);
        }

        double pursuitDistSq = hasTarget ? mob.getDistanceSq(target) : 0.0;
        boolean targetIsPursuing = hasTarget
            && targetFacingMob
            && pursuitDistSq >= LURE_MIN_PURSUIT_DIST_SQ
            && pursuitDistSq <= LURE_MAX_PURSUIT_DIST_SQ;

        float lureScore = 0f;
        if (
            healthyAggressive
                && targetIsPursuing
                && darkHaven.isPresent()
                && cooldowns.ready(AiKeys.LURE_COOLDOWN)
                && mob.getRNG().nextFloat() < LURE_CHANCE
        ) {
            lureScore = 65f;
        }
        HiveMemory.VentRoute ventRoute = null;
        if (memory != null && hasTarget && cooldowns.ready(AiKeys.VENT_SYNC_COOLDOWN)) {
            boolean foundNearMob = memory.syncVentBlocksNear(mob.world, new BlockPos(mob), VENT_SYNC_RADIUS);
            boolean foundNearTarget = memory.syncVentBlocksNear(mob.world, new BlockPos(target), VENT_SYNC_RADIUS);
            if ((foundNearMob || foundNearTarget) && mob.world instanceof WorldServer) {
                WorldServer serverLevel = (WorldServer) mob.world;
                OvomorphosisSavedData.markHiveDirty(serverLevel);
            }
            cooldowns.set(AiKeys.VENT_SYNC_COOLDOWN, VENT_SYNC_COOLDOWN_TICKS);
        }

        if (
            memory != null
                && hasTarget
                && !criticalHealth
                && !recovering
                && cooldowns.ready(AiKeys.VENT_TRAVERSAL_COOLDOWN)
                && mob.getDistanceSq(target) >= VENT_MIN_TARGET_DIST * VENT_MIN_TARGET_DIST
        ) {
            ventRoute = HiveTravel
                .findShortcut(mob.world, memory, new BlockPos(mob), new BlockPos(target))
                .filter(route -> !isRepeatTrip(route, blackboard, cooldowns))
                .filter(route -> !mob.getVentHistory().isRepeat(route.entrance(), route.exit(), tick))
                .orElse(null);
        }

        float ventScore = ventRoute != null ? 150f : 0f;

        forgetStaleSighting(mob, blackboard, tick);

        BlockPos lastSeenPos = blackboard.get(CommonBlackboardKeys.LAST_SEEN_POS);
        if (lastSeenPos != null && !hasTarget) {
            investigateScore = 35f;
        }

        if (tooBright && nearbyLightBlock) {
            lightsScore = 20f + ambientLight * 3f;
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
                    if (failedGoal == AiGoalType.EXPAND_HIVE) {
                        recordHiveStuckFailure(blackboard, gfc, tick);
                    }
                    if (failedGoal == AiGoalType.VENT_TRAVERSAL) {
                        cooldowns.set(AiKeys.VENT_TRAVERSAL_COOLDOWN, VENT_FAILURE_COOLDOWN_TICKS);
                        ventRoute = null;
                        ventScore = 0f;
                    }
                    break;
                case FAILED_TARGET_LOST:
                    investigateScore += BOOST_INVEST;
                    huntScore -= PENALTY_FAILED * 0.5f;
                    gfc.recordFailure(AiGoalType.HUNT_TARGET, tick, 80);
                    break;
                case FAILED_UNSUITABLE_CONDITIONS:
                    lightsScore += BOOST_LIGHTS;
                    if (failedGoal == AiGoalType.EXPAND_HIVE) {
                        wanderScore += 15f;
                        gfc.recordFailure(AiGoalType.EXPAND_HIVE, tick, 150);
                    } else {
                        huntScore -= PENALTY_FAILED * 0.5f;
                        gfc.recordFailure(AiGoalType.HUNT_TARGET, tick, 60);
                    }
                    break;
                case FAILED_NO_VALID_PLACEMENT:
                    wanderScore += 25f;
                    gfc.recordFailure(AiGoalType.EXPAND_HIVE, tick, 60);
                    break;
                case FAILED_MISSING_INFRASTRUCTURE:
                    gfc.recordFailure(AiGoalType.EXPAND_HIVE, tick, 120);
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
                    if (failedGoal == AiGoalType.EXPAND_HIVE) {
                        gfc.recordFailure(AiGoalType.EXPAND_HIVE, tick, 40);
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
        lureScore -= gfc.getPenalty(AiGoalType.LURE_TARGET, tick);
        ventScore -= gfc.getPenalty(AiGoalType.VENT_TRAVERSAL, tick);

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

        if (memory != null) {
            if (memory.hasFewHosts()) {
                huntScore += 15f;
            }

            if (memory.isHeavilyIlluminated()) {
                lightsScore += 30f;
            }

            if (memory.isUnderSustainedAttack(tick)) {
                defendScore += 25f;
                huntScore += 10f;
            }

            if (memory.nestMaturity() == HiveMemory.NestMaturity.THRIVING) {
                defendScore += 10f;
            }
        }

        Optional<BlockPos> nearestBreach = memory != null
            ? memory.findNearestPendingBreach(mob.world, new BlockPos(mob), BREACH_AWARENESS_RANGE)
            : Optional.<BlockPos>empty();
        boolean canBuild = mob.world instanceof WorldServer
            && GriefingRules.canEntityGrief(((WorldServer) mob.world), mob);
        float hiveScore = hasTarget || !canBuild
            ? 0f
            : scoreHive(mob, memory, cooldowns, nearestBreach.isPresent(), tick) - gfc.getPenalty(
                AiGoalType.EXPAND_HIVE,
                tick
            );

        if (hiveScore >= NEST_SCORE && !criticalHealth && !memory.isDomeComplete()) {
            seekDarknessScore = 0f;
            lightsScore = 0f;

            if (CommonMod.getConfig().nestBeforeHunting && memory.isFounding(tick)) {
                hiveScore = FOUNDING_SCORE;
            }
        }

        float captureScore = criticalHealth || recovering || fireDangerActive || isUnderAttack(mob)
            ? 0f
            : scoreCapture(mob, memory, cooldowns, hasTarget ? target : null, tick);

        float raidScore = hasTarget || criticalHealth || !mob.getPassengers().isEmpty() || mob.getRaid() == null
            ? 0f
            : RAID_SCORE;

        float migrateScore = hasTarget || criticalHealth || !mob.getPassengers().isEmpty() || !mob.isMigrating()
            ? 0f
            : MIGRATE_SCORE;

        if (captureScore >= CAPTURE_COMMITTED_SCORE) {
            ventScore = 0f;
        }

        huntScore = Math.max(0f, huntScore);
        ambushScore = Math.max(0f, ambushScore);
        breakScore = Math.max(0f, breakScore);
        lightsScore = Math.max(0f, lightsScore);
        hiveScore = Math.max(0f, hiveScore);
        defendScore = Math.max(0f, defendScore);
        retreatScore = canRest ? Math.max(0f, retreatScore) : 0f;
        investigateScore = Math.max(0f, investigateScore);
        seekDarknessScore = Math.max(0f, seekDarknessScore);
        ambushFromDarknessScore = Math.max(0f, ambushFromDarknessScore);
        lureScore = Math.max(0f, lureScore);
        ventScore = Math.max(0f, ventScore);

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
            } else if (activeGoalType.equals(AiGoalType.EXPAND_HIVE)) {
                hiveScore += HYSTERESIS_BONUS;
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
            } else if (activeGoalType.equals(AiGoalType.LURE_TARGET)) {
                lureScore += HYSTERESIS_BONUS;
            } else if (activeGoalType.equals(AiGoalType.VENT_TRAVERSAL)) {
                ventScore += HYSTERESIS_BONUS;
            } else if (activeGoalType.equals(AiGoalType.CAPTURE_HOST) && captureScore > 0f) {
                captureScore += HYSTERESIS_BONUS;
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

        Candidate best = new Candidate(AiGoalType.WANDER, wanderScore);
        for (
            Candidate c : new Candidate[] {
                new Candidate(AiGoalType.HUNT_TARGET, huntScore),
                new Candidate(AiGoalType.AMBUSH_TARGET, ambushScore),
                new Candidate(AiGoalType.BREAK_OBSTACLE, breakScore),
                new Candidate(AiGoalType.KILL_LIGHTS, lightsScore),
                new Candidate(AiGoalType.EXPAND_HIVE, hiveScore),
                new Candidate(AiGoalType.DEFEND_HIVE, defendScore),
                new Candidate(AiGoalType.RETREAT_TO_RESIN, retreatScore),
                new Candidate(AiGoalType.INVESTIGATE, investigateScore),
                new Candidate(AiGoalType.SEEK_DARKNESS, seekDarknessScore),
                new Candidate(AiGoalType.AMBUSH_FROM_DARKNESS, ambushFromDarknessScore),
                new Candidate(AiGoalType.LURE_TARGET, lureScore),
                new Candidate(AiGoalType.VENT_TRAVERSAL, ventScore),
                new Candidate(AiGoalType.CAPTURE_HOST, captureScore),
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
            case EXPAND_HIVE:
                urgency = GoalUrgency.LOW;
                interruptible = true;
                reason = nearestBreach.isPresent() ? "Repairing a breach in the nest" : "Expanding hive";
                chosenTarget = null;
                break;
            case CAPTURE_HOST:
                urgency = GoalUrgency.NORMAL;
                interruptible = true;
                reason = "Fetching a host for the hive";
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
                urgency = criticalHealth ? GoalUrgency.EMERGENCY : GoalUrgency.HIGH;
                interruptible = false;
                reason = criticalHealth
                    ? "Critical health — fleeing to known dark hive haven"
                    : "Wounded — retreating from a dangerous opponent";
                chosenTarget = null;
                if (memory != null) {
                    chosenDest = darkHaven.isPresent()
                        ? darkHaven.get()
                        : memory.findNearestOwnedWebCross(mob.world, new BlockPos(mob), 128.0D).orElse(null);
                }
                break;
            case INVESTIGATE:
                urgency = GoalUrgency.NORMAL;
                interruptible = true;
                chosenDest = lastSeenPos != null
                    ? predictInterceptPosition(mob, blackboard, lastSeenPos, tick)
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
            case LURE_TARGET:
                urgency = GoalUrgency.NORMAL;
                interruptible = true;
                reason = "Feigning retreat to lure pursuer into a dark ambush";
                chosenDest = darkHaven.orElse(null);
                cooldowns.set(AiKeys.LURE_COOLDOWN, LURE_COOLDOWN_TICKS);
                break;
            case VENT_TRAVERSAL:
                urgency = GoalUrgency.NORMAL;
                interruptible = true;
                reason = "Taking a known vent shortcut toward the target";
                if (ventRoute != null) {
                    chosenDest = ventRoute.entrance();
                    blackboard.set(AiKeys.VENT_ENTRANCE, ventRoute.entrance());
                    blackboard.set(AiKeys.VENT_EXIT, ventRoute.exit());
                    cooldowns.set(AiKeys.VENT_TRAVERSAL_COOLDOWN, VENT_TRAVERSAL_COOLDOWN_TICKS);
                }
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

        XenoRole role = deriveRole(chosen, mob, blackboard, hasTarget, targetIsNearHive, criticalHealth);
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

    @SuppressWarnings("unused")
    private static XenoRole deriveRole(
        AiGoalType chosen,
        XenomorphEntity mob,
        Blackboard blackboard,
        boolean hasTarget,
        boolean targetNearHive,
        boolean lowHealth
    ) {
        if (!mob.getPassengers().isEmpty())
            return XenoRole.CARRIER;
        switch (chosen) {
            case HUNT_TARGET:
            case CAPTURE_HOST:
            case RAID:
                return XenoRole.HUNTER;
            case AMBUSH_TARGET:
            case SEEK_DARKNESS:
            case AMBUSH_FROM_DARKNESS:
            case LURE_TARGET:
                return XenoRole.STALKER;
            case VENT_TRAVERSAL:
                return hasTarget ? XenoRole.HUNTER : XenoRole.STALKER;
            case DEFEND_HIVE:
                return XenoRole.DEFENDER;
            case EXPAND_HIVE:
                return XenoRole.HIVE_SPREADER;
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

    private static void recordHiveStuckFailure(Blackboard blackboard, GoalFailureCooldowns<Object> gfc, int tick) {
        Integer lastFailTick = blackboard.get(AiKeys.HIVE_STUCK_LAST_FAIL_TICK);
        Integer priorStreak = blackboard.get(AiKeys.HIVE_STUCK_STREAK);

        int streak = (lastFailTick == null || priorStreak == null || tick
            - lastFailTick > HIVE_STUCK_STREAK_RESET_TICKS)
                ? 1
                : Math.min(HIVE_STUCK_MAX_STREAK, priorStreak + 1);

        blackboard.set(AiKeys.HIVE_STUCK_STREAK, streak);
        blackboard.set(AiKeys.HIVE_STUCK_LAST_FAIL_TICK, tick);

        int duration = Math.min(HIVE_STUCK_MAX_COOLDOWN_TICKS, HIVE_STUCK_BASE_COOLDOWN_TICKS * streak);
        gfc.recordFailure(AiGoalType.EXPAND_HIVE, tick, duration);
    }

    private static boolean isRepeatTrip(
        HiveMemory.VentRoute route,
        Blackboard blackboard,
        CooldownTracker cooldowns
    ) {
        if (cooldowns.ready(AiKeys.VENT_REPEAT_COOLDOWN)) {
            return false;
        }

        return isNear(route.exit(), blackboard.get(AiKeys.LAST_VENT_EXIT))
            || isNear(route.exit(), blackboard.get(AiKeys.LAST_VENT_ENTRANCE));
    }

    private static boolean isNear(BlockPos vent, BlockPos previous) {
        return previous != null && vent.distanceSq(previous) <= VENT_REPEAT_RANGE_SQR;
    }

    private static boolean isUnderAttack(XenomorphEntity mob) {
        EntityLivingBase attacker = mob.getRevengeTarget();
        return attacker != null && attacker.isEntityAlive()
            && mob.ticksExisted - mob.getRevengeTimer() < RECENT_ATTACK_TICKS;
    }

    private static float scoreCapture(
        XenomorphEntity mob,
        HiveMemory memory,
        CooldownTracker cooldowns,
        EntityLivingBase target,
        int tick
    ) {
        if (memory == null || !memory.isDomeComplete() || cooldowns.isOnCooldown(AiKeys.HOST_CAPTURE_PAUSE)) {
            return 0f;
        }

        HiveRaid raid = mob.getRaid();

        if (raid != null && raid.isAbduction() && raid.getQuarry(mob.getUniqueID()) == null) {
            return 0f;
        }

        HostQuota.Use use = memory.neededHost(mob.getUniqueID(), tick);

        if (use == null) {
            return 0f;
        }

        if (memory.hosts().isHunting(mob.getUniqueID(), tick)) {
            return CAPTURE_COMMITTED_SCORE;
        }

        if (target != null) {
            return HostFinder.isSuitable(mob, memory, target, use) ? CAPTURE_COMMITTED_SCORE : 0f;
        }

        return cooldowns.ready(AiKeys.HOST_SEARCH_COOLDOWN) ? CAPTURE_SEARCH_SCORE : 0f;
    }

    private static boolean hasCargoToStore(XenomorphEntity mob, HiveMemory memory, int tick) {
        return memory.isDomeComplete() && !memory.isOutpost() && !memory.isStorageFull(tick)
            && mob.world instanceof WorldServer
            && (!mob.getCargo().isEmpty() || !HiveStorage.hasCache(((WorldServer) mob.world), memory));
    }

    private static float scoreHive(
        XenomorphEntity mob,
        HiveMemory memory,
        CooldownTracker cooldowns,
        boolean breached,
        int tick
    ) {
        if (memory == null) {
            return 0f;
        }

        if (breached) {
            return BREACH_SCORE;
        }

        if (hasCargoToStore(mob, memory, tick)) {
            return TUNNEL_SCORE;
        }

        if (cooldowns.isOnCooldown(AiKeys.HIVE_BUILD_COOLDOWN) || !memory.hasBuildWork(tick)) {
            return 0f;
        }

        if (!memory.isDomeComplete()) {
            return NEST_SCORE;
        }

        boolean needsRoom = memory.hasHostSurplusWithLittleResin() || memory.isCrowded() && memory.hasRoomToExpand();
        return needsRoom ? TUNNEL_SCORE + NEEDED_ROOM_BONUS : TUNNEL_SCORE;
    }

    private static void forgetStaleSighting(XenomorphEntity mob, Blackboard blackboard, int tick) {
        BlockPos seenAt = blackboard.get(CommonBlackboardKeys.LAST_SEEN_POS);

        if (seenAt == null || blackboard.has(CommonBlackboardKeys.TARGET)) {
            return;
        }

        Integer seenTick = blackboard.get(CommonBlackboardKeys.LAST_SEEN_TICK);

        if (
            seenTick == null || tick - seenTick > LAST_SEEN_MEMORY_TICKS
                || new BlockPos(mob).distanceSq(seenAt) <= LAST_SEEN_REACHED_SQR
        ) {
            blackboard.remove(CommonBlackboardKeys.LAST_SEEN_POS);
        }
    }

    private static boolean isTargetFacingMob(EntityLivingBase target, XenomorphEntity mob) {
        Vec3d toMob = mob.getPositionVector().subtract(target.getPositionVector()).normalize();
        return target.getLookVec().dotProduct(toMob) > 0.5D;
    }

    private static BlockPos predictInterceptPosition(
        XenomorphEntity mob,
        Blackboard blackboard,
        BlockPos lastSeenPos,
        int tick
    ) {
        Vec3d velocity = blackboard.get(CommonBlackboardKeys.LAST_SEEN_VELOCITY);
        Integer lastSeenTick = blackboard.get(CommonBlackboardKeys.LAST_SEEN_TICK);

        if (velocity == null || lastSeenTick == null)
            return lastSeenPos;

        int elapsed = tick - lastSeenTick;
        if (elapsed < 0 || elapsed > MAX_PREDICTION_STALENESS_TICKS)
            return lastSeenPos;

        double horizSpeed = Math.sqrt(velocity.x * velocity.x + velocity.z * velocity.z);
        if (horizSpeed < MIN_PREDICTION_SPEED)
            return lastSeenPos;

        double predictionDistance = Mth.clamp(horizSpeed * elapsed, MIN_PREDICTION_DISTANCE, MAX_PREDICTION_DISTANCE);
        double dirX = velocity.x / horizSpeed;
        double dirZ = velocity.z / horizSpeed;

        BlockPos predicted = new BlockPos(
            Mth.floor(lastSeenPos.getX() + dirX * predictionDistance),
            lastSeenPos.getY(),
            Mth.floor(lastSeenPos.getZ() + dirZ * predictionDistance)
        );

        return isStandable(mob.world, predicted) ? predicted : lastSeenPos;
    }

    private static boolean isStandable(World level, BlockPos pos) {
        BlockPos below = pos.down();
        return McCompat.hasNoCollision(level, pos)
            && !McCompat.hasNoCollision(level, below);
    }

    private static String buildReason(String base, PlanFeedback<AiGoalType> feedback) {
        if (feedback == null || feedback.isNone())
            return base;
        return base + " [after " + feedback.reason().name() + "]";
    }
}
