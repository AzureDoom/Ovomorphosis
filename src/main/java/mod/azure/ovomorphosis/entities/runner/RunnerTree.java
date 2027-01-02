package mod.azure.ovomorphosis.entities.runner;

import com.azure.azurecortex.action.combat.AttackProfile;
import com.azure.azurecortex.action.combat.AttackSelector;
import com.azure.azurecortex.api.behavior.BehaviorNode;
import com.azure.azurecortex.api.behavior.BehaviorResult;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.google.common.collect.ImmutableList;
import net.minecraft.block.material.Material;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.math.BlockPos;

import java.util.List;

import mod.azure.ovomorphosis.ai.actions.*;
import mod.azure.ovomorphosis.ai.actions.CutLightsAction;
import mod.azure.ovomorphosis.ai.actions.ExplosiveFleeAction;
import mod.azure.ovomorphosis.ai.actions.FleeFireAction;
import mod.azure.ovomorphosis.ai.actions.IdleAction;
import mod.azure.ovomorphosis.ai.actions.MoveToDestinationAction;
import mod.azure.ovomorphosis.ai.actions.MoveToTargetAction;
import mod.azure.ovomorphosis.ai.actions.PatrolHiveAction;
import mod.azure.ovomorphosis.ai.actions.RecoverAction;
import mod.azure.ovomorphosis.ai.actions.RevealAction;
import mod.azure.ovomorphosis.ai.actions.StalkTargetAction;
import mod.azure.ovomorphosis.ai.actions.SwimAction;
import mod.azure.ovomorphosis.ai.actions.TimedAttackAction;
import mod.azure.ovomorphosis.ai.actions.WanderAction;
import mod.azure.ovomorphosis.ai.actions.runner.SleepAction;
import mod.azure.ovomorphosis.ai.actions.xenomorph.*;
import mod.azure.ovomorphosis.ai.actions.xenomorph.BreakToTargetAction;
import mod.azure.ovomorphosis.ai.actions.xenomorph.DestroyLightSourceAction;
import mod.azure.ovomorphosis.ai.actions.xenomorph.DodgeProjectileAction;
import mod.azure.ovomorphosis.ai.actions.xenomorph.LungeAction;
import mod.azure.ovomorphosis.ai.actions.xenomorph.XenomorphCombatAction;
import mod.azure.ovomorphosis.ai.core.AiKeys;
import mod.azure.ovomorphosis.ai.goap.AiGoalType;
import mod.azure.ovomorphosis.ai.roles.XenoRole;
import mod.azure.ovomorphosis.ai.util.PackTactics;
import mod.azure.ovomorphosis.ai.util.TargetingUtils;
import mod.azure.ovomorphosis.registry.SoundRegistry;
import mod.azure.ovomorphosis.util.EntityCompat;
import mod.azure.ovomorphosis.util.ModTags;

public class RunnerTree {

