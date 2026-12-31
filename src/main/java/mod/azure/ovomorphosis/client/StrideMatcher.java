package mod.azure.ovomorphosis.client;

import mod.azure.azurelib.animation.AzAnimatorUpdateHook;
import mod.azure.azurelib.animation.controller.AzAnimationController;
import mod.azure.azurelib.animation.controller.AzAnimationControllerTimer;
import mod.azure.azurelib.animation.primitive.AzQueuedAnimation;
import mod.azure.azurelib.animation.property.AzAnimationProperties;
import mod.azure.azurelib.util.math.Mth;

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
        double time = controller.animator().context().timer().getAnimTime();
        double elapsed = Double.isNaN(lastTime) ? 0.0D : Math.max(0.0D, time - lastTime);
        lastTime = time;

        AzAnimationProperties properties = controller.animationProperties();
        double playback = findPlayback(entity);

        if (Math.abs(playback - properties.animationSpeed()) < SPEED_TOLERANCE) {
            return;
        }

        AzAnimationControllerTimer<T> timer = controller.controllerTimer();
        double progress = timer.getAdjustedTick();
        controller.setAnimationProperties(properties.withAnimationSpeed(playback));
        timer.seek(progress + elapsed * playback);
    }

    private double findPlayback(T entity) {
        AzQueuedAnimation current = controller.currentAnimation();

        if (current == null || !controller.stateMachine().isPlaying()) {
            return 1.0D;
        }

        Stride stride = strides.get(current.animation().name());

        return stride == null
            ? 1.0D
            : Mth.clamp(
                entity.getTravelSpeed() / (stride.speed() * entity.getBodyScale()),
                MIN_PLAYBACK,
                stride.maxPlayback()
            );
    }

    public static final class Stride {

        private final double speed;

        private final double maxPlayback;

        public Stride(double speed, double maxPlayback) {
            this.speed = speed;
            this.maxPlayback = maxPlayback;
        }

        public double speed() {
            return speed;
        }

        public double maxPlayback() {
            return maxPlayback;
        }
    }
}
