package mod.azure.ovomorphosis.util;

import net.minecraft.util.math.BlockPos;
import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.compat.space.SpaceCompat;

public final class SpawnRules {

    private static final int MAX_LIGHT = 7;

    private SpawnRules() {}

    public static boolean isDarkEnough(World world, BlockPos pos) {
        if (world.getLightFor(EnumSkyBlock.BLOCK, pos) > MAX_LIGHT) {
            return false;
        }
        return LightLevels.at(world, pos) <= MAX_LIGHT;
    }

    public static boolean canOvomorphSpawnAt(World world, BlockPos pos) {
        return isInInfestableStructure(world, pos) || SpaceCompat.allowsOvomorphs(world);
    }

    public static boolean isInInfestableStructure(World world, BlockPos pos) {
        if (!(world instanceof WorldServer)) {
            return false;
        }
        for (String structure : CommonMod.getConfig().spawnConfigs.infestableStructures) {
            if (((WorldServer) world).getChunkProvider().isInsideStructure(world, structure, pos)) {
                return true;
            }
        }
        return false;
    }
}
