package mod.azure.ovomorphosis.blocks;

import net.minecraft.block.Block;
import net.minecraft.block.SoundType;
import net.minecraft.block.material.Material;
import net.minecraft.block.properties.PropertyBool;
import net.minecraft.block.properties.PropertyEnum;
import net.minecraft.block.state.BlockFaceShape;
import net.minecraft.block.state.BlockStateContainer;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.BlockRenderLayer;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.Mirror;
import net.minecraft.util.Rotation;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import javax.annotation.Nullable;

public class ResinWebBlock extends AbstractResinBlock {

    public static final PropertyBool UP = PropertyBool.create("up");

    public static final PropertyBool NORTH = PropertyBool.create("north");

    public static final PropertyBool EAST = PropertyBool.create("east");

    public static final PropertyBool SOUTH = PropertyBool.create("south");

    public static final PropertyBool WEST = PropertyBool.create("west");

    public static final PropertyEnum<ResinWebVariant> VARIANTS = PropertyEnum.create(
        "resin_web_variant",
        ResinWebVariant.class
    );

    private static final AxisAlignedBB UP_BOX = new AxisAlignedBB(0.0D, 0.9375D, 0.0D, 1.0D, 1.0D, 1.0D);

    private static final AxisAlignedBB NORTH_BOX = new AxisAlignedBB(0.0D, 0.0D, 0.0D, 1.0D, 1.0D, 0.0625D);

    private static final AxisAlignedBB SOUTH_BOX = new AxisAlignedBB(0.0D, 0.0D, 0.9375D, 1.0D, 1.0D, 1.0D);

    private static final AxisAlignedBB WEST_BOX = new AxisAlignedBB(0.0D, 0.0D, 0.0D, 0.0625D, 1.0D, 1.0D);

    private static final AxisAlignedBB EAST_BOX = new AxisAlignedBB(0.9375D, 0.0D, 0.0D, 1.0D, 1.0D, 1.0D);

    public ResinWebBlock() {
        super(Material.VINE, SoundType.SLIME, 5.0F, 8.0F);
        this.setTickRandomly(true);
        this.setDefaultState(
            this.blockState.getBaseState()
                .withProperty(UP, false)
                .withProperty(NORTH, false)
                .withProperty(EAST, false)
                .withProperty(SOUTH, false)
                .withProperty(WEST, false)
                .withProperty(VARIANTS, ResinWebVariant.ONE)
        );
    }

    @Override
    protected BlockStateContainer createBlockState() {
        return new BlockStateContainer(this, UP, NORTH, EAST, SOUTH, WEST, VARIANTS);
    }

    public static PropertyBool getFacingProperty(EnumFacing direction) {
        switch (direction) {
            case NORTH:
                return NORTH;
            case EAST:
                return EAST;
            case SOUTH:
                return SOUTH;
            case WEST:
                return WEST;
            default:
                return UP;
        }
    }

    @Override
    public int getMetaFromState(IBlockState state) {
        int meta = 0;
        for (EnumFacing direction : EnumFacing.HORIZONTALS) {
            if (state.getValue(getFacingProperty(direction))) {
                meta |= 1 << direction.getHorizontalIndex();
            }
        }
        return meta;
    }

    @Override
    public IBlockState getStateFromMeta(int meta) {
        IBlockState state = this.getDefaultState();
        for (EnumFacing direction : EnumFacing.HORIZONTALS) {
            state = state.withProperty(getFacingProperty(direction), (meta & 1 << direction.getHorizontalIndex()) != 0);
        }
        return state;
    }

    @Override
    public IBlockState getActualState(IBlockState state, IBlockAccess world, BlockPos pos) {
        long hash = pos.getX() * 3129871L ^ pos.getZ() * 116129781L ^ pos.getY();
        hash = hash * hash * 42317861L + hash * 11L;
        ResinWebVariant[] variants = ResinWebVariant.values();
        return state.withProperty(UP, canAttachTo(world, pos, EnumFacing.UP))
            .withProperty(VARIANTS, variants[(int) ((hash >> 16 & 0x7FFFL) % variants.length)]);
    }

