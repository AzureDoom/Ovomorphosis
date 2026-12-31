package mod.azure.ovomorphosis.client.pose;

import mod.azure.azurelib.animation.pose.AzVectors;
import mod.azure.azurelib.util.math.Vector3f;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.Vec3d;

import mod.azure.ovomorphosis.entities.AbstractAlienEntity;

public final class SurfaceFrame {

    private EnumFacing attach = EnumFacing.DOWN;

    private float contactX;

    private float contactY;

    private float contactZ;

    public void update(EntityLivingBase entity) {
        attach = EnumFacing.DOWN;
        contactX = 0.0F;
        contactY = 0.0F;
        contactZ = 0.0F;

        if (entity instanceof AbstractAlienEntity && ((AbstractAlienEntity) entity).isClinging()) {
            AbstractAlienEntity alien = (AbstractAlienEntity) entity;
            float half = (float) alien.getCrawlHalf();
            attach = alien.getAttachFace();
            contactX = attach.getFrontOffsetX() * half;
            contactY = half + attach.getFrontOffsetY() * half;
            contactZ = attach.getFrontOffsetZ() * half;
        }
    }

    public EnumFacing attach() {
        return attach;
    }

    public Vector3f entityToFrame(Vector3f point) {
        point.add(-contactX, -contactY, -contactZ);
        return rotate(point);
    }

    public Vector3f frameToEntity(Vector3f point) {
        float x = point.x;
        float y = point.y;
        float z = point.z;

        switch (attach) {
            case DOWN:
                point.set(x, y, z);
                break;
            case UP:
                point.set(x, -y, z);
                break;
            case NORTH:
                point.set(x, z, y);
                break;
            case SOUTH:
                point.set(x, z, -y);
                break;
            case WEST:
                point.set(y, x, z);
                break;
            case EAST:
                point.set(-y, x, z);
                break;
        }

        point.add(contactX, contactY, contactZ);
        return point;
    }

    public Vec3d contact(Vec3d entityPosition) {
        return entityPosition.addVector(contactX, contactY, contactZ);
    }

    public Vec3d rotate(Vec3d world) {
        switch (attach) {
            case DOWN:
                return world;
            case UP:
                return new Vec3d(world.x, -world.y, world.z);
            case NORTH:
                return new Vec3d(world.x, world.z, world.y);
            case SOUTH:
                return new Vec3d(world.x, -world.z, world.y);
            case WEST:
                return new Vec3d(world.y, world.x, world.z);
            case EAST:
                return new Vec3d(world.y, -world.x, world.z);
            default:
                throw new IllegalStateException();
        }
    }

    private Vector3f rotate(Vector3f point) {
        float x = point.x;
        float y = point.y;
        float z = point.z;

        switch (attach) {
            case DOWN:
                return point;
            case UP:
                return AzVectors.set(point, x, -y, z);
            case NORTH:
                return AzVectors.set(point, x, z, y);
            case SOUTH:
                return AzVectors.set(point, x, -z, y);
            case WEST:
                return AzVectors.set(point, y, x, z);
            case EAST:
                return AzVectors.set(point, y, -x, z);
            default:
                throw new IllegalStateException();
        }
    }
}
