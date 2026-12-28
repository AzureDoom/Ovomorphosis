package mod.azure.ovomorphosis.mixins.client;

import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import mod.azure.ovomorphosis.entities.facehugger.FacehuggerEntity;
import mod.azure.ovomorphosis.items.InfectionScannerItem;

@Mixin(Minecraft.class)
public abstract class ScannerInteractionMixin {

    @Redirect(
        method = "startUseItem",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/phys/HitResult;getType()Lnet/minecraft/world/phys/HitResult$Type;",
            ordinal = 0
        )
    )
    private HitResult.Type ovomorphosis$prioritizeScanner(HitResult hitResult) {
        var player = Minecraft.getInstance().player;

        if (
            player == null
                || player.isSpectator()
                || player.getPassengers().stream().anyMatch(FacehuggerEntity.class::isInstance)
        ) {
            return hitResult.getType();
        }

        if (
            player.getMainHandItem().getItem() instanceof InfectionScannerItem
                || (player.getMainHandItem().isEmpty()
                    && player.getOffhandItem().getItem() instanceof InfectionScannerItem)
        ) {
            return HitResult.Type.MISS;
        }

        return hitResult.getType();
    }
}
