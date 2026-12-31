package mod.azure.ovomorphosis.items;

import net.minecraft.block.SoundType;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import mod.azure.ovomorphosis.blocks.ResinBlock;

public class ResinItem extends ItemBlock {

    private final ResinBlock resin;

    public ResinItem(ResinBlock resin) {
        super(resin);
        this.resin = resin;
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
        if (!stack.isEmpty() && player.canPlayerEdit(pos, facing, stack)) {
            BlockPos target = pos;
            IBlockState state = world.getBlockState(target);
            boolean stacksHere = state.getBlock() == resin && facing == EnumFacing.UP;
            if (!stacksHere && !state.getBlock().isReplaceable(world, target)) {
                target = pos.offset(facing);
                state = world.getBlockState(target);
            }
            if (state.getBlock() == resin && resin.addLayer(world, target, state, player)) {
                SoundType sound = resin.getSoundType(state, world, target, player);
                world.playSound(
                    player,
                    target,
                    sound.getPlaceSound(),
                    SoundCategory.BLOCKS,
                    (sound.getVolume() + 1.0F) / 2.0F,
                    sound.getPitch() * 0.8F
                );
                stack.shrink(1);
                return EnumActionResult.SUCCESS;
            }
        }
        return super.onItemUse(player, world, pos, hand, facing, hitX, hitY, hitZ);
    }
}
