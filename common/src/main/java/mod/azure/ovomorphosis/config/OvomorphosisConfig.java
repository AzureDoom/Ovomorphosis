package mod.azure.ovomorphosis.config;

import mod.azure.azurelib.common.config.Config;
import mod.azure.azurelib.common.config.Configurable;

import mod.azure.ovomorphosis.CommonMod;

@Config(id = CommonMod.MOD_ID)
public class OvomorphosisConfig {

    @Configurable
    @Configurable.Synchronized
    public boolean enableIncrementalPathfinding = true;

    @Configurable
    @Configurable.Synchronized
    @Configurable.Range(min = 25)
    public int incrementalPathfindingNodeBudget = 300;

    @Configurable
    @Configurable.Synchronized
    @Configurable.DecimalRange(min = 1200)
    public float eggmorphTotalTicks = 1200;

    @Configurable
    @Configurable.Synchronized
    @Configurable.Range(min = 2400)
    public int infectionMinTicks = 2400;

    @Configurable
    @Configurable.Synchronized
    @Configurable.Range(min = 6000)
    public int infectionMaxTicks = 6000;

    @Configurable
    @Configurable.Synchronized
    @Configurable.Range(min = 0)
    public int maxHiveStructureBlocks = 4000;

    @Configurable
    @Configurable.Synchronized
    @Configurable.Range(min = 1, max = 16)
    public int hiveBlocksPerSwing = 4;

    @Configurable
    @Configurable.Synchronized
    @Configurable.Range(min = 0, max = 100)
    public int hiveTicksBetweenSwings = 2;

    @Configurable
    @Configurable.Synchronized
    @Configurable.Range(min = 0, max = 96)
    public int hiveDepth = 44;

    @Configurable
    @Configurable.Synchronized
    @Configurable.Range(min = 0)
    public int hiveTargetEggs = 4;

    @Configurable
    @Configurable.Synchronized
    @Configurable.Range(min = 0, max = 8)
    public int hiveEggsPerXenomorph = 1;

    @Configurable
    @Configurable.Synchronized
    @Configurable.Range(min = 0)
    public int hiveTargetPopulation = 8;

    @Configurable
    @Configurable.Synchronized
    @Configurable.Range(min = 8, max = 96)
    public int hiveHostSearchRange = 48;

    @Configurable
    @Configurable.Synchronized
    public boolean hiveRaids = true;

    @Configurable
    @Configurable.Synchronized
    @Configurable.Range(min = 1, max = 16)
    public int hiveRaidSize = 4;

    @Configurable
    @Configurable.Synchronized
    @Configurable.Range(min = 32, max = 256)
    public int hiveRaidRange = 128;

    @Configurable
    @Configurable.Synchronized
    @Configurable.Range(min = 1200)
    public int hiveRaidCooldown = 24000;

    @Configurable
    @Configurable.Synchronized
    @Configurable.Range(min = 0, max = 8)
    public int hiveRaidMaxLevel = 4;

    @Configurable
    @Configurable.Synchronized
    public boolean hiveRetaliation = true;

    @Configurable
    @Configurable.Synchronized
    public boolean hiveAbductions = true;

    @Configurable
    @Configurable.Synchronized
    @Configurable.Range(min = 32, max = 160)
    public int hiveAbductionRange = 96;

    @Configurable
    @Configurable.Synchronized
    @Configurable.Range(min = 1200)
    public int hiveAbductionCooldown = 24000;

    @Configurable
    @Configurable.Synchronized
    public boolean hiveMigration = true;

    @Configurable
    @Configurable.Synchronized
    public boolean hiveInfestations = true;

    @Configurable
    @Configurable.Synchronized
    @Configurable.Range(min = 6000)
    public int hiveInfestationCooldown = 72000;

    @Configurable
    @Configurable.Synchronized
    public boolean aliensOpenDoors = true;

    @Configurable
    @Configurable.Synchronized
    @Configurable.DecimalRange(min = 0.0D, max = 1.0D)
    public float grabMaxHealthFraction = 0.5F;

    @Configurable
    @Configurable.Synchronized
    public boolean grabHealthAppliesToPassiveMobs = false;

    @Configurable
    @Configurable.Synchronized
    public boolean aliensAvoidArmedTargets = true;

    @Configurable
    @Configurable.Synchronized
    @Configurable.Range(min = 1, max = 16)
    public int aliensPackSize = 3;

    @Configurable
    @Configurable.Synchronized
    @Configurable.Range(min = 0, max = 64)
    public int aliensCallRange = 32;

