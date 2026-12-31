package mod.azure.ovomorphosis.tags;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import mod.azure.ovomorphosis.CommonMod;

public final class TagLoader {

    private static final List<RegistryTag> TAGS = new ArrayList<>();

    private static final String ROOT = "/assets/" + CommonMod.MOD_ID + "/tags/";

    private TagLoader() {}

    static void track(RegistryTag tag) {
        TAGS.add(tag);
    }

    public static void loadAll(File configDirectory) {
        File overrides = new File(new File(configDirectory, CommonMod.MOD_ID), "tags");
        for (RegistryTag tag : TAGS) {
            Set<String> values = new LinkedHashSet<>();
            collect(tag.kind(), tag.name(), overrides, values, new HashSet<>());
            CompatTags.append(tag, values);
            tag.bind(values);
        }
        CommonMod.LOGGER.info("Loaded {} Ovomorphosis tags", TAGS.size());
    }

    private static void collect(TagKind kind, String name, File overrides, Set<String> values, Set<String> visited) {
        if (!visited.add(name)) {
            return;
        }
        JsonObject override = readOverride(new File(new File(overrides, kind.directory()), name + ".json"));
        boolean replace = override != null && override.has("replace") && override.get("replace").getAsBoolean();
        if (!replace) {
            addValues(readBundled(ROOT + kind.directory() + "/" + name + ".json"), kind, overrides, values, visited);
        }
        addValues(override, kind, overrides, values, visited);
    }

    private static void addValues(
        JsonObject json,
        TagKind kind,
        File overrides,
        Set<String> values,
        Set<String> visited
    ) {
        if (json == null || !json.has("values")) {
            return;
        }
        JsonArray array = json.getAsJsonArray("values");
        for (JsonElement element : array) {
            String value = element.getAsString();
            if (value.startsWith("#")) {
                String reference = value.substring(1);
                int separator = reference.indexOf(':');
                collect(
                    kind,
                    separator < 0 ? reference : reference.substring(separator + 1),
                    overrides,
                    values,
                    visited
                );
            } else {
                values.add(value.indexOf(':') < 0 ? "minecraft:" + value : value);
            }
        }
    }

    private static JsonObject readBundled(String path) {
        try (InputStream stream = TagLoader.class.getResourceAsStream(path)) {
            return stream == null ? null : parse(new InputStreamReader(stream, StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException e) {
            CommonMod.LOGGER.error("Failed to read tag {}: {}", path, e.getMessage());
            return null;
        }
    }

    private static JsonObject readOverride(File file) {
        if (!file.isFile()) {
            return null;
        }
        try (Reader reader = Files.newBufferedReader(file.toPath(), StandardCharsets.UTF_8)) {
            return parse(reader);
        } catch (IOException | RuntimeException e) {
            CommonMod.LOGGER.error("Failed to read tag override {}: {}", file, e.getMessage());
            return null;
        }
    }

    private static JsonObject parse(Reader reader) {
        return new JsonParser().parse(reader).getAsJsonObject();
    }
}
