package mod.azure.ovomorphosis.client.pose;

import mod.azure.azurelib.common.animation.pose.AzEntityModelSpace;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import mod.azure.ovomorphosis.entities.AbstractAlienEntity;

public final class SurfaceModelSpace {

    public static final float PIVOT_HEIGHT = 0.4F;

    private static final Quaternionf ROTATION = new Quaternionf();

    private SurfaceModelSpace() {}

    public static Vector3f modelToEntity(LivingEntity entity, float partialTick, Vector3f point) {
        if (!(entity instanceof AbstractAlienEntity alien) || !isTilted(alien)) {
            return AzEntityModelSpace.DEFAULT.modelToEntity(entity, partialTick, point);
        }

        point.set(-point.x, point.y - PIVOT_HEIGHT, -point.z);
        alien.getSurfaceOrientation().interpolate(partialTick, ROTATION).transform(point);
        point.y += PIVOT_HEIGHT;
        return point.mul(alien.getScale());
    }

    public static Vector3f entityToModel(LivingEntity entity, float partialTick, Vector3f point) {
        if (!(entity instanceof AbstractAlienEntity alien) || !isTilted(alien)) {
            return AzEntityModelSpace.DEFAULT.entityToModel(entity, partialTick, point);
        }

        point.div(alien.getScale());
        point.y -= PIVOT_HEIGHT;
        alien.getSurfaceOrientation().interpolate(partialTick, ROTATION).conjugate().transform(point);
        return point.set(-point.x, point.y + PIVOT_HEIGHT, -point.z);
    }

    private static boolean isTilted(AbstractAlienEntity alien) {
        return !alien.isPassenger() && alien.getSurfaceOrientation().isActive(alien.isClinging());
    }
}
