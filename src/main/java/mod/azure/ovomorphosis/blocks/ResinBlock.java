package mod.azure.ovomorphosis.blocks;

import net.minecraft.block.Block;
import net.minecraft.block.BlockHorizontal;
import net.minecraft.block.SoundType;
import net.minecraft.block.material.Material;
import net.minecraft.block.properties.PropertyDirection;
import net.minecraft.block.properties.PropertyInteger;
import net.minecraft.block.state.BlockFaceShape;
import net.minecraft.block.state.BlockStateContainer;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;

import java.util.Optional;
import java.util.Random;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.ai.util.HiveMemory;
import mod.azure.ovomorphosis.data.OvomorphosisSavedData;
import mod.azure.ovomorphosis.entities.ovomorph.OvomorphEntity;
import mod.azure.ovomorphosis.registry.BlockRegistry;
import mod.azure.ovomorphosis.util.BlockCompat;
import mod.azure.ovomorphosis.util.GriefingRules;
import mod.azure.ovomorphosis.util.ModTags;

public class ResinBlock extends AbstractResinBlock {

    public static final int MAX_LAYERS = 8;

    public static final PropertyInteger LAYERS = PropertyInteger.create("layers", 1, MAX_LAYERS);

    public static final PropertyDirection FACING = BlockHorizontal.FACING;

    private static final AxisAlignedBB[] LAYER_BOXES = buildLayerBoxes();

    public ResinBlock() {
        super(Material.CLAY, SoundType.SLIME, 5.0F, 8.0F);
        this.setTickRandomly(true);
        this.setDefaultState(
            this.blockState.getBaseState().withProperty(LAYERS, 1).withProperty(FACING, EnumFacing.NORTH)
        );
    }

    private static AxisAlignedBB[] buildLayerBoxes() {
        AxisAlignedBB[] boxes = new AxisAlignedBB[MAX_LAYERS + 1];
        for (int layers = 0; layers <= MAX_LAYERS; layers++) {
            boxes[layers] = new AxisAlignedBB(0.0D, 0.0D, 0.0D, 1.0D, layers / 8.0D, 1.0D);
        }
        return boxes;
    }

    @Override
    protected BlockStateContainer createBlockState() {
        return new BlockStateContainer(this, LAYERS, FACING);
    }

    @Override
    public int getMetaFromState(IBlockState state) {
        return state.getValue(LAYERS) - 1;
    }

    @Override
    public IBlockState getStateFromMeta(int meta) {
        return this.getDefaultState().withProperty(LAYERS, (meta & 7) + 1);
    }

    @Override
    public IBlockState getActualState(IBlockState state, IBlockAccess world, BlockPos pos) {
        long hash = pos.getX() * 3129871L ^ pos.getZ() * 116129781L ^ pos.getY();
        hash = hash * hash * 42317861L + hash * 11L;
        return state.withProperty(FACING, EnumFacing.getHorizontal((int) (hash >> 16) & 3));
    }

    @Override
    public AxisAlignedBB getBoundingBox(IBlockState state, IBlockAccess world, BlockPos pos) {
        return LAYER_BOXES[state.getValue(LAYERS)];
    }

    @Override
    public AxisAlignedBB getCollisionBoundingBox(IBlockState state, IBlockAccess world, BlockPos pos) {
        return LAYER_BOXES[state.getValue(LAYERS)];
    }

    @Override
    public boolean isTopSolid(IBlockState state) {
        return state.getValue(LAYERS) == MAX_LAYERS;
    }

    @Override
    public BlockFaceShape getBlockFaceShape(IBlockAccess world, IBlockState state, BlockPos pos, EnumFacing face) {
        return face == EnumFacing.DOWN || state.getValue(LAYERS) == MAX_LAYERS
            ? BlockFaceShape.SOLID
            : BlockFaceShape.UNDEFINED;
    }

