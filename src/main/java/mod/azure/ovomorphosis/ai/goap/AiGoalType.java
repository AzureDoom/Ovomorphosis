package mod.azure.ovomorphosis.ai.goap;

import com.azure.azurecortex.api.goal.Goal;

public enum AiGoalType implements Goal {

    NONE,

    SURVIVE,
    INVESTIGATE,
    WANDER,

    INFECT_HOST,
    STALK_HOST,
    RETREAT_AND_HIDE,

    FIND_FOOD,
    HIDE,
    GROW_SAFE,

    HUNT_TARGET,
    AMBUSH_TARGET,
    CAPTURE_HOST,
    RAID,
    MIGRATE,
    EXPAND_HIVE,
    KILL_LIGHTS,
    DEFEND_HIVE,
    RETREAT_TO_RESIN,
    SEEK_DARKNESS,
    AMBUSH_FROM_DARKNESS,
    LURE_TARGET,
    VENT_TRAVERSAL,
    BREAK_OBSTACLE;

    @Override
    public boolean isNone() {
        return this == NONE;
    }
}
