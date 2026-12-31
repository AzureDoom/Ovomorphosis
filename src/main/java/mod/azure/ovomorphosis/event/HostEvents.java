package mod.azure.ovomorphosis.event;

import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.passive.AbstractHorse;
import net.minecraft.entity.passive.EntityOcelot;
import net.minecraft.entity.passive.EntityWolf;
import net.minecraft.init.Items;
import net.minecraft.init.MobEffects;
import net.minecraft.init.SoundEvents;
import net.minecraft.potion.PotionEffect;
import net.minecraft.util.DamageSource;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.SoundEvent;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.WorldServer;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingEntityUseItemEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

import java.util.Map;
import java.util.Random;
import java.util.WeakHashMap;

import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.entities.chestburster.ChestbursterEntity;
import mod.azure.ovomorphosis.entities.facehugger.FacehuggerEntity;
import mod.azure.ovomorphosis.entities.runner.RunnerEntity;
import mod.azure.ovomorphosis.infection.InfectionManager;
import mod.azure.ovomorphosis.util.EntityCompat;
import mod.azure.ovomorphosis.util.ModTags;

public final class HostEvents {

    private static final int TELEPORT_ATTEMPTS = 16;

    private static final double TELEPORT_RANGE = 16.0D;

    private static final int WOLF_RANGE = 12;

    private static final int WOLF_COOLDOWN = 80;

    private static final int OCELOT_RANGE = 10;

    private static final int OCELOT_COOLDOWN = 60;

    private static final Map<EntityLivingBase, Integer> NEXT_REACTION = new WeakHashMap<>();

    private HostEvents() {}

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDeath(LivingDeathEvent event) {
        if (!event.getEntityLiving().world.isRemote) {
            InfectionManager.clearInfection(event.getEntityLiving());
        }
    }

    @SubscribeEvent
    public static void onAttack(LivingAttackEvent event) {
        EntityLivingBase entity = event.getEntityLiving();
        DamageSource source = event.getSource();
        if (
            entity.getRidingEntity() instanceof AbstractAlienEntity
                && (source == DamageSource.DROWN || source == DamageSource.IN_WALL)
        ) {
            event.setCanceled(true);
            return;
        }
        if (entity.world.isRemote || event.getAmount() < 2.0F) {
            return;
        }

        FacehuggerEntity facehugger = findFacehugger(entity);
        if (facehugger == null) {
            return;
        }
        facehugger.attackEntityFrom(source, event.getAmount() / 2.0F);
        facehugger.addPotionEffect(new PotionEffect(MobEffects.NAUSEA, 40, 60, false, false));
        facehugger.addPotionEffect(new PotionEffect(MobEffects.SLOWNESS, 60, 10, false, false));
        EntityCompat.dismount(facehugger);
    }

    private static FacehuggerEntity findFacehugger(EntityLivingBase host) {
        return host.getPassengers()
            .stream()
            .filter(FacehuggerEntity.class::isInstance)
            .map(FacehuggerEntity.class::cast)
            .findFirst()
            .orElse(null);
    }

    @SubscribeEvent
    public static void onUpdate(LivingEvent.LivingUpdateEvent event) {
        EntityLivingBase entity = event.getEntityLiving();
        if (entity.world.isRemote) {
            return;
        }

        if (entity.isBeingRidden() && EntityCompat.isCarrying(entity, AbstractAlienEntity.class)) {
            entity.setAir(EntityCompat.MAX_AIR);
            if (entity instanceof AbstractHorse) {
                entity.addPotionEffect(new PotionEffect(MobEffects.SLOWNESS, 400, 10));
            }
            if (entity instanceof EntityLiving && EntityCompat.isCarrying(entity, FacehuggerEntity.class)) {
                EntityLiving mob = (EntityLiving) entity;
                mob.livingSoundTime = -mob.getTalkInterval();
            }
        }

        if (entity instanceof EntityWolf) {
            react(entity, WOLF_RANGE, WOLF_COOLDOWN, SoundEvents.ENTITY_WOLF_GROWL);
        } else if (entity instanceof EntityOcelot) {
            react(entity, OCELOT_RANGE, OCELOT_COOLDOWN, SoundEvents.ENTITY_CAT_HISS);
        }
    }

    private static void react(EntityLivingBase animal, int range, int cooldown, SoundEvent sound) {
        if (animal.ticksExisted % 10 != 0 || animal.ticksExisted < NEXT_REACTION.getOrDefault(animal, 0)) {
            return;
        }
        if (
            animal.world.getEntitiesWithinAABB(
                AbstractAlienEntity.class,
                animal.getEntityBoundingBox().grow(range),
                alien -> !EntityCompat.isDying(alien)
            ).isEmpty()
        ) {
            return;
        }
        Random random = animal.getRNG();
        animal.playSound(sound, 1.0F, (random.nextFloat() - random.nextFloat()) * 0.2F + 1.0F);
        NEXT_REACTION.put(animal, animal.ticksExisted + cooldown);
    }

    @SubscribeEvent
    public static void onItemFinished(LivingEntityUseItemEvent.Finish event) {
        EntityLivingBase host = event.getEntityLiving();
        if (
            host.world.isRemote || event.getItem().getItem() != Items.CHORUS_FRUIT
                || !InfectionManager.isInfected(host)
        ) {
            return;
        }
        if (ModTags.XENOMORPH_HOST.contains(host)) {
            ejectEmbryo(host, new ChestbursterEntity(host.world));
        } else if (ModTags.RUNNER_HOST.contains(host)) {
            ejectEmbryo(host, new RunnerEntity(host.world));
        }
    }

    private static void ejectEmbryo(EntityLivingBase host, AbstractAlienEntity alien) {
        if (host.isRiding()) {
            EntityCompat.dismount(host);
        }

        InfectionManager.spawnMob(host, (WorldServer) host.world, alien);
        Random random = alien.getRNG();
        for (int i = 0; i < TELEPORT_ATTEMPTS; i++) {
            double x = alien.posX + (random.nextDouble() - 0.5D) * TELEPORT_RANGE;
            double y = MathHelper.clamp(
                alien.posY + (random.nextInt(16) - 8),
                0.0D,
                host.world.getActualHeight() - 1.0D
            );
            double z = alien.posZ + (random.nextDouble() - 0.5D) * TELEPORT_RANGE;
            if (alien.attemptTeleport(x, y, z)) {
                host.world.playSound(
                    null,
                    new BlockPos(alien),
                    SoundEvents.ITEM_CHORUS_FRUIT_TELEPORT,
                    SoundCategory.PLAYERS,
                    1.0F,
                    1.0F
                );
                alien.fallDistance = 0.0F;
                break;
            }
        }
        InfectionManager.clearInfection(host);
    }
}
