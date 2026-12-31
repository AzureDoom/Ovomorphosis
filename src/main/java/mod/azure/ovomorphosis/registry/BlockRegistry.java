package mod.azure.ovomorphosis.registry;

import net.minecraft.block.Block;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.blocks.ResinBlock;
import mod.azure.ovomorphosis.blocks.ResinCacheBlock;
import mod.azure.ovomorphosis.blocks.ResinSolidBlock;
import mod.azure.ovomorphosis.blocks.ResinWebBlock;
import mod.azure.ovomorphosis.blocks.ResinWebFullBlock;
import mod.azure.ovomorphosis.blocks.ShedHuskBlock;
import mod.azure.ovomorphosis.blocks.VentBlock;

public final class BlockRegistry {

    private static final List<Block> BLOCKS = new ArrayList<>();

    public static final ResinBlock RESIN = register("resin", new ResinBlock());

    public static final Block RESIN_BLOCK = register("resin_block", new ResinSolidBlock());

    public static final Block RESIN_VENT = register("resin_vent", new VentBlock());

    public static final Block RESIN_WEB = register("resin_web", new ResinWebBlock());

    public static final Block RESIN_WEB_CROSS = register("resin_web_cross", new ResinWebFullBlock());

    public static final Block RESIN_CACHE = register("resin_cache", new ResinCacheBlock());

    public static final Block SHED_HUSK = register("shed_husk", new ShedHuskBlock());

    private BlockRegistry() {}

    private static <T extends Block> T register(String name, T block) {
        block.setRegistryName(CommonMod.modResource(name));
        block.setUnlocalizedName(CommonMod.MOD_ID + "." + name);
        block.setCreativeTab(OvomorphosisTab.INSTANCE);
        BLOCKS.add(block);
        return block;
    }

    public static List<Block> all() {
        return Collections.unmodifiableList(BLOCKS);
    }
}
