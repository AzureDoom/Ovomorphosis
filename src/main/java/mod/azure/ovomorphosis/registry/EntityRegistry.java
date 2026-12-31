package mod.azure.ovomorphosis.registry;

import net.minecraft.entity.Entity;
import net.minecraft.world.World;
import net.minecraftforge.fml.common.registry.EntityEntry;
import net.minecraftforge.fml.common.registry.EntityEntryBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.entities.AcidEntity;
import mod.azure.ovomorphosis.entities.chestburster.ChestbursterEntity;
import mod.azure.ovomorphosis.entities.facehugger.FacehuggerEntity;
import mod.azure.ovomorphosis.entities.ovomorph.OvomorphEntity;
import mod.azure.ovomorphosis.entities.runner.RunnerEntity;
import mod.azure.ovomorphosis.entities.xenomorph.XenomorphEntity;

public final class EntityRegistry {

    private static final int TRACKING_RANGE = 80;

    private static final int UPDATE_INTERVAL = 3;

    private EntityRegistry() {}

    public static List<EntityEntry> createEntries() {
        List<EntityEntry> entries = new ArrayList<>();
        entries.add(entry(FacehuggerEntity.class, FacehuggerEntity::new, "facehugger", 0));
        entries.add(entry(OvomorphEntity.class, OvomorphEntity::new, "ovomorph", 1));
        entries.add(entry(ChestbursterEntity.class, ChestbursterEntity::new, "chestburster", 2));
        entries.add(entry(XenomorphEntity.class, XenomorphEntity::new, "xenomorph", 3));
        entries.add(entry(RunnerEntity.class, RunnerEntity::new, "runner", 4));
        entries.add(entry(AcidEntity.class, AcidEntity::new, "acid", 5));
        return entries;
    }

    private static <E extends Entity> EntityEntry entry(
        Class<E> type,
        Function<World, E> factory,
        String name,
        int networkId
    ) {
        return EntityEntryBuilder.<E>create()
            .entity(type)
            .factory(factory)
            .id(CommonMod.modResource(name), networkId)
            .name(CommonMod.MOD_ID + "." + name)
            .tracker(TRACKING_RANGE, UPDATE_INTERVAL, true)
            .build();
    }
}
