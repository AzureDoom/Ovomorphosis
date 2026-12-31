package mod.azure.ovomorphosis.entities.ovomorph;

import com.azure.azurecortex.api.behavior.BehaviorNode;
import com.azure.azurecortex.api.behavior.BehaviorResult;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import net.minecraft.entity.EntityLivingBase;

import mod.azure.ovomorphosis.ai.actions.IdleAction;
import mod.azure.ovomorphosis.ai.actions.ovomorph.HatchFacehuggerAction;
import mod.azure.ovomorphosis.ai.goap.AiGoalType;

public class OvomorphTree {

    public static BehaviorNode<OvomorphEntity, AiGoalType> create() {
        HatchFacehuggerAction<AiGoalType> hatch = new HatchFacehuggerAction<AiGoalType>();
        IdleAction<OvomorphEntity, AiGoalType> idle = new IdleAction<OvomorphEntity, AiGoalType>(40, 100, 1);

        return (egg, blackboard, cooldowns) -> {
            if (egg.getEggState() == EggStates.HATCHED.ordinal() || !egg.hasFacehugger()) {
                return BehaviorResult.run(idle, 5);
            }

            EntityLivingBase host = blackboard.get(CommonBlackboardKeys.TARGET);
            if (
                egg.getEggState() == EggStates.HATCHING.ordinal()
                    || (host != null && host.isEntityAlive())
            ) {
                egg.setEggState(EggStates.HATCHING.ordinal());
                return BehaviorResult.run(hatch, 100);
            }

            return BehaviorResult.run(idle, 5);
        };
    }
}
