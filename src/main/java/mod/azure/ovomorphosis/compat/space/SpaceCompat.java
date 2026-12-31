package mod.azure.ovomorphosis.compat.space;

import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.List;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.compat.ModCompat;
import mod.azure.ovomorphosis.compat.ModIds;

public final class SpaceCompat {

    private static final List<SpaceWorlds> PROVIDERS = new ArrayList<>();

    private SpaceCompat() {}

    public static void initialize() {
        if (ModCompat.isLoaded(ModIds.GALACTICRAFT)) {
            ModCompat.run("Galacticraft", () -> PROVIDERS.add(new GalacticraftWorlds()));
        }
        if (ModCompat.isLoaded(ModIds.ADVANCED_ROCKETRY)) {
            ModCompat.run("Advanced Rocketry", () -> PROVIDERS.add(new AdvancedRocketryWorlds()));
            ModCompat.run("Advanced Rocketry atmosphere", AdvancedRocketryWorlds::letAliensBreathe);
        }
    }

    public static boolean allowsOvomorphs(World world) {
        int dimension = world.provider.getDimension();
        if (contains(CommonMod.getConfig().spawnConfigs.planetDimensionBlacklist, dimension)) {
            return false;
        }
        if (contains(CommonMod.getConfig().spawnConfigs.extraPlanetDimensions, dimension)) {
            return true;
        }
        if (dimension == 0) {
            return false;
        }
        for (SpaceWorlds worlds : PROVIDERS) {
            if (worlds.isStation(world)) {
                return worlds.isEnabled() && CommonMod.getConfig().spawnConfigs.spawnOnSpaceStations;
            }
            if (worlds.isPlanet(world)) {
                return worlds.isEnabled();
            }
        }
        return false;
    }

    private static boolean contains(int[] values, int wanted) {
        for (int value : values) {
            if (value == wanted) {
                return true;
            }
        }
        return false;
    }
}
