package mod.azure.ovomorphosis.ai.hive;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import mod.azure.ovomorphosis.ai.util.HiveMemory;
import mod.azure.ovomorphosis.ai.util.TargetingUtils;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.entities.facehugger.FacehuggerEntity;
import mod.azure.ovomorphosis.entities.ovomorph.OvomorphEntity;
import mod.azure.ovomorphosis.registry.BlockRegistry;
import mod.azure.ovomorphosis.util.MobUtils;

public final class HostDelivery {

    private static final int HELD_TICKS = 400;

    private static final int PLAYER_HELD_TICKS = 100;

    private static final double VESSEL_RANGE = 48.0D;

    private static final double HUGGER_LEASH_SQR = 10.0D * 10.0D;

    private static final double DROP_RANGE_SQR = 1.8D * 1.8D;

    private static final double NEARBY_RANGE_SQR = 4.5D * 4.5D;

    private static final double HUGGER_RANGE_SQR = 5.0D * 5.0D;

    private static final int MAX_NEARBY_TICKS = 30;

    private static final int FAILED_TICKS = 1200;

    private static final double FAILED_RANGE_SQR = 2.0D * 2.0D;

    private static final double REROUTE_RANGE = 4.0D;

    private final Map<BlockPos, Long> failed = new HashMap<>();

    private int nearbyTicks;

    private HostQuota.Use use = HostQuota.Use.EGGMORPH;

    private @Nullable BlockPos destination;

    private @Nullable LivingEntity vessel;

    public HostQuota.Use use() {
        return use;
    }

    public @Nullable BlockPos destination() {
        return destination;
    }

    public void clear() {
        use = HostQuota.Use.EGGMORPH;
        destination = null;
        vessel = null;
        nearbyTicks = 0;
    }

    public boolean choose(AbstractAlienEntity carrier, ServerLevel level, HiveMemory hive, LivingEntity host) {
        clear();

        if (hive.useFor(host, carrier.getUUID()) == HostQuota.Use.IMPREGNATE) {
            return chooseVessel(carrier, level, hive, host) || chooseWeb(carrier, level, hive, host);
        }

        return chooseWeb(carrier, level, hive, host) || chooseVessel(carrier, level, hive, host);
    }

    public boolean reroute(AbstractAlienEntity carrier, ServerLevel level, HiveMemory hive, LivingEntity host) {
        if (destination != null) {
            failed.put(destination, level.getGameTime() + FAILED_TICKS);
        }

        clear();
        return chooseVesselInSight(carrier, level, hive, host) || choose(carrier, level, hive, host);
    }

    private boolean hasFailed(BlockPos spot, long tick) {
        failed.values().removeIf(expiry -> expiry <= tick);
        return failed.keySet().stream().anyMatch(known -> known.distSqr(spot) <= FAILED_RANGE_SQR);
    }

    public boolean refresh(AbstractAlienEntity carrier, ServerLevel level, HiveMemory hive, LivingEntity host) {
        if (destination == null) {
            return choose(carrier, level, hive, host);
        }

        if (!level.isLoaded(destination)) {
            return true;
        }

        if (!isValid(level, host)) {
            return choose(carrier, level, hive, host);
        }

        if (
            use == HostQuota.Use.EGGMORPH
                && hive.useFor(host, carrier.getUUID()) == HostQuota.Use.IMPREGNATE
        ) {
            chooseVessel(carrier, level, hive, host);
        }

        return true;
    }

    public boolean isAtDrop(AbstractAlienEntity carrier) {
        if (
            vessel instanceof FacehuggerEntity && isVessel(vessel)
                && carrier.distanceToSqr(vessel) <= HUGGER_RANGE_SQR && carrier.hasLineOfSight(vessel)
        ) {
            destination = carrier.blockPosition();
            return true;
        }

        var distance = carrier.distanceToSqr(Vec3.atBottomCenterOf(destination));

        if (distance > NEARBY_RANGE_SQR) {
            nearbyTicks = 0;
            return false;
        }

        return distance <= DROP_RANGE_SQR || ++nearbyTicks >= MAX_NEARBY_TICKS;
    }

