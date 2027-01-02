package mod.azure.ovomorphosis.ai.hive;

import com.google.common.collect.ImmutableList;
import mod.azure.azurelib.util.math.Mth;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.monster.IMob;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.WorldServer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.ai.util.HiveMemory;
import mod.azure.ovomorphosis.ai.util.PackTactics;
import mod.azure.ovomorphosis.ai.util.TargetingUtils;
import mod.azure.ovomorphosis.config.OvomorphosisConfig;
import mod.azure.ovomorphosis.data.OvomorphosisSavedData;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.entities.runner.RunnerEntity;
import mod.azure.ovomorphosis.entities.xenomorph.XenomorphEntity;
import mod.azure.ovomorphosis.infection.InfectionManager;
import mod.azure.ovomorphosis.registry.SoundRegistry;
import mod.azure.ovomorphosis.util.GriefingRules;
import mod.azure.ovomorphosis.util.ModTags;

public final class HiveRaid {

    private enum Kind {
        ASSAULT,
        ABDUCTION,
        INFESTATION
    }

    private static final int CHECK_TICKS = 20;

    private static final int RETRY_TICKS = 200;

    private static final int ASSAULT_TICKS = 6000;

    private static final int ABDUCTION_TICKS = 3600;

    private static final int INFESTATION_TICKS = 4800;

    private static final int REST_TICKS = 2400;

    private static final int GATHER_TICKS = 600;

    private static final int DARKEN_TICKS = 200;

    private static final long LEVEL_DECAY_TICKS = 72000L;

    private static final int RUNNER_LEVEL = 2;

    private static final int ROUTE_LEVEL = 3;

    private static final int ABDUCTION_POPULATION = 4;

    private static final int INFESTATION_POPULATION = 5;

    private static final int NIGHT_DARKNESS = 4;

    private static final int BURIED_DEPTH = 8;

    private static final int RATTLE_TICKS = 600;

    private static final double RATTLE_RANGE_SQR = 24.0D * 24.0D;

    private static final double MUSTER_RANGE = 64.0D;

    private static final double PREY_RANGE = 32.0D;

    private static final double MIN_RAID_DISTANCE_SQR = 32.0D * 32.0D;

    private static final double ASSEMBLY_RANGE_SQR = 32.0D * 32.0D;

    private static final double CORNERED_RANGE_SQR = 6.0D * 6.0D;

    private static final double STAGING_RANGE = 24.0D;

    private static final double TRAP_RANGE_SQR = 48.0D * 48.0D;

    private static final int STAGING_POINTS = 8;

    private static final double FLANK_ANGLE = 0.7D;

    private static final double CHASE_ALLOWANCE = 1.5D;

    private static final float FIT_HEALTH = 0.6F;

    private static final float BROKEN_HEALTH = 0.3F;

    private final Set<UUID> raiders = new LinkedHashSet<>();

    private @Nullable Kind kind;

    private @Nullable EntityLivingBase target;

    private @Nullable BlockPos site;

    private @Nullable UUID snatcher;

    private boolean committed;

    private int fallen;

    private int strength;

    private long gatherUntil;

    private long darkenUntil;

    private long deadline;

    private int level;

    private long levelTick;

    private long nextRaid;

    private long nextAbduction;

    private long nextInfestation;

    private long restUntil;

    private long nextUpdate;

    private long nextRattle;

    public void update(WorldServer world, HiveMemory hive) {
        long tick = world.getTotalWorldTime();

        if (tick < nextUpdate) {
            return;
        }

        nextUpdate = tick + CHECK_TICKS;

        if (hive.isOutpost()) {
            rattle(world, hive, tick);
        } else if (kind == null) {
            consider(world, hive, tick);
        } else {
            sustain(world, hive, tick);
        }
    }

    public @Nullable EntityLivingBase getTarget() {
        return target;
    }

    public @Nullable BlockPos getSite() {
        return site;
    }

    public boolean isAssault() {
        return kind == Kind.ASSAULT;
    }

    public boolean isAbduction() {
        return kind == Kind.ABDUCTION;
    }

    public boolean isInfestation() {
        return kind == Kind.INFESTATION;
    }

    public boolean isTargeting(EntityLivingBase candidate) {
        return target != null && target == candidate;
    }

    public boolean isCommitted() {
        return committed;
    }

    public boolean isHoldingBack(UUID raider) {
        return !committed || isAbduction() && !raider.equals(snatcher);
    }

    public boolean isCuttingLights(UUID raider) {
        return isAbduction() && !committed && darkenUntil > 0L && !raider.equals(snatcher);
    }

