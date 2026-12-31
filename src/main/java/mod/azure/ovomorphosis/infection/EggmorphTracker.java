package mod.azure.ovomorphosis.infection;

import com.azure.azurecortex.util.McCompat;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.play.server.SPacketEntityVelocity;
import net.minecraft.potion.PotionEffect;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.ai.util.TargetingUtils;
import mod.azure.ovomorphosis.blocks.ResinWebBlockEntity;
import mod.azure.ovomorphosis.compat.XenomorphTypesCompat;
import mod.azure.ovomorphosis.data.OvomorphosisSavedData;
import mod.azure.ovomorphosis.entities.ovomorph.OvomorphEntity;
import mod.azure.ovomorphosis.network.OvomorphosisNetwork;
import mod.azure.ovomorphosis.registry.DamageTypeRegistry;
import mod.azure.ovomorphosis.util.AdvancementUtils;
import mod.azure.ovomorphosis.util.EntityCompat;

public final class EggmorphTracker {

    private static final Map<Integer, Map<BlockPos, EggmorphTracker>> ACTIVE = new ConcurrentHashMap<>();

    private static final Map<UUID, SavedEntry> PENDING = new ConcurrentHashMap<>();

    private static final int PENDING_RESOLVE_INTERVAL = 10;

    private static final Map<UUID, BlockPos> HELD = new ConcurrentHashMap<>();

    private static boolean hadState;

    private static final double MOB_PULL_STRENGTH = 0.18D;

    private static final double ESCAPE_RANGE_SQR = 2.0D * 2.0D;

    private static final double PLAYER_PULL_STRENGTH = 0.01D;

    public static final class SavedEntry {

        private final Integer dimension;

        private final BlockPos pos;

        private final UUID entityId;

        private final String phase;

        private final int ticks;

        private final boolean hadNoGravity;

        public SavedEntry(
            Integer dimension,
            BlockPos pos,
            UUID entityId,
            String phase,
            int ticks,
            boolean hadNoGravity
        ) {
            this.dimension = dimension;
            this.pos = pos;
            this.entityId = entityId;
            this.phase = phase;
            this.ticks = ticks;
            this.hadNoGravity = hadNoGravity;
        }

        public Integer dimension() {
            return dimension;
        }

        public BlockPos pos() {
            return pos;
        }

        public UUID entityId() {
            return entityId;
        }

        public String phase() {
            return phase;
        }

        public int ticks() {
            return ticks;
        }

        public boolean hadNoGravity() {
            return hadNoGravity;
        }

        SavedEntry withPhase(String newPhase) {
            return new SavedEntry(dimension, pos, entityId, newPhase, 0, hadNoGravity);
        }
    }

    private static final class Entry {

        final EntityLivingBase entity;

        final boolean hadNoGravity;

        Phase phase;

        int ticks;

        Entry(EntityLivingBase entity, boolean hadNoGravity) {
            this.entity = entity;
            this.hadNoGravity = hadNoGravity;
            this.phase = Phase.SLOWING;
            this.ticks = 0;
        }
    }

    private enum Phase {

        SLOWING,
        TRAPPED,
        DONE;

        static Phase parse(String name) {
            try {
                return Phase.valueOf(name.toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                return SLOWING;
            }
        }
    }

    private final Integer dimension;

    private final BlockPos blockPos;

    private final Map<UUID, Entry> entries = new ConcurrentHashMap<>();

    private EggmorphTracker(Integer dimension, BlockPos blockPos) {
        this.dimension = dimension;
        this.blockPos = blockPos;
    }

    public static List<SavedEntry> snapshotForSave() {
        ArrayList<SavedEntry> result = new ArrayList<SavedEntry>(PENDING.values());
        for (Map<BlockPos, EggmorphTracker> dimensionTrackers : ACTIVE.values()) {
            for (EggmorphTracker tracker : dimensionTrackers.values()) {
                for (Entry entry : tracker.entries.values()) {
                    result.add(
                        new SavedEntry(
                            tracker.dimension,
                            tracker.blockPos,
                            entry.entity.getUniqueID(),
                            entry.phase.name(),
                            entry.ticks,
                            entry.hadNoGravity
                        )
                    );
                }
            }
        }
        return result;
    }

    public static void restorePending(SavedEntry entry) {
        PENDING.put(entry.entityId(), entry);
        hadState = true;
    }

    public static void clearAll() {
        ACTIVE.values()
            .forEach(
                dimensionTrackers -> dimensionTrackers.values()
                    .forEach(tracker -> tracker.entries.values().forEach(EggmorphTracker::releasePhysics))
            );
        ACTIVE.clear();
        HELD.clear();
        PENDING.clear();
        hadState = false;
    }

