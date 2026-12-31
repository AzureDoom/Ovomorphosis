package mod.azure.ovomorphosis.entities;

import mod.azure.azurelib.hitbox.AzHitboxSet;

import java.util.Locale;

public final class AlienHitboxes {

    public static final String WEAK_POINT = "weak_point";

    public static final String LIMB = "limb";

    public static final String TAIL = "tail";

    private static final String[] SIDES = { "Left", "Right" };

    private AlienHitboxes() {}

    private static final class HandBox {

        private final float width;

        private final float height;

        private final float depth;

        private final float offsetX;

        private final float offsetY;

        private final float offsetZ;

        private HandBox(float width, float height, float depth, float offsetX, float offsetY, float offsetZ) {
            this.width = width;
            this.height = height;
            this.depth = depth;
            this.offsetX = offsetX;
            this.offsetY = offsetY;
            this.offsetZ = offsetZ;
        }

        public float width() {
            return width;
        }

        public float height() {
            return height;
        }

        public float depth() {
            return depth;
        }

        public float offsetX() {
            return offsetX;
        }

        public float offsetY() {
            return offsetY;
        }

        public float offsetZ() {
            return offsetZ;
        }
    }

    private static final HandBox DRONE_HAND = new HandBox(4.25f, 8.25f, 3.5f, -1.2f, -4.05f, 0.25f);

    private static final HandBox RUNNER_HAND = new HandBox(3.25f, 7f, 1.5f, 0f, -3.45f, -0.25f);

    public static AzHitboxSet drone() {
        return xenomorph(true, DRONE_HAND);
    }

    public static AzHitboxSet runner() {
        return xenomorph(false, RUNNER_HAND);
    }

    private static AzHitboxSet xenomorph(boolean dorsalTubes, HandBox hand) {
        AzHitboxSet.Builder builder = AzHitboxSet.builder()
            .maxReach(6)
            .add("head", "gHead", h -> h.damageMultiplier(1.5f).tag(WEAK_POINT))
            .add("jaw", "gBottomJawBase", h -> h.damageMultiplier(1.5f).tag(WEAK_POINT))
            .add("neck", "gNeck", h -> h.damageMultiplier(1.25f))
            .add("chest", "gChest", h -> h)
            .add("abdomen", "gStomach", h -> h)
            .add("pelvis", "gWaist", h -> h)
            .add("inner_jaw", "gInnerJawMouth", h -> h.anchor().size(2));

        for (String side : SIDES) {
            String prefix = side.toLowerCase(Locale.ROOT);

            builder
                .add(prefix + "_upper_arm", "g" + side + "Bicep", h -> h.damageMultiplier(0.75f).tag(LIMB))
                .add(prefix + "_forearm", "g" + side + "Forearm", h -> h.damageMultiplier(0.75f).tag(LIMB))
                .add(
                    prefix + "_hand",
                    "g" + side + "Hand",
                    h -> h.size(hand.width(), hand.height(), hand.depth())
                        .anchorAtPivot()
                        .offset(side.equals("Left") ? hand.offsetX() : -hand.offsetX(), hand.offsetY(), hand.offsetZ())
                        .damageMultiplier(0.5f)
                        .tag(LIMB)
                )
                .add(prefix + "_thigh", "g" + side + "Leg", h -> h.damageMultiplier(0.75f).tag(LIMB))
                .add(prefix + "_shin", "g" + side + "Shin", h -> h.damageMultiplier(0.75f).tag(LIMB))
                .add(prefix + "_ankle", "g" + side + "Ankle", h -> h.damageMultiplier(0.75f).tag(LIMB))
                .add(prefix + "_foot", "g" + side + "Foot", h -> h.damageMultiplier(0.5f).tag(LIMB));

            if (dorsalTubes) {
                builder
                    .add(prefix + "_upper_dorsal", "g" + side + "UpperDorsalTube", h -> h.damageMultiplier(0.75f))
                    .add(prefix + "_lower_dorsal", "g" + side + "LowerDorsalTube", h -> h.damageMultiplier(0.75f));
            }
        }

        for (int i = 1; i <= 8; i++) {
            builder.add("tail_" + i, "gTail" + i, h -> h.damageMultiplier(0.5f).tag(TAIL));
        }

        return builder.build();
    }

    public static AzHitboxSet facehugger() {
        AzHitboxSet.Builder builder = AzHitboxSet.builder()
            .keepEntityBox(true)
            .add("body", "gBody", h -> h.inflate(1))
            .add("abdomen", "gMiddleBody", h -> h.inflate(0.5f));

        for (String side : SIDES) {
            for (String finger : new String[] { "Front", "MiddleFront", "MiddleBack", "Back" }) {
                String bone = "g" + side + finger + "Finger";
                String name = side.toLowerCase(Locale.ROOT) + "_" + finger.toLowerCase(Locale.ROOT) + "_leg";

                builder
                    .add(name + "_upper", bone, h -> h.inflate(0.5f).damageMultiplier(0.75f).tag(LIMB))
                    .add(name + "_lower", bone + "Middle", h -> h.inflate(0.5f).damageMultiplier(0.75f).tag(LIMB));
            }
        }

        for (int i = 1; i <= 8; i++) {
            builder.add(
                "tail_" + i,
                i == 1 ? "gTail" : "gTail" + i,
                h -> h.inflate(0.5f).damageMultiplier(0.5f).tag(TAIL)
            );
        }

        return builder.build();
    }

    public static AzHitboxSet chestburster() {
        AzHitboxSet.Builder builder = AzHitboxSet.builder()
            .keepEntityBox(true)
            .add("head", "gHead", h -> h.inflate(0.5f).damageMultiplier(1.5f).tag(WEAK_POINT))
            .add("jaw", "gBottomJaw", h -> h.inflate(0.5f).damageMultiplier(1.5f).tag(WEAK_POINT))
            .add("neck", "gNeck", h -> h.inflate(0.5f).damageMultiplier(1.25f))
            .add("chest", "gChest", h -> h.inflate(0.5f))
            .add("abdomen", "gStomach", h -> h.inflate(0.5f))
            .add("pelvis", "gWaist", h -> h.inflate(0.5f));

        for (int i = 1; i <= 10; i++) {
            builder.add(
                "tail_" + i,
                i == 1 ? "gTail" : "gTail" + i,
                h -> h.inflate(0.5f).damageMultiplier(0.5f).tag(TAIL)
            );
        }

        return builder.build();
    }
}