    public static BehaviorNode<RunnerEntity, AiGoalType> create() {
        DodgeProjectileAction<RunnerEntity, AiGoalType> dodge = new DodgeProjectileAction<RunnerEntity, AiGoalType>(
            130
        );
        FleeFireAction<RunnerEntity, AiGoalType> fleeFire = new FleeFireAction<RunnerEntity, AiGoalType>(125);
        RaidAction<RunnerEntity> raidMarch = new RaidAction<RunnerEntity>(110, 0.4D);
        MigrateAction<RunnerEntity> migrate = new MigrateAction<RunnerEntity>(111, 0.4D);
        WritheAction<RunnerEntity, AiGoalType> writhe = new WritheAction<RunnerEntity, AiGoalType>(
            126,
            () -> SoundRegistry.XENOMORPH_IDLE,
            0.85F,
            x -> x.animationDispatcher.serverStopAttack()
        );
        ExplosiveFleeAction<RunnerEntity, AiGoalType> fleeExplosive = new ExplosiveFleeAction<RunnerEntity, AiGoalType>(
            0.46D,
            10.0D,
            20.0D,
            120
        );
        MoveToDestinationAction<RunnerEntity, AiGoalType> destinationMove =
            new MoveToDestinationAction<RunnerEntity, AiGoalType>(0.6D, 0.28D, 25);
        RecoverAction<RunnerEntity> recover = new RecoverAction<RunnerEntity>(90, 0.36D);
        MoveToTargetAction<RunnerEntity, AiGoalType> moveToTargetCombat =
            new MoveToTargetAction<RunnerEntity, AiGoalType>(1.2D, 0.4D, 20);
        MoveToTargetAction<RunnerEntity, AiGoalType> moveToTargetAmbush =
            new MoveToTargetAction<RunnerEntity, AiGoalType>(0.6D, 0.22D, 18);
        SwimAction<RunnerEntity, AiGoalType> swim = new SwimAction<RunnerEntity, AiGoalType>(95);
        PackTactics tactics = new PackTactics();
        StalkTargetAction<RunnerEntity, AiGoalType> stalk = new StalkTargetAction<RunnerEntity, AiGoalType>(
            24,
            0.3D,
            tactics
        );
        CutLightsAction<RunnerEntity, AiGoalType> cutLights = new CutLightsAction<RunnerEntity, AiGoalType>(
            27,
            0.36D,
            tactics
        );
        RevealAction<RunnerEntity, AiGoalType> reveal = new RevealAction<RunnerEntity, AiGoalType>(
            26,
            x -> x.animationDispatcher.serverAlert(),
            x -> x.animationDispatcher.serverStopAttack()
        );

        LungeAction<RunnerEntity, AiGoalType> lunge = new LungeAction<RunnerEntity, AiGoalType>(
            105,
            11,
            13,
            x -> x.animationDispatcher.serverWindUp(),
            x -> x.animationDispatcher.serverInAir(),
            x -> x.animationDispatcher.serverStopAttack()
        );
        XenomorphCombatAction<RunnerEntity, AiGoalType> swipeCombo =
            new XenomorphCombatAction<RunnerEntity, AiGoalType>(
                "swipe_combo",
                35,
                6,
                15,
                100,
                x -> x.animationDispatcher.serverAttack()
            );
        TimedAttackAction<RunnerEntity, AiGoalType> tailPunish = new TimedAttackAction<RunnerEntity, AiGoalType>(
            "tail_attack",
            45,
            23,
            9,
            110,
            x -> x.animationDispatcher.serverTailAttack()
        );

        DestroyLightSourceAction<RunnerEntity, AiGoalType> destroyLight =
            new DestroyLightSourceAction<RunnerEntity, AiGoalType>(5);
        BreakToTargetAction<RunnerEntity> breakToTarget = new BreakToTargetAction<RunnerEntity>();
        WanderAction<RunnerEntity, AiGoalType> wander = new WanderAction<RunnerEntity, AiGoalType>(
            0.06D,
            10,
            6.0D,
            60,
            160,
            true
        );
        PatrolHiveAction<RunnerEntity, AiGoalType> patrol = new PatrolHiveAction<RunnerEntity, AiGoalType>(10, 0.2D);
        IdleAction<RunnerEntity, AiGoalType> idle = new IdleAction<RunnerEntity, AiGoalType>(40, 100, 2);
        SleepAction<AiGoalType> sleep = new SleepAction<AiGoalType>(1200, 2400, 1200, 12);

        List<AttackProfile<RunnerEntity, AiGoalType>> meleeAttacks = ImmutableList.of(
            new AttackProfile<>("tail_attack", tailPunish, "tail_attack", 0.0D, 1.8D, 110),
            new AttackProfile<>("swipe_combo", swipeCombo, "swipe_combo", 0.0D, 2.5D, 100)
        );

        return (runner, blackboard, cooldowns) -> {
            if (EntityCompat.isDying(runner)) {
                return BehaviorResult.none();
            }

            EntityLivingBase currentTarget = blackboard.get(CommonBlackboardKeys.TARGET);
            if (currentTarget != null && !currentTarget.isEntityAlive()) {
                blackboard.set(CommonBlackboardKeys.TARGET, null);
                runner.setAttackTarget(null);
                currentTarget = null;
            }

            Object goalType = blackboard.get(CommonBlackboardKeys.ACTIVE_GOAL_TYPE);
            if (goalType == null)
                goalType = AiGoalType.WANDER;

            XenoRole role = blackboard.get(AiKeys.XENO_ROLE);
            if (role == null)
                role = XenoRole.IDLE;

            if (WritheAction.shouldWrithe(runner, blackboard, cooldowns)) {
                return BehaviorResult.run(writhe, 126);
            }

            if (cooldowns.ready(CommonBlackboardKeys.DODGE_COOLDOWN) && dodge.hasIncomingProjectile(runner)) {
                return BehaviorResult.run(dodge, 130);
            }

            {
                Integer fleeCooldownExpiry = blackboard.get(CommonBlackboardKeys.FIRE_FLEE_COOLDOWN);
                int currentTick = (int) runner.world.getTotalWorldTime();
                boolean fleeOnCooldown = fleeCooldownExpiry != null && currentTick < fleeCooldownExpiry;

                if (!fleeOnCooldown) {
                    Float fireTolerance = blackboard.get(CommonBlackboardKeys.FIRE_TOLERANCE);
                    float fireToleranceVal = fireTolerance != null ? fireTolerance : 0f;
                    boolean hasNearbyFire = FleeFireAction.shouldFleefire(runner, blackboard, cooldowns);

                    if (runner.isBurning()) {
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

            boolean canRest = RecoverAction.canRest(runner, cooldowns);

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
                    && !runner.isInsideOfMaterial(Material.WATER) && !runner.isInsideOfMaterial(Material.LAVA)
            ) {
                blackboard.remove(CommonBlackboardKeys.DESTINATION);
                return BehaviorResult.run(migrate, 111);
            }

            if (
                goalType == AiGoalType.RAID && currentTarget == null && runner.getRaid() != null
                    && !runner.isInsideOfMaterial(Material.WATER) && !runner.isInsideOfMaterial(Material.LAVA)
            ) {
                blackboard.remove(CommonBlackboardKeys.DESTINATION);
                return BehaviorResult.run(raidMarch, 110);
            }

            if (goalType == AiGoalType.SEEK_DARKNESS && currentTarget == null) {
                return BehaviorResult.run(wander, 11);
            }

            BlockPos destination = blackboard.get(CommonBlackboardKeys.DESTINATION);
            if (destination != null && currentTarget == null) {
                return BehaviorResult.run(destinationMove, 25);
            }

            if (goalType == AiGoalType.INVESTIGATE && currentTarget == null) {
                BlockPos dest = blackboard.get(CommonBlackboardKeys.GOAL_DESTINATION);
                if (dest != null) {
                    blackboard.set(CommonBlackboardKeys.DESTINATION, dest);
                    return BehaviorResult.run(destinationMove, 22);
                }
            }

            if (currentTarget != null && currentTarget.isEntityAlive()) {
                if (runner.isInsideOfMaterial(Material.WATER) || runner.isInsideOfMaterial(Material.LAVA)) {
                    return BehaviorResult.run(swim, 200);
                }

                boolean targetIsFireUser = Boolean.TRUE.equals(
                    blackboard.get(CommonBlackboardKeys.TARGET_IS_FIRE_USER)
                );
                boolean fireDangerActive = FleeFireAction.isFireDangerActive(
                    blackboard,
                    (int) runner.world.getTotalWorldTime()
                );
                double yGap = currentTarget.posY - runner.posY;
                boolean canReachVert = Math.abs(yGap) <= 2.5D;
                boolean dangerTarget = ModTags.DANGER_ENTITIES.contains(currentTarget);
                boolean hasMeleeLOS = TargetingUtils.hasMeleeLineOfSight(runner, currentTarget);
                boolean inMeleeRange = TargetingUtils.isInAttackRange(runner, currentTarget, 2.0D);
                boolean combatCoolsFree = cooldowns.ready("swipe_combo") && cooldowns.ready("tail_attack");
                boolean defending = goalType == AiGoalType.DEFEND_HIVE;

                if (reveal.shouldReveal(runner, currentTarget, defending)) {
                    return BehaviorResult.run(reveal, 26);
                }

                boolean holdingBack = !runner.isInsideOfMaterial(Material.WATER)
                    && tactics.isHoldingBack(runner, currentTarget, defending);

                if (!defending && tactics.isCuttingLights()) {
                    return BehaviorResult.run(cutLights, 27);
                }

                if (holdingBack) {
                    return BehaviorResult.run(stalk, 24);
                }

                if (canReachVert && hasMeleeLOS) {
                    AttackProfile<RunnerEntity, AiGoalType> chosenAttack = AttackSelector.select(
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

            if (runner.isInsideOfMaterial(Material.WATER) || runner.isInsideOfMaterial(Material.LAVA)) {
                return BehaviorResult.run(swim, 200);
            }

            if (
                goalType == AiGoalType.KILL_LIGHTS
                    || (cooldowns.ready(AiKeys.LIGHT_SCAN_COOLDOWN)
                        && runner.getRNG().nextFloat() < 0.9F)
            ) {
                return BehaviorResult.run(destroyLight, 10);
            }

            if (!cooldowns.isOnCooldown(CommonBlackboardKeys.PASSIVE_DECISION)) {
                cooldowns.set(CommonBlackboardKeys.PASSIVE_DECISION, 180);
                if (sleep.canStart(runner, cooldowns) && runner.getRNG().nextFloat() < 0.15F) {
                    return BehaviorResult.run(sleep, 12);
                }
                if (PatrolHiveAction.canPatrol(runner, blackboard)) {
                    return BehaviorResult.run(patrol, 10);
                }
                if (runner.getRNG().nextFloat() < 0.65F) {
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
