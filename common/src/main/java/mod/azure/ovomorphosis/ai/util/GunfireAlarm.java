package mod.azure.ovomorphosis.ai.util;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.WeakHashMap;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;

public final class GunfireAlarm {

    private static final int REPORT_INTERVAL = 20;

    private static final double MAX_VERTICAL_RANGE = 64.0D;

    private static final double GUESS_ERROR = 0.1D;

    private static final Map<LivingEntity, Long> LAST_REPORT = new WeakHashMap<>();

    private GunfireAlarm() {}

    public static void onEntityAdded(ServerLevel level, Entity entity) {
        if (!(entity instanceof Projectile projectile) || !(projectile.getOwner() instanceof LivingEntity shooter)) {
            return;
        }

        var weapon = findGun(shooter);

        if (weapon != null) {
            report(level, shooter, weapon);
        }
    }

    public static void report(ServerLevel level, LivingEntity shooter, ItemStack weapon) {
        if (shooter instanceof AbstractAlienEntity || shooter instanceof Player player && player.isCreative()) {
            return;
        }

        var config = CommonMod.getConfig();
        var range = WeaponThreat.isSuppressed(weapon)
            ? Math.min(config.suppressedGunfireRange, config.gunfireRange)
            : config.gunfireRange;

        if (range <= 0) {
            return;
        }

        var tick = level.getGameTime();
        var last = LAST_REPORT.get(shooter);

        if (last != null && tick >= last && tick - last < REPORT_INTERVAL) {
            return;
        }

        LAST_REPORT.put(shooter, tick);

        var area = shooter.getBoundingBox().inflate(range, Math.min(range, MAX_VERTICAL_RANGE), range);

        for (var alien : level.getEntitiesOfClass(AbstractAlienEntity.class, area, LivingEntity::isAlive)) {
            var distance = alien.distanceTo(shooter);

            if (distance <= range) {
                var error = distance * GUESS_ERROR;
                var random = alien.getRandom();
                alien.hearGunfire(
                    shooter.position()
                        .add(
                            (random.nextDouble() * 2.0D - 1.0D) * error,
                            0.0D,
                            (random.nextDouble() * 2.0D - 1.0D) * error
                        )
                );
            }
        }
    }

    public static boolean isMuffled(@Nullable Entity source, AbstractAlienEntity listener) {
        if (!(source instanceof LivingEntity shooter)) {
            return false;
        }

        var weapon = findGun(shooter);
        var range = CommonMod.getConfig().suppressedGunfireRange;
        return weapon != null && WeaponThreat.isSuppressed(weapon) && listener.distanceToSqr(shooter) > range * range;
    }

    private static @Nullable ItemStack findGun(LivingEntity shooter) {
        if (WeaponThreat.isGun(shooter.getMainHandItem())) {
            return shooter.getMainHandItem();
        }

        return WeaponThreat.isGun(shooter.getOffhandItem()) ? shooter.getOffhandItem() : null;
    }
}
