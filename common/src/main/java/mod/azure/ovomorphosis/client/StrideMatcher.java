package mod.azure.ovomorphosis.client;

import mod.azure.azurelib.common.animation.AzAnimatorUpdateHook;
import mod.azure.azurelib.common.animation.controller.AzAnimationController;
import net.minecraft.util.Mth;

import java.util.Map;
import java.util.Objects;

import mod.azure.ovomorphosis.entities.AbstractAlienEntity;

public final class StrideMatcher<T extends AbstractAlienEntity> implements AzAnimatorUpdateHook<T> {

    private static final double MIN_PLAYBACK = 0.4D;

    private static final double SPEED_TOLERANCE = 0.03D;

    private final AzAnimationController<T> controller;

    private final Map<String, Stride> strides;

    private double lastTime = Double.NaN;

    public StrideMatcher(AzAnimationController<T> controller, Map<String, Stride> strides) {
        this.controller = Objects.requireNonNull(controller);
        this.strides = strides;
    }

    @Override
    public void beforeControllers(T entity, float partialTicks) {
        var time = controller.animator().context().timer().getAnimTime();
        var elapsed = Double.isNaN(lastTime) ? 0.0D : Math.max(0.0D, time - lastTime);
        lastTime = time;

        var properties = controller.animationProperties();
        var playback = findPlayback(entity);

        if (Math.abs(playback - properties.animationSpeed()) < SPEED_TOLERANCE) {
            return;
        }

        var timer = controller.controllerTimer();
        var progress = timer.getAdjustedTick();
        controller.setAnimationProperties(properties.withAnimationSpeed(playback));
        timer.seek(progress + elapsed * playback);
    }

    private double findPlayback(T entity) {
        var current = controller.currentAnimation();

        if (current == null || !controller.stateMachine().isPlaying()) {
            return 1.0D;
        }

        var stride = strides.get(current.animation().name());

        return stride == null
            ? 1.0D
            : Mth.clamp(
                entity.getTravelSpeed() / (stride.speed() * entity.getScale()),
                MIN_PLAYBACK,
                stride.maxPlayback()
            );
    }

    public record Stride(
        double speed,
        double maxPlayback
    ) {}
}
