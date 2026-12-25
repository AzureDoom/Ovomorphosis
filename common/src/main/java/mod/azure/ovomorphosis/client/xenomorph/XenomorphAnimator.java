package mod.azure.ovomorphosis.client.xenomorph;

import mod.azure.azurelib.common.animation.AzAnimatorConfig;
import mod.azure.azurelib.common.animation.controller.AzAnimationController;
import mod.azure.azurelib.common.animation.controller.AzAnimationControllerContainer;
import mod.azure.azurelib.common.animation.controller.keyframe.AzKeyframeCallbacks;
import mod.azure.azurelib.common.animation.impl.AzEntityAnimator;
import mod.azure.azurelib.common.animation.pose.AzPoseModifierRegistry;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import org.jetbrains.annotations.NotNull;

import java.util.Locale;
import java.util.Map;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.client.StrideMatcher;
import mod.azure.ovomorphosis.client.pose.SurfaceConformModifier;
import mod.azure.ovomorphosis.client.pose.SurfaceConformSolver;
import mod.azure.ovomorphosis.client.pose.SurfaceLimbModifier;
import mod.azure.ovomorphosis.entities.xenomorph.XenomorphEntity;
import mod.azure.ovomorphosis.registry.SoundRegistry;
import mod.azure.ovomorphosis.util.CommonStrings;

public class XenomorphAnimator extends AzEntityAnimator<XenomorphEntity> {

    private static final ResourceLocation ANIMATIONS = CommonMod.modResource(
        "animations/entity/xenomorph.animation.json"
    );

    private static final Map<String, StrideMatcher.Stride> STRIDES = Map.of(
        CommonStrings.WALK_ANIMATION_NAME,
        new StrideMatcher.Stride(0.08D, 2.5D),
        CommonStrings.RUN_ANIMATION_NAME,
        new StrideMatcher.Stride(0.35D, 2.0D),
        "crawling",
        new StrideMatcher.Stride(0.045D, 5.5D)
    );

    public XenomorphAnimator() {
        super(AzAnimatorConfig.defaultConfig());
    }

    @Override
    public void registerControllers(AzAnimationControllerContainer<XenomorphEntity> animationControllerContainer) {
        animationControllerContainer.add(
            AzAnimationController.builder(this, CommonStrings.BASE_CONTROLLER)
                .setTransitionLength(5)
                .setKeyframeCallbacks(
                    AzKeyframeCallbacks.<XenomorphEntity>builder()
                        .setSoundKeyframeHandler(
                            event -> {
                                if (event.getKeyframeData().getSound().equals("footStep")) {
                                    event.getAnimatable()
                                        .level()
                                        .playLocalSound(
                                            event.getAnimatable().getX(),
                                            event.getAnimatable().getY(),
                                            event.getAnimatable().getZ(),
                                            SoundRegistry.XENOMORPH_FOOTSTEP.get(),
                                            SoundSource.HOSTILE,
                                            0.5F,
                                            1.0F,
                                            true
                                        );
                                }
                            }
                        )
                        .build()
                )
                .build()
        );
        animationControllerContainer.add(
            AzAnimationController.builder(this, CommonStrings.ATTACK_CONTROLLER).build()
        );
        addUpdateHook(
            new StrideMatcher<>(animationControllerContainer.getOrNull(CommonStrings.BASE_CONTROLLER), STRIDES)
        );
    }

    @Override
    protected void registerPoseModifiers(AzPoseModifierRegistry<XenomorphEntity> modifiers) {
        modifiers.add(
            "tail_surface",
            new SurfaceConformModifier<XenomorphEntity>(
                SurfaceConformSolver.Mode.WRAP,
                6.0F,
                1.0F,
                "gTail1",
                "gTail2",
                "gTail3",
                "gTail4",
                "gTail5",
                "gTail6",
                "gTail7",
                "gTail8"
            ).onlyWhenClinging()
        ).priority(50);

        modifiers.add(
            "body_surface",
            new SurfaceConformModifier<XenomorphEntity>(
                SurfaceConformSolver.Mode.WRAP,
                -8.0F,
                2.5F,
                "gStomach",
                "gChest",
                "gNeck",
                "gHead"
            ).onlyWhenClinging()
        ).priority(50);

        for (var side : new String[] { "Left", "Right" }) {
            modifiers.add(
                side.toLowerCase(Locale.ROOT) + "_arm_surface",
                new SurfaceLimbModifier<XenomorphEntity>(
                    "g" + side + "Bicep",
                    "g" + side + "Forearm",
                    "g" + side + "Hand"
                )
            ).priority(60);
            modifiers.add(
                side.toLowerCase(Locale.ROOT) + "_leg_surface",
                new SurfaceLimbModifier<XenomorphEntity>("g" + side + "Leg", "g" + side + "Shin", "g" + side + "Foot")
            ).priority(60);
        }
    }

    @Override
    public @NotNull ResourceLocation getAnimationLocation(XenomorphEntity xenomorph) {
        return ANIMATIONS;
    }
}
