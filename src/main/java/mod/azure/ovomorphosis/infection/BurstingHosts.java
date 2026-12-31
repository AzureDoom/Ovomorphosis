package mod.azure.ovomorphosis.infection;

import net.minecraft.entity.EntityLivingBase;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

public final class BurstingHosts {

    public static final int WIND_UP_TICKS = 50;

    public static final int RECOIL_TICKS = 12;

    private static final Map<EntityLivingBase, Integer> SERVER_STARTS = Collections.synchronizedMap(
        new WeakHashMap<>()
    );

    private static final Map<EntityLivingBase, Integer> CLIENT_STARTS = Collections.synchronizedMap(
        new WeakHashMap<>()
    );

    private BurstingHosts() {}

    private static Map<EntityLivingBase, Integer> startsFor(EntityLivingBase host) {
        return host.world.isRemote ? CLIENT_STARTS : SERVER_STARTS;
    }

    public static void setBursting(EntityLivingBase host, boolean bursting) {
        if (bursting) {
            startsFor(host).put(host, host.ticksExisted);
        } else {
            startsFor(host).remove(host);
        }
    }

    public static float getBurstAge(EntityLivingBase host, float partialTick) {
        Map<EntityLivingBase, Integer> starts = startsFor(host);
        if (starts.isEmpty()) {
            return -1.0F;
        }
        Integer start = starts.get(host);
        if (start == null) {
            return -1.0F;
        }
        float age = host.ticksExisted - start + partialTick;
        return age < WIND_UP_TICKS + RECOIL_TICKS ? age : -1.0F;
    }

    public static boolean isBursting(EntityLivingBase host) {
        return getBurstAge(host, 0.0F) >= 0.0F;
    }
}
