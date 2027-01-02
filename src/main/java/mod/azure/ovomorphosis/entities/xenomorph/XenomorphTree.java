package mod.azure.ovomorphosis.entities.xenomorph;

import com.azure.azurecortex.action.combat.AttackProfile;
import com.azure.azurecortex.action.combat.AttackSelector;
import com.azure.azurecortex.api.behavior.BehaviorNode;
import com.azure.azurecortex.api.behavior.BehaviorResult;
import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.runtime.CooldownTracker;
import com.google.common.collect.ImmutableList;
import net.minecraft.block.material.Material;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.math.BlockPos;

import java.util.List;
import java.util.Optional;

import mod.azure.ovomorphosis.CommonMod;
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
import mod.azure.ovomorphosis.ai.actions.xenomorph.*;
import mod.azure.ovomorphosis.ai.actions.xenomorph.BreakToTargetAction;
import mod.azure.ovomorphosis.ai.actions.xenomorph.BuildHiveAction;
import mod.azure.ovomorphosis.ai.actions.xenomorph.CaptureHostAction;
import mod.azure.ovomorphosis.ai.actions.xenomorph.CarryToWebAction;
import mod.azure.ovomorphosis.ai.actions.xenomorph.DestroyLightSourceAction;
import mod.azure.ovomorphosis.ai.actions.xenomorph.DodgeProjectileAction;
import mod.azure.ovomorphosis.ai.actions.xenomorph.GrabAndExecuteAction;
import mod.azure.ovomorphosis.ai.actions.xenomorph.LungeAction;
import mod.azure.ovomorphosis.ai.actions.xenomorph.SnatchAction;
import mod.azure.ovomorphosis.ai.actions.xenomorph.VentTraversalAction;
import mod.azure.ovomorphosis.ai.actions.xenomorph.XenomorphCombatAction;
import mod.azure.ovomorphosis.ai.core.AiKeys;
import mod.azure.ovomorphosis.ai.goap.AiGoalType;
import mod.azure.ovomorphosis.ai.hive.HostQuota;
import mod.azure.ovomorphosis.ai.hive.VentCrawl;
import mod.azure.ovomorphosis.ai.roles.XenoRole;
import mod.azure.ovomorphosis.ai.util.HiveMemory;
import mod.azure.ovomorphosis.ai.util.PackTactics;
import mod.azure.ovomorphosis.ai.util.TargetingUtils;
import mod.azure.ovomorphosis.registry.SoundRegistry;
import mod.azure.ovomorphosis.util.EntityCompat;
import mod.azure.ovomorphosis.util.ModTags;

public class XenomorphTree {

    private static final double WEB_NEAR_SQ = 20.0 * 20.0;

    private static final double WEB_FAR_SQ = 50.0 * 50.0;

    private static final double VENT_ARRIVAL_RANGE_SQR = 2.0 * 2.0;

    private static final double BUILDER_HEARING_SQR = 16.0D * 16.0D;

    private static final int BUILDER_NOISE_COOLDOWN = 600;

