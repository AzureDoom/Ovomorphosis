package mod.azure.ovomorphosis.config;

import net.minecraftforge.common.config.Config;

public class OvomorphosisConfig {

    @Config.Comment("Enable Incremental Pathfinding")
    public boolean enableIncrementalPathfinding = true;

    @Config.Comment("Incremental Pathfinding Node Budget")
    @Config.RangeInt(min = 25)
    public int incrementalPathfindingNodeBudget = 300;

    @Config.Comment("Total Eggmorph Ticks")
    @Config.RangeDouble(min = 1200.0D)
    public float eggmorphTotalTicks = 1200;

    @Config.Comment("Min Infection Ticks")
    @Config.RangeInt(min = 2400)
    public int infectionMinTicks = 2400;

    @Config.Comment("Max Infection Ticks")
    @Config.RangeInt(min = 6000)
    public int infectionMaxTicks = 6000;

    @Config.Comment("Max Hive Structure Blocks")
    @Config.RangeInt(min = 0)
    public int maxHiveStructureBlocks = 4000;

    @Config.Comment("Hive Blocks Per Swing")
    @Config.RangeInt(min = 1, max = 16)
    public int hiveBlocksPerSwing = 4;

    @Config.Comment("Hive Ticks Between Swings")
    @Config.RangeInt(min = 0, max = 100)
    public int hiveTicksBetweenSwings = 2;

    @Config.Comment("Hive Depth")
    @Config.RangeInt(min = 0, max = 96)
    public int hiveDepth = 44;

    @Config.Comment("Hive Target Eggs")
    @Config.RangeInt(min = 0)
    public int hiveTargetEggs = 4;

    @Config.Comment("Hive Extra Eggs Per Xenomorph")
    @Config.RangeInt(min = 0, max = 8)
    public int hiveEggsPerXenomorph = 1;

    @Config.Comment("Hive Target Xenomorph Population")
    @Config.RangeInt(min = 0)
    public int hiveTargetPopulation = 8;

    @Config.Comment("Hive Host Search Range")
    @Config.RangeInt(min = 8, max = 96)
    public int hiveHostSearchRange = 48;

    @Config.Comment("Full Hives Raid Players")
    public boolean hiveRaids = true;

    @Config.Comment("Xenomorphs per Raid")
    @Config.RangeInt(min = 1, max = 16)
    public int hiveRaidSize = 4;

    @Config.Comment("Hive Raid Range")
    @Config.RangeInt(min = 32, max = 256)
    public int hiveRaidRange = 128;

    @Config.Comment("Ticks Between Hive Raids")
    @Config.RangeInt(min = 1200)
    public int hiveRaidCooldown = 24000;

    @Config.Comment("Extra Raiders After Failed Raids")
    @Config.RangeInt(min = 0, max = 8)
    public int hiveRaidMaxLevel = 4;

    @Config.Comment("Hives Retaliate When Attacked")
    public boolean hiveRetaliation = true;

    @Config.Comment("Hives Abduct Hosts at Night")
    public boolean hiveAbductions = true;

    @Config.Comment("Hive Abduction Range")
    @Config.RangeInt(min = 32, max = 160)
    public int hiveAbductionRange = 96;

    @Config.Comment("Ticks Between Hive Abductions")
    @Config.RangeInt(min = 1200)
    public int hiveAbductionCooldown = 24000;

    @Config.Comment("Ruined Hives Relocate")
    public boolean hiveMigration = true;

    @Config.Comment("Hives Infest Player Bases")
    public boolean hiveInfestations = true;

    @Config.Comment("Ticks Between Base Infestations")
    @Config.RangeInt(min = 6000)
    public int hiveInfestationCooldown = 72000;

    @Config.Comment("Xenomorphs and Runners Open Doors")
    public boolean aliensOpenDoors = true;

    @Config.Comment("Grab Targets Only Below This Health (0.5 = 50%)")
    @Config.RangeDouble(min = 0.0D, max = 1.0D)
    public float grabMaxHealthFraction = 0.5F;

    @Config.Comment("Grab Health Limit Applies to Passive Mobs")
    public boolean grabHealthAppliesToPassiveMobs = false;

    @Config.Comment("Lone Aliens Avoid Heavily Armed Targets")
    public boolean aliensAvoidArmedTargets = true;

