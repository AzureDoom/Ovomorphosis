package mod.azure.ovomorphosis.ai.util;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import java.util.List;

import mod.azure.ovomorphosis.entities.AbstractAlienEntity;

public final class HiveAlarm {

    private static final double NEST_RANGE = 12.0D;

    private HiveAlarm() {}

    public static void wakeNest(AbstractAlienEntity mob, LivingEntity target) {
        for (var sleeper : findSleepers(mob)) {
            sleeper.answerCall(target);
        }
    }

    public static void disturbNest(AbstractAlienEntity mob, Vec3 source) {
        for (var sleeper : findSleepers(mob)) {
            sleeper.hearNoise(source);
        }
    }

    private static List<AbstractAlienEntity> findSleepers(AbstractAlienEntity mob) {
        return mob.level()
            .getEntitiesOfClass(
                AbstractAlienEntity.class,
                mob.getBoundingBox().inflate(NEST_RANGE),
                other -> other != mob && other.isAlive() && other.isHiding()
            );
    }
}
