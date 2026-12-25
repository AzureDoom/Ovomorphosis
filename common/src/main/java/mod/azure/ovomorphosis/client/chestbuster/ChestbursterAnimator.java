package mod.azure.ovomorphosis.client.chestbuster;

import mod.azure.azurelib.common.animation.AzAnimatorConfig;
import mod.azure.azurelib.common.animation.controller.AzAnimationController;
import mod.azure.azurelib.common.animation.controller.AzAnimationControllerContainer;
import mod.azure.azurelib.common.animation.impl.AzEntityAnimator;
import mod.azure.azurelib.common.animation.pose.AzPoseModifierRegistry;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.client.pose.SurfaceConformModifier;
import mod.azure.ovomorphosis.client.pose.SurfaceConformSolver;
import mod.azure.ovomorphosis.entities.chestburster.ChestbursterEntity;
import mod.azure.ovomorphosis.util.CommonStrings;

public class ChestbursterAnimator extends AzEntityAnimator<ChestbursterEntity> {

    private static final ResourceLocation ANIMATIONS = CommonMod.modResource(
        "animations/entity/chestburster.animation.json"
    );

    public ChestbursterAnimator() {
        super(AzAnimatorConfig.defaultConfig());
    }

    @Override
    public void registerControllers(AzAnimationControllerContainer<ChestbursterEntity> animationControllerContainer) {
        animationControllerContainer.add(
            AzAnimationController.builder(this, CommonStrings.BASE_CONTROLLER)
                .setTransitionLength(5)
                .build()
        );
        animationControllerContainer.add(
            AzAnimationController.builder(this, CommonStrings.ATTACK_CONTROLLER).build()
        );
    }

    @Override
    protected void registerPoseModifiers(AzPoseModifierRegistry<ChestbursterEntity> modifiers) {
        modifiers.add(
            "tail_conform",
            new SurfaceConformModifier<>(
                SurfaceConformSolver.Mode.DRAPE,
                4.0F,
                1.0F,
                "gTail",
                "gTail2",
                "gTail3",
                "gTail4",
                "gTail5",
                "gTail6",
                "gTail7",
                "gTail8",
                "gTail9",
                "gTail10"
            )
        ).priority(50);
        modifiers.add(
            "front_conform",
            new SurfaceConformModifier<>(
                SurfaceConformSolver.Mode.PUSH_UP,
                -3.4F,
                1.0F,
                "gStomach",
                "gChest",
                "gNeck",
                "gHead"
            )
        ).priority(50);
    }

    @Override
    public @NotNull ResourceLocation getAnimationLocation(ChestbursterEntity chestburster) {
        return ANIMATIONS;
    }
}
