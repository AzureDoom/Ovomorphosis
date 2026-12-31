package mod.azure.ovomorphosis.compat.light;

import net.minecraft.world.World;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.compat.ModCompat;
import mod.azure.ovomorphosis.compat.ModIds;

public final class DarknessCompat {

    private static boolean loaded;

    private DarknessCompat() {}

    public static void initialize() {
        loaded = ModCompat.isLoaded(ModIds.HARDCORE_DARKNESS);
    }

    public static boolean isPitchBlackNight(World world) {
        return loaded && CommonMod.getConfig().compatConfigs.hardcoreDarknessNights && world.provider.hasSkyLight()
            && !world.isDaytime();
    }
}
