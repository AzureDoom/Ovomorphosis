package mod.azure.ovomorphosis.entities.chestburster;

import com.azure.azurecortex.api.behavior.BehaviorNode;
import com.azure.azurecortex.api.behavior.BehaviorResult;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.goap.PlannedGoal;
import net.minecraft.entity.EntityLivingBase;

import mod.azure.ovomorphosis.ai.actions.*;
import mod.azure.ovomorphosis.ai.actions.ExplosiveFleeAction;
import mod.azure.ovomorphosis.ai.actions.FleeAction;
import mod.azure.ovomorphosis.ai.actions.FleeFireAction;
import mod.azure.ovomorphosis.ai.actions.IdleAction;
import mod.azure.ovomorphosis.ai.actions.SwimAction;
import mod.azure.ovomorphosis.ai.actions.WanderAction;
import mod.azure.ovomorphosis.ai.actions.chestburster.EatFoodAction;
import mod.azure.ovomorphosis.ai.goap.AiGoalType;

public class ChestbursterTree {

    public static BehaviorNode<ChestbursterEntity, AiGoalType> create(EatFoodAction<AiGoalType> eatAction) {
        IdleAction<ChestbursterEntity, AiGoalType> idle = new IdleAction<ChestbursterEntity, AiGoalType>(40, 100, 1);

        WanderAction<ChestbursterEntity, AiGoalType> wander = new WanderAction<ChestbursterEntity, AiGoalType>(
            0.1D,
            9,
            6.0D,
            60,
            160,
            true
        );

        FleeAction<ChestbursterEntity, AiGoalType> flee = new FleeAction<ChestbursterEntity, AiGoalType>(
            0.18D,
            20,
            70
        );

        ExplosiveFleeAction<ChestbursterEntity, AiGoalType> fleeExplosive =
            new ExplosiveFleeAction<ChestbursterEntity, AiGoalType>(
                0.18D,
                10,
                20,
                120
            );

        FleeFireAction<ChestbursterEntity, AiGoalType> fleeFire = new FleeFireAction<ChestbursterEntity, AiGoalType>(
            110
        );

        SwimAction<ChestbursterEntity, AiGoalType> swim = new SwimAction<ChestbursterEntity, AiGoalType>(200);

        return (chestburster, blackboard, cooldowns) -> {

            if (fleeExplosive.hasNearbyExplosive(chestburster)) {
                return BehaviorResult.run(fleeExplosive, 120);
            }

            if (FleeFireAction.shouldFleefire(chestburster, blackboard, cooldowns) || chestburster.isBurning()) {
                return BehaviorResult.run(fleeFire, fleeFire.priority());
            }

            if (chestburster.isInWater() || chestburster.isInLava()) {
                return BehaviorResult.run(swim, 200);
            }

            @SuppressWarnings("unchecked")
            PlannedGoal<ChestbursterEntity, AiGoalType> goal = (PlannedGoal<ChestbursterEntity, AiGoalType>) blackboard
                .get(CommonBlackboardKeys.ACTIVE_GOAL);
            AiGoalType goalType = goal != null ? goal.type() : AiGoalType.NONE;

            switch (goalType) {
                case HIDE: {
                    EntityLivingBase threat = blackboard.get(CommonBlackboardKeys.TARGET);
                    if (threat != null && threat.isEntityAlive()) {
                        return BehaviorResult.run(flee, flee.priority());
                    }
                    return BehaviorResult.run(idle, 8);
                }
                case FIND_FOOD:
                    if (eatAction.canStart(chestburster, blackboard)) {
                        return BehaviorResult.run(eatAction, eatAction.priority());
                    }
                    return BehaviorResult.run(idle, 8);
                default:
                    if (!cooldowns.isOnCooldown(CommonBlackboardKeys.PASSIVE_DECISION)) {
                        cooldowns.set(CommonBlackboardKeys.PASSIVE_DECISION, 180);
                        if (chestburster.getRNG().nextFloat() < 0.65F) {
                            return BehaviorResult.run(wander, 10);
                        }
                        return BehaviorResult.run(idle, 8);
                    }

                    return BehaviorResult.run(idle, 8);
            }
        };
    }
}
