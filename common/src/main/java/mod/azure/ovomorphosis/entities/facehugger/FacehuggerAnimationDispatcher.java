package mod.azure.ovomorphosis.entities.facehugger;

import mod.azure.azurelib.common.animation.dispatch.command.AzCommand;
import mod.azure.azurelib.common.animation.play_behavior.AzPlayBehaviors;

import mod.azure.ovomorphosis.util.CommonStrings;

public class FacehuggerAnimationDispatcher {

    private final AzCommand idleCommand = AzCommand.create(
        CommonStrings.BASE_CONTROLLER,
        CommonStrings.IDLE_ANIMATION_NAME,
        AzPlayBehaviors.LOOP
    );

    private final AzCommand deathCommand = AzCommand.create(
        CommonStrings.BASE_CONTROLLER,
        CommonStrings.DEATH_ANIMATION_NAME,
        AzPlayBehaviors.HOLD_ON_LAST_FRAME
    );

    private final AzCommand burningCommand = AzCommand.create(
        CommonStrings.BASE_CONTROLLER,
        "burning",
        AzPlayBehaviors.LOOP
    );

    private final AzCommand burningDeathCommand = AzCommand.create(
        CommonStrings.BASE_CONTROLLER,
        "burning_death",
        AzPlayBehaviors.HOLD_ON_LAST_FRAME
    );

    private final AzCommand walkCommand = AzCommand.create(
        CommonStrings.BASE_CONTROLLER,
        CommonStrings.WALK_ANIMATION_NAME,
        AzPlayBehaviors.LOOP
    );

    private final AzCommand runCommand = AzCommand.create(
        CommonStrings.BASE_CONTROLLER,
        CommonStrings.RUN_ANIMATION_NAME,
        AzPlayBehaviors.LOOP
    );

    private final AzCommand swimCommand = AzCommand.create(
        CommonStrings.BASE_CONTROLLER,
        CommonStrings.SWIMMING_ANIMATION_NAME,
        AzPlayBehaviors.LOOP
    );

    private final AzCommand inAirCommand = AzCommand.create(
        CommonStrings.BASE_CONTROLLER,
        "in_air",
        AzPlayBehaviors.LOOP
    );

    private final AzCommand windUpCommand = AzCommand.controllerBuilder()
        .playSequence(
            CommonStrings.BASE_CONTROLLER,
            sequence -> sequence.queue(
                "windup",
                properties -> properties.withPlayBehavior(AzPlayBehaviors.HOLD_ON_LAST_FRAME)
                    .withTransitionLength(1.0F)
            )
        )
        .build();

    private final AzCommand emergeCommand = AzCommand.controllerBuilder()
        .playSequence(
            CommonStrings.BASE_CONTROLLER,
            sequence -> sequence.queue(
                "emerge",
                properties -> properties.withPlayBehavior(AzPlayBehaviors.HOLD_ON_LAST_FRAME)
                    .withTransitionLength(0.0F)
            )
        )
        .build();

    private final AzCommand stopWindUpCommand = AzCommand.controllerBuilder()
        .cancel(CommonStrings.BASE_CONTROLLER)
        .build();

    private final AzCommand hugBipedCommand = hugCommand("Hug_Biped", "Hug_Idle_Biped");

    private final AzCommand hugBigAnimalCommand = hugCommand("Hug_BigAnimal", "Hug_Idle_BigAnimal");

    private final FacehuggerEntity facehugger;

    public FacehuggerAnimationDispatcher(FacehuggerEntity facehugger) {
        this.facehugger = facehugger;
    }

    private static AzCommand hugCommand(String attach, String idle) {
        return AzCommand.controllerBuilder()
            .playSequence(
                CommonStrings.BASE_CONTROLLER,
                sequence -> sequence.queue(
                    attach,
                    properties -> properties.withPlayBehavior(AzPlayBehaviors.PLAY_ONCE).withTransitionLength(0.0F)
                )
                    .queue(
                        idle,
                        properties -> properties.withPlayBehavior(AzPlayBehaviors.LOOP).withTransitionLength(3.0F)
                    )
            )
            .build();
    }

    public void clientIdle() {
        idleCommand.sendForEntity(facehugger);
    }

    public void clientEmerge() {
        emergeCommand.sendForEntity(facehugger);
    }

    public void clientDeath() {
        deathCommand.sendForEntity(facehugger);
    }

    public void clientBurning() {
        burningCommand.sendForEntity(facehugger);
    }

    public void clientBurningDeath() {
        burningDeathCommand.sendForEntity(facehugger);
    }

    public void clientWalk() {
        walkCommand.sendForEntity(facehugger);
    }

    public void clientRun() {
        runCommand.sendForEntity(facehugger);
    }

    public void clientSwim() {
        swimCommand.sendForEntity(facehugger);
    }

    public void clientInAir() {
        inAirCommand.sendForEntity(facehugger);
    }

    public void clientFaceHug(boolean bigAnimal) {
        (bigAnimal ? hugBigAnimalCommand : hugBipedCommand).sendForEntity(facehugger);
    }

    public void serverWindUp() {
        windUpCommand.sendForEntity(facehugger);
    }

    public void serverStopWindUp() {
        stopWindUpCommand.sendForEntity(facehugger);
    }
}