    @Configurable
    @Configurable.Synchronized
    @Configurable.DecimalRange(min = 0.0D)
    public double heavyWeaponDamage = 10.0D;

    @Configurable
    @Configurable.Synchronized
    public boolean aliensHideInHive = true;

    @Configurable
    @Configurable.Synchronized
    @Configurable.Range(min = 1, max = 32)
    public int hidingWakeRange = 6;

    @Configurable
    @Configurable.Synchronized
    public boolean aliensSnatchVictims = true;

    @Configurable
    @Configurable.Synchronized
    public boolean aliensCutLights = true;

    @Configurable
    @Configurable.Synchronized
    public boolean aliensPickOffStragglers = true;

    @Configurable
    @Configurable.Synchronized
    public boolean aliensLearnDefences = true;

    @Configurable
    @Configurable.Synchronized
    public boolean nestBeforeHunting = true;

    @Configurable
    @Configurable.Synchronized
    public boolean aliensSeeThroughGlass = true;

    @Configurable
    @Configurable.Synchronized
    @Configurable.Range(min = 0, max = 1024)
    public int maxInfectionChunks = 64;

    @Configurable
    public boolean hiveDiagnostics = false;

    @Configurable
    @Configurable.Synchronized
    @Configurable.Range(min = 0, max = 256)
    public int gunfireRange = 96;

    @Configurable
    @Configurable.Synchronized
    @Configurable.Range(min = 0, max = 256)
    public int suppressedGunfireRange = 12;

    @Configurable
    @Configurable.Synchronized
    @Configurable.DecimalRange(min = 0.0D, max = 1.0D)
    public float slowRevealChance = 0.35F;

    @Configurable
    @Configurable.Synchronized
    public boolean chestburstersShedSkin = true;

    @Configurable
    @Configurable.Synchronized
    public boolean playersCanStruggle = true;

    @Configurable
    @Configurable.Synchronized
    @Configurable.DecimalRange(min = 0.1D, max = 5.0D)
    public double struggleDifficulty = 1.0D;

    @Configurable
    public AcidStyle acidStyle = AcidStyle.SPLATTER;

    @Configurable
    @Configurable.Synchronized
    public boolean enableAcidBlockBreaking = true;

    @Configurable
    @Configurable.Synchronized
    public boolean enableAcidItemBreaking = true;

    @Configurable
    @Configurable.Synchronized
    @Configurable.Range(min = 1)
    public int acidDestroySpeedMultiplier = 3;

    @Configurable
    @Configurable.Synchronized
    public ItemConfigs itemConfigs = new ItemConfigs();

    public static class ItemConfigs {

        @Configurable
        @Configurable.Synchronized
        public boolean disableInfectionScannerTimeOutput = false;

        @Configurable
        @Configurable.DecimalRange(min = 0.0D)
        public float infectionScannerSoundVolume = 0.4F;
    }

    @Configurable
    @Configurable.Synchronized
    public BlockConfigs blockConfigs = new BlockConfigs();

    public static class BlockConfigs {

        @Configurable
        @Configurable.Synchronized
        public boolean enableResinBlockTicking = true;

        @Configurable
        public boolean enableSmokeResinBurning = true;
    }

    @Configurable
    @Configurable.Synchronized
    public EntityConfigs entityConfigs = new EntityConfigs();

    public static class EntityConfigs {

        @Configurable
        @Configurable.Synchronized
        public OvomorphConfigs ovomorphConfigs = new OvomorphConfigs();

        public static class OvomorphConfigs {

            @Configurable
            @Configurable.Synchronized
            @Configurable.DecimalRange(min = 0.0D)
            public double ovomorphHealth = 10.0D;

            @Configurable
            @Configurable.Synchronized
            @Configurable.DecimalRange(min = 0.0D)
            public double ovomorphArmor = 1.0D;

            @Configurable
            @Configurable.Synchronized
            @Configurable.DecimalRange(min = 0.0D)
            public double ovomorphArmorToughness = 0.0D;

            @Configurable
            @Configurable.Synchronized
            @Configurable.DecimalRange(min = 0.0D)
            public double ovomorphKnockbackRes = 0.0D;

            @Configurable
            @Configurable.Synchronized
            @Configurable.DecimalRange(min = 0.0D)
            public double ovomorphSearchRange = 6D;
        }

        @Configurable
        @Configurable.Synchronized
        public FacehuggerConfigs facehuggerConfigs = new FacehuggerConfigs();

