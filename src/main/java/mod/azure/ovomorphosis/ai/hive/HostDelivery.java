package mod.azure.ovomorphosis.ai.hive;

import com.azure.azurecortex.util.McCompat;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.MobEffects;
import net.minecraft.potion.PotionEffect;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.WorldServer;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;

import mod.azure.ovomorphosis.ai.util.HiveMemory;
import mod.azure.ovomorphosis.ai.util.TargetingUtils;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.entities.facehugger.FacehuggerEntity;
import mod.azure.ovomorphosis.entities.ovomorph.OvomorphEntity;
import mod.azure.ovomorphosis.registry.BlockRegistry;
import mod.azure.ovomorphosis.util.BlockCompat;
import mod.azure.ovomorphosis.util.EntityCompat;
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

    private @Nullable EntityLivingBase vessel;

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

    public boolean choose(AbstractAlienEntity carrier, WorldServer level, HiveMemory hive, EntityLivingBase host) {
        clear();

        if (hive.useFor(host, carrier.getUniqueID()) == HostQuota.Use.IMPREGNATE) {
            return chooseVessel(carrier, level, hive, host) || chooseWeb(carrier, level, hive, host);
        }

        return chooseWeb(carrier, level, hive, host) || chooseVessel(carrier, level, hive, host);
    }

    public boolean reroute(AbstractAlienEntity carrier, WorldServer level, HiveMemory hive, EntityLivingBase host) {
        if (destination != null) {
            failed.put(destination, level.getTotalWorldTime() + FAILED_TICKS);
        }

        clear();
        return chooseVesselInSight(carrier, level, hive, host) || choose(carrier, level, hive, host);
    }

    private boolean hasFailed(BlockPos spot, long tick) {
        failed.values().removeIf(expiry -> expiry <= tick);
        return failed.keySet().stream().anyMatch(known -> known.distanceSq(spot) <= FAILED_RANGE_SQR);
    }

    public boolean refresh(AbstractAlienEntity carrier, WorldServer level, HiveMemory hive, EntityLivingBase host) {
        if (destination == null) {
            return choose(carrier, level, hive, host);
        }

        if (!level.isBlockLoaded(destination)) {
            return true;
        }

        if (!isValid(level, host)) {
            return choose(carrier, level, hive, host);
        }

        if (
            use == HostQuota.Use.EGGMORPH
                && hive.useFor(host, carrier.getUniqueID()) == HostQuota.Use.IMPREGNATE
        ) {
            chooseVessel(carrier, level, hive, host);
        }

        return true;
    }

    public boolean isAtDrop(AbstractAlienEntity carrier) {
        if (
            vessel instanceof FacehuggerEntity && isVessel(vessel)
                && carrier.getDistanceSq(vessel) <= HUGGER_RANGE_SQR && carrier.canEntityBeSeen(vessel)
        ) {
            destination = new BlockPos(carrier);
            return true;
        }

        double distance = carrier.getDistanceSq(
            McCompat.atBottomCenterOf(destination).x,
            McCompat.atBottomCenterOf(destination).y,
            McCompat.atBottomCenterOf(destination).z
        );

        if (distance > NEARBY_RANGE_SQR) {
            nearbyTicks = 0;
            return false;
        }

        return distance <= DROP_RANGE_SQR || ++nearbyTicks >= MAX_NEARBY_TICKS;
    }

    public void complete(AbstractAlienEntity carrier, HiveMemory hive, EntityLivingBase host, long tick) {
        EntityCompat.dismount(host);
        host.setPosition(destination.getX() + 0.5D, destination.getY(), destination.getZ() + 0.5D);
        McCompat.setMotion(host, Vec3d.ZERO);
        hive.hosts().deliver(carrier.getUniqueID(), use, host.getUniqueID(), tick);

        if (use == HostQuota.Use.IMPREGNATE) {
            int held = host instanceof EntityPlayer ? PLAYER_HELD_TICKS : HELD_TICKS;
            host.addPotionEffect(new PotionEffect(MobEffects.SLOWNESS, held, 6, true, true));
            host.addPotionEffect(new PotionEffect(MobEffects.WEAKNESS, held, 1, true, true));

            if (vessel instanceof OvomorphEntity) {
                OvomorphEntity egg = (OvomorphEntity) vessel;
                egg.beginHatching();
            }
        }
    }

    private boolean isValid(WorldServer level, EntityLivingBase host) {
        return use == HostQuota.Use.EGGMORPH
            ? isFreeWeb(level, destination, host)
            : vessel != null && isVessel(vessel)
                && (vessel instanceof OvomorphEntity
                    || new BlockPos(vessel).distanceSq(destination) <= HUGGER_LEASH_SQR);
    }

    private static boolean isVessel(EntityLivingBase entity) {
        return entity instanceof OvomorphEntity && ((OvomorphEntity) entity).isReadyToHatch()
            || entity instanceof FacehuggerEntity && ((FacehuggerEntity) entity).isEntityAlive()
                && !((FacehuggerEntity) entity).isInfertile()
                && !((FacehuggerEntity) entity).isAttachedToHost();
    }

    private boolean chooseVessel(
        AbstractAlienEntity carrier,
        WorldServer level,
        HiveMemory hive,
        EntityLivingBase host
    ) {
        BlockPos center = hive.getDomeCenter().orElse(null);

        if (center == null || !TargetingUtils.isFacehuggerHost(host) || MobUtils.hasBlockingHelmet(host)) {
            return false;
        }

        AxisAlignedBB area = new AxisAlignedBB(center).grow(VESSEL_RANGE);
        return chooseNearest(carrier, hive, level, level.getEntitiesWithinAABB(FacehuggerEntity.class, area))
            || chooseNearest(carrier, hive, level, level.getEntitiesWithinAABB(OvomorphEntity.class, area));
    }

    private boolean chooseVesselInSight(
        AbstractAlienEntity carrier,
        WorldServer level,
        HiveMemory hive,
        EntityLivingBase host
    ) {
        if (!TargetingUtils.isFacehuggerHost(host) || MobUtils.hasBlockingHelmet(host)) {
            return false;
        }

        return chooseNearest(
            carrier,
            hive,
            level,
            level.getEntitiesWithinAABB(
                OvomorphEntity.class,
                carrier.getEntityBoundingBox().grow(REROUTE_RANGE),
                carrier::canEntityBeSeen
            )
        );
    }

    private boolean chooseNearest(
        AbstractAlienEntity carrier,
        HiveMemory hive,
        WorldServer level,
        List<? extends EntityLivingBase> candidates
    ) {
        double bestDistance = Double.MAX_VALUE;
        BlockPos bestSpot = null;
        EntityLivingBase best = null;

        for (EntityLivingBase candidate : candidates) {
            double distance = candidate.getDistanceSq(carrier);

            if (distance >= bestDistance || !isVessel(candidate)) {
                continue;
            }

            BlockPos spot = findSpotBeside(level, candidate);

            if (
                spot != null && !hasFailed(spot, level.getTotalWorldTime())
                    && !hive.hosts().isDestinationTaken(spot, carrier.getUniqueID(), level.getTotalWorldTime())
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

    private boolean chooseWeb(AbstractAlienEntity carrier, WorldServer level, HiveMemory hive, EntityLivingBase host) {
        BlockPos center = hive.getDomeCenter().orElse(new BlockPos(carrier));
        double bestDistance = Double.MAX_VALUE;
        BlockPos best = null;

        for (BlockPos web : hive.getOwnedWebCrosses()) {
            double distance = web.distanceSq(center);

            if (
                distance < bestDistance && level.isBlockLoaded(web) && isFreeWeb(level, web, host)
                    && !hasFailed(web, level.getTotalWorldTime())
                    && !hive.hosts().isDestinationTaken(web, carrier.getUniqueID(), level.getTotalWorldTime())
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

    private static boolean isFreeWeb(WorldServer level, BlockPos web, EntityLivingBase host) {
        return (level.getBlockState(web).getBlock() == BlockRegistry.RESIN_WEB_CROSS)
            && level.getEntitiesWithinAABB(
                EntityLivingBase.class,
                new AxisAlignedBB(web),
                other -> other.isEntityAlive() && !EntityCompat.isSpectator(other) && other != host
                    && (other instanceof OvomorphEntity || !(other instanceof AbstractAlienEntity))
            ).isEmpty();
    }

    private static @Nullable BlockPos findSpotBeside(WorldServer level, EntityLivingBase vessel) {
        BlockPos origin = new BlockPos(vessel);
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;

        for (int x = -2; x <= 2; x++) {
            for (int y = -1; y <= 1; y++) {
                for (int z = -2; z <= 2; z++) {
                    BlockPos spot = origin.add(x, y, z);
                    double distance = spot.distanceSq(origin);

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

    private static boolean isOpenSpot(WorldServer level, BlockPos spot) {
        BlockPos below = spot.down();
        return BlockCompat.isAir(level.getBlockState(spot))
            && BlockCompat.isAir(level.getBlockState(spot.up()))
            && level.getBlockState(below).isSideSolid(level, below, EnumFacing.UP)
            && level.getEntitiesWithinAABB(OvomorphEntity.class, new AxisAlignedBB(spot)).isEmpty();
    }
}
