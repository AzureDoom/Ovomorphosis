package mod.azure.ovomorphosis.client.event;

import net.minecraft.client.renderer.block.model.ModelResourceLocation;
import net.minecraft.item.Item;
import net.minecraftforge.client.event.ModelRegistryEvent;
import net.minecraftforge.client.model.ModelLoader;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

import mod.azure.ovomorphosis.registry.ItemRegistry;

public final class ModelEvents {

    private ModelEvents() {}

    @SubscribeEvent
    public static void registerModels(ModelRegistryEvent event) {
        for (Item item : ItemRegistry.all()) {
            ModelLoader.setCustomModelResourceLocation(
                item,
                0,
                new ModelResourceLocation(item.getRegistryName(), "inventory")
            );
        }
    }
}
