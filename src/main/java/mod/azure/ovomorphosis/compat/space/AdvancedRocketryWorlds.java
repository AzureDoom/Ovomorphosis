package mod.azure.ovomorphosis.compat.space;

import net.minecraft.entity.Entity;
import net.minecraft.world.World;

import java.util.Arrays;
import java.util.Collection;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.entities.chestburster.ChestbursterEntity;
import mod.azure.ovomorphosis.entities.facehugger.FacehuggerEntity;
import mod.azure.ovomorphosis.entities.ovomorph.OvomorphEntity;
import mod.azure.ovomorphosis.entities.runner.RunnerEntity;
import mod.azure.ovomorphosis.entities.xenomorph.XenomorphEntity;

final class AdvancedRocketryWorlds implements SpaceWorlds {

    private final Class<?> planet = find("zmaster587.advancedRocketry.world.provider.WorldProviderPlanet");

    private final Class<?> station = find("zmaster587.advancedRocketry.world.provider.WorldProviderSpace");

    @Override
    public boolean isEnabled() {
        return CommonMod.getConfig().spawnConfigs.spawnOnAdvancedRocketryWorlds;
    }

    @Override
    public boolean isPlanet(World world) {
        return planet.isInstance(world.provider);
    }

    @Override
    public boolean isStation(World world) {
        return station.isInstance(world.provider);
    }

    @SuppressWarnings("unchecked")
    static void letAliensBreathe() {
        try {
            Class<?> type = find("zmaster587.advancedRocketry.api.ARConfiguration");
            Object config = type.getMethod("getCurrentConfig").invoke(null);
            Collection<Class<?>> exempt = (Collection<Class<?>>) type.getField("bypassEntity").get(config);
            for (
                Class<? extends Entity> alien : Arrays.asList(
                    OvomorphEntity.class,
                    FacehuggerEntity.class,
                    ChestbursterEntity.class,
                    XenomorphEntity.class,
                    RunnerEntity.class
                )
            ) {
                if (!exempt.contains(alien)) {
                    exempt.add(alien);
                }
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Unsupported Advanced Rocketry configuration", e);
        }
    }

    private static Class<?> find(String name) {
        try {
            return Class.forName(name, false, AdvancedRocketryWorlds.class.getClassLoader());
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException("Missing class " + name, e);
        }
    }
}
