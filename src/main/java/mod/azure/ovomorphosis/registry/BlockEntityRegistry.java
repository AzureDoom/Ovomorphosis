package mod.azure.ovomorphosis.registry;

import net.minecraftforge.fml.common.registry.GameRegistry;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.blocks.ResinCacheBlockEntity;
import mod.azure.ovomorphosis.blocks.ResinWebBlockEntity;

public final class BlockEntityRegistry {

    private BlockEntityRegistry() {}

    public static void initialize() {
        GameRegistry.registerTileEntity(ResinCacheBlockEntity.class, CommonMod.modResource("resin_cache"));
        GameRegistry.registerTileEntity(ResinWebBlockEntity.class, CommonMod.modResource("resin_web_cross"));
    }
}
