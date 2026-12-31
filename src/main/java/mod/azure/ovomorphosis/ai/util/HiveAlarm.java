package mod.azure.ovomorphosis.ai.util;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.math.Vec3d;

import java.util.List;

import mod.azure.ovomorphosis.entities.AbstractAlienEntity;

public final class HiveAlarm {

    private static final double NEST_RANGE = 12.0D;

    private HiveAlarm() {}

    public static void wakeNest(AbstractAlienEntity mob, EntityLivingBase target) {
        for (AbstractAlienEntity sleeper : findSleepers(mob)) {
            sleeper.answerCall(target);
        }
    }

    public static void disturbNest(AbstractAlienEntity mob, Vec3d source) {
        for (AbstractAlienEntity sleeper : findSleepers(mob)) {
            sleeper.hearNoise(source);
        }
    }

    private static List<AbstractAlienEntity> findSleepers(AbstractAlienEntity mob) {
        return mob.world.getEntitiesWithinAABB(
            AbstractAlienEntity.class,
            mob.getEntityBoundingBox().grow(NEST_RANGE),
            other -> other != mob && other.isEntityAlive() && other.isHiding()
        );
    }
}
