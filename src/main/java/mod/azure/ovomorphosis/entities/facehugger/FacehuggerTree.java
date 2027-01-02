package mod.azure.ovomorphosis.entities.facehugger;

import com.azure.azurecortex.api.behavior.BehaviorNode;
import com.azure.azurecortex.api.behavior.BehaviorResult;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.goap.PlannedGoal;
import com.azure.azurecortex.util.McCompat;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.math.BlockPos;

import mod.azure.ovomorphosis.ai.actions.*;
import mod.azure.ovomorphosis.ai.actions.FleeFireAction;
import mod.azure.ovomorphosis.ai.actions.IdleAction;
import mod.azure.ovomorphosis.ai.actions.MoveToDestinationAction;
import mod.azure.ovomorphosis.ai.actions.SwimAction;
import mod.azure.ovomorphosis.ai.actions.WanderAction;
import mod.azure.ovomorphosis.ai.actions.facehugger.LeapAndAttachAction;
import mod.azure.ovomorphosis.ai.actions.facehugger.RetreatAndHideAction;
import mod.azure.ovomorphosis.ai.actions.xenomorph.WritheAction;
import mod.azure.ovomorphosis.ai.goap.AiGoalType;
import mod.azure.ovomorphosis.ai.util.TargetingUtils;
import mod.azure.ovomorphosis.registry.SoundRegistry;
import mod.azure.ovomorphosis.util.VecCompat;

public class FacehuggerTree {

    private static final float CRITICAL_HEALTH_FRACTION = 0.15f;

