package mod.azure.ovomorphosis.client.pose;

import mod.azure.azurelib.animation.pose.AzEntityModelSpace;
import mod.azure.azurelib.animation.pose.AzVectors;
import mod.azure.azurelib.util.math.Vector3f;
import net.minecraft.entity.EntityLivingBase;

import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.util.EntityCompat;
import mod.azure.ovomorphosis.util.Rotation3f;

public final class SurfaceModelSpace {

    public static final float PIVOT_HEIGHT = 0.4F;

    private static final Rotation3f ROTATION = new Rotation3f();

    private SurfaceModelSpace() {}

    public static Vector3f modelToEntity(EntityLivingBase entity, float partialTick, Vector3f point) {
        if (!(entity instanceof AbstractAlienEntity) || !isTilted(((AbstractAlienEntity) entity))) {
            return uprightSpace(entity).modelToEntity(entity, partialTick, point);
        }

        AbstractAlienEntity alien = (AbstractAlienEntity) entity;

        point.set(-point.x, point.y - PIVOT_HEIGHT, -point.z);
        alien.getSurfaceOrientation().interpolate(partialTick, ROTATION).transform(point);
        point.y += PIVOT_HEIGHT;
        point.mul(alien.getBodyScale());
        return point;
    }

    public static Vector3f entityToModel(EntityLivingBase entity, float partialTick, Vector3f point) {
        if (!(entity instanceof AbstractAlienEntity) || !isTilted(((AbstractAlienEntity) entity))) {
            return uprightSpace(entity).entityToModel(entity, partialTick, point);
        }

        AbstractAlienEntity alien = (AbstractAlienEntity) entity;

        point.mul(1.0F / alien.getBodyScale());
        point.y -= PIVOT_HEIGHT;
        alien.getSurfaceOrientation().interpolate(partialTick, ROTATION).conjugate().transform(point);
        return AzVectors.set(point, -point.x, point.y + PIVOT_HEIGHT, -point.z);
    }

    public static float scaleOf(EntityLivingBase entity) {
        return entity instanceof AbstractAlienEntity
            ? ((AbstractAlienEntity) entity).getBodyScale()
            : EntityCompat.getScale(entity);
    }

    private static AzEntityModelSpace uprightSpace(EntityLivingBase entity) {
        float growth = scaleOf(entity) / EntityCompat.getScale(entity);
        return AzEntityModelSpace.scaled(growth, growth);
    }

    private static boolean isTilted(AbstractAlienEntity alien) {
        return !alien.isRiding() && alien.getSurfaceOrientation().isActive(alien.isClinging());
    }
}