    @Config.Comment("Aliens Needed to Rush an Armed Target")
    @Config.RangeInt(min = 1, max = 16)
    public int aliensPackSize = 3;

    @Config.Comment("Alien Call for Help Range")
    @Config.RangeInt(min = 0, max = 64)
    public int aliensCallRange = 32;

    @Config.Comment("Melee Damage That Counts as Heavily Armed")
    @Config.RangeDouble(min = 0.0D)
    public double heavyWeaponDamage = 10.0D;

    @Config.Comment("Resting Aliens Hide in the Resin")
    public boolean aliensHideInHive = true;

    @Config.Comment("Hidden Alien Wake Range")
    @Config.RangeInt(min = 1, max = 32)
    public int hidingWakeRange = 6;

    @Config.Comment("Aliens Snatch Lone, Weakened Targets Into Vents")
    public boolean aliensSnatchVictims = true;

    @Config.Comment("Alien Packs Cut the Lights Before Rushing")
    public boolean aliensCutLights = true;

    @Config.Comment("Aliens Pick Off Stragglers")
    public boolean aliensPickOffStragglers = true;

    @Config.Comment("Hives Avoid Places Where Aliens Keep Dying")
    public boolean aliensLearnDefences = true;

    @Config.Comment("Xenomorphs Found Their Nest Before Fighting Hostile Mobs")
    public boolean nestBeforeHunting = true;

    @Config.Comment("Xenomorphs and Runners See and Smash Through Glass")
    public boolean aliensSeeThroughGlass = true;

    @Config.Comment("Max Chunks Kept Loaded by Infected Hosts")
    @Config.RangeInt(min = 0, max = 1024)
    public int maxInfectionChunks = 64;

    @Config.Comment("Log Hive and Infection Diagnostics")
    public boolean hiveDiagnostics = false;

    @Config.Comment("Gunfire Hearing Range")
    @Config.RangeInt(min = 0, max = 256)
    public int gunfireRange = 96;

    @Config.Comment("Suppressed Gunfire Hearing Range")
    @Config.RangeInt(min = 0, max = 256)
    public int suppressedGunfireRange = 12;

    @Config.Comment("Slow Reveal Chance")
    @Config.RangeDouble(min = 0.0D, max = 1.0D)
    public float slowRevealChance = 0.35F;

    @Config.Comment("Chestbursters Shed Their Skin")
    public boolean chestburstersShedSkin = true;

    @Config.Comment("Grabbed Players Can Struggle Free")
    public boolean playersCanStruggle = true;

    @Config.Comment("Struggle Difficulty")
    @Config.RangeDouble(min = 0.1D, max = 5.0D)
    public double struggleDifficulty = 1.0D;

    @Config.Comment("Acid Style")
    public AcidStyle acidStyle = AcidStyle.SPLATTER;

    @Config.Comment("Enable Acid Block Breaking")
    public boolean enableAcidBlockBreaking = true;

    @Config.Comment("Enable Acid Item Breaking")
    public boolean enableAcidItemBreaking = true;

    @Config.Comment("Acid Destroy Speed Multiplier")
    @Config.RangeInt(min = 1)
    public int acidDestroySpeedMultiplier = 3;

    @Config.Comment("Item Configs")
    public ItemConfigs itemConfigs = new ItemConfigs();

    public static class ItemConfigs {

        @Config.Comment("Disable Infection Scanner Time Output")
        public boolean disableInfectionScannerTimeOutput = false;

        @Config.Comment("Infection Scanner Sound Volume")
        @Config.RangeDouble(min = 0.0D)
        public float infectionScannerSoundVolume = 0.4F;
    }

    @Config.Comment("Block Configs")
    public BlockConfigs blockConfigs = new BlockConfigs();

    public static class BlockConfigs {

        @Config.Comment("Enable Resin Block Ticks")
        public boolean enableResinBlockTicking = true;

        @Config.Comment("Enable Smoke on Resin burning")
        public boolean enableSmokeResinBurning = true;
    }

    @Config.Comment("Entity Configs")
    public EntityConfigs entityConfigs = new EntityConfigs();

    public static class EntityConfigs {

        @Config.Comment("Ovomorph Configs")
        public OvomorphConfigs ovomorphConfigs = new OvomorphConfigs();

