package mod.azure.ovomorphosis.tags;

import java.util.Set;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.config.OvomorphosisConfig;
import mod.azure.ovomorphosis.util.ModTags;

final class CompatTags {

    private CompatTags() {}

    static void append(RegistryTag tag, Set<String> values) {
        OvomorphosisConfig.CompatConfigs config = CommonMod.getConfig().compatConfigs;
        if (tag == ModTags.FACEHUGGER_BLACKLIST || tag == ModTags.XENO_GRAB_BLACKLIST) {
            addNamespaces(values, config.blacklistedMods);
        } else if (tag == ModTags.TARGET_BLACKLIST && config.ignoreBlacklistedMods) {
            addNamespaces(values, config.blacklistedMods);
        }
    }

    private static void addNamespaces(Set<String> values, String[] mods) {
        for (String mod : mods) {
            String id = mod.trim();
            if (!id.isEmpty()) {
                values.add(id + ":*");
            }
        }
    }
}
