package mod.azure.ovomorphosis.util;

import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;

public final class BlockCompat {

    private BlockCompat() {}

    public static boolean isAir(IBlockState state) {
        return state.getMaterial() == Material.AIR;
    }
}
