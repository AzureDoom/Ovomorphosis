package mod.azure.ovomorphosis.compat;

import net.minecraftforge.fml.common.Loader;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.compat.block.DoorCompat;
import mod.azure.ovomorphosis.compat.block.ProtectedBlocks;
import mod.azure.ovomorphosis.compat.gun.GunCompat;
import mod.azure.ovomorphosis.compat.light.DarknessCompat;
import mod.azure.ovomorphosis.compat.space.SpaceCompat;

public final class ModCompat {

    private ModCompat() {}

    public static void initialize() {
        run("gunfire", GunCompat::initialize);
        run("space", SpaceCompat::initialize);
        run("block protection", ProtectedBlocks::initialize);
        run("door", DoorCompat::initialize);
        run("darkness", DarknessCompat::initialize);
    }

    public static void run(String feature, Runnable setup) {
        try {
            setup.run();
        } catch (RuntimeException | LinkageError e) {
            CommonMod.LOGGER.error("Disabled {} compatibility: {}", feature, e.toString());
        }
    }

    public static boolean isLoaded(String modId) {
        return Loader.isModLoaded(modId);
    }
}
