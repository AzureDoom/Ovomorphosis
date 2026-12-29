package mod.azure.ovomorphosis.client.facehugger;

import mod.azure.azurelib.common.animation.AzAnimatorConfig;
import mod.azure.azurelib.common.animation.controller.AzAnimationController;
import mod.azure.azurelib.common.animation.controller.AzAnimationControllerContainer;
import mod.azure.azurelib.common.animation.impl.AzEntityAnimator;
import mod.azure.azurelib.common.animation.pose.AzPoseModifierRegistry;
import mod.azure.azurelib.common.animation.pose.ik.AzIkEffector;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;

import java.util.Map;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.client.StrideMatcher;
import mod.azure.ovomorphosis.client.pose.SurfaceConformModifier;
import mod.azure.ovomorphosis.client.pose.SurfaceConformSolver;
import mod.azure.ovomorphosis.client.pose.SurfaceLimbModifier;
import mod.azure.ovomorphosis.entities.facehugger.FacehuggerEntity;
import mod.azure.ovomorphosis.util.CommonStrings;

public class FacehuggerAnimator extends AzEntityAnimator<FacehuggerEntity> {

    private static final ResourceLocation ANIMATIONS = CommonMod.modResource(
        "animations/entity/facehugger.animation.json"
    );

    private static final String[] FINGERS = { "FrontFinger", "MiddleFrontFinger", "MiddleBackFinger", "BackFinger" };

    private static final float FINGER_TIP = 2.9F;

    private static final float TAIL_TIP = 3.75F;

    private static final float FINGER_SCALE = 0.4F;

    private static final Map<String, StrideMatcher.Stride> STRIDES = Map.of(
        CommonStrings.WALK_ANIMATION_NAME,
        new StrideMatcher.Stride(0.04D, 2.5D),
        CommonStrings.RUN_ANIMATION_NAME,
        new StrideMatcher.Stride(0.08D, 3.0D)
    );

    public FacehuggerAnimator() {
        super(AzAnimatorConfig.defaultConfig());
    }

    @Override
    public void registerControllers(AzAnimationControllerContainer<FacehuggerEntity> animationControllerContainer) {
        animationControllerContainer.add(
            AzAnimationController.builder(this, CommonStrings.BASE_CONTROLLER)
                .setTransitionLength(5)
                // .setKeyframeCallbacks(
                // AzKeyframeCallbacks.<FacehuggerEntity>builder()
                // .setSoundKeyframeHandler(
                // event -> {
                // if (event.getKeyframeData().getSound().equals("huggingSoundkey")) {
                // event.getAnimatable()
                // .level()
                // .playLocalSound(
                // event.getAnimatable().getX(),
                // event.getAnimatable().getY(),
                // event.getAnimatable().getZ(),
                // SoundRegistry.HUGGER_IMPLANT.get(),
                // SoundSource.HOSTILE,
                // 0.25F,
                // 1.0F,
                // true
                // );
                // }
                // }
                // )
                // .build()
                // )
                .build()
        );
        addUpdateHook(
            new StrideMatcher<>(animationControllerContainer.getOrNull(CommonStrings.BASE_CONTROLLER), STRIDES)
        );
    }

    @Override
    protected void registerPoseModifiers(AzPoseModifierRegistry<FacehuggerEntity> modifiers) {
        modifiers.add(
            "tail_conform",
            new SurfaceConformModifier<FacehuggerEntity>(
                SurfaceConformSolver.Mode.DRAPE,
                2.0F,
                0.5F,
                "gTail",
                "gTail2",
                "gTail3",
                "gTail4",
                "gTail5",
                "gTail6",
                "gTail7",
                "gTail8"
            ).suspendedWhen(facehugger -> facehugger.isWindingUp() || facehugger.isEmerging())
        ).priority(50);

        modifiers.add(
            "tail_wrap",
            HeadWrapModifier.tail(
                TAIL_TIP,
                "gTail",
                "gTail2",
                "gTail3",
                "gTail4",
                "gTail5",
                "gTail6",
                "gTail7",
                "gTail8"
            )
        ).priority(70);

        for (var finger : FINGERS) {
            addFinger(modifiers, "gLeft" + finger, FINGER_TIP);
            addFinger(modifiers, "gRight" + finger, -FINGER_TIP);
        }
    }

    private static void addFinger(AzPoseModifierRegistry<FacehuggerEntity> modifiers, String finger, float tip) {
        modifiers.add(
            finger + "_surface",
            new SurfaceLimbModifier<FacehuggerEntity>(
                finger,
                finger + "Middle",
                finger + "End",
                new AzIkEffector(tip, 0.0F, 0.0F),
                FINGER_SCALE,
                false
            )
        ).priority(60);
        modifiers.add(finger + "_wrap", HeadWrapModifier.leg(finger, tip)).priority(70);
    }

    @Override
    public @NotNull ResourceLocation getAnimationLocation(FacehuggerEntity animatable) {
        return ANIMATIONS;
    }
}
