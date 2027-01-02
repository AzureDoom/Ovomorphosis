package mod.azure.ovomorphosis.ai.hive;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.ai.util.HiveMemory;
import mod.azure.ovomorphosis.ai.util.PackTactics;
import mod.azure.ovomorphosis.ai.util.TargetingUtils;
import mod.azure.ovomorphosis.data.OvomorphosisSavedData;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.entities.runner.RunnerEntity;
import mod.azure.ovomorphosis.entities.xenomorph.XenomorphEntity;
import mod.azure.ovomorphosis.infection.InfectionManager;
import mod.azure.ovomorphosis.registry.SoundRegistry;
import mod.azure.ovomorphosis.services.XenoServices;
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

    private @Nullable LivingEntity target;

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

    public void update(ServerLevel world, HiveMemory hive) {
        var tick = world.getGameTime();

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

    public @Nullable LivingEntity getTarget() {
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

    public boolean isTargeting(LivingEntity candidate) {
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

    public @Nullable LivingEntity getQuarry(UUID raider) {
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
            : List.of();
    }

    public @Nullable BlockPos findStagingPoint(AbstractAlienEntity mob, ServerLevel world, HiveMemory hive) {
        var center = hive.getDomeCenter().orElse(null);

        if (!isAssault() || center == null || target == null) {
            return null;
        }

        var goal = target.blockPosition();

        if (mob instanceof RunnerEntity) {
            var behind = Mth.atan2(goal.getZ() - center.getZ(), goal.getX() - center.getX());
            return ringPoint(world, goal, behind + (mob.getId() % 2 == 0 ? FLANK_ANGLE : -FLANK_ANGLE));
        }

        var traps = new ArrayList<>(getAvoidedPlaces(hive, world.getGameTime()));
        traps.removeIf(trap -> trap.distSqr(goal) > TRAP_RANGE_SQR);

        if (traps.isEmpty()) {
            return null;
        }

        BlockPos best = null;
        var bestScore = -Double.MAX_VALUE;

        for (var point = 0; point < STAGING_POINTS; point++) {
            var spot = ringPoint(world, goal, point * Math.PI * 2.0D / STAGING_POINTS);
            var clearance = Double.MAX_VALUE;

            for (var trap : traps) {
                clearance = Math.min(clearance, Math.sqrt(trap.distSqr(spot)));
            }

            var score = clearance - Math.sqrt(mob.blockPosition().distSqr(spot)) * 0.25D;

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

    public void save(CompoundTag tag) {
        tag.putLong("nextRaid", nextRaid);
        tag.putLong("nextAbduction", nextAbduction);
        tag.putLong("nextInfestation", nextInfestation);
        tag.putInt("raidLevel", level);
        tag.putLong("raidLevelTick", levelTick);
    }

    public void load(CompoundTag tag) {
        nextRaid = tag.getLongOr("nextRaid", 0L);
        nextAbduction = tag.getLongOr("nextAbduction", 0L);
        nextInfestation = tag.getLongOr("nextInfestation", 0L);
        level = tag.getIntOr("raidLevel", 0);
        levelTick = tag.getLongOr("raidLevelTick", 0L);
    }

    public static void screech(ServerLevel world, BlockPos pos) {
        world.playSound(null, pos, SoundRegistry.XENOMORPH_IDLE.get(), SoundSource.HOSTILE, 4.0F, 0.5F);
    }

    private void consider(ServerLevel world, HiveMemory hive, long tick) {
        var center = hive.getDomeCenter().orElse(null);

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

    private boolean retaliate(ServerLevel world, HiveMemory hive, BlockPos center, long tick) {
        if (!CommonMod.getConfig().hiveRetaliation) {
            return false;
        }

        var range = CommonMod.getConfig().hiveRaidRange;

        for (var culprit : hive.grudges().getRipe(tick)) {
            for (var player : world.players()) {
                if (
                    player.getUUID().equals(culprit) && isRaidable(world, player)
                        && center.distSqr(player.blockPosition()) <= range * range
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

    private boolean raid(ServerLevel world, HiveMemory hive, BlockPos center, long tick) {
        var config = CommonMod.getConfig();

        if (
            !config.hiveRaids || config.hiveTargetPopulation <= 0 || tick < nextRaid
                || hive.xenoCount() < config.hiveTargetPopulation
        ) {
            return false;
        }

        var victim = findVictim(world, center, config.hiveRaidRange);

        if (victim == null || !assault(world, hive, center, victim, config.hiveRaidSize, tick)) {
            return false;
        }

        nextRaid = tick + config.hiveRaidCooldown;
        return true;
    }

    private boolean assault(
        ServerLevel world,
        HiveMemory hive,
        BlockPos center,
        Player victim,
        int required,
        long tick
    ) {
        var party = muster(world, hive, center, victim, false, tick);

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
        screech(world, party.get(0).blockPosition());
        return true;
    }

    private boolean infest(ServerLevel world, HiveMemory hive, BlockPos center, long tick) {
        var config = CommonMod.getConfig();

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

        var victim = findVictim(world, center, config.hiveRaidRange);

        if (
            victim == null || center.distSqr(victim.blockPosition()) < MIN_RAID_DISTANCE_SQR
                || !HiveInfestation.isHome(world, victim.blockPosition())
        ) {
            return false;
        }

        var party = muster(world, hive, center, victim, false, tick);

        if (party.isEmpty() || !XenoServices.COMMON_REGISTRY.canEntityGrief(world, party.get(0))) {
            return false;
        }

        var spot = HiveInfestation.findSite(world, victim);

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

    private boolean abduct(ServerLevel world, HiveMemory hive, BlockPos center, long tick) {
        var config = CommonMod.getConfig();

        if (
            !config.hiveAbductions || tick < nextAbduction || world.getSkyDarken() < NIGHT_DARKNESS
                || hive.xenoCount() < ABDUCTION_POPULATION
                || hive.getOwnedWebCrosses().isEmpty() && hive.hosts().census().readyEggs() == 0
        ) {
            return false;
        }

        var victim = findVictim(world, center, config.hiveAbductionRange);

        if (victim == null) {
            return false;
        }

        var party = muster(world, hive, center, victim, false, tick);

        if (party.size() < 2) {
            return false;
        }

        var prey = findPrey(world, hive, center, victim, party.get(0), config.hiveAbductionRange);

        if (prey == null) {
            return false;
        }

        begin(Kind.ABDUCTION, prey, tick, ABDUCTION_TICKS);
        enlist(party, 2);
        snatcher = party.get(0).getUUID();
        nextAbduction = tick + config.hiveAbductionCooldown;
        OvomorphosisSavedData.markHiveDirty(world);
        return true;
    }

    private void begin(Kind started, @Nullable LivingEntity quarry, long tick, int duration) {
        finish();
        kind = started;
        target = quarry;
        deadline = tick + duration;
        restUntil = deadline + REST_TICKS;
        nextUpdate = tick + CHECK_TICKS;
    }

    private void enlist(List<AbstractAlienEntity> party, int limit) {
        party.stream().limit(limit).map(AbstractAlienEntity::getUUID).forEach(raiders::add);
    }

    private void sustain(ServerLevel world, HiveMemory hive, long tick) {
        var party = new ArrayList<AbstractAlienEntity>();

        for (var raider : new ArrayList<>(raiders)) {
            if (
                world.getEntity(raider) instanceof AbstractAlienEntity alien && alien.isAlive()
                    && alien.getHealth() > alien.getMaxHealth() * BROKEN_HEALTH
            ) {
                party.add(alien);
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

    private void sustainAssault(ServerLevel world, HiveMemory hive, List<AbstractAlienEntity> party, long tick) {
        var center = hive.getDomeCenter().orElse(null);
        var reach = CommonMod.getConfig().hiveRaidRange * CHASE_ALLOWANCE;

        if (!isRaidable(world, (Player) target)) {
            if (isBeaten(target)) {
                changeLevel(world, -1, tick);
            }

            finish();
        } else if (center == null || center.distSqr(target.blockPosition()) > reach * reach) {
            finish();
        } else if (party.isEmpty() || tick >= deadline) {
            if (fallen > 0 || committed) {
                changeLevel(world, 1, tick);
            }

            finish();
        } else if (!committed && isReadyToStrike(party, tick)) {
            committed = true;
            party.stream()
                .min(Comparator.comparingDouble(raider -> raider.distanceToSqr(target)))
                .ifPresent(leader -> screech(world, leader.blockPosition()));
        }
    }

    private void sustainAbduction(ServerLevel world, List<AbstractAlienEntity> party, long tick) {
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
            || world.getBrightness(LightLayer.BLOCK, target.blockPosition()) < PackTactics.LIT_LEVEL;
    }

    private boolean isReadyToStrike(List<AbstractAlienEntity> party, long tick) {
        var arrived = 0;

        for (var raider : party) {
            var distance = raider.distanceToSqr(target);

            if (distance <= CORNERED_RANGE_SQR || raider.getLastHurtByMob() == target) {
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

    private void changeLevel(ServerLevel world, int change, long tick) {
        level = Math.max(0, Math.min(CommonMod.getConfig().hiveRaidMaxLevel, currentLevel(tick) + change));
        levelTick = tick;
        OvomorphosisSavedData.markHiveDirty(world);
    }

    private void rattle(ServerLevel world, HiveMemory hive, long tick) {
        if (tick < nextRattle || hive.getVentPositions().isEmpty()) {
            return;
        }

        nextRattle = tick + RATTLE_TICKS + world.getRandom().nextInt(RATTLE_TICKS * 2);
        var vents = new ArrayList<>(hive.getVentPositions());
        var vent = vents.get(world.getRandom().nextInt(vents.size()));

        for (var player : world.players()) {
            if (vent.distSqr(player.blockPosition()) <= RATTLE_RANGE_SQR) {
                world.playSound(null, vent, SoundRegistry.VENT_RATTLE.get(), SoundSource.HOSTILE, 1.0F, 1.0F);
                return;
            }
        }
    }

    private static BlockPos ringPoint(ServerLevel world, BlockPos goal, double angle) {
        return HiveMarch.onSurface(
            world,
            new BlockPos(
                Mth.floor(goal.getX() + Math.cos(angle) * STAGING_RANGE),
                goal.getY(),
                Mth.floor(goal.getZ() + Math.sin(angle) * STAGING_RANGE)
            )
        );
    }

    private static @Nullable Player findVictim(ServerLevel world, BlockPos center, double range) {
        Player nearest = null;
        var nearestDistance = range * range;

        for (var player : world.players()) {
            var distance = center.distSqr(player.blockPosition());

            if (distance <= nearestDistance && isRaidable(world, player)) {
                nearestDistance = distance;
                nearest = player;
            }
        }

        return nearest;
    }

    private static @Nullable LivingEntity findPrey(
        ServerLevel world,
        HiveMemory hive,
        BlockPos center,
        Player victim,
        AbstractAlienEntity hunter,
        double range
    ) {
        LivingEntity best = null;
        var bestScore = Double.MAX_VALUE;

        for (
            var prey : world.getEntitiesOfClass(
                LivingEntity.class,
                victim.getBoundingBox().inflate(PREY_RANGE),
                candidate -> !(candidate instanceof Enemy) && !(candidate instanceof AbstractAlienEntity)
                    && HostFinder.isSuitable(hunter, hive, candidate, hive.useFor(candidate, hunter.getUUID()))
            )
        ) {
            var distance = center.distSqr(prey.blockPosition());

            if (
                distance < MIN_RAID_DISTANCE_SQR || distance > range * range
                    || HiveTerrain.isBuried(world, prey.blockPosition(), BURIED_DEPTH)
            ) {
                continue;
            }

            var favoured = prey.getType().builtInRegistryHolder().is(ModTags.XENOMORPH_HOST);
            var score = Math.sqrt(distance) + (favoured ? 0.0D : range);

            if (score < bestScore) {
                bestScore = score;
                best = prey;
            }
        }

        return best;
    }

    private static boolean isBeaten(LivingEntity victim) {
        return !victim.isAlive() || victim.getVehicle() instanceof AbstractAlienEntity
            || TargetingUtils.isFacehuggerAttached(victim) || InfectionManager.isInfected(victim);
    }

    private boolean isStealable(ServerLevel world) {
        return target != null && !target.isRemoved() && target.level() == world && !isBeaten(target);
    }

    private static boolean isRaidable(ServerLevel world, Player player) {
        return !player.isRemoved() && player.level() == world && !player.isCreative() && !player.isSpectator()
            && !isBeaten(player);
    }

    private static List<AbstractAlienEntity> muster(
        ServerLevel world,
        HiveMemory hive,
        BlockPos center,
        Player victim,
        boolean runners,
        long tick
    ) {
        var party = new ArrayList<>(
            world.getEntitiesOfClass(
                AbstractAlienEntity.class,
                new AABB(center).inflate(MUSTER_RANGE),
                alien -> (runners ? alien instanceof RunnerEntity : alien instanceof XenomorphEntity)
                    && alien.isMemberOf(hive) && alien.canJoinPack()
                    && alien.getHuntTarget() == null && !alien.isWrithing()
                    && alien.getHealth() > alien.getMaxHealth() * FIT_HEALTH
                    && !hive.hosts().isHunting(alien.getUUID(), tick)
            )
        );
        party.sort(Comparator.comparingDouble(alien -> alien.distanceToSqr(victim)));
        return party;
    }
}
