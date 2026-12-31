package mod.azure.ovomorphosis.registry;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.item.Item;
import net.minecraft.util.SoundEvent;
import net.minecraftforge.event.RegistryEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.registry.EntityEntry;

public final class RegistryEvents {

    private RegistryEvents() {}

    @SubscribeEvent
    public static void registerBlocks(RegistryEvent.Register<Block> event) {
        for (Block block : BlockRegistry.all()) {
            event.getRegistry().register(block);
            if (block != BlockRegistry.SHED_HUSK) {
                Blocks.FIRE.setFireInfo(block, 50, 50);
            }
        }
    }

    @SubscribeEvent
    public static void registerItems(RegistryEvent.Register<Item> event) {
        for (Item item : ItemRegistry.all()) {
            event.getRegistry().register(item);
        }
    }

    @SubscribeEvent
    public static void registerSounds(RegistryEvent.Register<SoundEvent> event) {
        for (SoundEvent sound : SoundRegistry.all()) {
            event.getRegistry().register(sound);
        }
    }

    @SubscribeEvent
    public static void registerEntities(RegistryEvent.Register<EntityEntry> event) {
        for (EntityEntry entry : EntityRegistry.createEntries()) {
            event.getRegistry().register(entry);
        }
    }
}
