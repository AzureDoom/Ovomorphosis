package mod.azure.ovomorphosis.items;

import com.azure.azurecortex.util.McCompat;
import mod.azure.azurelib.util.math.Mth;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.util.ITooltipFlag;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.init.SoundEvents;
import net.minecraft.item.EnumAction;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ActionResult;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.EnumParticleTypes;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.text.TextFormatting;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import java.util.List;
import java.util.Random;
import javax.annotation.Nullable;

import mod.azure.ovomorphosis.entities.runner.RunnerEntity;
import mod.azure.ovomorphosis.entities.xenomorph.XenomorphEntity;
import mod.azure.ovomorphosis.util.BlockCompat;
import mod.azure.ovomorphosis.util.ItemCompat;
import mod.azure.ovomorphosis.util.VecCompat;

public class MagmaSprayerItem extends Item {

    private static final String FUEL_TAG = "Fuel";

    private static final int MAX_FUEL = 100;

    private static final int FUEL_PER_REFILL = 25;

    private static final int RANGE = 6;

    private static final int MAX_DAMAGE = 100;

    private static final int TICK_INTERVAL = 4;

    private static final double CONE_DOT = 0.75;

    private static final int MODEL_NORMAL = 0;

    private static final int MODEL_ON = 1;

    public MagmaSprayerItem() {
        this.setMaxDamage(MAX_DAMAGE);
        this.setMaxStackSize(1);
        ModelStates.addTo(this);
    }

    @Override
    public ActionResult<ItemStack> onItemRightClick(
        World level,
        EntityPlayer player,
        EnumHand hand
    ) {
        ItemStack stack = player.getHeldItem(hand);

        if (player.isSneaking()) {
            return tryRefill(level, player, stack);
        }

        if (noFuel(stack)) {
            return new ActionResult<>(EnumActionResult.FAIL, stack);
        }

        setSprayerModel(stack, MODEL_ON);
        player.setActiveHand(hand);
        return new ActionResult<>(EnumActionResult.SUCCESS, stack);
    }

    private ActionResult<ItemStack> tryRefill(
        World level,
        EntityPlayer player,
        ItemStack incinerator
    ) {
        int currentFuel = getFuel(incinerator);

        if (currentFuel > MAX_FUEL - FUEL_PER_REFILL) {
            return new ActionResult<>(EnumActionResult.FAIL, incinerator);
        }

        ItemStack fuelStack = findFuel(player);

        if (fuelStack.isEmpty()) {
            return new ActionResult<>(EnumActionResult.FAIL, incinerator);
        }

        if (!level.isRemote) {
            if (!player.capabilities.isCreativeMode) {
                fuelStack.shrink(1);
            }

            setFuel(incinerator, currentFuel + FUEL_PER_REFILL);

            level.playSound(
                null,
                new BlockPos(player),
                SoundEvents.ITEM_BOTTLE_FILL,
                SoundCategory.PLAYERS,
                0.7F,
                0.8F + level.rand.nextFloat() * 0.3F
            );
        }

        return new ActionResult<>(EnumActionResult.SUCCESS, incinerator);
    }

    private ItemStack findFuel(EntityPlayer player) {
        for (int i = 0; i < player.inventory.getSizeInventory(); i++) {
            ItemStack stack = player.inventory.getStackInSlot(i);

            if ((stack.getItem() == Items.MAGMA_CREAM)) {
                return stack;
            }
        }

        return ItemStack.EMPTY;
    }

