package mod.azure.ovomorphosis.items;

import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTTagString;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.TextComponentString;

import mod.azure.ovomorphosis.util.ItemCompat;

public final class SurvivorNoteBook {

    private SurvivorNoteBook() {}

    public static ItemStack create() {
        ItemStack stack = new ItemStack(Items.WRITTEN_BOOK);
        NBTTagCompound tag = ItemCompat.getOrCreateTag(stack);

        tag.setString("title", "Field Note");
        tag.setString("author", "Unknown Survivor");
        tag.setInteger("generation", 0);

        NBTTagList pages = new NBTTagList();

        pages.appendTag(
            page(
                "The resin keeps spreading.\n"
                    + "\n"
                    + "The tracker only screams when they move. If it starts ticking, something is already close.\n"
            )
        );

        pages.appendTag(
            page(
                "The scanner says the animals are carrying something.\n"
                    + "\n"
                    + "Check yourself. Check anything that was grabbed. Do not wait for the pain.\n"
            )
        );

        pages.appendTag(
            page(
                "The sprayer keeps them back, but not for long.\n"
                    + "\n"
                    + "Fire buys time. It does not make the hive forget you.\n"
            )
        );

        pages.appendTag(
            page(
                "Do not let the eggs open.\n"
                    + "Do not sleep near the hive.\n"
                    + "Do not bring anything alive back with you.\n"
            )
        );

        tag.setTag("pages", pages);
        return stack;
    }

    private static NBTTagString page(String text) {
        return new NBTTagString(ITextComponent.Serializer.componentToJson(new TextComponentString(text)));
    }
}
