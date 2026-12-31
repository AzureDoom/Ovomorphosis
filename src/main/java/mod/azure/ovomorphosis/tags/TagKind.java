package mod.azure.ovomorphosis.tags;

public enum TagKind {

    BLOCKS("blocks"),
    ITEMS("items"),
    ENTITY_TYPES("entity_types"),
    MOB_EFFECTS("mob_effects");

    private final String directory;

    TagKind(String directory) {
        this.directory = directory;
    }

    public String directory() {
        return directory;
    }
}
