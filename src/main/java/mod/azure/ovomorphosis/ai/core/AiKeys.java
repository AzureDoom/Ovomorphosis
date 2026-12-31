package mod.azure.ovomorphosis.ai.core;

import com.azure.azurecortex.api.blackboard.BlackboardKey;
import net.minecraft.util.math.BlockPos;

import mod.azure.ovomorphosis.ai.roles.XenoRole;
import mod.azure.ovomorphosis.ai.util.HiveMemory;

public final class AiKeys {

    private AiKeys() {}

    public static final String GRAB_COOLDOWN = "grab_cooldown";

    public static final BlackboardKey<Boolean> TARGET_IS_VALID_HOST = BlackboardKey.of(
        "target_is_valid_host",
        Boolean.class
    );

    public static final BlackboardKey<Boolean> TARGET_IS_TOO_DANGEROUS_TO_GRAB = BlackboardKey.of(
        "target_is_too_dangerous_to_grab",
        Boolean.class
    );

    public static final String IGNORED_FOOD = "burster_ignored_food";

    public static final String HIVE_BUILD_COOLDOWN = "hive_build_cooldown";

    public static final String HIVE_NOISE_COOLDOWN = "hive_noise_cooldown";

    public static final String CARRY_COOLDOWN = "carry_cooldown";

    public static final String CARRY_FAILED_COOLDOWN = "carry_failed_cooldown";

    public static final String HOST_SEARCH_COOLDOWN = "host_search_cooldown";

    public static final String HOST_CAPTURE_PAUSE = "host_capture_pause";

    public static final String CORNERED_COOLDOWN = "cornered_cooldown";

    public static final String LIGHT_SCAN_COOLDOWN = "light_scan_cooldown";

    public static final BlackboardKey<BlockPos> FIRE_SCAN_RESULT = BlackboardKey.of(
        "fire_scan_result",
        BlockPos.class
    );

    public static final String FIRE_SCAN_COOLDOWN = "fire_scan_cooldown";

    public static final String LURE_COOLDOWN = "lure_cooldown";

    public static final BlackboardKey<BlockPos> VENT_ENTRANCE = BlackboardKey.of("vent_entrance", BlockPos.class);

    public static final BlackboardKey<BlockPos> VENT_EXIT = BlackboardKey.of("vent_exit", BlockPos.class);

    public static final String VENT_TRAVERSAL_COOLDOWN = "vent_traversal_cooldown";

    public static final BlackboardKey<BlockPos> LAST_VENT_ENTRANCE = BlackboardKey.of(
        "last_vent_entrance",
        BlockPos.class
    );

    public static final BlackboardKey<BlockPos> LAST_VENT_EXIT = BlackboardKey.of("last_vent_exit", BlockPos.class);

    public static final String VENT_REPEAT_COOLDOWN = "vent_repeat_cooldown";

    public static final String VENT_SYNC_COOLDOWN = "vent_sync_cooldown";

    public static final String HIVE_SYNC_COOLDOWN = "hive_sync_cooldown";

    public static final BlackboardKey<HiveMemory> HIVE_MEMORY = BlackboardKey.of("hive_memory", HiveMemory.class);

    public static final BlackboardKey<Integer> HIVE_STUCK_STREAK = BlackboardKey.of(
        "hive_stuck_streak",
        Integer.class
    );

    public static final BlackboardKey<Integer> HIVE_STUCK_LAST_FAIL_TICK = BlackboardKey.of(
        "hive_stuck_last_fail_tick",
        Integer.class
    );

    public static final BlackboardKey<Boolean> TARGET_IS_NEAR_HIVE = BlackboardKey.of(
        "target_is_near_hive",
        Boolean.class
    );

    public static final BlackboardKey<XenoRole> XENO_ROLE = BlackboardKey.of("xeno_role", XenoRole.class);

    public static final BlackboardKey<Boolean> BREAK_TO_TARGET_TRIGGER = BlackboardKey.of(
        "break_to_target_trigger",
        Boolean.class
    );

    public static final BlackboardKey<BlockPos> BREAK_TO_TARGET_SCAN = BlackboardKey.of(
        "break_to_target_scan",
        BlockPos.class
    );

    public static final String BREAK_TO_TARGET_SCAN_COOLDOWN = "break_to_target_scan_cooldown";

    public static final BlackboardKey<Boolean> BREAK_TO_TARGET_EXHAUSTED = BlackboardKey.of(
        "break_to_target_exhausted",
        Boolean.class
    );

    public static final String RUNNER_SLEEP_COOLDOWN = "runner_sleep_cooldown";
}
