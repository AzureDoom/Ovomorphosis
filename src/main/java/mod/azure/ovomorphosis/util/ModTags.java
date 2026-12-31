package mod.azure.ovomorphosis.util;

import mod.azure.ovomorphosis.tags.BlockTag;
import mod.azure.ovomorphosis.tags.EffectTag;
import mod.azure.ovomorphosis.tags.EntityTag;
import mod.azure.ovomorphosis.tags.ItemTag;

public final class ModTags {

    public static final BlockTag RESIN = new BlockTag("resin");

    public static final BlockTag WEAK_BLOCKS = new BlockTag("weak_blocks");

    public static final BlockTag SEE_THROUGH = new BlockTag("see_through");

    public static final BlockTag HIVE_DIGGABLE = new BlockTag("hive_diggable");

    public static final BlockTag VENT_BLOCKS = new BlockTag("vent_blocks");

    public static final BlockTag DANGER_BLOCKS = new BlockTag("danger_blocks");

    public static final BlockTag FIRE_BLOCKS = new BlockTag("fire_blocks");

    public static final BlockTag OPENABLE_DOORS = new BlockTag("openable_doors");

    public static final BlockTag ACID_RESISTANT_BLOCKS = new BlockTag("acid_resistant");

    public static final EntityTag DANGER_ENTITIES = new EntityTag("danger_entities");

    public static final EntityTag ACID_RESISTANT_ENTITIES = new EntityTag("acid_resistant_entities");

    public static final EntityTag FACEHUGGER_BLACKLIST = new EntityTag("facehugger_blacklist");

    public static final EntityTag BIG_ANIMAL_HOSTS = new EntityTag("big_animal_hosts");

    public static final EntityTag STATIC_HEAD_HOSTS = new EntityTag("static_head_hosts");

    public static final EntityTag XENO_GRAB_BLACKLIST = new EntityTag("xeno_grab_blacklist");

    public static final EntityTag XENOMORPH_HOST = new EntityTag("xenomorph_host");

    public static final EntityTag RUNNER_HOST = new EntityTag("runner_host");

    public static final EntityTag MOTION_TRACKABLE = new EntityTag("motion_trackable");

    public static final EntityTag TRAVELS_IN_GROUPS = new EntityTag("travels_in_groups");

    public static final EntityTag SCANNER_BLACKLIST = new EntityTag("scanner_blacklist");

    public static final EntityTag HIVE_ENEMIES = new EntityTag("hive_enemies");

    public static final EntityTag TARGET_BLACKLIST = new EntityTag("target_blacklist");

    public static final EntityTag UNDEAD = new EntityTag("undead");

    public static final EffectTag REMOVABLE_EFFECTS = new EffectTag("removable_effects");

    public static final ItemTag HEAVY_WEAPONS = new ItemTag("heavy_weapons");

    public static final ItemTag LOUD_WEAPONS = new ItemTag("loud_weapons");

    public static final ItemTag SUPPRESSED_WEAPONS = new ItemTag("suppressed_weapons");

    public static final ItemTag BURSTER_FOOD = new ItemTag("burster_foods");

    public static final ItemTag FACEHUGGER_BLOCKING_HELMETS = new ItemTag("facehugger_blocking_helmets");

    public static final ItemTag POTIONS = new ItemTag("potions");

    public static final BlockTag LOGS = new BlockTag("logs");

    public static final BlockTag DANGER_FLUIDS = new BlockTag("danger_fluids");

    private ModTags() {}

    public static void init() {}
}