        public static class OvomorphConfigs {

            @Config.Comment("Ovomorph Health")
            @Config.RangeDouble(min = 0.0D)
            public double ovomorphHealth = 10.0D;

            @Config.Comment("Ovomorph Armor")
            @Config.RangeDouble(min = 0.0D)
            public double ovomorphArmor = 1.0D;

            @Config.Comment("Ovomorph Armor Toughness")
            @Config.RangeDouble(min = 0.0D)
            public double ovomorphArmorToughness = 0.0D;

            @Config.Comment("Ovomorph Knockback Resistance")
            @Config.RangeDouble(min = 0.0D)
            public double ovomorphKnockbackRes = 0.0D;

            @Config.Comment("Ovomorph Search Range")
            @Config.RangeDouble(min = 0.0D)
            public double ovomorphSearchRange = 6D;
        }

        @Config.Comment("Facehugger Configs")
        public FacehuggerConfigs facehuggerConfigs = new FacehuggerConfigs();

        public static class FacehuggerConfigs {

            @Config.Comment("Facehugger Health")
            @Config.RangeDouble(min = 0.0D)
            public double facehuggerHealth = 20.0D;

            @Config.Comment("Facehugger Armor")
            @Config.RangeDouble(min = 0.0D)
            public double facehuggerArmor = 1.0D;

            @Config.Comment("Facehugger Armor Toughness")
            @Config.RangeDouble(min = 0.0D)
            public double facehuggerArmorToughness = 0.0D;

            @Config.Comment("Facehugger Knockback Resistance")
            @Config.RangeDouble(min = 0.0D)
            public double facehuggerKnockbackRes = 0.0D;

            @Config.Comment("Max Facehugger Attach Ticks")
            @Config.RangeDouble(min = 1200.0D)
            public float facehuggerAttachMaxTicks = 1200;
        }

        @Config.Comment("Chestburster Configs")
        public ChestbursterConfigs chestbursterConfigs = new ChestbursterConfigs();

        public static class ChestbursterConfigs {

            @Config.Comment("Chestburster Health")
            @Config.RangeDouble(min = 0.0D)
            public double chestbursterHealth = 30.0D;

            @Config.Comment("Chestburster Armor")
            @Config.RangeDouble(min = 0.0D)
            public double chestbursterArmor = 1.0D;

            @Config.Comment("Chestburster Armor Toughness")
            @Config.RangeDouble(min = 0.0D)
            public double chestbursterArmorToughness = 0.0D;

            @Config.Comment("Chestburster Knockback Resistance")
            @Config.RangeDouble(min = 0.0D)
            public double chestbursterKnockbackRes = 0.0D;

            @Config.Comment("Chestburster Food Growth Value")
            @Config.RangeDouble(min = 1.0D)
            public float chestbursterFoodGrowthValue = 10;
        }

        @Config.Comment("Xenomorph Configs")
        public XenomorphConfigs xenomorphConfigs = new XenomorphConfigs();

        public static class XenomorphConfigs {

            @Config.Comment("Xenomorph Health")
            @Config.RangeDouble(min = 0.0D)
            public double xenoHealth = 100.0D;

            @Config.Comment("Xenomorph Armor")
            @Config.RangeDouble(min = 0.0D)
            public double xenoArmor = 10.0D;

            @Config.Comment("Xenomorph Armor Toughness")
            @Config.RangeDouble(min = 0.0D)
            public double xenoArmorToughness = 3.0D;

            @Config.Comment("Xenomorph Knockback Resistance")
            @Config.RangeDouble(min = 0.0D)
            public double xenoKnockbackRes = 1.0D;

            @Config.Comment("Xenomorph Attack Damage")
            @Config.RangeDouble(min = 0.0D)
            public double xenoAttackDamage = 6.0D;

            @Config.Comment("Xenomorph Hostile Range")
            @Config.RangeDouble(min = 0.0D)
            public double xenoHostileRange = 32.0D;

            @Config.Comment("Xenomorph Execute Chance")
            @Config.RangeDouble(min = 0.0D)
            public float xenoExecuteChance = 0.25F;

            @Config.Comment("Xenomorph Carry to Resin Chance")
            @Config.RangeDouble(min = 0.0D)
            public float xenoCarryToResinChance = 0.08F;

