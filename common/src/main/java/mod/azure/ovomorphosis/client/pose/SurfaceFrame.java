package mod.azure.ovomorphosis.client.pose;

import net.minecraft.core.Direction;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import mod.azure.ovomorphosis.entities.AbstractAlienEntity;

public final class SurfaceFrame {

    private Direction attach = Direction.DOWN;

    private float contactX;

    private float contactY;

    private float contactZ;

    public void update(LivingEntity entity) {
        attach = Direction.DOWN;
        contactX = 0.0F;
        contactY = 0.0F;
        contactZ = 0.0F;

        if (entity instanceof AbstractAlienEntity alien && alien.isClinging()) {
            var half = (float) alien.getCrawlHalf();
            attach = alien.getAttachFace();
            contactX = attach.getStepX() * half;
            contactY = half + attach.getStepY() * half;
            contactZ = attach.getStepZ() * half;
        }
    }

    public Direction attach() {
        return attach;
    }

    public Vector3f entityToFrame(Vector3f point) {
        return rotate(point.sub(contactX, contactY, contactZ));
    }

    public Vector3f frameToEntity(Vector3f point) {
        var x = point.x;
        var y = point.y;
        var z = point.z;

        switch (attach) {
            case DOWN -> point.set(x, y, z);
            case UP -> point.set(x, -y, z);
            case NORTH -> point.set(x, z, y);
            case SOUTH -> point.set(x, z, -y);
            case WEST -> point.set(y, x, z);
            case EAST -> point.set(-y, x, z);
        }

        return point.add(contactX, contactY, contactZ);
    }

    public Vec3 contact(Vec3 entityPosition) {
        return entityPosition.add(contactX, contactY, contactZ);
    }

    public Vec3 rotate(Vec3 world) {
        return switch (attach) {
            case DOWN -> world;
            case UP -> new Vec3(world.x, -world.y, world.z);
            case NORTH -> new Vec3(world.x, world.z, world.y);
            case SOUTH -> new Vec3(world.x, -world.z, world.y);
            case WEST -> new Vec3(world.y, world.x, world.z);
            case EAST -> new Vec3(world.y, -world.x, world.z);
        };
    }

    private Vector3f rotate(Vector3f point) {
        var x = point.x;
        var y = point.y;
        var z = point.z;

        return switch (attach) {
            case DOWN -> point;
            case UP -> point.set(x, -y, z);
            case NORTH -> point.set(x, z, y);
            case SOUTH -> point.set(x, -z, y);
            case WEST -> point.set(y, x, z);
            case EAST -> point.set(y, -x, z);
        };
    }
}
