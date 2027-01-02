package mod.azure.ovomorphosis.entities.runner;

import com.azure.azurecortex.action.combat.AttackProfile;
import com.azure.azurecortex.action.combat.AttackSelector;
import com.azure.azurecortex.api.behavior.BehaviorNode;
import com.azure.azurecortex.api.behavior.BehaviorResult;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import net.minecraft.tags.FluidTags;

import java.util.List;

import mod.azure.ovomorphosis.ai.actions.*;
import mod.azure.ovomorphosis.ai.actions.CutLightsAction;
import mod.azure.ovomorphosis.ai.actions.RevealAction;
import mod.azure.ovomorphosis.ai.actions.runner.SleepAction;
import mod.azure.ovomorphosis.ai.actions.xenomorph.*;
import mod.azure.ovomorphosis.ai.core.AiKeys;
import mod.azure.ovomorphosis.ai.goap.AiGoalType;
import mod.azure.ovomorphosis.ai.roles.XenoRole;
import mod.azure.ovomorphosis.ai.util.PackTactics;
import mod.azure.ovomorphosis.ai.util.TargetingUtils;
import mod.azure.ovomorphosis.registry.SoundRegistry;
import mod.azure.ovomorphosis.util.ModTags;

/**
 * Behavior tree for {@link RunnerEntity}.
 * <p>
 * Mirrors {@link mod.azure.ovomorphosis.entities.xenomorph.XenomorphTree} with the following capability differences:
 * <ul>
 * <li>No carry-to-web — {@code CarryToWebAction} is omitted entirely.</li>
 * <li>No resin placement — {@code BuildHiveAction} is omitted entirely.</li>
 * <li>No grab-and-execute — {@code GrabAndExecuteAction} is omitted entirely.</li>
 * </ul>
 * All other branches (dodge, flee, explosive flee, combat, lunge, movement, darkness, light destruction, wander/idle)
 * are identical in structure and priority to the Xenomorph tree.
 */
public class RunnerTree {

