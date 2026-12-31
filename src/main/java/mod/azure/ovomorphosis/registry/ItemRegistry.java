package mod.azure.ovomorphosis.registry;

import net.minecraft.block.Block;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.items.AlienSpawnEggItem;
import mod.azure.ovomorphosis.items.InfectionScannerItem;
import mod.azure.ovomorphosis.items.MagmaSprayerItem;
import mod.azure.ovomorphosis.items.MotionTrackerItem;
import mod.azure.ovomorphosis.items.ResinItem;

public final class ItemRegistry {

    private static final List<Item> ITEMS = new ArrayList<>();

    static {
        for (Block block : BlockRegistry.all()) {
            Item item = block == BlockRegistry.RESIN ? new ResinItem(BlockRegistry.RESIN) : new ItemBlock(block);
            item.setRegistryName(block.getRegistryName());
            ITEMS.add(item);
        }
    }

    public static final Item OVOMORPH_SPAWN_EGG = register("ovomorph_spawn_egg", new AlienSpawnEggItem("ovomorph"));

    public static final Item FACEHUGGER_SPAWN_EGG = register(
        "facehugger_spawn_egg",
        new AlienSpawnEggItem("facehugger")
    );

    public static final Item CHESTBURSTER_SPAWN_EGG = register(
        "chestburster_spawn_egg",
        new AlienSpawnEggItem("chestburster")
    );

    public static final Item XENOMORPH_SPAWN_EGG = register(
        "xenomorph_spawn_egg",
        new AlienSpawnEggItem("xenomorph")
    );

    public static final Item RUNNER_SPAWN_EGG = register("runner_spawn_egg", new AlienSpawnEggItem("runner"));

    public static final Item FLAMETHROWER = register("magma_sprayer", new MagmaSprayerItem());

    public static final Item SCANNER = register("infection_scanner", new InfectionScannerItem());

    public static final Item MOTION_TRACKER = register("motion_tracker", new MotionTrackerItem());

    private ItemRegistry() {}

    private static <T extends Item> T register(String name, T item) {
        item.setRegistryName(CommonMod.modResource(name));
        item.setUnlocalizedName(CommonMod.MOD_ID + "." + name);
        item.setCreativeTab(OvomorphosisTab.INSTANCE);
        ITEMS.add(item);
        return item;
    }

    public static List<Item> all() {
        return Collections.unmodifiableList(ITEMS);
    }
}