    public static EggmorphTracker getOrCreate(World level, BlockPos pos) {
        int dimension = level.provider.getDimension();
        return ACTIVE.computeIfAbsent(dimension, key -> new ConcurrentHashMap<>())
            .computeIfAbsent(pos.toImmutable(), p -> new EggmorphTracker(dimension, p));
    }

    public static void remove(World level, BlockPos pos) {
        Map<BlockPos, EggmorphTracker> dimensionTrackers = ACTIVE.get(level.provider.getDimension());
        if (dimensionTrackers != null) {
            EggmorphTracker tracker = dimensionTrackers.remove(pos);
            if (tracker != null) {
                tracker.entries.values().forEach(entry -> {
                    HELD.remove(entry.entity.getUniqueID(), pos);
                    releasePhysics(entry);
                    sendClear(entry);
                });
            }
        }

        PENDING.replaceAll(
            (uuid, pending) -> pending.dimension().equals(level.provider.getDimension()) && pending.pos().equals(pos)
                ? pending.withPhase(Phase.DONE.name())
                : pending
        );
    }

    public static int countActiveNear(World level, BlockPos origin, double radius) {
        Map<BlockPos, EggmorphTracker> dimensionTrackers = ACTIVE.get(level.provider.getDimension());
        if (dimensionTrackers == null)
            return 0;

        double radiusSqr = radius * radius;
        int count = 0;
        for (EggmorphTracker tracker : dimensionTrackers.values()) {
            if (origin.distanceSq(tracker.blockPos) <= radiusSqr)
                count += tracker.entries.size();
        }
        return count;
    }

    public static void tickAll(WorldServer level) {
        if (!PENDING.isEmpty() && level.getTotalWorldTime() % PENDING_RESOLVE_INTERVAL == 0) {
            resolvePending(level);
        }

        Map<BlockPos, EggmorphTracker> dimensionTrackers = ACTIVE.get(level.provider.getDimension());
        if (dimensionTrackers != null) {
            Iterator<Map.Entry<BlockPos, EggmorphTracker>> it = dimensionTrackers.entrySet().iterator();
            while (it.hasNext()) {
                EggmorphTracker tracker = it.next().getValue();
                tracker.tick();
                if (tracker.entries.isEmpty()) {
                    it.remove();
                }
            }
        }

        boolean hasState = hasAnyState();

        if (hasState || hadState) {
            OvomorphosisSavedData.get(level).markDirty();
        }

        hadState = hasState;
    }

    private static boolean hasAnyState() {
        if (!PENDING.isEmpty())
            return true;
        for (Map<BlockPos, EggmorphTracker> dimensionTrackers : ACTIVE.values()) {
            if (!dimensionTrackers.isEmpty())
                return true;
        }
        return false;
    }

    private static void resolvePending(WorldServer level) {
        Iterator<Map.Entry<UUID, SavedEntry>> it = PENDING.entrySet().iterator();
        while (it.hasNext()) {
            SavedEntry pending = it.next().getValue();

            if (!(level.getEntityFromUuid(pending.entityId()) instanceof EntityLivingBase)) {
                continue;
            }

            EntityLivingBase living = (EntityLivingBase) level.getEntityFromUuid(pending.entityId());

            boolean sameDimension = pending.dimension().equals(level.provider.getDimension());

            if (sameDimension && !level.isBlockLoaded(pending.pos())) {
                continue;
            }

            it.remove();

            Phase phase = Phase.parse(pending.phase());
            boolean webStillExists = sameDimension
                && level.getTileEntity(pending.pos()) instanceof ResinWebBlockEntity;

            if (
                !webStillExists || phase == Phase.DONE || !living.isEntityAlive() || XenomorphTypesCompat.blocksHost(
                    living
                )
            ) {
                living.setNoGravity(pending.hadNoGravity());
                living.noClip = false;
                continue;
            }

            EggmorphTracker tracker = getOrCreate(level, pending.pos());
            Entry entry = new Entry(living, pending.hadNoGravity());
            entry.phase = phase;
            entry.ticks = pending.ticks();
            if (entry.phase == Phase.TRAPPED) {
                tracker.trapEntity(living);
            }
            HELD.put(living.getUniqueID(), pending.pos());
            tracker.entries.put(living.getUniqueID(), entry);
        }
    }

    public static boolean isHeld(EntityLivingBase entity) {
        return !HELD.isEmpty() && !(entity instanceof EntityPlayer) && HELD.containsKey(entity.getUniqueID());
    }

