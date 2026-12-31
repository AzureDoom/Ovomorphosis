package mod.azure.ovomorphosis.tags;

import net.minecraft.entity.Entity;
import net.minecraft.util.ResourceLocation;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import mod.azure.ovomorphosis.util.EntityIds;

public final class EntityTag extends RegistryTag {

    private final Map<Class<?>, Boolean> cache = new ConcurrentHashMap<>();

    public EntityTag(String name) {
        super(TagKind.ENTITY_TYPES, name);
    }

    @Override
    protected void invalidate() {
        cache.clear();
    }

    public boolean contains(Entity entity) {
        Boolean cached = cache.get(entity.getClass());
        if (cached == null) {
            cached = contains(EntityIds.of(entity));
            cache.put(entity.getClass(), cached);
        }
        return cached;
    }

    public boolean contains(ResourceLocation id) {
        return matches(id);
    }
}
