package mod.azure.ovomorphosis.util;

import com.azure.azurecortex.util.McCompat;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.MoverType;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.MobEffects;
import net.minecraft.init.SoundEvents;
import net.minecraft.inventory.EntityEquipmentSlot;
import net.minecraft.item.ItemStack;
import net.minecraft.potion.PotionEffect;
import net.minecraft.util.DamageSource;
import net.minecraft.util.EnumParticleTypes;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.entities.AcidEntity;
import mod.azure.ovomorphosis.registry.SoundRegistry;

public final class MobUtils {

    private static final Set<DamageSource> BLOODLESS_DAMAGE = new HashSet<>(
        Arrays.asList(
            DamageSource.OUT_OF_WORLD,
            DamageSource.GENERIC,
            DamageSource.ON_FIRE,
            DamageSource.MAGIC,
            DamageSource.FALL
        )
    );

    private MobUtils() {}

    public static void spawnAcid(DamageSource source, AbstractAlienEntity alienEntity) {
        if (alienEntity.world.isRemote || BLOODLESS_DAMAGE.contains(source)) {
            return;
        }

        AcidEntity acidEntity = new AcidEntity(alienEntity.world);
        acidEntity.setLocationAndAngles(
            alienEntity.posX,
            alienEntity.posY,
            alienEntity.posZ,
            alienEntity.rotationYaw,
            0.0F
        );
        alienEntity.world.spawnEntity(acidEntity);
    }

    public static void spawnFireParticles(EntityLivingBase livingEntity, WorldServer level) {
        Random random = livingEntity.getRNG();
        AxisAlignedBB box = livingEntity.getEntityBoundingBox();

        for (int i = 0; i < 4; i++) {
            double x = box.minX + random.nextDouble() * (box.maxX - box.minX);
            double y = box.minY + random.nextDouble() * (box.maxY - box.minY);
            double z = box.minZ + random.nextDouble() * (box.maxZ - box.minZ);

            level.spawnParticle(EnumParticleTypes.FLAME, x, y, z, 1, 0.02D, 0.03D, 0.02D, 0.0D);

            if (random.nextFloat() < 0.35F) {
                level.spawnParticle(EnumParticleTypes.SMOKE_NORMAL, x, y, z, 1, 0.02D, 0.03D, 0.02D, 0.0D);
            }
        }
    }

    public static void applyCustomGravity(Entity entity) {
        if (!entity.hasNoGravity()) {
            McCompat.setMotion(entity, McCompat.motion(entity).addVector(0.0D, -0.04D, 0.0D));
        }
        entity.move(MoverType.SELF, McCompat.motion(entity).x, McCompat.motion(entity).y, McCompat.motion(entity).z);
        McCompat.setMotion(entity, McCompat.motion(entity).scale(0.38));
    }

    public static void applyParticles(Random random, Entity entity) {
        for (int i = 0; i < VecCompat.nextInt(random, 0, 4); i++) {
            entity.world.spawnParticle(
                EnumParticleTypes.VILLAGER_HAPPY,
                new BlockPos(entity).getX() + random.nextDouble(),
                new BlockPos(entity).getY() + 0.09,
                new BlockPos(entity).getZ() + random.nextDouble(),
                0.0,
                0.0,
                0.0
            );
        }
    }

    public static void applySounds(int age, Random random, Entity entity) {
        if (age == 1 || age % 40 == 0) {
            entity.world
                .playSound(
                    null,
                    new BlockPos(entity).getX(),
                    new BlockPos(entity).getY(),
                    new BlockPos(entity).getZ(),
                    SoundRegistry.ACID,
                    SoundCategory.BLOCKS,
                    0.2f + random.nextFloat() * 0.2f,
                    0.9f + random.nextFloat() * 0.15f
                );
        }
    }

    private static final float ACID_WORK_DIVISOR = 120F;

    public static void applyBlockBreaking(int age, Entity entity) {
        if (age % 5 != 0 || !CommonMod.getConfig().enableAcidBlockBreaking) {
            return;
        }

        if (
            !(entity.world instanceof WorldServer)
                || !GriefingRules.canEntityGrief(((WorldServer) entity.world), entity)
        ) {
            return;
        }

        WorldServer serverLevel = (WorldServer) entity.world;

        BlockPos posBelow = new BlockPos(entity).down();
        IBlockState blockStateBelow = serverLevel.getBlockState(posBelow);

        if (BlockCompat.isAir(blockStateBelow) || ModTags.ACID_RESISTANT_BLOCKS.contains(blockStateBelow)) {
            return;
        }

        BlockBreakProgressManager.damage(
            serverLevel,
            posBelow,
            CommonMod.getConfig().acidDestroySpeedMultiplier / ACID_WORK_DIVISOR
        );
    }

    public static void applyContactEffects(int age, Random random, Entity entity) {
        List<Entity> entities = entity.world.getEntitiesWithinAABB(Entity.class, entity.getEntityBoundingBox().grow(1));

        if (age % 40 != 0)
            return;
        for (Entity e : entities) {
            if (e instanceof EntityLivingBase) {
                EntityLivingBase living = (EntityLivingBase) e;
                if (shouldSkipAcidEffect(living)) {
                    continue;
                }
                living.addPotionEffect(new PotionEffect(MobEffects.POISON, 60, VecCompat.nextInt(random, 0, 4)));
            } else if (
                e instanceof EntityItem && CommonMod.getConfig().enableAcidItemBreaking
            ) {
                EntityItem item = (EntityItem) e;
                ItemStack itemStack = item.getItem();
                if (itemStack.getMaxDamage() < 2) {
                    itemStack.shrink(1);
                } else {
                    itemStack.setItemDamage(itemStack.getItemDamage() + VecCompat.nextInt(random, 0, 4));
                }
            }
        }
    }

    private static boolean shouldSkipAcidEffect(EntityLivingBase living) {
        return living.isPotionActive(MobEffects.POISON)
            || ModTags.ACID_RESISTANT_ENTITIES.contains(living)
            || living instanceof EntityPlayer
                && (((EntityPlayer) living).isCreative() || ((EntityPlayer) living).isSpectator());
    }

    public static boolean hasBlockingHelmet(EntityLivingBase target) {
        ItemStack helmet = target.getItemStackFromSlot(EntityEquipmentSlot.HEAD);
        return !helmet.isEmpty() && ModTags.FACEHUGGER_BLOCKING_HELMETS.contains(helmet);
    }

    public static void punishBlockingHelmet(EntityLivingBase target) {
        if (!(target.world instanceof WorldServer)) {
            return;
        }

        ItemStack helmet = target.getItemStackFromSlot(EntityEquipmentSlot.HEAD);
        if (helmet.isEmpty()) {
            return;
        }

        if (target.getRNG().nextFloat() < 0.05F) {
            target.setItemStackToSlot(EntityEquipmentSlot.HEAD, ItemStack.EMPTY);
            target.entityDropItem(helmet, 0.0F);
            target.playSound(SoundEvents.ENTITY_ITEM_BREAK, 1.0F, 1.0F);
            return;
        }

        if (helmet.isItemStackDamageable() && target instanceof EntityPlayerMP) {
            EntityPlayerMP player = (EntityPlayerMP) target;
            helmet.damageItem(1, player);
        }
    }
}