    public static BehaviorNode<FacehuggerEntity, AiGoalType> create() {
        WanderAction<FacehuggerEntity, AiGoalType> wander = new WanderAction<FacehuggerEntity, AiGoalType>(
            0.09D,
            9,
            6.0D,
            60,
            160
        );

        IdleAction<FacehuggerEntity, AiGoalType> idle = new IdleAction<FacehuggerEntity, AiGoalType>(40, 100, 1);

        MoveToDestinationAction<FacehuggerEntity, AiGoalType> moveToDestination =
            new MoveToDestinationAction<FacehuggerEntity, AiGoalType>(
                0.6D,
                0.24D,
                10
            );

        LeapAndAttachAction<FacehuggerEntity, AiGoalType> leapAndAttach =
            new LeapAndAttachAction<FacehuggerEntity, AiGoalType>();
        RetreatAndHideAction<AiGoalType> retreatAndHide = new RetreatAndHideAction<AiGoalType>();
        SwimAction<FacehuggerEntity, AiGoalType> swim = new SwimAction<FacehuggerEntity, AiGoalType>(200);
        FleeFireAction<FacehuggerEntity, AiGoalType> fleeFire = new FleeFireAction<FacehuggerEntity, AiGoalType>(110);
        WritheAction<FacehuggerEntity, AiGoalType> writhe = new WritheAction<FacehuggerEntity, AiGoalType>(
            111,
            () -> SoundRegistry.FACEHUGGER_HURT,
            1.1F,
            x -> x.setWindingUp(false)
        );

        return (facehugger, blackboard, cooldowns) -> {

            if (facehugger.isInfertile() || !facehugger.isEntityAlive()) {
                return BehaviorResult.run(idle, 5);
            }

            if (facehugger.isAttachedToHost()) {
                return BehaviorResult.run(leapAndAttach, 30);
            }

            if (WritheAction.shouldWrithe(facehugger, blackboard, cooldowns)) {
                return BehaviorResult.run(writhe, 111);
            }

            if (FleeFireAction.shouldFleefire(facehugger, blackboard, cooldowns) || facehugger.isBurning()) {
                return BehaviorResult.run(fleeFire, fleeFire.priority());
            }

            if (
                facehugger.getMaxHealth() > 0f
                    && facehugger.getHealth() <= facehugger.getMaxHealth() * CRITICAL_HEALTH_FRACTION
            ) {
                BlockPos haven = FacehuggerGoalPlanner.findHidePosition(facehugger);
                if (haven != null) {
                    blackboard.set(CommonBlackboardKeys.GOAL_DESTINATION, haven);
                    return BehaviorResult.runEmergency(retreatAndHide, 108);
                }
            }

            if (facehugger.isInWater() || facehugger.isInLava()) {
                return BehaviorResult.run(swim, 200);
            }

            @SuppressWarnings("unchecked")
            PlannedGoal<FacehuggerEntity, AiGoalType> goal = (PlannedGoal<FacehuggerEntity, AiGoalType>) blackboard.get(
                CommonBlackboardKeys.ACTIVE_GOAL
            );
            AiGoalType goalType = goal != null ? goal.type() : AiGoalType.NONE;

            switch (goalType) {
                case INFECT_HOST: {
                    EntityLivingBase target = blackboard.get(CommonBlackboardKeys.TARGET);
                    if (target == null) {
                        target = resolveFallbackTarget(facehugger, goal);
                    }

                    if (target != null && target.isEntityAlive()) {
                        double distSq = facehugger.getDistanceSq(target);

                        boolean isLeaping = !facehugger.onGround && !facehugger.isClinging();
                        boolean canLeapFromWall = facehugger.isOffFloor()
                            && TargetingUtils.hasMeleeLineOfSight(facehugger, target);

                        if (distSq <= 1.25 * 1.25 || (isLeaping || canLeapFromWall) && distSq <= 4.0 * 4.0) {
                            return BehaviorResult.run(leapAndAttach, 30);
                        }
                        blackboard.set(CommonBlackboardKeys.DESTINATION, new BlockPos(target));
                        return BehaviorResult.run(moveToDestination, 10);
                    }

                    return BehaviorResult.run(idle, 8);
                }
                case STALK_HOST: {
                    EntityLivingBase target = blackboard.get(CommonBlackboardKeys.TARGET);
                    if (target == null) {
                        target = resolveFallbackTarget(facehugger, goal);
                    }

                    if (target != null && target.isEntityAlive()) {
                        double distSq = facehugger.getDistanceSq(target);

                        if (distSq <= 8.0 * 8.0) {
                            double angle = (facehugger.world.getTotalWorldTime() * 0.03)
                                + (facehugger.getEntityId() * 1.3);
                            double radius = 4.5;
                            double tx = target.posX + Math.cos(angle) * radius;
                            double tz = target.posZ + Math.sin(angle) * radius;
                            BlockPos circlePos = new BlockPos(tx, target.posY, tz);
                            IBlockState circleState = facehugger.world.getBlockState(circlePos);
                            IBlockState circleAboveState = facehugger.world.getBlockState(circlePos.up());
                            boolean circleIsOpen = McCompat.hasNoCollision(facehugger.world, circlePos, circleState)
                                && McCompat.hasNoCollision(facehugger.world, circlePos.up(), circleAboveState);
                            boolean circleIsReachable = circleIsOpen
                                && VecCompat.clip(
                                    facehugger.world,
                                    facehugger.getPositionVector(),
                                    McCompat.atBottomCenterOf(circlePos)
                                ) == null;

                            if (circleIsReachable) {
                                blackboard.set(CommonBlackboardKeys.DESTINATION, circlePos);
                                return BehaviorResult.run(moveToDestination, 20);
                            }
                        }

                        blackboard.set(CommonBlackboardKeys.DESTINATION, new BlockPos(target));
                        return BehaviorResult.run(moveToDestination, 10);
                    }

                    BlockPos dest = blackboard.get(CommonBlackboardKeys.GOAL_DESTINATION);
                    if (dest != null) {
                        blackboard.set(CommonBlackboardKeys.DESTINATION, dest);
                        return BehaviorResult.run(moveToDestination, 10);
                    }

                    return BehaviorResult.run(idle, 8);
                }
                case RETREAT_AND_HIDE:
                    return BehaviorResult.run(retreatAndHide, retreatAndHide.priority());
                case WANDER: {
                    BlockPos dest = blackboard.get(CommonBlackboardKeys.DESTINATION);
                    if (dest != null) {
                        return BehaviorResult.run(moveToDestination, 10);
                    }
                    return BehaviorResult.run(wander, 9);
                }
                default:
                    if (!cooldowns.isOnCooldown(CommonBlackboardKeys.PASSIVE_DECISION)) {
                        cooldowns.set(CommonBlackboardKeys.PASSIVE_DECISION, 180);
                        if (facehugger.getRNG().nextFloat() < 0.1F) {
                            return BehaviorResult.run(wander, 9);
                        }
                    }
                    return BehaviorResult.run(idle, 8);
            }
        };
    }

    private static EntityLivingBase resolveFallbackTarget(
        FacehuggerEntity facehugger,
        PlannedGoal<FacehuggerEntity, AiGoalType> goal
    ) {
        if (goal == null)
            return null;

        return goal.target()
            .filter(Entity::isEntityAlive)
            .filter(t -> TargetingUtils.faceHuggerTest(facehugger, t))
            .orElse(null);
    }
}
