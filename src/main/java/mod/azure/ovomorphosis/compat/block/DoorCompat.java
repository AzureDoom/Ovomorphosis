package mod.azure.ovomorphosis.compat.block;

import net.minecraft.block.BlockDoor;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.compat.ModCompat;
import mod.azure.ovomorphosis.compat.ModIds;
import mod.azure.ovomorphosis.util.ModTags;

public final class DoorCompat {

    private static Class<?> malisisDoor;

    private DoorCompat() {}

    public static void initialize() {
        if (!ModCompat.isLoaded(ModIds.MALISIS_DOORS)) {
            return;
        }
        try {
            malisisDoor = Class.forName("net.malisis.doors.block.Door", false, DoorCompat.class.getClassLoader());
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException("Unsupported MalisisDoors version", e);
        }
    }

    public static boolean canOpen(IBlockState state) {
        if (!(state.getBlock() instanceof BlockDoor) || isSecurityCraftDoor(state)) {
            return false;
        }
        if (malisisDoor != null && malisisDoor.isInstance(state.getBlock())) {
            return CommonMod.getConfig().compatConfigs.openMalisisDoors
                && (ModTags.OPENABLE_DOORS.contains(state) || state.getMaterial() == Material.WOOD);
        }
        return ModTags.OPENABLE_DOORS.contains(state);
    }

    public static void open(World world, BlockPos pos, IBlockState state) {
        ((BlockDoor) state.getBlock()).toggleDoor(world, pos, true);
    }

    private static boolean isSecurityCraftDoor(IBlockState state) {
        ResourceLocation id = state.getBlock().getRegistryName();
        return id != null && ModIds.SECURITY_CRAFT.equals(id.getResourceDomain());
    }
}