    public void complete(AbstractAlienEntity carrier, HiveMemory hive, LivingEntity host, long tick) {
        host.stopRiding();
        host.setPos(destination.getX() + 0.5D, destination.getY(), destination.getZ() + 0.5D);
        host.setDeltaMovement(Vec3.ZERO);
        hive.hosts().deliver(carrier.getUUID(), use, host.getUUID(), tick);

        if (use == HostQuota.Use.IMPREGNATE) {
            var held = host instanceof Player ? PLAYER_HELD_TICKS : HELD_TICKS;
            host.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, held, 6, true, true));
            host.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, held, 1, true, true));

            if (vessel instanceof OvomorphEntity egg) {
                egg.beginHatching();
            }
        }
    }

    private boolean isValid(ServerLevel level, LivingEntity host) {
        return use == HostQuota.Use.EGGMORPH
            ? isFreeWeb(level, destination, host)
            : vessel != null && isVessel(vessel)
                && (vessel instanceof OvomorphEntity
                    || vessel.blockPosition().distSqr(destination) <= HUGGER_LEASH_SQR);
    }

    private static boolean isVessel(LivingEntity entity) {
        return entity instanceof OvomorphEntity egg && egg.isReadyToHatch()
            || entity instanceof FacehuggerEntity hugger && hugger.isAlive() && !hugger.isInfertile()
                && !hugger.isAttachedToHost();
    }

    private boolean chooseVessel(
        AbstractAlienEntity carrier,
        ServerLevel level,
        HiveMemory hive,
        LivingEntity host
    ) {
        var center = hive.getDomeCenter().orElse(null);

        if (center == null || !TargetingUtils.isFacehuggerHost(host) || MobUtils.hasBlockingHelmet(host)) {
            return false;
        }

        var area = new AABB(center).inflate(VESSEL_RANGE);
        return chooseNearest(carrier, hive, level, level.getEntitiesOfClass(FacehuggerEntity.class, area))
            || chooseNearest(carrier, hive, level, level.getEntitiesOfClass(OvomorphEntity.class, area));
    }

    private boolean chooseVesselInSight(
        AbstractAlienEntity carrier,
        ServerLevel level,
        HiveMemory hive,
        LivingEntity host
    ) {
        if (!TargetingUtils.isFacehuggerHost(host) || MobUtils.hasBlockingHelmet(host)) {
            return false;
        }

        return chooseNearest(
            carrier,
            hive,
            level,
            level.getEntitiesOfClass(
                OvomorphEntity.class,
                carrier.getBoundingBox().inflate(REROUTE_RANGE),
                carrier::hasLineOfSight
            )
        );
    }

    private boolean chooseNearest(
        AbstractAlienEntity carrier,
        HiveMemory hive,
        ServerLevel level,
        List<? extends LivingEntity> candidates
    ) {
        var bestDistance = Double.MAX_VALUE;
        BlockPos bestSpot = null;
        LivingEntity best = null;

        for (var candidate : candidates) {
            var distance = candidate.distanceToSqr(carrier);

            if (distance >= bestDistance || !isVessel(candidate)) {
                continue;
            }

            var spot = findSpotBeside(level, candidate);

            if (
                spot != null && !hasFailed(spot, level.getGameTime())
                    && !hive.hosts().isDestinationTaken(spot, carrier.getUUID(), level.getGameTime())
            ) {
                bestDistance = distance;
                bestSpot = spot;
                best = candidate;
            }
        }

        if (best == null) {
            return false;
        }

        use = HostQuota.Use.IMPREGNATE;
        destination = bestSpot;
        vessel = best;
        return true;
    }

    private boolean chooseWeb(AbstractAlienEntity carrier, ServerLevel level, HiveMemory hive, LivingEntity host) {
        var center = hive.getDomeCenter().orElse(carrier.blockPosition());
        var bestDistance = Double.MAX_VALUE;
        BlockPos best = null;

        for (var web : hive.getOwnedWebCrosses()) {
            var distance = web.distSqr(center);

            if (
                distance < bestDistance && level.isLoaded(web) && isFreeWeb(level, web, host)
                    && !hasFailed(web, level.getGameTime())
                    && !hive.hosts().isDestinationTaken(web, carrier.getUUID(), level.getGameTime())
            ) {
                bestDistance = distance;
                best = web;
            }
        }

        if (best == null) {
            return false;
        }

        use = HostQuota.Use.EGGMORPH;
        destination = best;
        vessel = null;
        return true;
    }

    private static boolean isFreeWeb(ServerLevel level, BlockPos web, LivingEntity host) {
        return level.getBlockState(web).is(BlockRegistry.RESIN_WEB_CROSS.get())
            && level.getEntitiesOfClass(
                LivingEntity.class,
                new AABB(web),
                other -> other.isAlive() && !other.isSpectator() && other != host
                    && (other instanceof OvomorphEntity || !(other instanceof AbstractAlienEntity))
            ).isEmpty();
    }

    private static @Nullable BlockPos findSpotBeside(ServerLevel level, LivingEntity vessel) {
        var origin = vessel.blockPosition();
        BlockPos best = null;
        var bestDistance = Double.MAX_VALUE;

        for (var x = -2; x <= 2; x++) {
            for (var y = -1; y <= 1; y++) {
                for (var z = -2; z <= 2; z++) {
                    var spot = origin.offset(x, y, z);
                    var distance = spot.distSqr(origin);

                    if (x == 0 && z == 0 || distance >= bestDistance || !isOpenSpot(level, spot)) {
                        continue;
                    }

                    bestDistance = distance;
                    best = spot;
                }
            }
        }

        return best;
    }

    private static boolean isOpenSpot(ServerLevel level, BlockPos spot) {
        var below = spot.below();
        return level.getBlockState(spot).isAir()
            && level.getBlockState(spot.above()).isAir()
            && level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)
            && level.getEntitiesOfClass(OvomorphEntity.class, new AABB(spot)).isEmpty();
    }
}
