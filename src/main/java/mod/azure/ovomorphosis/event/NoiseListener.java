package mod.azure.ovomorphosis.event;

import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.SoundEvent;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.IWorldEventListener;
import net.minecraft.world.World;

import java.util.List;
import javax.annotation.Nullable;

import mod.azure.ovomorphosis.ai.util.NoiseKind;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;

public final class NoiseListener implements IWorldEventListener {

    private static final double RANGE = 32.0D;

    private static final double SOURCE_RADIUS = 1.0D;

    private static final String[] SHOT_SOUNDS = { "shoot", "arrow.shoot", ".throw", "gunshot", "gunfire" };

    private static final String[] ACTIVITY_SOUNDS = {
        "step",
        "swim",
        "splash",
        "fall",
        "gallop",
        "jump",
        "flap",
        "elytra",
        "hurt",
        "death",
        "arrow.hit",
        ".eat",
        ".drink",
        "burp" };

    private final World world;

    private NoiseListener(World world) {
        this.world = world;
    }

    static void attach(World world) {
        world.addEventListener(new NoiseListener(world));
    }

    static void broadcast(World world, NoiseKind kind, @Nullable Entity source, Vec3d position) {
        List<AbstractAlienEntity> listeners = findListeners(world, position);
        for (AbstractAlienEntity alien : listeners) {
            if (alien != source) {
                alien.hearSound(kind, source, position);
            }
        }
    }

    private static List<AbstractAlienEntity> findListeners(World world, Vec3d position) {
        return world.getEntitiesWithinAABB(
            AbstractAlienEntity.class,
            around(position, RANGE),
            alien -> alien.isEntityAlive()
                && alien.getDistanceSq(position.x, position.y, position.z) <= RANGE * RANGE
        );
    }

    private static AxisAlignedBB around(Vec3d position, double radius) {
        return new AxisAlignedBB(
            position.x - radius,
            position.y - radius,
            position.z - radius,
            position.x + radius,
            position.y + radius,
            position.z + radius
        );
    }

    @Override
    public void playSoundToAllNearExcept(
        @Nullable EntityPlayer player,
        SoundEvent sound,
        SoundCategory category,
        double x,
        double y,
        double z,
        float volume,
        float pitch
    ) {
        NoiseKind kind = classify(sound, category);
        if (kind == null) {
            return;
        }

        Vec3d position = new Vec3d(x, y, z);
        List<AbstractAlienEntity> listeners = findListeners(world, position);
        if (listeners.isEmpty()) {
            return;
        }

        Entity source = player != null ? player : findSource(position);
        for (AbstractAlienEntity alien : listeners) {
            if (alien != source) {
                alien.hearSound(kind, source, position);
            }
        }
    }

    @Nullable
    private static NoiseKind classify(@Nullable SoundEvent sound, SoundCategory category) {
        if (
            sound == null || category == SoundCategory.BLOCKS || category == SoundCategory.AMBIENT
                || category == SoundCategory.WEATHER
                || category == SoundCategory.MUSIC
                || category == SoundCategory.RECORDS
        ) {
            return null;
        }

        ResourceLocation id = SoundEvent.REGISTRY.getNameForObject(sound);
        if (id == null) {
            return null;
        }
        String path = id.getResourcePath();
        if (matches(path, SHOT_SOUNDS)) {
            return NoiseKind.SHOT;
        }
        return matches(path, ACTIVITY_SOUNDS) ? NoiseKind.ACTIVITY : null;
    }

    private static boolean matches(String path, String[] fragments) {
        for (String fragment : fragments) {
            if (path.contains(fragment)) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    private Entity findSource(Vec3d position) {
        Entity nearest = null;
        double nearestDistance = Double.MAX_VALUE;
        for (
            EntityLivingBase candidate : world.getEntitiesWithinAABB(
                EntityLivingBase.class,
                around(position, SOURCE_RADIUS)
            )
        ) {
            double distance = candidate.getDistanceSq(position.x, position.y, position.z);
            if (distance < nearestDistance) {
                nearestDistance = distance;
                nearest = candidate;
            }
        }
        return nearest;
    }

    @Override
    public void notifyBlockUpdate(World world, BlockPos pos, IBlockState oldState, IBlockState newState, int flags) {}

    @Override
    public void notifyLightSet(BlockPos pos) {}

    @Override
    public void markBlockRangeForRenderUpdate(int x1, int y1, int z1, int x2, int y2, int z2) {}

    @Override
    public void playRecord(SoundEvent sound, BlockPos pos) {}

    @Override
    public void spawnParticle(
        int id,
        boolean ignoreRange,
        double x,
        double y,
        double z,
        double motionX,
        double motionY,
        double motionZ,
        int... parameters
    ) {}

    @Override
    public void spawnParticle(
        int id,
        boolean ignoreRange,
        boolean minimiseLevel,
        double x,
        double y,
        double z,
        double motionX,
        double motionY,
        double motionZ,
        int... parameters
    ) {}

    @Override
    public void onEntityAdded(Entity entity) {}

    @Override
    public void onEntityRemoved(Entity entity) {}

    @Override
    public void broadcastSound(int id, BlockPos pos, int data) {}

    @Override
    public void playEvent(EntityPlayer player, int type, BlockPos pos, int data) {}

    @Override
    public void sendBlockBreakProgress(int breakerId, BlockPos pos, int progress) {}
}
