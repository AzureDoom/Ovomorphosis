package mod.azure.ovomorphosis.util;

import net.minecraft.util.math.BlockPos;
import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.World;

import mod.azure.ovomorphosis.compat.light.DarknessCompat;

public final class LightLevels {

    private LightLevels() {}

    public static int at(World world, BlockPos pos) {
        return DarknessCompat.isPitchBlackNight(world)
            ? world.getLightFor(EnumSkyBlock.BLOCK, pos)
            : world.getLightFromNeighbors(pos);
    }

    public static int sky(World world, BlockPos pos) {
        return DarknessCompat.isPitchBlackNight(world) ? 0 : world.getLightFor(EnumSkyBlock.SKY, pos);
    }
}