    public @Nullable EntityLivingBase getQuarry(UUID raider) {
        return isAbduction() && committed && raider.equals(snatcher) ? target : null;
    }

    public boolean includes(UUID raider) {
        return kind != null && raiders.contains(raider);
    }

    public void dismiss(UUID raider) {
        raiders.remove(raider);
    }

    public void recordDeath(UUID raider) {
        if (raiders.remove(raider)) {
            fallen++;
        }
    }

    public void finish() {
        kind = null;
        target = null;
        site = null;
        snatcher = null;
        committed = false;
        fallen = 0;
        gatherUntil = 0L;
        darkenUntil = 0L;
        raiders.clear();
    }

    public List<BlockPos> getAvoidedPlaces(HiveMemory hive, long tick) {
        return strength >= ROUTE_LEVEL && CommonMod.getConfig().aliensLearnDefences
            ? hive.losses().getKillZones(tick)
            : ImmutableList.of();
    }

    public @Nullable BlockPos findStagingPoint(AbstractAlienEntity mob, WorldServer world, HiveMemory hive) {
        BlockPos center = hive.getDomeCenter().orElse(null);

        if (!isAssault() || center == null || target == null) {
            return null;
        }

        BlockPos goal = new BlockPos(target);

        if (mob instanceof RunnerEntity) {
            double behind = Math.atan2(goal.getZ() - center.getZ(), goal.getX() - center.getX());
            return ringPoint(world, goal, behind + (mob.getEntityId() % 2 == 0 ? FLANK_ANGLE : -FLANK_ANGLE));
        }

        List<BlockPos> traps = new ArrayList<>(getAvoidedPlaces(hive, world.getTotalWorldTime()));
        traps.removeIf(trap -> trap.distanceSq(goal) > TRAP_RANGE_SQR);

        if (traps.isEmpty()) {
            return null;
        }

        BlockPos best = null;
        double bestScore = -Double.MAX_VALUE;

        for (int point = 0; point < STAGING_POINTS; point++) {
            BlockPos spot = ringPoint(world, goal, point * Math.PI * 2.0D / STAGING_POINTS);
            double clearance = Double.MAX_VALUE;

            for (BlockPos trap : traps) {
                clearance = Math.min(clearance, Math.sqrt(trap.distanceSq(spot)));
            }

            double score = clearance - Math.sqrt(new BlockPos(mob).distanceSq(spot)) * 0.25D;

            if (score > bestScore) {
                bestScore = score;
                best = spot;
            }
        }

        return best;
    }

    public void inherit(HiveRaid former, long tick) {
        level = former.level;
        levelTick = former.levelTick;
        nextRaid = former.nextRaid;
        nextAbduction = former.nextAbduction;
        nextInfestation = former.nextInfestation;
        restUntil = tick + REST_TICKS;
    }

    public void save(NBTTagCompound tag) {
        tag.setLong("nextRaid", nextRaid);
        tag.setLong("nextAbduction", nextAbduction);
        tag.setLong("nextInfestation", nextInfestation);
        tag.setInteger("raidLevel", level);
        tag.setLong("raidLevelTick", levelTick);
    }

    public void load(NBTTagCompound tag) {
        nextRaid = tag.getLong("nextRaid");
        nextAbduction = tag.getLong("nextAbduction");
        nextInfestation = tag.getLong("nextInfestation");
        level = tag.getInteger("raidLevel");
        levelTick = tag.getLong("raidLevelTick");
    }

    public static void screech(WorldServer world, BlockPos pos) {
        world.playSound(null, pos, SoundRegistry.XENOMORPH_IDLE, SoundCategory.HOSTILE, 4.0F, 0.5F);
    }

    private void consider(WorldServer world, HiveMemory hive, long tick) {
        BlockPos center = hive.getDomeCenter().orElse(null);

        if (center == null || hive.isAbandoned() || hive.migration().isMarching(tick)) {
            return;
        }

        nextUpdate = tick + RETRY_TICKS;

        if (hive.migration().tryLeave(world, hive, tick) || retaliate(world, hive, center, tick)) {
            return;
        }

        if (tick < restUntil || !hive.isDomeComplete() || raid(world, hive, center, tick)) {
            return;
        }

        if (!infest(world, hive, center, tick)) {
            abduct(world, hive, center, tick);
        }
    }

