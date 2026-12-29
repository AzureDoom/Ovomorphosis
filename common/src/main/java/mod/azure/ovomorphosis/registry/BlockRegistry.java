package mod.azure.ovomorphosis.registry;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;

import java.util.function.Supplier;

import mod.azure.ovomorphosis.blocks.*;
import mod.azure.ovomorphosis.blocks.ShedHuskBlock;
import mod.azure.ovomorphosis.services.XenoServices;

public class BlockRegistry {

    private BlockRegistry() {}

    public static final Supplier<Block> RESIN = registerBlock(
        "resin",
        () -> new ResinBlock(
            BlockBehaviour.Properties.of().sound(SoundType.MOSS).strength(5.0f, 8.0f).randomTicks()
        )
    );

    public static final Supplier<BlockItem> RESIN_ITEM = ItemRegistry.registerItem(
        "resin",
        () -> new BlockItem(RESIN.get(), new Item.Properties())
    );

    public static final Supplier<Block> RESIN_BLOCK = registerBlock(
        "resin_block",
        () -> new AbstractResinBlock(
            BlockBehaviour.Properties.of().sound(SoundType.MOSS).strength(5.0f, 8.0f).randomTicks()
        ) {}
    );

    public static final Supplier<Block> RESIN_VENT = registerBlock(
        "resin_vent",
        () -> new VentBlock(
            BlockBehaviour.Properties.of().sound(SoundType.METAL).strength(5.0f, 8.0f)
        )
    );

    public static final Supplier<BlockItem> RESIN_VENT_ITEM = ItemRegistry.registerItem(
        "resin_vent",
        () -> new BlockItem(RESIN_VENT.get(), new Item.Properties())
    );

    public static final Supplier<BlockItem> RESIN_BLOCK_ITEM = ItemRegistry.registerItem(
        "resin_block",
        () -> new BlockItem(RESIN_BLOCK.get(), new Item.Properties())
    );

    public static final Supplier<Block> RESIN_WEB = registerBlock(
        "resin_web",
        () -> new ResinWebBlock(
            BlockBehaviour.Properties.of().sound(SoundType.MOSS).strength(5.0f, 8.0f).noCollission().randomTicks()
        )
    );

    public static final Supplier<BlockItem> RESIN_WEB_ITEM = ItemRegistry.registerItem(
        "resin_web",
        () -> new BlockItem(RESIN_WEB.get(), new Item.Properties())
    );

    public static final Supplier<Block> RESIN_WEB_CROSS = registerBlock(
        "resin_web_cross",
        () -> new ResinWebFullBlock(
            BlockBehaviour.Properties.of()
                .sound(
                    SoundType.MOSS
                )
                .noOcclusion()
                .requiresCorrectToolForDrops()
                .strength(2.0f, 0.0f)
                .randomTicks()
                .noCollission()
        )
    );

    public static final Supplier<BlockItem> RESIN_WEB_CROSS_ITEM = ItemRegistry.registerItem(
        "resin_web_cross",
        () -> new BlockItem(RESIN_WEB_CROSS.get(), new Item.Properties())
    );

    public static final Supplier<Block> RESIN_CACHE = registerBlock(
        "resin_cache",
        () -> new ResinCacheBlock(BlockBehaviour.Properties.of().sound(SoundType.MOSS).strength(5.0f, 8.0f))
    );

    public static final Supplier<BlockItem> RESIN_CACHE_ITEM = ItemRegistry.registerItem(
        "resin_cache",
        () -> new BlockItem(RESIN_CACHE.get(), new Item.Properties())
    );

    public static final Supplier<Block> SHED_HUSK = registerBlock(
        "shed_husk",
        () -> new ShedHuskBlock(
            BlockBehaviour.Properties.of()
                .sound(SoundType.MOSS)
                .strength(0.1F)
                .noCollission()
                .noOcclusion()
                .randomTicks()
        )
    );

    public static final Supplier<BlockItem> SHED_HUSK_ITEM = ItemRegistry.registerItem(
        "shed_husk",
        () -> new BlockItem(SHED_HUSK.get(), new Item.Properties())
    );

    static <T extends Block> Supplier<T> registerBlock(String blockName, Supplier<T> block) {
        return XenoServices.COMMON_REGISTRY.register(BuiltInRegistries.BLOCK, blockName, block);
    }

    public static void initialize() {}
}