    public void onEntityInside(EntityLivingBase entity) {
        if (TargetingUtils.isFromBlacklistedMod(entity) || TargetingUtils.isUndead(entity)) {
            return;
        }

        BlockPos holder = HELD.get(entity.getUniqueID());

        if (
            holder != null && !holder.equals(blockPos) || !isInsideBlock(entity) || XenomorphTypesCompat.blocksHost(
                entity
            )
        ) {
            return;
        }

        HELD.put(entity.getUniqueID(), blockPos);
        entries.computeIfAbsent(entity.getUniqueID(), id -> new Entry(entity, entity.hasNoGravity()));
    }

    private void tick() {
        Iterator<Entry> it = entries.values().iterator();
        while (it.hasNext()) {
            Entry entry = it.next();

            if (entry.entity.isDead || isUnloaded(entry.entity)) {
                it.remove();
                HELD.remove(entry.entity.getUniqueID(), blockPos);
                parkIfUnloaded(entry);
                continue;
            }

            if (
                entry.entity instanceof EntityPlayer
                    && (((EntityPlayer) entry.entity).isCreative() || ((EntityPlayer) entry.entity).isSpectator())
            ) {
                releasePhysics(entry);
                sendClear(entry);
                it.remove();
                HELD.remove(entry.entity.getUniqueID(), blockPos);
                continue;
            }

            if (
                !entry.entity.isEntityAlive() || TargetingUtils.isUndead(entry.entity)
                    || TargetingUtils.isFacehuggerAttached(entry.entity)
                    || InfectionManager.isInfected(entry.entity)
                    || XenomorphTypesCompat.blocksHost(entry.entity)
            ) {
                releasePhysics(entry);
                sendClear(entry);
                it.remove();
                HELD.remove(entry.entity.getUniqueID(), blockPos);
                continue;
            }

            entry.ticks++;

            if (entry.ticks % 10 == 0) {
                syncProgress(entry);
            }

            switch (entry.phase) {
                case SLOWING:
                    applySlow(entry.entity);

                    if (hasLeft(entry.entity)) {
                        releasePhysics(entry);
                        sendClear(entry);
                        it.remove();
                        HELD.remove(entry.entity.getUniqueID(), blockPos);
                        break;
                    }

                    if (entry.ticks >= 100) {
                        entry.phase = Phase.TRAPPED;
                        entry.ticks = 0;
                        entry.entity.setPosition(blockPos.getX() + 0.5, blockPos.getY(), blockPos.getZ() + 0.5);
                        trapEntity(entry.entity);
                    }
                    break;
                case TRAPPED:
                    if (hasLeft(entry.entity)) {
                        releasePhysics(entry);
                        sendClear(entry);
                        it.remove();
                        HELD.remove(entry.entity.getUniqueID(), blockPos);
                        break;
                    }

                    trapEntity(entry.entity);

                    if (entry.ticks >= CommonMod.getConfig().eggmorphTotalTicks) {
                        eggmorph(entry);
                        it.remove();
                        HELD.remove(entry.entity.getUniqueID(), blockPos);
                    }
                    break;
                case DONE:
                    it.remove();
                    HELD.remove(entry.entity.getUniqueID(), blockPos);
                    break;
            }
        }
    }

    private static boolean isUnloaded(EntityLivingBase entity) {
        return entity.world.getEntityByID(entity.getEntityId()) != entity;
    }

    private void parkIfUnloaded(Entry entry) {
        if (!entry.entity.isEntityAlive() && entry.entity.getHealth() <= 0.0F) {
            return;
        }

        PENDING.put(
            entry.entity.getUniqueID(),
            new SavedEntry(
                dimension,
                blockPos,
                entry.entity.getUniqueID(),
                entry.phase.name(),
                entry.ticks,
                entry.hadNoGravity
            )
        );
    }