    private boolean retaliate(WorldServer world, HiveMemory hive, BlockPos center, long tick) {
        if (!CommonMod.getConfig().hiveRetaliation) {
            return false;
        }

        double range = CommonMod.getConfig().hiveRaidRange;

        for (UUID culprit : hive.grudges().getRipe(tick)) {
            for (EntityPlayer player : world.playerEntities) {
                if (
                    player.getUniqueID().equals(culprit) && isRaidable(world, player)
                        && center.distanceSq(new BlockPos(player)) <= range * range
                        && assault(world, hive, center, player, 1, tick)
                ) {
                    hive.grudges().settle(culprit);
                    nextRaid = Math.max(nextRaid, tick + CommonMod.getConfig().hiveRaidCooldown / 4);
                    return true;
                }
            }
        }

        return false;
    }

    private boolean raid(WorldServer world, HiveMemory hive, BlockPos center, long tick) {
        OvomorphosisConfig config = CommonMod.getConfig();

        if (
            !config.hiveRaids || config.hiveTargetPopulation <= 0 || tick < nextRaid
                || hive.xenoCount() < config.hiveTargetPopulation
        ) {
            return false;
        }

        EntityPlayer victim = findVictim(world, center, config.hiveRaidRange);

        if (victim == null || !assault(world, hive, center, victim, config.hiveRaidSize, tick)) {
            return false;
        }

        nextRaid = tick + config.hiveRaidCooldown;
        return true;
    }

    private boolean assault(
        WorldServer world,
        HiveMemory hive,
        BlockPos center,
        EntityPlayer victim,
        int required,
        long tick
    ) {
        List<AbstractAlienEntity> party = muster(world, hive, center, victim, false, tick);

        if (party.isEmpty() || party.size() < required) {
            return false;
        }

        strength = currentLevel(tick);
        begin(Kind.ASSAULT, victim, tick, ASSAULT_TICKS);
        enlist(party, CommonMod.getConfig().hiveRaidSize + strength);

        if (strength >= RUNNER_LEVEL) {
            enlist(muster(world, hive, center, victim, true, tick), strength > RUNNER_LEVEL ? 2 : 1);
        }

        levelTick = tick;
        OvomorphosisSavedData.markHiveDirty(world);
        screech(world, new BlockPos(party.get(0)));
        return true;
    }

    private boolean infest(WorldServer world, HiveMemory hive, BlockPos center, long tick) {
        OvomorphosisConfig config = CommonMod.getConfig();

        if (!config.hiveInfestations || hive.xenoCount() < INFESTATION_POPULATION) {
            return false;
        }

        if (nextInfestation == 0L) {
            nextInfestation = tick + config.hiveInfestationCooldown / 2;
            OvomorphosisSavedData.markHiveDirty(world);
        }

        if (tick < nextInfestation) {
            return false;
        }

        EntityPlayer victim = findVictim(world, center, config.hiveRaidRange);

        if (
            victim == null || center.distanceSq(new BlockPos(victim)) < MIN_RAID_DISTANCE_SQR
                || !HiveInfestation.isHome(world, new BlockPos(victim))
        ) {
            return false;
        }

        List<AbstractAlienEntity> party = muster(world, hive, center, victim, false, tick);

        if (party.isEmpty() || !GriefingRules.canEntityGrief(world, party.get(0))) {
            return false;
        }

        BlockPos spot = HiveInfestation.findSite(world, victim);

        if (spot == null) {
            return false;
        }

        begin(Kind.INFESTATION, null, tick, INFESTATION_TICKS);
        enlist(party, 1);
        site = spot;
        nextInfestation = tick + config.hiveInfestationCooldown;
        OvomorphosisSavedData.markHiveDirty(world);
        return true;
    }

    private boolean abduct(WorldServer world, HiveMemory hive, BlockPos center, long tick) {
        OvomorphosisConfig config = CommonMod.getConfig();

        if (
            !config.hiveAbductions || tick < nextAbduction || world.getSkylightSubtracted() < NIGHT_DARKNESS
                || hive.xenoCount() < ABDUCTION_POPULATION
                || hive.getOwnedWebCrosses().isEmpty() && hive.hosts().census().readyEggs() == 0
        ) {
            return false;
        }

        EntityPlayer victim = findVictim(world, center, config.hiveAbductionRange);

        if (victim == null) {
            return false;
        }

        List<AbstractAlienEntity> party = muster(world, hive, center, victim, false, tick);

        if (party.size() < 2) {
            return false;
        }

        EntityLivingBase prey = findPrey(world, hive, center, victim, party.get(0), config.hiveAbductionRange);

        if (prey == null) {
            return false;
        }

        begin(Kind.ABDUCTION, prey, tick, ABDUCTION_TICKS);
        enlist(party, 2);
        snatcher = party.get(0).getUniqueID();
        nextAbduction = tick + config.hiveAbductionCooldown;
        OvomorphosisSavedData.markHiveDirty(world);
        return true;
    }

