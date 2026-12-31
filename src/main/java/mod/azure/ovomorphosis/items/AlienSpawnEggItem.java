package mod.azure.ovomorphosis.items;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityList;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.World;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.util.CollisionShape;

public class AlienSpawnEggItem extends Item {

    private final ResourceLocation entityId;

    public AlienSpawnEggItem(String entityName) {
        this.entityId = CommonMod.modResource(entityName);
    }

    @Override
    public EnumActionResult onItemUse(
        EntityPlayer player,
        World world,
        BlockPos pos,
        EnumHand hand,
        EnumFacing facing,
        float hitX,
        float hitY,
        float hitZ
    ) {
        ItemStack stack = player.getHeldItem(hand);
        if (world.isRemote) {
            return EnumActionResult.SUCCESS;
        }
        if (!player.canPlayerEdit(pos.offset(facing), facing, stack)) {
            return EnumActionResult.FAIL;
        }

        BlockPos target = pos.offset(facing);
        CollisionShape floor = CollisionShape.of(world, target.down(), null);
        double lift = facing == EnumFacing.UP && !floor.isEmpty()
            ? Math.max(0.0D, floor.max(EnumFacing.Axis.Y) - 1.0D)
            : 0.0D;
        Entity entity = EntityList.createEntityByIDFromName(entityId, world);
        if (entity == null) {
            return EnumActionResult.PASS;
        }

        float yaw = MathHelper.wrapDegrees(world.rand.nextFloat() * 360.0F);
        entity.setLocationAndAngles(target.getX() + 0.5D, target.getY() + lift, target.getZ() + 0.5D, yaw, 0.0F);
        if (stack.hasDisplayName()) {
            entity.setCustomNameTag(stack.getDisplayName());
        }
        if (entity instanceof AbstractAlienEntity) {
            AbstractAlienEntity alien = (AbstractAlienEntity) entity;
            alien.rotationYawHead = yaw;
            alien.renderYawOffset = yaw;
            alien.onInitialSpawn(world.getDifficultyForLocation(new BlockPos(alien)), null);
            alien.onSpawnedFromEgg();
        }
        world.spawnEntity(entity);
        if (entity instanceof EntityLiving) {
            ((EntityLiving) entity).playLivingSound();
        }

        if (!player.capabilities.isCreativeMode) {
            stack.shrink(1);
        }
        return EnumActionResult.SUCCESS;
    }
}
