package mod.azure.ovomorphosis.blocks;

import net.minecraft.block.Block;
import net.minecraft.block.SoundType;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.BlockFaceShape;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.BlockRenderLayer;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import java.util.Random;
import javax.annotation.Nullable;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.registry.BlockRegistry;
import mod.azure.ovomorphosis.registry.SoundRegistry;

public class ShedHuskBlock extends Block {

    private static final AxisAlignedBB OUTLINE = new AxisAlignedBB(
        0.0625D,
        0.0D,
        0.0625D,
        0.9375D,
        0.1875D,
        0.9375D
    );

    private static final int DECAY_CHANCE = 24;

    public ShedHuskBlock() {
        super(Material.CARPET);
        this.setSoundType(SoundType.SLIME);
        this.setHardness(0.1F);
        this.setTickRandomly(true);
    }

    public static void shed(World world, BlockPos pos) {
        if (world.isRemote || !CommonMod.getConfig().chestburstersShedSkin || !world.isAirBlock(pos)) {
            return;
        }
        if (!world.getBlockState(pos.down()).isFullCube()) {
            return;
        }
        world.setBlockState(pos, BlockRegistry.SHED_HUSK.getDefaultState());
        world.playSound(null, pos, SoundRegistry.CHESTBUSTER_IDLE, SoundCategory.HOSTILE, 0.6F, 0.7F);
    }

    @Override
    public AxisAlignedBB getBoundingBox(IBlockState state, IBlockAccess world, BlockPos pos) {
        return OUTLINE;
    }

    @Nullable
    @Override
    public AxisAlignedBB getCollisionBoundingBox(IBlockState state, IBlockAccess world, BlockPos pos) {
        return NULL_AABB;
    }

    @Override
    public boolean canPlaceBlockAt(World world, BlockPos pos) {
        return super.canPlaceBlockAt(world, pos) && !world.isAirBlock(pos.down());
    }

    @Override
    public void neighborChanged(IBlockState state, World world, BlockPos pos, Block neighborBlock, BlockPos fromPos) {
        if (!world.isRemote && world.isAirBlock(pos.down())) {
            world.setBlockToAir(pos);
        }
    }

    @Override
    public void randomTick(World world, BlockPos pos, IBlockState state, Random random) {
        if (!world.isRemote && random.nextInt(DECAY_CHANCE) == 0) {
            world.setBlockToAir(pos);
        }
    }

    @Override
    public int quantityDropped(Random random) {
        return 0;
    }

    @Override
    public boolean isOpaqueCube(IBlockState state) {
        return false;
    }

    @Override
    public boolean isFullCube(IBlockState state) {
        return false;
    }

    @Override
    public BlockFaceShape getBlockFaceShape(IBlockAccess world, IBlockState state, BlockPos pos, EnumFacing face) {
        return BlockFaceShape.UNDEFINED;
    }

    @Override
    @SideOnly(Side.CLIENT)
    public BlockRenderLayer getBlockLayer() {
        return BlockRenderLayer.TRANSLUCENT;
    }
}
