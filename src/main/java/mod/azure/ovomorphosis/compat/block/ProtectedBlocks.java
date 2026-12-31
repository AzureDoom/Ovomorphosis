package mod.azure.ovomorphosis.compat.block;

import net.minecraft.block.state.IBlockState;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.compat.ModCompat;
import mod.azure.ovomorphosis.compat.ModIds;

public final class ProtectedBlocks {

    private static final float UNBREAKABLE = -1.0F;

    private static boolean securityCraftLoaded;

    private ProtectedBlocks() {}

    public static void initialize() {
        securityCraftLoaded = ModCompat.isLoaded(ModIds.SECURITY_CRAFT);
    }

    public static boolean isProtected(IBlockState state) {
        if (!securityCraftLoaded || !CommonMod.getConfig().compatConfigs.protectSecurityCraftBlocks) {
            return false;
        }
        ResourceLocation id = state.getBlock().getRegistryName();
        return id != null && ModIds.SECURITY_CRAFT.equals(id.getResourceDomain());
    }

    public static float hardness(IBlockState state, World world, BlockPos pos) {
        return isProtected(state) ? UNBREAKABLE : state.getBlockHardness(world, pos);
    }
}
