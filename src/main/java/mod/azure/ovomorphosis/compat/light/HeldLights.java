package mod.azure.ovomorphosis.compat.light;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.ai.util.NoiseKind;
import mod.azure.ovomorphosis.compat.ModCompat;
import mod.azure.ovomorphosis.compat.ModIds;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.util.LightLevels;

public final class HeldLights {

    private static final int CHECK_INTERVAL = 40;

    private static final int MIN_LIGHT = 10;

    private static final int MAX_AMBIENT_LIGHT = 7;

    private static final double RANGE = 24.0D;

    private HeldLights() {}

    public static void tick(EntityPlayer player) {
        World world = player.world;
        if (
            player.ticksExisted % CHECK_INTERVAL != 0 || !CommonMod.getConfig().compatConfigs.aliensNoticeHeldLights
                || !ModCompat.isLoaded(ModIds.DYNAMIC_LIGHTS)
                || player.isCreative()
                || player.isSpectator()
                || player.isInvisible()
                || !isLight(player.getHeldItemMainhand()) && !isLight(player.getHeldItemOffhand())
                || LightLevels.at(world, new BlockPos(player)) > MAX_AMBIENT_LIGHT
        ) {
            return;
        }

        for (
            AbstractAlienEntity alien : world.getEntitiesWithinAABB(
                AbstractAlienEntity.class,
                player.getEntityBoundingBox().grow(RANGE),
                candidate -> candidate.isEntityAlive() && candidate.getDistanceSq(player) <= RANGE * RANGE
            )
        ) {
            if (alien.canEntityBeSeen(player)) {
                alien.hearSound(NoiseKind.ACTIVITY, player, player.getPositionVector());
            }
        }
    }

    @SuppressWarnings("deprecation")
    private static boolean isLight(ItemStack stack) {
        return !stack.isEmpty() && Block.getBlockFromItem(stack.getItem())
            .getStateFromMeta(stack.getMetadata() & 15)
            .getLightValue() >= MIN_LIGHT;
    }
}