    private void applySlow(EntityLivingBase entity) {
        if (entity instanceof EntityLiving) {
            EntityLiving mob = (EntityLiving) entity;
            mob.getNavigator().clearPath();
            mob.setAttackTarget(null);
        }

        double cx = blockPos.getX() + 0.5;
        double cy = blockPos.getY() + 0.5;
        double cz = blockPos.getZ() + 0.5;
        Vec3d toCenter = new Vec3d(
            cx - entity.posX,
            cy - entity.posY,
            cz - entity.posZ
        );

        if (entity instanceof EntityPlayerMP) {
            EntityPlayerMP serverPlayer = (EntityPlayerMP) entity;
            boolean hasInput = Math.abs(serverPlayer.moveStrafing) > 0.01F
                || Math.abs(serverPlayer.moveForward) > 0.01F;

            if (McCompat.lengthSqr(toCenter) > 0.01D) {
                Vec3d pull = toCenter.normalize().scale(PLAYER_PULL_STRENGTH);
                if (hasInput) {
                    Vec3d current = McCompat.motion(serverPlayer);
                    McCompat.setMotion(serverPlayer, current.x + pull.x, current.y + pull.y, current.z + pull.z);
                } else {
                    McCompat.setMotion(serverPlayer, pull);
                }
            }

            serverPlayer.isAirBorne = true;
            serverPlayer.connection.sendPacket(new SPacketEntityVelocity(serverPlayer));
        } else {
            pullToCenter(entity);
        }
    }

    private void pullToCenter(EntityLivingBase entity) {
        Vec3d offset = McCompat.atBottomCenterOf(blockPos).subtract(entity.getPositionVector());
        double distance = offset.lengthVector();

        if (distance > 1.0E-3D) {
            EntityCompat.setPosition(
                entity,
                entity.getPositionVector().add(offset.scale(Math.min(1.0D, MOB_PULL_STRENGTH / distance)))
            );
        }

        McCompat.setMotion(entity, Vec3d.ZERO);
        entity.isAirBorne = true;
    }

    private void trapEntity(EntityLivingBase entity) {
        if (!(entity instanceof EntityPlayer)) {
            pullToCenter(entity);
        }

        McCompat.setMotion(entity, 0, 0, 0);
        entity.fallDistance = 0F;
        entity.setNoGravity(true);
        entity.noClip = true;
        if (entity instanceof EntityLiving) {
            EntityLiving mob = (EntityLiving) entity;
            mob.getNavigator().clearPath();
            mob.setAttackTarget(null);
        }
    }

    private static void releasePhysics(Entry entry) {
        entry.entity.setNoGravity(entry.hadNoGravity);
        entry.entity.noClip = false;
    }

    private static void sendClear(Entry entry) {
        if (entry.entity.world instanceof WorldServer) {
            OvomorphosisNetwork.sendEggmorphProgress(
                entry.entity.getEntityId(),
                0f,
                entry.entity
            );
        }
    }

    private void syncProgress(Entry entry) {
        float progress = entry.phase == Phase.TRAPPED
            ? (float) entry.ticks / CommonMod.getConfig().eggmorphTotalTicks
            : 0f;

        if (entry.entity.world instanceof WorldServer) {
            OvomorphosisNetwork.sendEggmorphProgress(
                entry.entity.getEntityId(),
                progress,
                entry.entity
            );
        }
    }

    private void eggmorph(Entry entry) {
        releasePhysics(entry);
        sendClear(entry);

        World level = entry.entity.world;
        List<PotionEffect> effects = entry.entity.getActivePotionEffects()
            .stream()
            .map(PotionEffect::new)
            .collect(Collectors.toList());
        entry.entity.attackEntityFrom(DamageTypeRegistry.EGGMORPH, Float.MAX_VALUE);
        if (entry.entity.isEntityAlive())
            return;

        OvomorphEntity ovomorph = new OvomorphEntity(level);
        ovomorph.setPosition(blockPos.getX() + 0.5, blockPos.getY(), blockPos.getZ() + 0.5);
        ovomorph.noClip = true;
        level.spawnEntity(ovomorph);
        ovomorph.noClip = false;

        for (PotionEffect effect : effects) {
            ovomorph.addPotionEffect(effect);
        }

        if (entry.entity instanceof EntityPlayerMP) {
            EntityPlayerMP serverPlayer = (EntityPlayerMP) entry.entity;
            AdvancementUtils.triggerAdvancement(serverPlayer, "eggmorphed");
        }
    }

    private boolean hasLeft(EntityLivingBase entity) {
        if (entity instanceof EntityPlayer) {
            return !isInsideBlock(entity);
        }

        return entity.isRiding()
            || entity.getPositionVector().squareDistanceTo(McCompat.atBottomCenterOf(blockPos)) > ESCAPE_RANGE_SQR;
    }

    private boolean isInsideBlock(EntityLivingBase entity) {
        double centeredX = blockPos.getX() + 0.5;
        double centeredZ = blockPos.getZ() + 0.5;
        return Math.abs(entity.posX - centeredX) <= 0.5
            && Math.abs(entity.posZ - centeredZ) <= 0.5
            && Math.abs(new BlockPos(entity).getY() - blockPos.getY()) <= 1;
    }
}