    private static boolean canAttachTo(IBlockAccess world, BlockPos pos, EnumFacing side) {
        if (side == EnumFacing.DOWN) {
            return false;
        }
        BlockPos support = pos.offset(side);
        return world.getBlockState(support)
            .getBlockFaceShape(world, support, side.getOpposite()) == BlockFaceShape.SOLID;
    }

    private boolean shouldHaveSide(IBlockAccess world, BlockPos pos, EnumFacing side) {
        if (canAttachTo(world, pos, side)) {
            return true;
        }
        if (side.getAxis() == EnumFacing.Axis.Y) {
            return false;
        }
        IBlockState above = world.getBlockState(pos.up());
        return above.getBlock() == this && above.getValue(getFacingProperty(side));
    }

    @Override
    public AxisAlignedBB getBoundingBox(IBlockState state, IBlockAccess world, BlockPos pos) {
        IBlockState actual = state.getActualState(world, pos);
        AxisAlignedBB box = null;
        box = addIf(box, actual.getValue(UP), UP_BOX);
        box = addIf(box, actual.getValue(NORTH), NORTH_BOX);
        box = addIf(box, actual.getValue(SOUTH), SOUTH_BOX);
        box = addIf(box, actual.getValue(EAST), EAST_BOX);
        box = addIf(box, actual.getValue(WEST), WEST_BOX);
        return box == null ? FULL_BLOCK_AABB : box;
    }

    @Nullable
    private static AxisAlignedBB addIf(@Nullable AxisAlignedBB base, boolean condition, AxisAlignedBB addition) {
        if (!condition) {
            return base;
        }
        return base == null ? addition : base.union(addition);
    }

    @Nullable
    @Override
    public AxisAlignedBB getCollisionBoundingBox(IBlockState state, IBlockAccess world, BlockPos pos) {
        return NULL_AABB;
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
    public boolean isReplaceable(IBlockAccess world, BlockPos pos) {
        return true;
    }

    @Override
    public boolean canPlaceBlockOnSide(World world, BlockPos pos, EnumFacing side) {
        return side != EnumFacing.UP && canAttachTo(world, pos, side.getOpposite());
    }

    @Override
    public IBlockState getStateForPlacement(
        World world,
        BlockPos pos,
        EnumFacing facing,
        float hitX,
        float hitY,
        float hitZ,
        int meta,
        EntityLivingBase placer
    ) {
        IBlockState existing = world.getBlockState(pos);
        IBlockState state = existing.getBlock() == this ? existing : this.getDefaultState();
        return facing.getAxis().isHorizontal()
            ? state.withProperty(getFacingProperty(facing.getOpposite()), true)
            : state;
    }

    @Override
    public void neighborChanged(IBlockState state, World world, BlockPos pos, Block neighborBlock, BlockPos fromPos) {
        super.neighborChanged(state, world, pos, neighborBlock, fromPos);
        if (world.isRemote) {
            return;
        }

        IBlockState updated = state;
        boolean attached = canAttachTo(world, pos, EnumFacing.UP);
        for (EnumFacing direction : EnumFacing.HORIZONTALS) {
            PropertyBool property = getFacingProperty(direction);
            if (state.getValue(property)) {
                boolean keep = shouldHaveSide(world, pos, direction);
                updated = updated.withProperty(property, keep);
                attached |= keep;
            }
        }

        if (!attached) {
            world.setBlockToAir(pos);
        } else if (updated != state) {
            world.setBlockState(pos, updated, 2);
        }
    }

    @Override
    @SideOnly(Side.CLIENT)
    public BlockRenderLayer getBlockLayer() {
        return BlockRenderLayer.CUTOUT;
    }

    @Override
    public IBlockState withRotation(IBlockState state, Rotation rotation) {
        IBlockState rotated = state;
        for (EnumFacing direction : EnumFacing.HORIZONTALS) {
            rotated = rotated.withProperty(
                getFacingProperty(rotation.rotate(direction)),
                state.getValue(getFacingProperty(direction))
            );
        }
        return rotated;
    }

    @Override
    public IBlockState withMirror(IBlockState state, Mirror mirror) {
        IBlockState mirrored = state;
        for (EnumFacing direction : EnumFacing.HORIZONTALS) {
            mirrored = mirrored.withProperty(
                getFacingProperty(mirror.mirror(direction)),
                state.getValue(getFacingProperty(direction))
            );
        }
        return mirrored;
    }
}
