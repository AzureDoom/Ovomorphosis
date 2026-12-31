package mod.azure.ovomorphosis.client.facehugger;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.util.JsonUtils;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.common.crafting.CraftingHelper;
import net.minecraftforge.fml.common.Loader;
import net.minecraftforge.fml.common.registry.ForgeRegistries;

import java.io.File;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.util.EntityIds;

final class HeadDataLoader {

    private static final String EXTENSION = ".json";

    private final File overrides;

    private final Map<ResourceLocation, EntityHeadData> adults = new HashMap<>();

    private final Map<ResourceLocation, EntityHeadData> babies = new HashMap<>();

    HeadDataLoader(File configDirectory) {
        this.overrides = new File(new File(configDirectory, CommonMod.MOD_ID), EntityHeadData.DIRECTORY);
    }

    void load() {
        CraftingHelper.findFiles(
            Loader.instance().getIndexedModList().get(CommonMod.MOD_ID),
            "assets/" + CommonMod.MOD_ID + "/" + EntityHeadData.DIRECTORY,
            null,
            (root, file) -> {
                read(file);
                return true;
            },
            true,
            true
        );

        File[] files = overrides.listFiles((directory, name) -> name.endsWith(EXTENSION));
        if (files != null) {
            Arrays.sort(files);
            for (File file : files) {
                read(file.toPath());
            }
        }

        EntityHeadData.replaceAll(adults, babies);
        CommonMod.LOGGER.info("Loaded {} adult and {} baby head data entries", adults.size(), babies.size());
    }

    private void read(Path file) {
        String name = file.getFileName().toString();
        if (!name.endsWith(EXTENSION)) {
            return;
        }
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            JsonObject json = new JsonParser().parse(reader).getAsJsonObject();
            EntityHeadData data = EntityHeadData.parse(json);
            Map<ResourceLocation, EntityHeadData> heads = JsonUtils.getBoolean(json, "baby", false) ? babies : adults;
            for (ResourceLocation target : readTargets(name.substring(0, name.length() - EXTENSION.length()), json)) {
                if (!EntityIds.PLAYER.equals(target) && !ForgeRegistries.ENTITIES.containsKey(target)) {
                    CommonMod.LOGGER.debug("Head data {}: unknown entity {}, skipping", name, target);
                    continue;
                }
                heads.put(target, data);
            }
        } catch (IOException | RuntimeException e) {
            CommonMod.LOGGER.error("Failed to load head data {}: {}", name, e.getMessage());
        }
    }

    private static List<ResourceLocation> readTargets(String name, JsonObject json) {
        if (json.has("entities")) {
            List<ResourceLocation> ids = new ArrayList<>();
            for (JsonElement element : JsonUtils.getJsonArray(json, "entities")) {
                ids.add(new ResourceLocation(element.getAsString()));
            }
            return ids;
        }
        return Collections.singletonList(
            new ResourceLocation(json.has("entity") ? JsonUtils.getString(json, "entity") : name)
        );
    }
}
