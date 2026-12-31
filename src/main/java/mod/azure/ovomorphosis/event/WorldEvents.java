package mod.azure.ovomorphosis.event;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.ai.EntityAIAvoidEntity;
import net.minecraft.entity.ai.EntityAITasks;
import net.minecraft.entity.passive.EntityAnimal;
import net.minecraft.entity.passive.EntityVillager;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.config.Config;
import net.minecraftforge.common.config.ConfigManager;
import net.minecraftforge.event.LootTableLoadEvent;
import net.minecraftforge.event.entity.EntityJoinWorldEvent;
import net.minecraftforge.event.world.BlockEvent;
import net.minecraftforge.event.world.ExplosionEvent;
import net.minecraftforge.event.world.WorldEvent;
import net.minecraftforge.fml.client.event.ConfigChangedEvent;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.Ovomorphosis;
import mod.azure.ovomorphosis.ai.goals.FleeInfectedHostGoal;
import mod.azure.ovomorphosis.ai.goals.HeldHostGoal;
import mod.azure.ovomorphosis.ai.util.GunfireAlarm;
import mod.azure.ovomorphosis.ai.util.NoiseKind;
import mod.azure.ovomorphosis.data.OvomorphosisSavedData;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.entities.xenomorph.XenomorphEntity;
import mod.azure.ovomorphosis.infection.EggmorphTracker;
import mod.azure.ovomorphosis.infection.InfectionManager;
import mod.azure.ovomorphosis.level.ResinWebRegistry;
import mod.azure.ovomorphosis.util.BlockBreakProgressManager;
import mod.azure.ovomorphosis.util.ModTags;

public final class WorldEvents {

    private WorldEvents() {}

    @SubscribeEvent
    public static void onLoad(WorldEvent.Load event) {
        if (event.getWorld() instanceof WorldServer) {
            NoiseListener.attach(event.getWorld());
        }
    }

    @SubscribeEvent
    public static void onUnload(WorldEvent.Unload event) {
        if (event.getWorld() instanceof WorldServer) {
            ResinWebRegistry.clearDimension(event.getWorld().provider.getDimension());
        }
    }

    @SubscribeEvent
    public static void onTick(TickEvent.WorldTickEvent event) {
        if (event.phase != TickEvent.Phase.START || !(event.world instanceof WorldServer)) {
            return;
        }
        WorldServer world = (WorldServer) event.world;
        OvomorphosisSavedData.get(world);
        BlockBreakProgressManager.tick(world);
        InfectionManager.tick(world);
        EggmorphTracker.tickAll(world);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onJoin(EntityJoinWorldEvent event) {
        World world = event.getWorld();
        if (!(world instanceof WorldServer)) {
            return;
        }

        Entity entity = event.getEntity();
        GunfireAlarm.onEntityAdded((WorldServer) world, entity);
        if (!(entity instanceof EntityLiving) || entity instanceof AbstractAlienEntity) {
            return;
        }

        EntityLiving mob = (EntityLiving) entity;
        if (hasGoal(mob.tasks, HeldHostGoal.class)) {
            return;
        }
        mob.tasks.addTask(HeldHostGoal.PRIORITY, new HeldHostGoal(mob));
        if (mob instanceof EntityAnimal) {
            mob.tasks.addTask(1, new FleeInfectedHostGoal((EntityAnimal) mob, 12.0D, 1.6D));
        }
        if (mob instanceof EntityVillager) {
            mob.tasks.addTask(
                1,
                new EntityAIAvoidEntity<>((EntityVillager) mob, XenomorphEntity.class, 12.0F, 0.8D, 0.8D)
            );
        }
    }

    private static boolean hasGoal(EntityAITasks tasks, Class<?> type) {
        for (EntityAITasks.EntityAITaskEntry entry : tasks.taskEntries) {
            if (type.isInstance(entry.action)) {
                return true;
            }
        }
        return false;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onBreak(BlockEvent.BreakEvent event) {
        if (!event.getWorld().isRemote && ModTags.RESIN.contains(event.getState())) {
            NoiseListener.broadcast(
                event.getWorld(),
                NoiseKind.RESIN_BROKEN,
                event.getPlayer(),
                new Vec3d(event.getPos()).addVector(0.5D, 0.5D, 0.5D)
            );
        }
    }

    @SubscribeEvent
    public static void onExplosion(ExplosionEvent.Detonate event) {
        if (!event.getWorld().isRemote) {
            NoiseListener.broadcast(
                event.getWorld(),
                NoiseKind.EXPLOSION,
                event.getExplosion().getExplosivePlacedBy(),
                event.getExplosion().getPosition()
            );
        }
    }

    @SubscribeEvent
    public static void onLootTable(LootTableLoadEvent event) {
        SurvivorNoteLoot.inject(event);
    }

    @SubscribeEvent
    public static void onConfigChanged(ConfigChangedEvent.OnConfigChangedEvent event) {
        if (CommonMod.MOD_ID.equals(event.getModID())) {
            ConfigManager.sync(CommonMod.MOD_ID, Config.Type.INSTANCE);
            Ovomorphosis.reloadData();
        }
    }
}
