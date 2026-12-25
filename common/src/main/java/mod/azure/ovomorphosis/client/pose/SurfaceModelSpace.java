package mod.azure.ovomorphosis.client.pose;

import mod.azure.azurelib.animation.pose.AzEntityModelSpace;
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
            return uprightSpace(entity).modelToEntity(entity, partialTick, point);
        }

        point.set(-point.x, point.y - PIVOT_HEIGHT, -point.z);
        alien.getSurfaceOrientation().interpolate(partialTick, ROTATION).transform(point);
        point.y += PIVOT_HEIGHT;
        return point.mul(alien.getBodyScale());
    }

    public static Vector3f entityToModel(LivingEntity entity, float partialTick, Vector3f point) {
        if (!(entity instanceof AbstractAlienEntity alien) || !isTilted(alien)) {
            return uprightSpace(entity).entityToModel(entity, partialTick, point);
        }

        point.div(alien.getBodyScale());
        point.y -= PIVOT_HEIGHT;
        alien.getSurfaceOrientation().interpolate(partialTick, ROTATION).conjugate().transform(point);
        return point.set(-point.x, point.y + PIVOT_HEIGHT, -point.z);
    }

    public static float scaleOf(LivingEntity entity) {
        return entity instanceof AbstractAlienEntity alien ? alien.getBodyScale() : entity.getScale();
    }

    private static AzEntityModelSpace uprightSpace(LivingEntity entity) {
        var growth = scaleOf(entity) / entity.getScale();
        return AzEntityModelSpace.scaled(growth, growth);
    }

    private static boolean isTilted(AbstractAlienEntity alien) {
        return !alien.isPassenger() && alien.getSurfaceOrientation().isActive(alien.isClinging());
    }
}
