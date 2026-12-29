package mod.azure.ovomorphosis.entities.ovomorph;

import mod.azure.azurelib.common.animation.dispatch.command.AzCommand;
import mod.azure.azurelib.common.animation.play_behavior.AzPlayBehaviors;

import mod.azure.ovomorphosis.util.CommonStrings;

public class OvomorphAnimationDispatcher {

    private static final float PETAL_SETTLE_TICKS = 8.0F;

    private final AzCommand idleCommand = AzCommand.create(
        CommonStrings.BASE_CONTROLLER,
        CommonStrings.IDLE_ANIMATION_NAME,
        AzPlayBehaviors.LOOP
    );

    private final AzCommand hatchingCommand = AzCommand.create(
        CommonStrings.BASE_CONTROLLER,
        "hatching",
        AzPlayBehaviors.HOLD_ON_LAST_FRAME
    );

    private final AzCommand[] climbSideCommands = {
        hold(CommonStrings.BASE_CONTROLLER, "hatching_climb_0", 0.0F),
        hold(CommonStrings.BASE_CONTROLLER, "hatching_climb_1", 0.0F),
        hold(CommonStrings.BASE_CONTROLLER, "hatching_climb_2", 0.0F),
        hold(CommonStrings.BASE_CONTROLLER, "hatching_climb_3", 0.0F)
    };

    private final AzCommand climbCommand = hold(CommonStrings.FACEHUGGER_CONTROLLER, "facehugger_climb", 0.0F);

    private final AzCommand curlUpCommand = AzCommand.controllerBuilder()
        .cancel(CommonStrings.FACEHUGGER_CONTROLLER)
        .build();

    private final AzCommand perchCommand = AzCommand.controllerBuilder()
        .playSequence(
            CommonStrings.FACEHUGGER_CONTROLLER,
            sequence -> sequence.queue(
                "facehugger_perch",
                properties -> properties.withPlayBehavior(AzPlayBehaviors.PLAY_ONCE).withTransitionLength(0.0F)
            )
                .queue(
                    "facehugger_perch_ready",
                    properties -> properties.withPlayBehavior(AzPlayBehaviors.LOOP).withTransitionLength(0.0F)
                )
        )
        .build();

    private final AzCommand hatchedCommand = AzCommand.create(
        CommonStrings.BASE_CONTROLLER,
        "hatched",
        AzPlayBehaviors.HOLD_ON_LAST_FRAME
    );

    private final AzCommand settleCommand = hold(CommonStrings.BASE_CONTROLLER, "hatched", PETAL_SETTLE_TICKS);

    private final OvomorphEntity ovomorph;

    public OvomorphAnimationDispatcher(OvomorphEntity ovomorph) {
        this.ovomorph = ovomorph;
    }

    public void clientIdle() {
        idleCommand.sendForEntity(ovomorph);
    }

    public void clientHatching(int climbSide) {
        if (climbSide >= 0 && climbSide < climbSideCommands.length) {
            climbSideCommands[climbSide].sendForEntity(ovomorph);
            climbCommand.sendForEntity(ovomorph);
            return;
        }

        hatchingCommand.sendForEntity(ovomorph);
        perchCommand.sendForEntity(ovomorph);
    }

    public void clientCurlUp() {
        curlUpCommand.sendForEntity(ovomorph);
    }

    public void clientHatched(boolean climbed) {
        (climbed ? settleCommand : hatchedCommand).sendForEntity(ovomorph);
    }

    private static AzCommand hold(String controller, String animation, float transition) {
        return AzCommand.controllerBuilder()
            .playSequence(
                controller,
                sequence -> sequence.queue(
                    animation,
                    properties -> properties.withPlayBehavior(AzPlayBehaviors.HOLD_ON_LAST_FRAME)
                        .withTransitionLength(transition)
                )
            )
            .build();
    }
}
