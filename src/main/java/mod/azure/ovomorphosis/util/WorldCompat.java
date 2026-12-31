package mod.azure.ovomorphosis.util;

import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

public final class WorldCompat {

    private WorldCompat() {}

    public static boolean hasCeiling(World world) {
        return world.provider.isNether();
    }

    public static int getGroundHeight(World world, int x, int z) {
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos(x, world.getHeight(x, z), z);
        while (cursor.getY() > 0) {
            IBlockState below = world.getBlockState(cursor.setPos(x, cursor.getY() - 1, z));
            Material material = below.getMaterial();
            if (material != Material.LEAVES && (material.blocksMovement() || material.isLiquid())) {
                return cursor.getY() + 1;
            }
        }
        return 0;
    }
}
