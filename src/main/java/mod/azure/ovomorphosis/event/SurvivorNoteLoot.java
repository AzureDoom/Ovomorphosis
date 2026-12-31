package mod.azure.ovomorphosis.event;

import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonObject;
import com.google.gson.JsonSerializationContext;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.storage.loot.LootContext;
import net.minecraft.world.storage.loot.LootEntryItem;
import net.minecraft.world.storage.loot.LootPool;
import net.minecraft.world.storage.loot.RandomValueRange;
import net.minecraft.world.storage.loot.conditions.LootCondition;
import net.minecraft.world.storage.loot.conditions.RandomChance;
import net.minecraft.world.storage.loot.functions.LootFunction;
import net.minecraft.world.storage.loot.functions.LootFunctionManager;
import net.minecraftforge.event.LootTableLoadEvent;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.items.SurvivorNoteBook;

public final class SurvivorNoteLoot {

    private static final String NAME = CommonMod.MOD_ID + ":survivor_note";

    private static final Set<String> TARGETS = new HashSet<>(
        Arrays.asList(
            "minecraft:chests/abandoned_mineshaft",
            "minecraft:chests/simple_dungeon",
            "minecraft:chests/desert_pyramid",
            "minecraft:chests/jungle_temple",
            "minecraft:chests/jungle_temple_dispenser",
            "minecraft:chests/woodland_mansion",
            "minecraft:chests/stronghold_corridor",
            "minecraft:chests/stronghold_crossing",
            "minecraft:chests/stronghold_library",
            "minecraft:chests/spawn_bonus_chest"
        )
    );

    private SurvivorNoteLoot() {}

    public static void register() {
        LootFunctionManager.registerFunction(new WriteNote.Serializer());
    }

    static void inject(LootTableLoadEvent event) {
        if (!TARGETS.contains(event.getName().toString())) {
            return;
        }
        LootEntryItem entry = new LootEntryItem(
            Items.WRITTEN_BOOK,
            1,
            0,
            new LootFunction[] { new WriteNote(new LootCondition[0]) },
            new LootCondition[0],
            NAME
        );
        event.getTable()
            .addPool(
                new LootPool(
                    new LootEntryItem[] { entry },
                    new LootCondition[] { new RandomChance(0.5F) },
                    new RandomValueRange(1.0F),
                    new RandomValueRange(0.0F),
                    NAME
                )
            );
    }

    private static final class WriteNote extends LootFunction {

        private WriteNote(LootCondition[] conditions) {
            super(conditions);
        }

        @Override
        public ItemStack apply(ItemStack stack, Random random, LootContext context) {
            stack.setTagCompound(SurvivorNoteBook.create().getTagCompound());
            return stack;
        }

        private static final class Serializer extends LootFunction.Serializer<WriteNote> {

            private Serializer() {
                super(new ResourceLocation(CommonMod.MOD_ID, "write_survivor_note"), WriteNote.class);
            }

            @Override
            public void serialize(JsonObject json, WriteNote function, JsonSerializationContext context) {}

            @Override
            public WriteNote deserialize(
                JsonObject json,
                JsonDeserializationContext context,
                LootCondition[] conditions
            ) {
                return new WriteNote(conditions);
            }
        }
    }
}
