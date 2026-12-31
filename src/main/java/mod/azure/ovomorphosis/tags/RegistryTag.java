package mod.azure.ovomorphosis.tags;

import net.minecraft.util.ResourceLocation;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

public abstract class RegistryTag {

    private final TagKind kind;

    private final String name;

    private volatile Set<String> entries = Collections.emptySet();

    private volatile Set<String> namespaces = Collections.emptySet();

    protected RegistryTag(TagKind kind, String name) {
        this.kind = kind;
        this.name = name;
        TagLoader.track(this);
    }

    public TagKind kind() {
        return kind;
    }

    public String name() {
        return name;
    }

    void bind(Set<String> values) {
        Set<String> exact = new HashSet<>();
        Set<String> wildcards = new HashSet<>();
        for (String value : values) {
            if (value.endsWith(":*")) {
                wildcards.add(value.substring(0, value.length() - 2));
            } else {
                exact.add(value);
            }
        }
        this.entries = exact;
        this.namespaces = wildcards;
        this.invalidate();
    }

    protected void invalidate() {}

    protected boolean matches(ResourceLocation id) {
        return id != null && (entries.contains(id.toString()) || namespaces.contains(id.getResourceDomain()));
    }

    protected boolean matches(ResourceLocation id, int meta) {
        return id != null && (matches(id) || entries.contains(id + "@" + meta));
    }
}