    @Override
    public void onUsingTick(ItemStack stack, EntityLivingBase entity, int remainingUseDuration) {
        World level = entity.world;

        if (!(entity instanceof EntityPlayer))
            return;

        EntityPlayer player = (EntityPlayer) entity;

        if (noFuel(stack)) {
            setSprayerModel(stack, MODEL_NORMAL);
            player.resetActiveHand();
            return;
        }

        int elapsed = getMaxItemUseDuration(stack) - remainingUseDuration;
        if (elapsed % TICK_INTERVAL != 0)
            return;

        if (level.isRemote) {
            spawnFlameParticles(level, player);
            return;
        }

        WorldServer serverLevel = (WorldServer) level;

        level.playSound(
            null,
            new BlockPos(player),
            SoundEvents.BLOCK_FIRE_AMBIENT,
            SoundCategory.PLAYERS,
            0.4F,
            0.8F + level.rand.nextFloat() * 0.4F
        );

        Vec3d eyePos = McCompat.eyePosition(player);
        Vec3d lookVec = player.getLookVec();

        serverLevel.getEntitiesWithinAABB(
            EntityLivingBase.class,
            new AxisAlignedBB(new BlockPos(player)).grow(RANGE),
            e -> e != player && e.isEntityAlive() && player.canEntityBeSeen(e)
        ).forEach(e -> {
            Vec3d toEntity = McCompat.eyePosition(e).subtract(eyePos).normalize();
            if (toEntity.dotProduct(lookVec) >= CONE_DOT) {
                e.setFire(6);

                if (e instanceof XenomorphEntity || e instanceof RunnerEntity) {
                    Vec3d push = lookVec.scale(0.6).addVector(0, 0.2, 0);
                    McCompat.setMotion(e, McCompat.motion(e).add(push));
                    e.velocityChanged = true;
                }
            }
        });

        igniteFirstBlockInSight(serverLevel, player, stack, eyePos, lookVec);

        if (!player.capabilities.isCreativeMode) {
            consumeFuel(stack);
        }

        if (player.getRNG().nextFloat() < 0.25F) {
            stack.damageItem(1, player);
        }
    }

    private static void igniteFirstBlockInSight(
        WorldServer level,
        EntityPlayer player,
        ItemStack stack,
        Vec3d eyePos,
        Vec3d lookVec
    ) {
        for (int i = 1; i <= RANGE; i++) {
            BlockPos checkPos = new BlockPos(eyePos.add(lookVec.scale(i)));
            IBlockState bs = level.getBlockState(checkPos);

            if (BlockCompat.isAir(bs)) {
                continue;
            }

            EnumFacing face = VecCompat.nearestFace((float) -lookVec.x, (float) -lookVec.y, (float) -lookVec.z);
            BlockPos facePos = checkPos.offset(face);

            if (
                BlockCompat.isAir(level.getBlockState(facePos))
                    && level.isBlockModifiable(player, facePos)
                    && player.canPlayerEdit(facePos, face, stack)
                    && Blocks.FIRE.canPlaceBlockAt(level, facePos)
            ) {
                level.setBlockState(facePos, Blocks.FIRE.getDefaultState());
            }
            return;
        }
    }

    @Override
    public void onPlayerStoppedUsing(
        ItemStack stack,
        World level,
        EntityLivingBase entity,
        int timeLeft
    ) {
        setSprayerModel(stack, MODEL_NORMAL);
        super.onPlayerStoppedUsing(stack, level, entity, timeLeft);
    }

    @Override
    public void onUpdate(
        ItemStack stack,
        World level,
        Entity entity,
        int slotId,
        boolean isSelected
    ) {
        if (
            !level.isRemote
                && entity instanceof EntityLivingBase
                && ((EntityLivingBase) entity).getActiveItemStack() == stack
                && noFuel(stack)
        ) {
            setSprayerModel(stack, MODEL_NORMAL);
        }

        if (
            !level.isRemote
                && entity instanceof EntityLivingBase
                && stack.getTagCompound() != null
                && stack.getTagCompound().getInteger(ModelStates.TAG) == MODEL_ON
                && ((EntityLivingBase) entity).getActiveItemStack() != stack
        ) {
            setSprayerModel(stack, MODEL_NORMAL);
        }

        super.onUpdate(stack, level, entity, slotId, isSelected);
    }

