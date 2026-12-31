package mod.azure.ovomorphosis.ai.util;

import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.projectile.EntityArrow;
import net.minecraft.item.ItemBow;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import mod.azure.ovomorphosis.ai.core.AiKeys;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.util.EntityCompat;
import mod.azure.ovomorphosis.util.ModTags;

public final class TargetClassifier {

    private static final double ISOLATION_RADIUS = 12.0D;

    private static final int ARMOUR_SLOT_THRESHOLD = 2;

    private TargetClassifier() {}

    public static void classify(AbstractAlienEntity mob, Blackboard blackboard) {
        EntityLivingBase target = blackboard.get(CommonBlackboardKeys.TARGET);

        if (target == null || !target.isEntityAlive()) {
            clearAll(blackboard);
            return;
        }

        HiveMemory memory = blackboard.get(AiKeys.HIVE_MEMORY);

        boolean isRanged = isRangedCombatant(mob, target);
        boolean isIsolated = isIsolated(mob, target);
        boolean isNearHive = isNearHive(mob, target, memory);
        boolean isArmored = isArmored(target);
        boolean isValidHost = TargetingUtils.faceHuggerTest(mob, target);
        boolean isDangerEntity = ModTags.DANGER_ENTITIES.contains(target);

        boolean tooHeavy = isArmored && armorPoints(target) >= 16;
        boolean tooDangerous = isDangerEntity
            || (isRanged && mob.getDistanceSq(target) > 4.0 * 4.0)
            || (tooHeavy)
            || ModTags.XENO_GRAB_BLACKLIST.contains(target);

        blackboard.set(CommonBlackboardKeys.TARGET_IS_RANGED, isRanged);
        blackboard.set(CommonBlackboardKeys.TARGET_IS_ISOLATED, isIsolated);
        blackboard.set(AiKeys.TARGET_IS_NEAR_HIVE, isNearHive);
        blackboard.set(CommonBlackboardKeys.TARGET_IS_ARMORED, isArmored);
        blackboard.set(AiKeys.TARGET_IS_VALID_HOST, isValidHost);
        blackboard.set(AiKeys.TARGET_IS_TOO_DANGEROUS_TO_GRAB, tooDangerous);

        Integer fireDangerExpiry = blackboard.get(CommonBlackboardKeys.FIRE_DANGER_UNTIL_TICK);
        int currentTick = (int) mob.world.getTotalWorldTime();
        if (fireDangerExpiry != null && currentTick >= fireDangerExpiry) {
            blackboard.set(CommonBlackboardKeys.TARGET_IS_FIRE_USER, false);
        }
    }

    private static boolean isRangedCombatant(AbstractAlienEntity mob, EntityLivingBase target) {
        for (ItemStack stack : target.getHeldEquipment()) {
            if (stack.getItem() instanceof ItemBow || WeaponThreat.isGun(stack)) {
                return true;
            }
        }

        AxisAlignedBB box = mob.getEntityBoundingBox().grow(12.0D);
        return !mob.world.getEntitiesWithinAABB(
            EntityArrow.class,
            box,
            a -> a.isEntityAlive() && a.shootingEntity == target
        )
            .isEmpty();
    }

    private static boolean isIsolated(AbstractAlienEntity mob, EntityLivingBase target) {
        AxisAlignedBB box = target.getEntityBoundingBox().grow(ISOLATION_RADIUS);
        World level = mob.world;

        for (EntityLivingBase entity : level.getEntitiesWithinAABB(EntityLivingBase.class, box)) {
            if (entity == target)
                continue;
            if (TargetingUtils.isHiveAlly(entity))
                continue;
            if (
                entity instanceof EntityPlayer && (((EntityPlayer) entity).isCreative() || ((EntityPlayer) entity)
                    .isSpectator())
            )
                continue;
            if (!entity.isEntityAlive())
                continue;
            return false;
        }
        return true;
    }

    private static boolean isNearHive(AbstractAlienEntity mob, EntityLivingBase target, HiveMemory memory) {
        if (memory == null)
            return false;
        return memory.findNearestOwnedWebCross(mob.world, new BlockPos(target), 20.0D).isPresent();
    }

    private static boolean isArmored(EntityLivingBase target) {
        return armorPoints(target) > 0 && filledArmorSlots(target) >= ARMOUR_SLOT_THRESHOLD;
    }

    private static int filledArmorSlots(EntityLivingBase target) {
        int filled = 0;
        for (ItemStack slot : target.getArmorInventoryList()) {
            if (!slot.isEmpty())
                filled++;
        }
        return filled;
    }

    private static int armorPoints(EntityLivingBase target) {
        double armorAttr = EntityCompat.getAttributeValue(target, SharedMonsterAttributes.ARMOR);
        return (int) armorAttr;
    }

    private static void clearAll(Blackboard blackboard) {
        blackboard.set(CommonBlackboardKeys.TARGET_IS_RANGED, false);
        blackboard.set(CommonBlackboardKeys.TARGET_IS_ISOLATED, false);
        blackboard.set(AiKeys.TARGET_IS_NEAR_HIVE, false);
        blackboard.set(CommonBlackboardKeys.TARGET_IS_ARMORED, false);
        blackboard.set(AiKeys.TARGET_IS_VALID_HOST, false);
        blackboard.set(AiKeys.TARGET_IS_TOO_DANGEROUS_TO_GRAB, false);
        blackboard.set(CommonBlackboardKeys.TARGET_IS_FIRE_USER, false);
    }
}
