package mod.azure.ovomorphosis.util;

import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityList;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.ResourceLocation;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class EntityIds {

    public static final ResourceLocation PLAYER = new ResourceLocation("minecraft", "player");

    private static final ResourceLocation UNKNOWN = new ResourceLocation("minecraft", "unknown");

    private static final Map<Class<?>, ResourceLocation> CACHE = new ConcurrentHashMap<>();

    private EntityIds() {}

    public static ResourceLocation of(Entity entity) {
        if (entity instanceof EntityPlayer) {
            return PLAYER;
        }
        return CACHE.computeIfAbsent(entity.getClass(), type -> {
            ResourceLocation id = EntityList.getKey(entity);
            return id == null ? UNKNOWN : id;
        });
    }

    public static ResourceLocation of(Class<? extends Entity> type) {
        if (EntityPlayer.class.isAssignableFrom(type)) {
            return PLAYER;
        }
        return CACHE.computeIfAbsent(type, key -> {
            ResourceLocation id = EntityList.getKey(type);
            return id == null ? UNKNOWN : id;
        });
    }
}
