package mod.azure.ovomorphosis.compat.light;

import net.minecraftforge.common.MinecraftForge;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.compat.ModCompat;
import mod.azure.ovomorphosis.compat.ModIds;

public final class LightCompat {

    private LightCompat() {}

    public static void initialize() {
        if (!CommonMod.getConfig().compatConfigs.enableDynamicLights) {
            return;
        }
        if (ModCompat.isLoaded(ModIds.DYNAMIC_LIGHTS)) {
            ModCompat.run("Dynamic Lights", () -> MinecraftForge.EVENT_BUS.register(new DynamicLightsAdapter()));
        }
        if (ModCompat.isLoaded(ModIds.ALBEDO)) {
            ModCompat.run("Albedo", () -> MinecraftForge.EVENT_BUS.register(new AlbedoAdapter()));
        }
    }
}