    @Override
    public boolean isSideSolid(IBlockState state, IBlockAccess world, BlockPos pos, EnumFacing side) {
        return side == EnumFacing.DOWN || state.getValue(LAYERS) == MAX_LAYERS;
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
    public boolean isPassable(IBlockAccess world, BlockPos pos) {
        return world.getBlockState(pos).getValue(LAYERS) < 5;
    }

    @Override
    public boolean canPlaceBlockAt(World world, BlockPos pos) {
        return super.canPlaceBlockAt(world, pos) && canRestOn(world, pos.down());
    }

    private boolean canRestOn(World world, BlockPos below) {
        IBlockState state = world.getBlockState(below);
        Block block = state.getBlock();
        if (block == Blocks.ICE || block == Blocks.PACKED_ICE || block == Blocks.BARRIER) {
            return false;
        }
        return block == Blocks.SOUL_SAND || state.isSideSolid(world, below, EnumFacing.UP)
            || state.getBlockFaceShape(world, below, EnumFacing.UP) == BlockFaceShape.SOLID;
    }

    @Override
    public void neighborChanged(IBlockState state, World world, BlockPos pos, Block neighborBlock, BlockPos fromPos) {
        super.neighborChanged(state, world, pos, neighborBlock, fromPos);
        if (!world.isRemote && !canRestOn(world, pos.down())) {
            world.setBlockToAir(pos);
        }
    }

    @Override
    public boolean isReplaceable(IBlockAccess world, BlockPos pos) {
        return world.getBlockState(pos).getValue(LAYERS) == 1;
    }

    public boolean addLayer(World world, BlockPos pos, IBlockState state, EntityPlayer player) {
        int layers = state.getValue(LAYERS);
        if (layers >= MAX_LAYERS) {
            return false;
        }
        IBlockState taller = state.withProperty(LAYERS, layers + 1);
        AxisAlignedBB box = taller.getCollisionBoundingBox(world, pos);
        return (box == null || world.checkNoEntityCollision(box.offset(pos), player))
            && world.setBlockState(pos, taller, 10);
    }

    @Override
    public void randomTick(World world, BlockPos pos, IBlockState state, Random random) {
        super.randomTick(world, pos, state, random);

        if (
            world.isRemote || !CommonMod.getConfig().blockConfigs.enableResinBlockTicking
                || !GriefingRules.canEntityGrief(world, null)
        ) {
            return;
        }

        if (!world.isAreaLoaded(pos, 9) || ModTags.FIRE_BLOCKS.contains(world.getBlockState(pos.up())))
            return;

        int maxHiveStructureBlocks = CommonMod.getConfig().maxHiveStructureBlocks;
        if (maxHiveStructureBlocks > 0) {
            Optional<HiveMemory> hive = OvomorphosisSavedData.findNearestHive((WorldServer) world, pos);
            if (hive.isPresent() && hive.get().getStructureBlockCount() >= maxHiveStructureBlocks)
                return;
        }

        EnumFacing[] directions = EnumFacing.values();
        int start = random.nextInt(directions.length);
        for (int i = 0; i < directions.length; i++) {
            EnumFacing dir = directions[(start + i) % directions.length];

            if (dir == EnumFacing.DOWN)
                continue;

            BlockPos neighbor = pos.offset(dir);
            IBlockState neighborState = world.getBlockState(neighbor);

            if (ModTags.RESIN.contains(neighborState) || ModTags.ACID_RESISTANT_BLOCKS.contains(neighborState))
                continue;

            if (
                ModTags.FIRE_BLOCKS.contains(neighborState) || ModTags.FIRE_BLOCKS.contains(
                    world.getBlockState(neighbor.up())
                )
            )
                continue;

            if (neighborState.getMaterial().isLiquid())
                continue;

            if (
                !BlockCompat.isAir(neighborState) && !neighborState.isSideSolid(world, neighbor, EnumFacing.UP)
                    && neighborState.getMaterial().isReplaceable()
            ) {
                world.setBlockState(neighbor, randomFacingState(random));
                return;
            }

            if (!BlockCompat.isAir(neighborState) && neighborState.isSideSolid(world, neighbor, EnumFacing.UP)) {
                IBlockState aboveNeighbor = world.getBlockState(neighbor.up());
                boolean aboveIsPassable = BlockCompat.isAir(aboveNeighbor)
                    || (!aboveNeighbor.getMaterial().isLiquid()
                        && !aboveNeighbor.isSideSolid(world, neighbor.up(), EnumFacing.UP)
                        && aboveNeighbor.getMaterial().isReplaceable());

                if (dir == EnumFacing.UP) {
                    IBlockState beyondState = world.getBlockState(neighbor.offset(dir));
                    if (!BlockCompat.isAir(beyondState))
                        continue;
                    world.setBlockState(neighbor, randomFacingState(random));
                    return;
                }

                if (aboveIsPassable) {
                    world.setBlockState(neighbor, randomFacingState(random));
                    if (random.nextFloat() < 0.3F && BlockCompat.isAir(aboveNeighbor))
                        placeOvomorphOrCross(world, neighbor.up(), random);
                    return;
                }

            }

            if (
                dir != EnumFacing.UP && (BlockCompat.isAir(neighborState)
                    || (!BlockCompat.isAir(neighborState) && neighborState.isSideSolid(world, neighbor, EnumFacing.UP)
                        && world.getBlockState(neighbor.up()).isSideSolid(world, neighbor.up(), EnumFacing.UP)))
            ) {
                BlockPos stepDown = neighbor.down();
                IBlockState stepDownState = world.getBlockState(stepDown);
                if (
                    !ModTags.RESIN.contains(stepDownState) && !ModTags.ACID_RESISTANT_BLOCKS.contains(stepDownState)
                        && !BlockCompat.isAir(stepDownState) && !stepDownState.getMaterial().isLiquid()
                        && stepDownState.isSideSolid(world, stepDown, EnumFacing.UP)
                ) {
                    IBlockState aboveNeighborForDrop = world.getBlockState(neighbor.up());
                    if (
                        BlockCompat.isAir(aboveNeighborForDrop) || (!aboveNeighborForDrop.isSideSolid(
                            world,
                            neighbor.up(),
                            EnumFacing.UP
                        ) && aboveNeighborForDrop.getMaterial().isReplaceable())
                    ) {
                        world.setBlockState(stepDown, randomFacingState(random));
                        if (random.nextFloat() < 0.3F)
                            placeOvomorphOrCross(world, neighbor, random);
                        return;
                    }
                }

                for (int rise = 0; rise <= 8; rise++) {
                    BlockPos stepUp = neighbor.up(rise);
                    IBlockState stepUpState = world.getBlockState(stepUp);
                    if (ModTags.RESIN.contains(stepUpState) || ModTags.ACID_RESISTANT_BLOCKS.contains(stepUpState))
                        break;
                    if (BlockCompat.isAir(stepUpState) && rise > 0)
                        break;
                    if (!BlockCompat.isAir(stepUpState) && stepUpState.getMaterial().isLiquid())
                        break;
                    if (!BlockCompat.isAir(stepUpState) && stepUpState.isSideSolid(world, stepUp, EnumFacing.UP)) {
                        IBlockState aboveStepUp = world.getBlockState(stepUp.up());
                        boolean abovePassable = BlockCompat.isAir(aboveStepUp)
                            || (!aboveStepUp.getMaterial().isLiquid()
                                && !aboveStepUp.isSideSolid(world, stepUp.up(), EnumFacing.UP)
                                && aboveStepUp.getMaterial().isReplaceable());
                        if (abovePassable) {
                            world.setBlockState(stepUp, randomFacingState(random));
                            if (random.nextFloat() < 0.3F && BlockCompat.isAir(aboveStepUp))
                                placeOvomorphOrCross(world, stepUp.up(), random);
                            return;
                        }
                    }
                }
            }
        }
    }

    private IBlockState randomFacingState(Random random) {
        return this.getDefaultState()
            .withProperty(LAYERS, MAX_LAYERS)
            .withProperty(FACING, EnumFacing.getHorizontal(random.nextInt(4)));
    }

    private void placeOvomorphOrCross(World world, BlockPos pos, Random random) {
        if (random.nextFloat() < 0.1F) {
            OvomorphEntity ovomorph = new OvomorphEntity(world);
            ovomorph.setPosition(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D);
            world.spawnEntity(ovomorph);
        } else {
            world.setBlockState(pos, BlockRegistry.RESIN_WEB_CROSS.getDefaultState());
        }
    }
}
