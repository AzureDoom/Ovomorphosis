package mod.azure.ovomorphosis.util;

import mod.azure.azurelib.util.math.Vector3f;
import net.minecraft.entity.Entity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.Optional;
import java.util.Random;
import javax.annotation.Nullable;

public final class VecCompat {

    private VecCompat() {}

    public static Vec3d lerp(Vec3d from, Vec3d to, double delta) {
        return new Vec3d(
            from.x + (to.x - from.x) * delta,
            from.y + (to.y - from.y) * delta,
            from.z + (to.z - from.z) * delta
        );
    }

    public static Vector3f toVector3f(Vec3d vec) {
        return new Vector3f((float) vec.x, (float) vec.y, (float) vec.z);
    }

    public static Vec3d toVec3d(Vector3f vec) {
        return new Vec3d(vec.x, vec.y, vec.z);
    }

    public static Vec3d center(AxisAlignedBB box) {
        return new Vec3d(
            (box.minX + box.maxX) * 0.5D,
            (box.minY + box.maxY) * 0.5D,
            (box.minZ + box.maxZ) * 0.5D
        );
    }

    public static AxisAlignedBB boxAt(Vec3d position, double width, double height) {
        double half = width * 0.5D;
        return new AxisAlignedBB(
            position.x - half,
            position.y,
            position.z - half,
            position.x + half,
            position.y + height,
            position.z + half
        );
    }

    public static Optional<Vec3d> clip(AxisAlignedBB box, Vec3d from, Vec3d to) {
        RayTraceResult hit = box.calculateIntercept(from, to);
        return hit == null ? Optional.empty() : Optional.of(hit.hitVec);
    }

    @Nullable
    public static RayTraceResult clip(World world, Vec3d from, Vec3d to) {
        RayTraceResult hit = world.rayTraceBlocks(from, to, false, true, false);
        return hit != null && hit.typeOfHit == RayTraceResult.Type.BLOCK ? hit : null;
    }

    public static boolean isInside(World world, RayTraceResult hit, Vec3d from) {
        AxisAlignedBB box = world.getBlockState(hit.getBlockPos()).getCollisionBoundingBox(world, hit.getBlockPos());
        return box != null && box.offset(hit.getBlockPos()).contains(from);
    }

    public static Vec3d normal(EnumFacing face) {
        return new Vec3d(face.getFrontOffsetX(), face.getFrontOffsetY(), face.getFrontOffsetZ());
    }

    public static EnumFacing nearestFace(float x, float y, float z) {
        EnumFacing nearest = EnumFacing.NORTH;
        float best = Float.NEGATIVE_INFINITY;
        for (EnumFacing face : EnumFacing.values()) {
            float alignment = x * face.getFrontOffsetX() + y * face.getFrontOffsetY() + z * face.getFrontOffsetZ();
            if (alignment > best) {
                best = alignment;
                nearest = face;
            }
        }
        return nearest;
    }

    public static Vec3d centerOf(AxisAlignedBB box) {
        return new Vec3d(
            (box.minX + box.maxX) * 0.5D,
            (box.minY + box.maxY) * 0.5D,
            (box.minZ + box.maxZ) * 0.5D
        );
    }

    public static Vec3d cross(Vec3d first, Vec3d second) {
        return new Vec3d(
            first.y * second.z - first.z * second.y,
            first.z * second.x - first.x * second.z,
            first.x * second.y - first.y * second.x
        );
    }

    public static int nextInt(Random random, int min, int max) {
        return min + random.nextInt(max - min + 1);
    }

    public static Vec3d position(Entity entity, float partialTick) {
        return new Vec3d(
            entity.lastTickPosX + (entity.posX - entity.lastTickPosX) * partialTick,
            entity.lastTickPosY + (entity.posY - entity.lastTickPosY) * partialTick,
            entity.lastTickPosZ + (entity.posZ - entity.lastTickPosZ) * partialTick
        );
    }
}