    public static BehaviorNode<XenomorphEntity, AiGoalType> create() {
        DodgeProjectileAction<XenomorphEntity, AiGoalType> dodge =
            new DodgeProjectileAction<XenomorphEntity, AiGoalType>(130);
        FleeFireAction<XenomorphEntity, AiGoalType> fleeFire = new FleeFireAction<XenomorphEntity, AiGoalType>(125);
        RaidAction<XenomorphEntity> raidMarch = new RaidAction<XenomorphEntity>(110, 0.36D);
        MigrateAction<XenomorphEntity> migrate = new MigrateAction<XenomorphEntity>(111, 0.36D);
        InfestAction infest = new InfestAction(110, 0.36D);
        WritheAction<XenomorphEntity, AiGoalType> writhe = new WritheAction<XenomorphEntity, AiGoalType>(
            126,
            () -> SoundRegistry.XENOMORPH_IDLE,
            0.6F,
            x -> x.animationDispatcher.serverStopAttack()
        );
        ExplosiveFleeAction<XenomorphEntity, AiGoalType> fleeExplosive =
            new ExplosiveFleeAction<XenomorphEntity, AiGoalType>(0.46D, 10.0D, 20.0D, 120);
        MoveToDestinationAction<XenomorphEntity, AiGoalType> destinationMove =
            new MoveToDestinationAction<XenomorphEntity, AiGoalType>(0.6D, 0.32D, 25);
        RecoverAction<XenomorphEntity> recover = new RecoverAction<XenomorphEntity>(90, 0.36D);
        MoveToTargetAction<XenomorphEntity, AiGoalType> moveToTargetCombat =
            new MoveToTargetAction<XenomorphEntity, AiGoalType>(1.2D, 0.36D, 20);
        MoveToTargetAction<XenomorphEntity, AiGoalType> moveToTargetAmbush =
            new MoveToTargetAction<XenomorphEntity, AiGoalType>(0.6D, 0.22D, 18);
        SwimAction<XenomorphEntity, AiGoalType> swim = new SwimAction<XenomorphEntity, AiGoalType>(95);
        PackTactics tactics = new PackTactics();
        StalkTargetAction<XenomorphEntity, AiGoalType> stalk = new StalkTargetAction<XenomorphEntity, AiGoalType>(
            24,
            0.3D,
            tactics
        );
        CutLightsAction<XenomorphEntity, AiGoalType> cutLights = new CutLightsAction<XenomorphEntity, AiGoalType>(
            27,
            0.36D,
            tactics
        );
        RevealAction<XenomorphEntity, AiGoalType> reveal = new RevealAction<XenomorphEntity, AiGoalType>(
            26,
            x -> x.animationDispatcher.serverAlert(),
            x -> x.animationDispatcher.serverStopAttack()
        );
        SnatchAction<XenomorphEntity, AiGoalType> snatch = new SnatchAction<XenomorphEntity, AiGoalType>(
            121,
            x -> x.animationDispatcher.serverCarry(),
            x -> x.animationDispatcher.serverStopAttack()
        );

        LungeAction<XenomorphEntity, AiGoalType> lunge = new LungeAction<XenomorphEntity, AiGoalType>(
            105,
            12,
            15,
            x -> x.animationDispatcher.serverWindUp(),
            x -> x.animationDispatcher.serverInAir(),
            x -> x.animationDispatcher.serverStopAttack()
        );
        XenomorphCombatAction<XenomorphEntity, AiGoalType> swipeCombo =
            new XenomorphCombatAction<XenomorphEntity, AiGoalType>(
                "swipe_combo",
                35,
                10,
                20,
                100,
                x -> x.animationDispatcher.serverAttack()
            );
        TimedAttackAction<XenomorphEntity, AiGoalType> tailPunish = new TimedAttackAction<XenomorphEntity, AiGoalType>(
            "tail_attack",
            45,
            25,
            10,
            110,
            x -> x.animationDispatcher.serverTailAttack()
        );
        GrabAndExecuteAction<XenomorphEntity, AiGoalType> grabAndExecute =
            new GrabAndExecuteAction<XenomorphEntity, AiGoalType>(
                120,
                x -> x.animationDispatcher.serverCarry(),
                x -> x.animationDispatcher.serverExecute(),
                x -> x.animationDispatcher.serverStopAttack()
            );
        CarryToWebAction<XenomorphEntity, AiGoalType> carryToWeb = new CarryToWebAction<XenomorphEntity, AiGoalType>(
            115,
            x -> x.animationDispatcher.serverCarry(),
            x -> x.animationDispatcher.serverStopAttack()
        );

        CaptureHostAction<XenomorphEntity> captureHost = new CaptureHostAction<XenomorphEntity>(
            112,
            x -> x.animationDispatcher.serverCarry(),
            x -> x.animationDispatcher.serverStopAttack()
        );

        List<AttackProfile<XenomorphEntity, AiGoalType>> meleeAttacks = ImmutableList.of(
            new AttackProfile<>("tail_attack", tailPunish, "tail_attack", 0.0D, 1.8D, 110),
            new AttackProfile<>("swipe_combo", swipeCombo, "swipe_combo", 0.0D, 2.5D, 100)
        );

        BuildHiveAction<XenomorphEntity> buildHive = new BuildHiveAction<XenomorphEntity>(
            9,
            0.32D,
            x -> x.animationDispatcher.serverDig(),
            x -> x.animationDispatcher.serverStopAttack()
        );
        BlockPos[] investigatedNoise = new BlockPos[1];
        VentTraversalAction<XenomorphEntity, AiGoalType> ventTraversal =
            new VentTraversalAction<XenomorphEntity, AiGoalType>(90);
        DestroyLightSourceAction<XenomorphEntity, AiGoalType> destroyLight =
            new DestroyLightSourceAction<XenomorphEntity, AiGoalType>(5);
        BreakToTargetAction<XenomorphEntity> breakToTarget = new BreakToTargetAction<XenomorphEntity>();
        WanderAction<XenomorphEntity, AiGoalType> wander = new WanderAction<XenomorphEntity, AiGoalType>(
            0.08D,
            10,
            6.0D,
            60,
            160,
            true
        );
        PatrolHiveAction<XenomorphEntity, AiGoalType> patrol = new PatrolHiveAction<XenomorphEntity, AiGoalType>(
            10,
            0.2D
        );
        IdleAction<XenomorphEntity, AiGoalType> idle = new IdleAction<XenomorphEntity, AiGoalType>(40, 100, 2);

        return (xenomorph, blackboard, cooldowns) -> {
            if (EntityCompat.isDying(xenomorph)) {
                return BehaviorResult.none();
            }

            EntityLivingBase currentTarget = blackboard.get(CommonBlackboardKeys.TARGET);
            if (currentTarget != null && !currentTarget.isEntityAlive()) {
                blackboard.set(CommonBlackboardKeys.TARGET, null);
                xenomorph.setAttackTarget(null);
                currentTarget = null;
            }

            Object goalType = blackboard.get(CommonBlackboardKeys.ACTIVE_GOAL_TYPE);
            if (goalType == null)
                goalType = AiGoalType.WANDER;

            XenoRole role = blackboard.get(AiKeys.XENO_ROLE);
            if (role == null)
                role = XenoRole.IDLE;

            if (xenomorph.isWrithing()) {
                return BehaviorResult.run(writhe, 126);
            }

            if (cooldowns.ready(CommonBlackboardKeys.DODGE_COOLDOWN) && dodge.hasIncomingProjectile(xenomorph)) {
                return BehaviorResult.run(dodge, 130);
            }

            {
                Integer fleeCooldownExpiry = blackboard.get(CommonBlackboardKeys.FIRE_FLEE_COOLDOWN);
                int currentTick = (int) xenomorph.world.getTotalWorldTime();
                boolean fleeOnCooldown = fleeCooldownExpiry != null && currentTick < fleeCooldownExpiry;

                if (!fleeOnCooldown) {
                    Float fireTolerance = blackboard.get(CommonBlackboardKeys.FIRE_TOLERANCE);
                    float fireToleranceVal = fireTolerance != null ? fireTolerance : 0f;
                    boolean hasNearbyFire = FleeFireAction.shouldFleefire(xenomorph, blackboard, cooldowns);

                    if (xenomorph.isBurning()) {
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

            if (fleeExplosive.hasNearbyExplosive(xenomorph)) {
                return BehaviorResult.run(fleeExplosive, 120);
            }

            boolean canRest = RecoverAction.canRest(xenomorph, cooldowns);

            if (canRest && RecoverAction.isCritical(xenomorph)) {
                return BehaviorResult.runEmergency(recover, 122);
            }

            if (CaptureHostAction.isHoldingHost(xenomorph)) {
                return BehaviorResult.run(captureHost, 112);
            }

            if (canRest && goalType == AiGoalType.RETREAT_TO_RESIN) {
                return BehaviorResult.run(recover, 90);
            }

            if (goalType == AiGoalType.LURE_TARGET) {
                BlockPos dest = blackboard.get(CommonBlackboardKeys.GOAL_DESTINATION);
                boolean pursuerCaughtUp = currentTarget != null
                    && currentTarget.isEntityAlive()
                    && TargetingUtils.isInAttackRange(xenomorph, currentTarget, 2.0D);
                if (dest != null && !pursuerCaughtUp) {
                    blackboard.set(CommonBlackboardKeys.DESTINATION, dest);
                    return BehaviorResult.run(destinationMove, 90);
                }
            }

            if (goalType == AiGoalType.VENT_TRAVERSAL) {
                BlockPos entrance = blackboard.get(AiKeys.VENT_ENTRANCE);
                BlockPos exit = blackboard.get(AiKeys.VENT_EXIT);
                if (entrance != null && exit != null) {
                    boolean arrivedAtEntrance = new BlockPos(xenomorph).distanceSq(entrance) <= VENT_ARRIVAL_RANGE_SQR;
                    if (!arrivedAtEntrance) {
                        BlockPos opening = VentCrawl.findOpening(xenomorph.world, entrance);
                        blackboard.set(CommonBlackboardKeys.DESTINATION, opening == null ? entrance : opening);
                        return BehaviorResult.run(destinationMove, 90);
                    }
                    return BehaviorResult.run(ventTraversal, 90);
                }
            }

            if (currentTarget == null && swim.needsShore(xenomorph)) {
                blackboard.remove(CommonBlackboardKeys.DESTINATION);
                return BehaviorResult.run(swim, 200);
            }

            if (
                goalType == AiGoalType.MIGRATE && currentTarget == null && xenomorph.isMigrating()
                    && !xenomorph.isInsideOfMaterial(Material.WATER) && !xenomorph.isInsideOfMaterial(Material.LAVA)
            ) {
                blackboard.remove(CommonBlackboardKeys.DESTINATION);
                return BehaviorResult.run(migrate, 111);
            }

            if (
                goalType == AiGoalType.RAID && currentTarget == null && xenomorph.getRaid() != null
                    && !xenomorph.isInsideOfMaterial(Material.WATER) && !xenomorph.isInsideOfMaterial(Material.LAVA)
            ) {
                blackboard.remove(CommonBlackboardKeys.DESTINATION);

                if (xenomorph.getRaid().isInfestation()) {
                    return BehaviorResult.run(infest, 110);
                }

                return BehaviorResult.run(raidMarch, 110);
            }

            if (
                goalType == AiGoalType.CAPTURE_HOST && cooldowns.ready(AiKeys.HOST_CAPTURE_PAUSE)
                    && !xenomorph.isInsideOfMaterial(Material.WATER) && !xenomorph.isInsideOfMaterial(Material.LAVA)
            ) {
                blackboard.remove(CommonBlackboardKeys.DESTINATION);
                return BehaviorResult.run(captureHost, 112);
            }

            if (
                goalType == AiGoalType.SEEK_DARKNESS
                    || (goalType == AiGoalType.AMBUSH_FROM_DARKNESS && currentTarget == null)
            ) {
                return BehaviorResult.run(wander, 11);
            }

            if (
                goalType == AiGoalType.EXPAND_HIVE && currentTarget == null
                    && !xenomorph.isInsideOfMaterial(Material.WATER) && !xenomorph.isInsideOfMaterial(Material.LAVA)
            ) {
                if (
                    isFounding(xenomorph, blackboard)
                        || !isWorthLeavingWork(xenomorph, blackboard, cooldowns, investigatedNoise)
                ) {
                    blackboard.remove(CommonBlackboardKeys.DESTINATION);
                    return BehaviorResult.run(buildHive, 9);
                }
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
                boolean targetIsFireUser = Boolean.TRUE.equals(
                    blackboard.get(CommonBlackboardKeys.TARGET_IS_FIRE_USER)
                );
                boolean fireDangerActive = FleeFireAction.isFireDangerActive(
                    blackboard,
                    (int) xenomorph.world.getTotalWorldTime()
                );
                double yGap = currentTarget.posY - xenomorph.posY;
                boolean canReachVert = Math.abs(yGap) <= 2.5D;
                boolean dangerTarget = ModTags.DANGER_ENTITIES.contains(currentTarget);
                boolean hasMeleeLOS = TargetingUtils.hasMeleeLineOfSight(xenomorph, currentTarget);
                boolean cannotGrab = ModTags.XENO_GRAB_BLACKLIST.contains(currentTarget);
                boolean inMeleeRange = TargetingUtils.isInAttackRange(xenomorph, currentTarget, 2.0D);
                boolean weakEnough = TargetingUtils.isWeakEnoughToGrab(currentTarget)
                    && !xenomorph.hasEscaped(currentTarget);
                boolean combatCoolsFree = cooldowns.ready("swipe_combo") && cooldowns.ready("tail_attack");
                boolean defending = goalType == AiGoalType.DEFEND_HIVE;

                if (snatch.canSnatch(xenomorph, currentTarget, blackboard)) {
                    return BehaviorResult.run(snatch, 121);
                }

                if (reveal.shouldReveal(xenomorph, currentTarget, defending)) {
                    return BehaviorResult.run(reveal, 26);
                }

                boolean holdingBack = !xenomorph.isInsideOfMaterial(Material.WATER)
                    && tactics.isHoldingBack(xenomorph, currentTarget, defending);

                if (!defending && tactics.isCuttingLights()) {
                    return BehaviorResult.run(cutLights, 27);
                }

                if (holdingBack) {
                    return BehaviorResult.run(stalk, 24);
                }

                if (
                    canReachVert && inMeleeRange && hasMeleeLOS && weakEnough && !dangerTarget && !cannotGrab
                        && TargetingUtils.isFacehuggerHost(currentTarget)
                        && cooldowns.ready(AiKeys.CARRY_FAILED_COOLDOWN)
                        && (defending || (cooldowns.ready(AiKeys.CARRY_COOLDOWN)
                            && cooldowns.ready(AiKeys.GRAB_COOLDOWN)
                            && cooldowns.ready("swipe_combo")))
                ) {
                    CombatVerdict verdict = evaluateCarryOrKill(xenomorph, blackboard);
                    if (verdict == CombatVerdict.CARRY) {
                        return BehaviorResult.run(carryToWeb, 115);
                    }
                }

                HiveMemory executionHive = blackboard.get(AiKeys.HIVE_MEMORY);
                boolean usefulAlive = executionHive != null
                    && executionHive.useFor(currentTarget, xenomorph.getUniqueID()) == HostQuota.Use.IMPREGNATE;

                if (
                    weakEnough && !dangerTarget && !cannotGrab && !usefulAlive && canReachVert && inMeleeRange
                        && hasMeleeLOS
                        && (defending || (cooldowns.ready(AiKeys.GRAB_COOLDOWN) && combatCoolsFree))
                        && xenomorph.getRNG().nextFloat() < CommonMod
                            .getConfig().entityConfigs.xenomorphConfigs.xenoExecuteChance
                ) {
                    return BehaviorResult.run(grabAndExecute, 120);
                }

                if (canReachVert && hasMeleeLOS) {
                    AttackProfile<XenomorphEntity, AiGoalType> chosenAttack = AttackSelector.select(
                        xenomorph,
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
                        && LungeAction.canLunge(xenomorph, currentTarget, cooldowns)
                        && cooldowns.ready("swipe_combo")
                        && !(targetIsFireUser && fireDangerActive)
                ) {
                    return BehaviorResult.run(lunge, 105);
                }

                if (
                    (goalType == AiGoalType.BREAK_OBSTACLE
                        && !blackboard.has(AiKeys.BREAK_TO_TARGET_EXHAUSTED))
                        || blackboard.has(AiKeys.BREAK_TO_TARGET_TRIGGER)
                ) {
                    return BehaviorResult.run(breakToTarget, 15);
                }

                if (goalType == AiGoalType.AMBUSH_TARGET) {
                    return BehaviorResult.run(moveToTargetAmbush, 18);
                }

                if (targetIsFireUser && fireDangerActive) {
                    return BehaviorResult.run(moveToTargetAmbush, 19);
                }

                if (role == XenoRole.STALKER) {
                    return BehaviorResult.run(moveToTargetAmbush, 19);
                }

                if (xenomorph.isInsideOfMaterial(Material.WATER) || xenomorph.isInsideOfMaterial(Material.LAVA)) {
                    return BehaviorResult.run(swim, 200);
                }

                return BehaviorResult.run(moveToTargetCombat, 20);
            }

            if (xenomorph.isInsideOfMaterial(Material.WATER) || xenomorph.isInsideOfMaterial(Material.LAVA)) {
                return BehaviorResult.run(swim, 200);
            }

            if (
                goalType == AiGoalType.KILL_LIGHTS
                    || (cooldowns.ready(AiKeys.LIGHT_SCAN_COOLDOWN)
                        && xenomorph.getRNG().nextFloat() < 0.9F)
            ) {
                return BehaviorResult.run(destroyLight, 10);
            }

            if (PatrolHiveAction.canPatrol(xenomorph, blackboard)) {
                return BehaviorResult.run(patrol, 10);
            }

            if (!cooldowns.isOnCooldown(CommonBlackboardKeys.PASSIVE_DECISION)) {
                cooldowns.set(CommonBlackboardKeys.PASSIVE_DECISION, 180);
                if (xenomorph.getRNG().nextFloat() < 0.65F) {
                    return BehaviorResult.run(wander, 10);
                }
                return BehaviorResult.run(idle, 8);
            }

            return BehaviorResult.run(idle, 8);
        };
    }

    private static boolean isFounding(XenomorphEntity xenomorph, Blackboard blackboard) {
        HiveMemory hive = blackboard.get(AiKeys.HIVE_MEMORY);
        return CommonMod.getConfig().nestBeforeHunting && hive != null
            && hive.isFounding(xenomorph.world.getTotalWorldTime());
    }

    private static boolean isWorthLeavingWork(
        XenomorphEntity xenomorph,
        Blackboard blackboard,
        CooldownTracker cooldowns,
        BlockPos[] investigatedNoise
    ) {
        BlockPos noise = blackboard.get(CommonBlackboardKeys.DESTINATION);

        if (noise == null) {
            return false;
        }

        if (noise.equals(investigatedNoise[0])) {
            return true;
        }

        if (
            cooldowns.isOnCooldown(AiKeys.HIVE_NOISE_COOLDOWN)
                || !xenomorph.hasHeardGunfire()
                    && noise.distanceSq(new BlockPos(xenomorph)) > BUILDER_HEARING_SQR
        ) {
            return false;
        }

        investigatedNoise[0] = noise;
        cooldowns.set(AiKeys.HIVE_NOISE_COOLDOWN, BUILDER_NOISE_COOLDOWN);
        return true;
    }

    private enum CombatVerdict {
        CARRY,
        KILL
    }

    private static CombatVerdict evaluateCarryOrKill(XenomorphEntity xenomorph, Blackboard blackboard) {
        HiveMemory memory = blackboard.get(AiKeys.HIVE_MEMORY);

        EntityLivingBase target = blackboard.get(CommonBlackboardKeys.TARGET);
        boolean wanted = memory != null && target != null
            && memory.useFor(target, xenomorph.getUniqueID()) == HostQuota.Use.IMPREGNATE;

        if (wanted) {
            return CombatVerdict.CARRY;
        }

        if (memory != null && memory.hasEnoughEggs()) {
            return CombatVerdict.KILL;
        }

        float configCarryChance = CommonMod.getConfig().entityConfigs.xenomorphConfigs.xenoCarryToResinChance;

        double webDistSq = Double.MAX_VALUE;
        if (memory != null) {
            Optional<BlockPos> nearest = memory.findNearestOwnedWebCross(
                xenomorph.world,
                new BlockPos(xenomorph),
                128.0D
            );
            if (nearest.isPresent())
                webDistSq = new BlockPos(xenomorph).distanceSq(nearest.get());
        }

        float carryChance = getCarryChance(webDistSq, configCarryChance);

        return xenomorph.getRNG().nextFloat() < carryChance ? CombatVerdict.CARRY : CombatVerdict.KILL;
    }

    private static float getCarryChance(double webDistSq, float configCarryChance) {
        float proximityBoost;
        if (webDistSq <= WEB_NEAR_SQ) {
            proximityBoost = 0.90f - (float) (webDistSq / WEB_NEAR_SQ) * 0.05f;
        } else if (webDistSq <= WEB_FAR_SQ) {
            double t = (webDistSq - WEB_NEAR_SQ) / (WEB_FAR_SQ - WEB_NEAR_SQ);
            proximityBoost = (0.90f - 0.05f) * (1f - (float) t);
        } else {
            proximityBoost = 0f;
        }

        return configCarryChance + (1f - configCarryChance) * proximityBoost;
    }
}
