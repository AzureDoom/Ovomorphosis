package mod.azure.ovomorphosis.blocks;

import net.minecraft.block.SoundType;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;

import mod.azure.ovomorphosis.data.OvomorphosisSavedData;

public class VentBlock extends AbstractResinBlock {

    public VentBlock() {
        super(Material.CLAY, SoundType.METAL, 5.0F, 8.0F);
    }

    @Override
    public void onBlockAdded(World world, BlockPos pos, IBlockState state) {
        super.onBlockAdded(world, pos, state);

        if (world instanceof WorldServer) {
            WorldServer serverWorld = (WorldServer) world;
            OvomorphosisSavedData.findNearestHive(serverWorld, pos).ifPresent(hive -> {
                hive.registerVentBlock(pos);
                OvomorphosisSavedData.markHiveDirty(serverWorld);
            });
        }
    }

    @Override
    public void breakBlock(World world, BlockPos pos, IBlockState state) {
        if (world instanceof WorldServer) {
            WorldServer serverWorld = (WorldServer) world;
            OvomorphosisSavedData.findNearestHive(serverWorld, pos).ifPresent(hive -> {
                hive.unregisterVentBlock(pos);
                if (!OvomorphosisSavedData.removeHiveIfDestroyed(serverWorld, hive)) {
                    OvomorphosisSavedData.markHiveDirty(serverWorld);
                }
            });
        }

        super.breakBlock(world, pos, state);
    }
}