    private void begin(Kind started, @Nullable EntityLivingBase quarry, long tick, int duration) {
        finish();
        kind = started;
        target = quarry;
        deadline = tick + duration;
        restUntil = deadline + REST_TICKS;
        nextUpdate = tick + CHECK_TICKS;
    }

    private void enlist(List<AbstractAlienEntity> party, int limit) {
        party.stream().limit(limit).map(AbstractAlienEntity::getUniqueID).forEach(raiders::add);
    }

    private void sustain(WorldServer world, HiveMemory hive, long tick) {
        List<AbstractAlienEntity> party = new ArrayList<AbstractAlienEntity>();

        for (UUID raider : new ArrayList<>(raiders)) {
            Entity entity = world.getEntityFromUuid(raider);

            if (
                entity instanceof AbstractAlienEntity && entity.isEntityAlive()
                    && ((AbstractAlienEntity) entity).getHealth() > ((AbstractAlienEntity) entity).getMaxHealth()
                        * BROKEN_HEALTH
            ) {
                party.add((AbstractAlienEntity) entity);
            } else {
                raiders.remove(raider);
            }
        }

        if (isAssault()) {
            sustainAssault(world, hive, party, tick);
        } else if (party.isEmpty() || tick >= deadline || isAbduction() && !isStealable(world)) {
            finish();
        } else if (isAbduction()) {
            sustainAbduction(world, party, tick);
        }
    }

    private void sustainAssault(WorldServer world, HiveMemory hive, List<AbstractAlienEntity> party, long tick) {
        BlockPos center = hive.getDomeCenter().orElse(null);
        double reach = CommonMod.getConfig().hiveRaidRange * CHASE_ALLOWANCE;

        if (!isRaidable(world, (EntityPlayer) target)) {
            if (isBeaten(target)) {
                changeLevel(world, -1, tick);
            }

            finish();
        } else if (center == null || center.distanceSq(new BlockPos(target)) > reach * reach) {
            finish();
        } else if (party.isEmpty() || tick >= deadline) {
            if (fallen > 0 || committed) {
                changeLevel(world, 1, tick);
            }

            finish();
        } else if (!committed && isReadyToStrike(party, tick)) {
            committed = true;
            party.stream()
                .min(Comparator.comparingDouble(raider -> raider.getDistanceSq(target)))
                .ifPresent(leader -> screech(world, new BlockPos(leader)));
        }
    }

    private void sustainAbduction(WorldServer world, List<AbstractAlienEntity> party, long tick) {
        if (!raiders.contains(snatcher)) {
            finish();
            return;
        }

        if (committed || darkenUntil == 0L && !isReadyToStrike(party, tick)) {
            return;
        }

        if (darkenUntil == 0L) {
            darkenUntil = tick + DARKEN_TICKS;
        }

        committed = party.size() < 2 || tick >= darkenUntil || !CommonMod.getConfig().aliensCutLights
            || world.getLightFor(EnumSkyBlock.BLOCK, new BlockPos(target)) < PackTactics.LIT_LEVEL;
    }

    private boolean isReadyToStrike(List<AbstractAlienEntity> party, long tick) {
        int arrived = 0;

        for (AbstractAlienEntity raider : party) {
            double distance = raider.getDistanceSq(target);

            if (distance <= CORNERED_RANGE_SQR || raider.getRevengeTarget() == target) {
                return true;
            }

            if (distance <= ASSEMBLY_RANGE_SQR) {
                arrived++;
            }
        }

        if (arrived == 0) {
            gatherUntil = 0L;
            return false;
        }

        if (gatherUntil == 0L) {
            gatherUntil = tick + GATHER_TICKS;
        }

        return arrived == party.size() || tick >= gatherUntil;
    }

    private int currentLevel(long tick) {
        while (level > 0 && tick - levelTick >= LEVEL_DECAY_TICKS) {
            level--;
            levelTick += LEVEL_DECAY_TICKS;
        }

        return Math.min(level, CommonMod.getConfig().hiveRaidMaxLevel);
    }

    private void changeLevel(WorldServer world, int change, long tick) {
        level = Math.max(0, Math.min(CommonMod.getConfig().hiveRaidMaxLevel, currentLevel(tick) + change));
        levelTick = tick;
        OvomorphosisSavedData.markHiveDirty(world);
    }