    private void spawnFlameParticles(World level, EntityPlayer player) {
        Vec3d eyePos = McCompat.eyePosition(player);
        Vec3d lookVec = player.getLookVec();
        Random rng = level.rand;

        for (int i = 0; i <= RANGE * 3; i++) {
            double distance = i / 3.0D;
            double spread = distance * 0.08D;

            Vec3d pos = eyePos.add(lookVec.scale(i))
                .addVector(
                    (rng.nextDouble() - 0.5D) * spread,
                    (rng.nextDouble() - 0.5D) * spread,
                    (rng.nextDouble() - 0.5D) * spread
                );

            level.spawnParticle(
                EnumParticleTypes.FLAME,
                pos.x,
                pos.y,
                pos.z,
                lookVec.x * 0.15D,
                lookVec.y * 0.15D,
                lookVec.z * 0.15D
            );

            if (rng.nextFloat() < 0.3F) {
                level.spawnParticle(
                    EnumParticleTypes.SMOKE_NORMAL,
                    pos.x,
                    pos.y,
                    pos.z,
                    lookVec.x * 0.05D,
                    lookVec.y * 0.05D + 0.02D,
                    lookVec.z * 0.05D
                );
            }
        }
    }

    @Override
    public EnumAction getItemUseAction(ItemStack stack) {
        return EnumAction.NONE;
    }

    @Override
    public int getMaxItemUseDuration(ItemStack stack) {
        return 72000;
    }

    @SideOnly(Side.CLIENT)
    @Override
    public void addInformation(
        ItemStack stack,
        @Nullable World level,
        List<String> components,
        ITooltipFlag flag
    ) {
        components.add(
            TextFormatting.GRAY + I18n.format("item.ovomorphosis.magma_sprayer.tooltip")
        );
        components.add(
            TextFormatting.GRAY + I18n.format("item.ovomorphosis.magma_sprayer.tooltip.refill")
        );
        int fuel = getFuel(stack);
        components.add(
            (fuel < 20 ? TextFormatting.RED : TextFormatting.YELLOW) + I18n.format(
                "item.ovomorphosis.magma_sprayer.tooltip.fuel",
                fuel,
                MAX_FUEL
            )
        );
        int durability = stack.getMaxDamage() - stack.getItemDamage();
        components.add(
            TextFormatting.DARK_GRAY + I18n.format(
                "item.ovomorphosis.magma_sprayer.tooltip.condition",
                durability,
                stack.getMaxDamage()
            )
        );
        super.addInformation(stack, level, components, flag);
    }

    @Override
    public boolean shouldCauseReequipAnimation(ItemStack oldStack, ItemStack newStack, boolean slotChanged) {
        return slotChanged || oldStack.getItem() != newStack.getItem();
    }

    @Override
    public boolean isEnchantable(ItemStack stack) {
        return false;
    }

    @Override
    public boolean getIsRepairable(ItemStack stack, ItemStack repairCandidate) {
        return (repairCandidate.getItem() == Items.IRON_INGOT) || super.getIsRepairable(stack, repairCandidate);
    }

    private int getFuel(ItemStack stack) {
        NBTTagCompound tag = stack.getTagCompound();

        if (tag == null || !tag.hasKey(FUEL_TAG)) {
            return MAX_FUEL;
        }

        return Mth.clamp(tag.getInteger(FUEL_TAG), 0, MAX_FUEL);
    }

    private void setFuel(ItemStack stack, int fuel) {
        NBTTagCompound tag = ItemCompat.getOrCreateTag(stack);
        tag.setInteger(FUEL_TAG, Mth.clamp(fuel, 0, MAX_FUEL));
    }

    private boolean noFuel(ItemStack stack) {
        return getFuel(stack) <= 0;
    }

    private void consumeFuel(ItemStack stack) {
        setFuel(stack, getFuel(stack) - 1);
    }

    private static void setSprayerModel(ItemStack stack, int state) {
        ModelStates.set(stack, state);
    }
}
