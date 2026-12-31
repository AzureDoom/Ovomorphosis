package mod.azure.ovomorphosis.util;

import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.Entity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;

public final class CollisionShape {

    private static final double EDGE = 1.0E-4D;

    private static final double SEARCH_MARGIN = 1.0D;

    private final List<AxisAlignedBB> boxes;

    private CollisionShape(List<AxisAlignedBB> boxes) {
        this.boxes = boxes;
    }

    public static CollisionShape of(World world, BlockPos pos, @Nullable Entity entity) {
        return of(world, pos, world.getBlockState(pos), entity, false);
    }

    public static CollisionShape of(
        World world,
        BlockPos pos,
        IBlockState state,
        @Nullable Entity entity,
        boolean actualState
    ) {
        List<AxisAlignedBB> found = new ArrayList<>(2);
        if (state.getCollisionBoundingBox(world, pos) == null && !state.getMaterial().blocksMovement()) {
            return new CollisionShape(found);
        }
        state.addCollisionBoxToList(
            world,
            pos,
            new AxisAlignedBB(pos).grow(SEARCH_MARGIN),
            found,
            entity,
            actualState
        );
        List<AxisAlignedBB> local = new ArrayList<>(found.size());
        for (AxisAlignedBB box : found) {
            local.add(box.offset(-pos.getX(), -pos.getY(), -pos.getZ()));
        }
        return new CollisionShape(local);
    }

    public boolean isEmpty() {
        return boxes.isEmpty();
    }

    public double min(EnumFacing.Axis axis) {
        double result = Double.POSITIVE_INFINITY;
        for (AxisAlignedBB box : boxes) {
            result = Math.min(
                result,
                axis == EnumFacing.Axis.X ? box.minX : axis == EnumFacing.Axis.Y ? box.minY : box.minZ
            );
        }
        return result;
    }

    public double max(EnumFacing.Axis axis) {
        double result = Double.NEGATIVE_INFINITY;
        for (AxisAlignedBB box : boxes) {
            result = Math.max(
                result,
                axis == EnumFacing.Axis.X ? box.maxX : axis == EnumFacing.Axis.Y ? box.maxY : box.maxZ
            );
        }
        return result;
    }

    public boolean touchesFace(EnumFacing face) {
        for (AxisAlignedBB box : boxes) {
            if (touches(box, face)) {
                return true;
            }
        }
        return false;
    }

    public boolean coversFace(EnumFacing face) {
        for (AxisAlignedBB box : boxes) {
            if (touches(box, face) && spansFace(box, face.getAxis())) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    public RayTraceResult clip(Vec3d from, Vec3d to, BlockPos pos) {
        RayTraceResult nearest = null;
        double nearestDistance = Double.MAX_VALUE;
        for (AxisAlignedBB box : boxes) {
            AxisAlignedBB placed = box.offset(pos);
            RayTraceResult hit = placed.contains(from)
                ? new RayTraceResult(from, EnumFacing.UP, pos)
                : placed.calculateIntercept(from, to);
            if (hit != null) {
                double distance = hit.hitVec.squareDistanceTo(from);
                if (distance < nearestDistance) {
                    nearest = hit;
                    nearestDistance = distance;
                }
            }
        }
        return nearest;
    }

    public boolean intersects(AxisAlignedBB area, BlockPos pos) {
        for (AxisAlignedBB box : boxes) {
            if (box.offset(pos).intersects(area)) {
                return true;
            }
        }
        return false;
    }

    private static boolean touches(AxisAlignedBB box, EnumFacing face) {
        switch (face) {
            case DOWN:
                return box.minY <= EDGE;
            case UP:
                return box.maxY >= 1.0D - EDGE;
            case NORTH:
                return box.minZ <= EDGE;
            case SOUTH:
                return box.maxZ >= 1.0D - EDGE;
            case WEST:
                return box.minX <= EDGE;
            default:
                return box.maxX >= 1.0D - EDGE;
        }
    }

    private static boolean spansFace(AxisAlignedBB box, EnumFacing.Axis axis) {
        boolean spansX = box.minX <= EDGE && box.maxX >= 1.0D - EDGE;
        boolean spansY = box.minY <= EDGE && box.maxY >= 1.0D - EDGE;
        boolean spansZ = box.minZ <= EDGE && box.maxZ >= 1.0D - EDGE;
        switch (axis) {
            case X:
                return spansY && spansZ;
            case Y:
                return spansX && spansZ;
            default:
                return spansX && spansY;
        }
    }
}