    private void rattle(WorldServer world, HiveMemory hive, long tick) {
        if (tick < nextRattle || hive.getVentPositions().isEmpty()) {
            return;
        }

        nextRattle = tick + RATTLE_TICKS + world.rand.nextInt(RATTLE_TICKS * 2);
        List<BlockPos> vents = new ArrayList<>(hive.getVentPositions());
        BlockPos vent = vents.get(world.rand.nextInt(vents.size()));

        for (EntityPlayer player : world.playerEntities) {
            if (vent.distanceSq(new BlockPos(player)) <= RATTLE_RANGE_SQR) {
                world.playSound(null, vent, SoundRegistry.VENT_RATTLE, SoundCategory.HOSTILE, 1.0F, 1.0F);
                return;
            }
        }
    }

    private static BlockPos ringPoint(WorldServer world, BlockPos goal, double angle) {
        return HiveMarch.onSurface(
            world,
            new BlockPos(
                Mth.floor(goal.getX() + Math.cos(angle) * STAGING_RANGE),
                goal.getY(),
                Mth.floor(goal.getZ() + Math.sin(angle) * STAGING_RANGE)
            )
        );
    }

    private static @Nullable EntityPlayer findVictim(WorldServer world, BlockPos center, double range) {
        EntityPlayer nearest = null;
        double nearestDistance = range * range;

        for (EntityPlayer player : world.playerEntities) {
            double distance = center.distanceSq(new BlockPos(player));

            if (distance <= nearestDistance && isRaidable(world, player)) {
                nearestDistance = distance;
                nearest = player;
            }
        }

        return nearest;
    }

    private static @Nullable EntityLivingBase findPrey(
        WorldServer world,
        HiveMemory hive,
        BlockPos center,
        EntityPlayer victim,
        AbstractAlienEntity hunter,
        double range
    ) {
        EntityLivingBase best = null;
        double bestScore = Double.MAX_VALUE;

        for (
            EntityLivingBase prey : world.getEntitiesWithinAABB(
                EntityLivingBase.class,
                victim.getEntityBoundingBox().grow(PREY_RANGE),
                candidate -> !(candidate instanceof IMob) && !(candidate instanceof AbstractAlienEntity)
                    && HostFinder.isSuitable(hunter, hive, candidate, hive.useFor(candidate, hunter.getUniqueID()))
            )
        ) {
            double distance = center.distanceSq(new BlockPos(prey));

            if (
                distance < MIN_RAID_DISTANCE_SQR || distance > range * range
                    || HiveTerrain.isBuried(world, new BlockPos(prey), BURIED_DEPTH)
            ) {
                continue;
            }

            boolean favoured = ModTags.XENOMORPH_HOST.contains(prey);
            double score = Math.sqrt(distance) + (favoured ? 0.0D : range);

            if (score < bestScore) {
                bestScore = score;
                best = prey;
            }
        }

        return best;
    }

    private static boolean isBeaten(EntityLivingBase victim) {
        return !victim.isEntityAlive() || victim.getRidingEntity() instanceof AbstractAlienEntity
            || TargetingUtils.isFacehuggerAttached(victim) || InfectionManager.isInfected(victim);
    }

    private boolean isStealable(WorldServer world) {
        return target != null && !target.isDead && target.world == world && !isBeaten(target);
    }

    private static boolean isRaidable(WorldServer world, EntityPlayer player) {
        return !player.isDead && player.world == world && !player.isCreative() && !player.isSpectator()
            && !isBeaten(player);
    }

    private static List<AbstractAlienEntity> muster(
        WorldServer world,
        HiveMemory hive,
        BlockPos center,
        EntityPlayer victim,
        boolean runners,
        long tick
    ) {
        List<AbstractAlienEntity> party = new ArrayList<>(
            world.getEntitiesWithinAABB(
                AbstractAlienEntity.class,
                new AxisAlignedBB(center).grow(MUSTER_RANGE),
                alien -> (runners ? alien instanceof RunnerEntity : alien instanceof XenomorphEntity)
                    && alien.isMemberOf(hive) && alien.canJoinPack()
                    && alien.getHuntTarget() == null && !alien.isWrithing()
                    && alien.getHealth() > alien.getMaxHealth() * FIT_HEALTH
                    && !hive.hosts().isHunting(alien.getUniqueID(), tick)
            )
        );
        party.sort(Comparator.comparingDouble(alien -> alien.getDistanceSq(victim)));
        return party;
    }
}