    public static BehaviorNode<RunnerEntity, AiGoalType> create() {
        var dodge = new DodgeProjectileAction<RunnerEntity, AiGoalType>(130);
        var fleeFire = new FleeFireAction<RunnerEntity, AiGoalType>(125);
        var raidMarch = new RaidAction<RunnerEntity>(110, 0.4D);
        var migrate = new MigrateAction<RunnerEntity>(111, 0.4D);
        var writhe = new WritheAction<RunnerEntity, AiGoalType>(
            126,
            SoundRegistry.XENOMORPH_IDLE,
            0.85F,
            x -> x.animationDispatcher.serverStopAttack()
        );
        var fleeExplosive = new ExplosiveFleeAction<RunnerEntity, AiGoalType>(0.46D, 10.0D, 20.0D, 120);
        var destinationMove = new MoveToDestinationAction<RunnerEntity, AiGoalType>(0.6D, 0.28D, 25);
        var recover = new RecoverAction<RunnerEntity>(90, 0.36D);
        var moveToTargetCombat = new MoveToTargetAction<RunnerEntity, AiGoalType>(1.2D, 0.4D, 20);
        var moveToTargetAmbush = new MoveToTargetAction<RunnerEntity, AiGoalType>(0.6D, 0.22D, 18);
        var swim = new SwimAction<RunnerEntity, AiGoalType>(95);
        var tactics = new PackTactics();
        var stalk = new StalkTargetAction<RunnerEntity, AiGoalType>(24, 0.3D, tactics);
        var cutLights = new CutLightsAction<RunnerEntity, AiGoalType>(27, 0.36D, tactics);
        var reveal = new RevealAction<RunnerEntity, AiGoalType>(
            26,
            x -> x.animationDispatcher.serverAlert(),
            x -> x.animationDispatcher.serverStopAttack()
        );

        var lunge = new LungeAction<RunnerEntity, AiGoalType>(
            105,
            11,
            13,
            x -> x.animationDispatcher.serverWindUp(),
            x -> x.animationDispatcher.serverInAir(),
            x -> x.animationDispatcher.serverStopAttack()
        );
        var swipeCombo = new XenomorphCombatAction<RunnerEntity, AiGoalType>(
            "swipe_combo",
            35,
            6,
            15,
            100,
            x -> x.animationDispatcher.serverAttack()
        );
        var tailPunish = new TimedAttackAction<RunnerEntity, AiGoalType>(
            "tail_attack",
            45,
            23,
            9,
            110,
            x -> x.animationDispatcher.serverTailAttack()
        );

        var destroyLight = new DestroyLightSourceAction<RunnerEntity, AiGoalType>(5);
        var breakToTarget = new BreakToTargetAction<RunnerEntity>();
        var wander = new WanderAction<RunnerEntity, AiGoalType>(0.06D, 10, 6.0D, 60, 160, true);
        var patrol = new PatrolHiveAction<RunnerEntity, AiGoalType>(10, 0.2D);
        var idle = new IdleAction<RunnerEntity, AiGoalType>(40, 100, 2);
        var sleep = new SleepAction<AiGoalType>(1200, 2400, 1200, 12);

        var meleeAttacks = List.of(
            new AttackProfile<>("tail_attack", tailPunish, "tail_attack", 0.0D, 1.8D, 110),
            new AttackProfile<>("swipe_combo", swipeCombo, "swipe_combo", 0.0D, 2.5D, 100)
        );

        return (runner, blackboard, cooldowns) -> {
            if (runner.isDeadOrDying()) {
                return BehaviorResult.none();
            }

            var currentTarget = blackboard.get(CommonBlackboardKeys.TARGET);
            if (currentTarget != null && !currentTarget.isAlive()) {
                blackboard.set(CommonBlackboardKeys.TARGET, null);
                runner.setTarget(null);
                currentTarget = null;
            }

            var goalType = blackboard.get(CommonBlackboardKeys.ACTIVE_GOAL_TYPE);
            if (goalType == null)
                goalType = AiGoalType.WANDER;

            var role = blackboard.get(AiKeys.XENO_ROLE);
            if (role == null)
                role = XenoRole.IDLE;

            if (WritheAction.shouldWrithe(runner, blackboard, cooldowns)) {
                return BehaviorResult.run(writhe, 126);
            }

            if (cooldowns.ready(CommonBlackboardKeys.DODGE_COOLDOWN) && dodge.hasIncomingProjectile(runner)) {
                return BehaviorResult.run(dodge, 130);
            }

            {
                var fleeCooldownExpiry = blackboard.get(CommonBlackboardKeys.FIRE_FLEE_COOLDOWN);
                var currentTick = (int) runner.level().getGameTime();
                var fleeOnCooldown = fleeCooldownExpiry != null && currentTick < fleeCooldownExpiry;

                if (!fleeOnCooldown) {
                    var fireTolerance = blackboard.get(CommonBlackboardKeys.FIRE_TOLERANCE);
                    var fireToleranceVal = fireTolerance != null ? fireTolerance : 0f;
                    var hasNearbyFire = FleeFireAction.shouldFleefire(runner, blackboard, cooldowns);

                    if (runner.isOnFire()) {
                        fireToleranceVal = FleeFireAction.MAX_TOLERANCE;
                        blackboard.set(CommonBlackboardKeys.FIRE_TOLERANCE, fireToleranceVal);
                        blackboard.set(CommonBlackboardKeys.FIRE_FLEE_COOLDOWN, null);
                        return BehaviorResult.run(fleeFire, 125);
                    } else if (hasNearbyFire) {
                        fireToleranceVal = Math.min(
                            FleeFireAction.MAX_TOLERANCE,
                            fireToleranceVal + FleeFireAction.TOLERANCE_GAIN_RATE
                        );
                        blackboard.set(CommonBlackboardKeys.FIRE_TOLERANCE, fireToleranceVal);

                        if (fireToleranceVal >= FleeFireAction.TOLERANCE_THRESHOLD) {
                            return BehaviorResult.run(fleeFire, 125);
                        }
                    } else if (fireToleranceVal > 0f) {
                        fireToleranceVal = Math.max(
                            0f,
                            fireToleranceVal - FleeFireAction.TOLERANCE_DRAIN_RATE
                        );
                        blackboard.set(CommonBlackboardKeys.FIRE_TOLERANCE, fireToleranceVal);
                    }
                }
            }

            if (fleeExplosive.hasNearbyExplosive(runner)) {
                return BehaviorResult.run(fleeExplosive, 120);
            }

            var canRest = RecoverAction.canRest(runner, cooldowns);

            if (canRest && RecoverAction.isCritical(runner)) {
                return BehaviorResult.runEmergency(recover, 122);
            }

            if (canRest && goalType == AiGoalType.RETREAT_TO_RESIN) {
                return BehaviorResult.run(recover, 90);
            }

            if (currentTarget == null && swim.needsShore(runner)) {
                blackboard.remove(CommonBlackboardKeys.DESTINATION);
                return BehaviorResult.run(swim, 200);
            }

            if (
                goalType == AiGoalType.MIGRATE && currentTarget == null && runner.isMigrating()
                    && !runner.isEyeInFluid(FluidTags.WATER) && !runner.isEyeInFluid(FluidTags.LAVA)
            ) {
                blackboard.remove(CommonBlackboardKeys.DESTINATION);
                return BehaviorResult.run(migrate, 111);
            }

            if (
                goalType == AiGoalType.RAID && currentTarget == null && runner.getRaid() != null
                    && !runner.isEyeInFluid(FluidTags.WATER) && !runner.isEyeInFluid(FluidTags.LAVA)
            ) {
                blackboard.remove(CommonBlackboardKeys.DESTINATION);
                return BehaviorResult.run(raidMarch, 110);
            }

            if (goalType == AiGoalType.SEEK_DARKNESS && currentTarget == null) {
                return BehaviorResult.run(wander, 11);
            }

            var destination = blackboard.get(CommonBlackboardKeys.DESTINATION);
            if (destination != null && currentTarget == null) {
                return BehaviorResult.run(destinationMove, 25);
            }

            if (goalType == AiGoalType.INVESTIGATE && currentTarget == null) {
                var dest = blackboard.get(CommonBlackboardKeys.GOAL_DESTINATION);
                if (dest != null) {
                    blackboard.set(CommonBlackboardKeys.DESTINATION, dest);
                    return BehaviorResult.run(destinationMove, 22);
                }
            }

            if (currentTarget != null && currentTarget.isAlive()) {
                if (runner.isEyeInFluid(FluidTags.WATER) || runner.isEyeInFluid(FluidTags.LAVA)) {
                    return BehaviorResult.run(swim, 200);
                }

                var targetIsFireUser = Boolean.TRUE.equals(blackboard.get(CommonBlackboardKeys.TARGET_IS_FIRE_USER));
                var fireDangerActive = FleeFireAction.isFireDangerActive(
                    blackboard,
                    (int) runner.level().getGameTime()
                );
                var yGap = currentTarget.getY() - runner.getY();
                var canReachVert = Math.abs(yGap) <= 2.5D;
                var dangerTarget = currentTarget.getType().builtInRegistryHolder().is(ModTags.DANGER_ENTITIES);
                var hasMeleeLOS = TargetingUtils.hasMeleeLineOfSight(runner, currentTarget);
                var inMeleeRange = TargetingUtils.isInAttackRange(runner, currentTarget, 2.0D);
                var combatCoolsFree = cooldowns.ready("swipe_combo") && cooldowns.ready("tail_attack");
                var defending = goalType == AiGoalType.DEFEND_HIVE;

                if (reveal.shouldReveal(runner, currentTarget, defending)) {
                    return BehaviorResult.run(reveal, 26);
                }

                var holdingBack = !runner.isEyeInFluid(FluidTags.WATER)
                    && tactics.isHoldingBack(runner, currentTarget, defending);

                if (!defending && tactics.isCuttingLights()) {
                    return BehaviorResult.run(cutLights, 27);
                }

                if (holdingBack) {
                    return BehaviorResult.run(stalk, 24);
                }

                if (canReachVert && hasMeleeLOS) {
                    var chosenAttack = AttackSelector.select(
                        runner,
                        currentTarget,
                        cooldowns,
                        defending,
                        meleeAttacks
                    );
                    if (chosenAttack != null) {
                        return BehaviorResult.run(chosenAttack.action(), chosenAttack.priority());
                    }
                }

                if (
                    canReachVert
                        && LungeAction.canLunge(runner, currentTarget, cooldowns)
                        && cooldowns.ready("swipe_combo")
                        && !(targetIsFireUser && fireDangerActive)
                ) {
                    return BehaviorResult.run(lunge, 105);
                }

                if (
                    goalType == AiGoalType.BREAK_OBSTACLE
                        || blackboard.has(AiKeys.BREAK_TO_TARGET_TRIGGER)
                ) {
                    return BehaviorResult.run(breakToTarget, 15);
                }

                if (goalType == AiGoalType.AMBUSH_TARGET || goalType == AiGoalType.AMBUSH_FROM_DARKNESS) {
                    return BehaviorResult.run(moveToTargetAmbush, 18);
                }

                if (targetIsFireUser && fireDangerActive) {
                    return BehaviorResult.run(moveToTargetAmbush, 19);
                }

                if (role == XenoRole.STALKER) {
                    return BehaviorResult.run(moveToTargetAmbush, 19);
                }

                return BehaviorResult.run(moveToTargetCombat, 20);
            }

            if (runner.isEyeInFluid(FluidTags.WATER) || runner.isEyeInFluid(FluidTags.LAVA)) {
                return BehaviorResult.run(swim, 200);
            }

            if (
                goalType == AiGoalType.KILL_LIGHTS
                    || (cooldowns.ready(AiKeys.LIGHT_SCAN_COOLDOWN)
                        && runner.getRandom().nextFloat() < 0.9F)
            ) {
                return BehaviorResult.run(destroyLight, 10);
            }

            if (!cooldowns.isOnCooldown(CommonBlackboardKeys.PASSIVE_DECISION)) {
                cooldowns.set(CommonBlackboardKeys.PASSIVE_DECISION, 180);
                if (sleep.canStart(runner, cooldowns) && runner.getRandom().nextFloat() < 0.15F) {
                    return BehaviorResult.run(sleep, 12);
                }
                if (PatrolHiveAction.canPatrol(runner, blackboard)) {
                    return BehaviorResult.run(patrol, 10);
                }
                if (runner.getRandom().nextFloat() < 0.65F) {
                    return BehaviorResult.run(wander, 10);
                }
                return BehaviorResult.run(idle, 8);
            }

            if (PatrolHiveAction.canPatrol(runner, blackboard)) {
                return BehaviorResult.run(patrol, 10);
            }

            return BehaviorResult.run(idle, 8);
        };
    }
}
