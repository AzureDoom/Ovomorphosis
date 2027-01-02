package mod.azure.ovomorphosis.blocks;

import net.minecraft.block.Block;
import net.minecraft.block.SoundType;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.EntityAreaEffectCloud;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.MobEffects;
import net.minecraft.potion.PotionEffect;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumParticleTypes;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.IPlantable;

import java.util.Random;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.ai.hive.HiveGrudges;
import mod.azure.ovomorphosis.data.OvomorphosisSavedData;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.util.ModTags;

public abstract class AbstractResinBlock extends Block {

    protected AbstractResinBlock(Material material, SoundType sound, float hardness, float resistance) {
        super(material);
        this.setSoundType(sound);
        this.setHardness(hardness);
        this.setResistance(resistance * 5.0F / 3.0F);
    }

    @Override
    public void neighborChanged(IBlockState state, World world, BlockPos pos, Block neighborBlock, BlockPos fromPos) {
        super.neighborChanged(state, world, pos, neighborBlock, fromPos);

        if (world.isRemote || !ModTags.FIRE_BLOCKS.contains(world.getBlockState(fromPos)))
            return;

        if ((world.getTotalWorldTime() + pos.toLong()) % 200 != 0)
            return;

        boolean cloudExists = !world.getEntitiesWithinAABB(
            EntityAreaEffectCloud.class,
            new AxisAlignedBB(pos).grow(4.0D)
        ).isEmpty();
        if (!cloudExists && CommonMod.getConfig().blockConfigs.enableSmokeResinBurning) {
            spawnToxicCloud(world, pos);
        }
    }

    @Override
    public void randomTick(World world, BlockPos pos, IBlockState state, Random random) {
        if (world.isRemote || !isTouchingFire(world, pos))
            return;

        for (
            EntityLivingBase entity : world.getEntitiesWithinAABB(
                EntityLivingBase.class,
                new AxisAlignedBB(pos).grow(3.5D),
                candidate -> !(candidate instanceof AbstractAlienEntity)
            )
        ) {
            entity.addPotionEffect(new PotionEffect(MobEffects.POISON, 80, 0));
            entity.addPotionEffect(new PotionEffect(MobEffects.WEAKNESS, 60, 0));
        }
    }

    private static boolean isTouchingFire(World world, BlockPos pos) {
        for (EnumFacing direction : EnumFacing.values()) {
            BlockPos neighbor = pos.offset(direction);
            if (world.isBlockLoaded(neighbor) && ModTags.FIRE_BLOCKS.contains(world.getBlockState(neighbor))) {
                return true;
            }
        }
        return false;
    }

    private static void spawnToxicCloud(World world, BlockPos pos) {
        EntityAreaEffectCloud cloud = new EntityAreaEffectCloud(
            world,
            pos.getX() + 0.5D,
            pos.getY() + 1.0D,
            pos.getZ() + 0.5D
        );
        cloud.setRadius(3.5F);
        cloud.setRadiusOnUse(-0.1F);
        cloud.setWaitTime(10);
        cloud.setDuration(200);
        cloud.setRadiusPerTick(-cloud.getRadius() / cloud.getDuration());
        cloud.addEffect(new PotionEffect(MobEffects.POISON, 100, 1));
        cloud.addEffect(new PotionEffect(MobEffects.WEAKNESS, 100, 0));
        cloud.setParticle(EnumParticleTypes.SMOKE_LARGE);
        world.spawnEntity(cloud);
    }

    @Override
    public void onBlockAdded(World world, BlockPos pos, IBlockState state) {
        super.onBlockAdded(world, pos, state);

        if (world instanceof WorldServer && ModTags.RESIN.contains(state)) {
            WorldServer serverWorld = (WorldServer) world;
            OvomorphosisSavedData.findNearestHive(serverWorld, pos).ifPresent(hive -> {
                hive.incrementStructureBlockCount();
                OvomorphosisSavedData.markHiveDirty(serverWorld);
            });
        }
    }

    @Override
    public void onBlockHarvested(World world, BlockPos pos, IBlockState state, EntityPlayer player) {
        if (world instanceof WorldServer) {
            HiveGrudges.provoke((WorldServer) world, pos, player, HiveGrudges.RESIN_BROKEN);
        }

        super.onBlockHarvested(world, pos, state, player);
    }

    @Override
    public void breakBlock(World world, BlockPos pos, IBlockState state) {
        if (world instanceof WorldServer && ModTags.RESIN.contains(state)) {
            WorldServer serverWorld = (WorldServer) world;
            OvomorphosisSavedData.findNearestHive(serverWorld, pos).ifPresent(hive -> {
                hive.recordBreach(serverWorld, pos);
                hive.decrementStructureBlockCount();
                if (!OvomorphosisSavedData.removeHiveIfDestroyed(serverWorld, hive)) {
                    OvomorphosisSavedData.markHiveDirty(serverWorld);
                }
            });
        }

        super.breakBlock(world, pos, state);
    }

    @Override
    public int quantityDropped(Random random) {
        return 0;
    }

    @Override
    public int getFireSpreadSpeed(IBlockAccess world, BlockPos pos, EnumFacing face) {
        return 50;
    }

    @Override
    public int getFlammability(IBlockAccess world, BlockPos pos, EnumFacing face) {
        return 50;
    }

    @Override
    public boolean isFlammable(IBlockAccess world, BlockPos pos, EnumFacing face) {
        return true;
    }

    @Override
    public boolean canSustainPlant(
        IBlockState state,
        IBlockAccess world,
        BlockPos pos,
        EnumFacing direction,
        IPlantable plantable
    ) {
        return false;
    }
}