            @Config.Comment("Enable Xenomorph Rare Item Slapping")
            public boolean enableXenomorphItemSlap = true;

        }

        @Config.Comment("Runner Configs")
        public RunnerConfigs runnerConfigs = new RunnerConfigs();

        public static class RunnerConfigs {

            @Config.Comment("Runner Health")
            @Config.RangeDouble(min = 0.0D)
            public double runnerHealth = 100.0D;

            @Config.Comment("Runner Armor")
            @Config.RangeDouble(min = 0.0D)
            public double runnerArmor = 10.0D;

            @Config.Comment("Runner Armor Toughness")
            @Config.RangeDouble(min = 0.0D)
            public double runnerArmorToughness = 3.0D;

            @Config.Comment("Runner Knockback Resistance")
            @Config.RangeDouble(min = 0.0D)
            public double runnerKnockbackRes = 1.0D;

            @Config.Comment("Runner Attack Damage")
            @Config.RangeDouble(min = 0.0D)
            public double runnerAttackDamage = 6.0D;

            @Config.Comment("Runner Hostile Range")
            @Config.RangeDouble(min = 0.0D)
            public double runnerHostileRange = 32.0D;
        }
    }

    @Config.Comment("Optional mod compatibility")
    public CompatConfigs compatConfigs = new CompatConfigs();

    public static class CompatConfigs {

        @Config.Comment("Mods whose mobs aliens never infect, grab or eggmorph")
        public String[] blacklistedMods = { "srparasites", "avp", "iceandfire", "mowziesmobs", "lycanitesmobs" };

        @Config.Comment("Aliens also never attack mobs from the blacklisted mods")
        public boolean ignoreBlacklistedMods = false;

        @Config.Comment("Alert aliens when Techguns weapons are fired")
        public boolean enableTechgunsGunfire = true;

        @Config.Comment("Alert aliens when Vic's Modern Warfare or Modern Warfare Cubed weapons are fired")
        public boolean enableModernWarfareGunfire = true;

        @Config.Comment("Alert aliens when Flan's Mod weapons are fired")
        public boolean enableFlansModGunfire = true;

        @Config.Comment("Aliens cannot break or melt SecurityCraft blocks")
        public boolean protectSecurityCraftBlocks = true;

        @Config.Comment("Aliens can open wooden, hand-operated MalisisDoors doors")
        public boolean openMalisisDoors = true;

        @Config.Comment("The magma sprayer and burning aliens emit light with Dynamic Lights or Albedo installed")
        public boolean enableDynamicLights = true;

        @Config.Comment("Aliens notice torches and other lights held by players when Dynamic Lights is installed")
        public boolean aliensNoticeHeldLights = true;

        @Config.Comment("With Hardcore Darkness installed, aliens treat moonlit nights as fully dark")
        public boolean hardcoreDarknessNights = true;
    }

    @Config.Comment("Ovomorph spawning")
    public SpawnConfigs spawnConfigs = new SpawnConfigs();

    public static class SpawnConfigs {

        @Config.Comment("Spawn weight of ovomorphs inside infestable structures, 0 disables it")
        @Config.RangeInt(min = 0, max = 1000)
        public int structureSpawnWeight = 2;

        @Config.Comment("Structures ovomorphs can spawn in")
        public String[] infestableStructures = { "Mineshaft", "Stronghold", "Mansion" };

        @Config.Comment("Spawn ovomorphs on Galacticraft planets and moons, including those from addons")
        public boolean spawnOnGalacticraftWorlds = true;

        @Config.Comment("Spawn ovomorphs on Advanced Rocketry planets")
        public boolean spawnOnAdvancedRocketryWorlds = true;

        @Config.Comment("Also spawn ovomorphs on space stations")
        public boolean spawnOnSpaceStations = false;

        @Config.Comment("Spawn weight of ovomorphs on planets and moons, 0 disables it")
        @Config.RangeInt(min = 0, max = 1000)
        public int planetSpawnWeight = 10;

        @Config.Comment("Dimension IDs where ovomorphs never spawn on planets")
        public int[] planetDimensionBlacklist = {};

        @Config.Comment(
            "Dimension IDs outside Galacticraft and Advanced Rocketry where ovomorphs also spawn like on planets"
        )
        public int[] extraPlanetDimensions = {};
    }
}
