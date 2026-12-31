package mod.azure.ovomorphosis.util;

import net.minecraft.entity.Entity;
import net.minecraft.world.World;
import net.minecraftforge.event.ForgeEventFactory;

import javax.annotation.Nullable;

public final class GriefingRules {

    private GriefingRules() {}

    public static boolean canEntityGrief(World world, @Nullable Entity entity) {
        return entity == null
            ? world.getGameRules().getBoolean("mobGriefing")
            : ForgeEventFactory.getMobGriefingEvent(world, entity);
    }
}
