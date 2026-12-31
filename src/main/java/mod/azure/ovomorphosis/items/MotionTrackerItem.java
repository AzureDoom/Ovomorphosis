package mod.azure.ovomorphosis.items;

import com.azure.azurecortex.util.McCompat;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.util.ITooltipFlag;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityCreature;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.SoundEvents;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ActionResult;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumHand;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraft.util.text.TextFormatting;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import java.util.Comparator;
import java.util.List;
import javax.annotation.Nullable;

import mod.azure.ovomorphosis.util.ItemCompat;
import mod.azure.ovomorphosis.util.ModTags;
import mod.azure.ovomorphosis.util.VecCompat;

public class MotionTrackerItem extends Item {

    private static final int WALL_THRESHOLD = 3;

    private static final int COOLDOWN_TICKS = 40;

    private static final int MAX_DAMAGE = 64;

    private static final int LIT_MODEL_DATA = 1;

    private static final String LIT_UNTIL_TAG = "LitUntil";

    private static final String LEGACY_LIT_TAG = "lit";

    public MotionTrackerItem() {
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

        if (player.getCooldownTracker().hasCooldown(this)) {
            return new ActionResult<>(EnumActionResult.FAIL, stack);
        }

        if (level.isRemote) {
            return new ActionResult<>(EnumActionResult.SUCCESS, stack);
        }

        WorldServer serverLevel = (WorldServer) level;
        EntityPlayerMP serverPlayer = (EntityPlayerMP) player;

        List<EntityCreature> nearby = serverLevel.getEntitiesWithinAABB(
            EntityCreature.class,
            new AxisAlignedBB(new BlockPos(player)).grow(24),
            e -> ModTags.MOTION_TRACKABLE.contains(e)
                && e.isEntityAlive()
                && !e.isInvisible()
                && McCompat.lengthSqr(McCompat.motion(e)) > 0.025
        );

        if (nearby.isEmpty()) {
            player.sendStatusMessage(
                ItemCompat.styled(
                    new TextComponentTranslation("item.ovomorphosis.motion_tracker.clear"),
                    TextFormatting.GREEN
                ),
                true
            );
        } else {
            nearby.sort(Comparator.comparingDouble(e -> e.getDistanceSq(player)));

            StringBuilder results = new StringBuilder();
            int reported = 0;

            for (EntityCreature xeno : nearby) {
                if (reported >= 3)
                    break;

                int wallBlocks = countWallBlocksBetween(
                    serverLevel,
                    player,
                    McCompat.eyePosition(player),
                    McCompat.eyePosition(xeno)
                );
                boolean obscured = wallBlocks >= WALL_THRESHOLD;

                float dist = player.getDistance(xeno);

                String distStr;
                if (obscured) {
                    int band = ((int) (dist / 8)) * 8;
                    distStr = "~" + band + "-" + (band + 8) + "m?";
                } else {
                    distStr = String.format("%.1fm", dist);
                }

                Vec3d dir = xeno.getPositionVector().subtract(player.getPositionVector());
                String cardinal = toCardinal(dir);

                results.append(distStr).append(" ").append(cardinal);
                if (obscured)
                    results.append(" [WALL]");
                results.append("  ");
                reported++;
            }

            if (nearby.size() > 3) {
                results.append("+").append(nearby.size() - 3).append(" more");
            }

            player.sendStatusMessage(
                ItemCompat.styled(new TextComponentString("▶ " + results.toString().trim()), TextFormatting.RED),
                true
            );

            level.playSound(
                null,
                new BlockPos(player),
                SoundEvents.BLOCK_NOTE_HAT,
                SoundCategory.PLAYERS,
                0.6F,
                2.0F
            );
        }

        stack.damageItem(1, serverPlayer);
        player.getCooldownTracker().setCooldown(this, COOLDOWN_TICKS);

        if (!stack.isEmpty()) {
            setLit(stack, level.getTotalWorldTime() + COOLDOWN_TICKS);
        }

        return new ActionResult<>(EnumActionResult.SUCCESS, stack);
    }

    @Override
    public void onUpdate(
        ItemStack stack,
        World level,
        Entity entity,
        int slot,
        boolean selected
    ) {
        if (level.isRemote)
            return;

        NBTTagCompound tag = stack.getTagCompound();
        if (tag == null)
            return;

        if (tag.hasKey(LEGACY_LIT_TAG)) {
            clearLit(stack);
            return;
        }

        if (tag.hasKey(LIT_UNTIL_TAG) && level.getTotalWorldTime() >= tag.getLong(LIT_UNTIL_TAG)) {
            clearLit(stack);
        }
    }

    private static void setLit(ItemStack stack, long litUntil) {
        NBTTagCompound tag = ItemCompat.getOrCreateTag(stack);
        tag.setLong(LIT_UNTIL_TAG, litUntil);
        tag.setInteger(ModelStates.TAG, LIT_MODEL_DATA);
    }

    private static void clearLit(ItemStack stack) {
        NBTTagCompound tag = stack.getTagCompound();
        if (tag == null)
            return;

        tag.removeTag(LIT_UNTIL_TAG);
        tag.removeTag(LEGACY_LIT_TAG);
        tag.removeTag(ModelStates.TAG);

        if (tag.hasNoTags()) {
            stack.setTagCompound(null);
        }
    }

    private static int countWallBlocksBetween(WorldServer level, Entity viewer, Vec3d from, Vec3d to) {
        int count = 0;
        Vec3d current = from;
        Vec3d direction = to.subtract(from).normalize();
        double totalDist = from.distanceTo(to);
        double stepped = 0D;

        while (stepped < totalDist) {
            stepped += 1.0D;
            current = from.add(direction.scale(stepped));

            RayTraceResult result = VecCompat.clip(level, current.subtract(direction.scale(0.1)), current);

            if (result != null) {
                IBlockState bs = level.getBlockState(result.getBlockPos());
                if (bs.isOpaqueCube()) {
                    count++;
                }
            }
        }
        return count;
    }

    private static String toCardinal(Vec3d dir) {
        double ax = Math.abs(dir.x);
        double az = Math.abs(dir.z);
        double ay = Math.abs(dir.y);

        if (ay > ax && ay > az) {
            return dir.y > 0 ? "↑" : "↓";
        }
        if (ax > az) {
            return dir.x > 0 ? "E" : "W";
        }
        return dir.z > 0 ? "S" : "N";
    }

    @SideOnly(Side.CLIENT)
    @Override
    public void addInformation(
        ItemStack stack,
        @Nullable World level,
        List<String> components,
        ITooltipFlag isAdvanced
    ) {
        components.add(
            TextFormatting.GRAY + I18n.format("item.ovomorphosis.motion_tracker.tooltip")
        );
        super.addInformation(stack, level, components, isAdvanced);
    }

    @Override
    public boolean shouldCauseReequipAnimation(ItemStack oldStack, ItemStack newStack, boolean slotChanged) {
        return slotChanged || oldStack.getItem() != newStack.getItem();
    }

    @Override
    public boolean isEnchantable(ItemStack stack) {
        return false;
    }
}