        public static class FacehuggerConfigs {

            @Configurable
            @Configurable.Synchronized
            @Configurable.DecimalRange(min = 0.0D)
            public double facehuggerHealth = 20.0D;

            @Configurable
            @Configurable.Synchronized
            @Configurable.DecimalRange(min = 0.0D)
            public double facehuggerArmor = 1.0D;

            @Configurable
            @Configurable.Synchronized
            @Configurable.DecimalRange(min = 0.0D)
            public double facehuggerArmorToughness = 0.0D;

            @Configurable
            @Configurable.Synchronized
            @Configurable.DecimalRange(min = 0.0D)
            public double facehuggerKnockbackRes = 0.0D;

            @Configurable
            @Configurable.Synchronized
            @Configurable.DecimalRange(min = 1200)
            public float facehuggerAttachMaxTicks = 1200;
        }

        @Configurable
        @Configurable.Synchronized
        public ChestbursterConfigs chestbursterConfigs = new ChestbursterConfigs();

        public static class ChestbursterConfigs {

            @Configurable
            @Configurable.Synchronized
            @Configurable.DecimalRange(min = 0.0D)
            public double chestbursterHealth = 30.0D;

            @Configurable
            @Configurable.Synchronized
            @Configurable.DecimalRange(min = 0.0D)
            public double chestbursterArmor = 1.0D;

            @Configurable
            @Configurable.Synchronized
            @Configurable.DecimalRange(min = 0.0D)
            public double chestbursterArmorToughness = 0.0D;

            @Configurable
            @Configurable.Synchronized
            @Configurable.DecimalRange(min = 0.0D)
            public double chestbursterKnockbackRes = 0.0D;

            @Configurable
            @Configurable.Synchronized
            @Configurable.DecimalRange(min = 1)
            public float chestbursterFoodGrowthValue = 10;
        }

        @Configurable
        @Configurable.Synchronized
        public XenomorphConfigs xenomorphConfigs = new XenomorphConfigs();

        public static class XenomorphConfigs {

            @Configurable
            @Configurable.Synchronized
            @Configurable.DecimalRange(min = 0.0D)
            public double xenoHealth = 100.0D;

            @Configurable
            @Configurable.Synchronized
            @Configurable.DecimalRange(min = 0.0D)
            public double xenoArmor = 10.0D;

            @Configurable
            @Configurable.Synchronized
            @Configurable.DecimalRange(min = 0.0D)
            public double xenoArmorToughness = 3.0D;

            @Configurable
            @Configurable.Synchronized
            @Configurable.DecimalRange(min = 0.0D)
            public double xenoKnockbackRes = 1.0D;

            @Configurable
            @Configurable.Synchronized
            @Configurable.DecimalRange(min = 0.0D)
            public double xenoAttackDamage = 6.0D;

            @Configurable
            @Configurable.Synchronized
            @Configurable.DecimalRange(min = 0.0D)
            public double xenoHostileRange = 32.0D;

            @Configurable
            @Configurable.Synchronized
            @Configurable.DecimalRange(min = 0.0F)
            public float xenoExecuteChance = 0.25F;

            @Configurable
            @Configurable.Synchronized
            @Configurable.DecimalRange(min = 0.0F)
            public float xenoCarryToResinChance = 0.08F;

            @Configurable
            @Configurable.Synchronized
            public boolean enableXenomorphItemSlap = true;

        }

        @Configurable
        @Configurable.Synchronized
        public RunnerConfigs runnerConfigs = new RunnerConfigs();

        public static class RunnerConfigs {

            @Configurable
            @Configurable.Synchronized
            @Configurable.DecimalRange(min = 0.0D)
            public double runnerHealth = 100.0D;

            @Configurable
            @Configurable.Synchronized
            @Configurable.DecimalRange(min = 0.0D)
            public double runnerArmor = 10.0D;

            @Configurable
            @Configurable.Synchronized
            @Configurable.DecimalRange(min = 0.0D)
            public double runnerArmorToughness = 3.0D;

            @Configurable
            @Configurable.Synchronized
            @Configurable.DecimalRange(min = 0.0D)
            public double runnerKnockbackRes = 1.0D;

            @Configurable
            @Configurable.Synchronized
            @Configurable.DecimalRange(min = 0.0D)
            public double runnerAttackDamage = 6.0D;

            @Configurable
            @Configurable.Synchronized
            @Configurable.DecimalRange(min = 0.0D)
            public double runnerHostileRange = 32.0D;
        }
    }
}
