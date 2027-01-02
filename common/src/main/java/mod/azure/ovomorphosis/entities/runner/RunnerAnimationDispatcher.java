package mod.azure.ovomorphosis.entities.runner;

import mod.azure.azurelib.common.animation.dispatch.command.AzCommand;
import mod.azure.azurelib.common.animation.play_behavior.AzPlayBehaviors;

import mod.azure.ovomorphosis.util.CommonStrings;

public class RunnerAnimationDispatcher {

    private final AzCommand idleCommand = AzCommand.create(
        CommonStrings.BASE_CONTROLLER,
        CommonStrings.IDLE_ANIMATION_NAME,
        AzPlayBehaviors.LOOP
    );

    private final AzCommand stopAttackCommand = AzCommand.controllerBuilder()
        .cancel(CommonStrings.ATTACK_CONTROLLER)
        .build();

    private final AzCommand fadeInAttackCommand = AzCommand.controllerBuilder()
        .setWeight(CommonStrings.ATTACK_CONTROLLER, 0.0F)
        .fadeWeight(CommonStrings.ATTACK_CONTROLLER, 1.0F, 3.0F)
        .build();

    private final AzCommand fadeOutAttackCommand = AzCommand.controllerBuilder()
        .fadeWeight(CommonStrings.ATTACK_CONTROLLER, 0.0F, 5.0F)
        .build();

    private final AzCommand deathCommand = AzCommand.compose(
        stopAttackCommand,
        AzCommand.create(
            CommonStrings.BASE_CONTROLLER,
            CommonStrings.DEATH_ANIMATION_NAME,
            AzPlayBehaviors.HOLD_ON_LAST_FRAME
        )
    );

    private final AzCommand sleepCommand = AzCommand.controllerBuilder()
        .playSequence(
            CommonStrings.BASE_CONTROLLER,
            sequence -> sequence.queue(
                "sleep",
                properties -> properties.withPlayBehavior(AzPlayBehaviors.LOOP).withTransitionLength(20.0F)
            )
        )
        .build();

    private final AzCommand crawlingCommand = AzCommand.create(
        CommonStrings.BASE_CONTROLLER,
        "crawling",
        AzPlayBehaviors.LOOP
    );

    private final AzCommand crawlHoldCommand = AzCommand.controllerBuilder()
        .playSequence(
            CommonStrings.BASE_CONTROLLER,
            sequence -> sequence.queue(
                "crawling",
                properties -> properties.withPlayBehavior(AzPlayBehaviors.FREEZE_ON_FRAME).withFreezeTickOffset(1.0D)
            )
        )
        .build();

    private final AzCommand hideCommand = AzCommand.controllerBuilder()
        .playSequence(
            CommonStrings.BASE_CONTROLLER,
            sequence -> sequence.queue(
                "sleep",
                properties -> properties.withPlayBehavior(AzPlayBehaviors.LOOP).withTransitionLength(20.0F)
            )
        )
        .build();

    private final AzCommand burningCommand = AzCommand.compose(
        stopAttackCommand,
        AzCommand.controllerBuilder()
            .playSequence(
                CommonStrings.BASE_CONTROLLER,
                sequence -> sequence.queue(
                    "burning",
                    properties -> properties.withPlayBehavior(AzPlayBehaviors.LOOP).withTransitionLength(8.0F)
                )
            )
            .build()
    );

    private final AzCommand burningDeathCommand = AzCommand.compose(
        stopAttackCommand,
        AzCommand.controllerBuilder()
            .playSequence(
                CommonStrings.BASE_CONTROLLER,
                sequence -> sequence.queue(
                    "burning_death",
                    properties -> properties.withPlayBehavior(AzPlayBehaviors.HOLD_ON_LAST_FRAME)
                        .withTransitionLength(3.0F)
                )
            )
            .build()
    );

    private final AzCommand alertCommand = AzCommand.compose(
        fadeInAttackCommand,
        AzCommand.create(
            CommonStrings.ATTACK_CONTROLLER,
            "stance2",
            AzPlayBehaviors.LOOP
        )
    );

    private final AzCommand swimCommand = AzCommand.create(
        CommonStrings.BASE_CONTROLLER,
        CommonStrings.SWIMMING_ANIMATION_NAME,
        AzPlayBehaviors.LOOP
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

    private final AzCommand attackCommand = AzCommand.compose(
        fadeInAttackCommand,
        AzCommand.create(
            CommonStrings.ATTACK_CONTROLLER,
            CommonStrings.ATTACK_ANIMATION_NAME,
            AzPlayBehaviors.PLAY_ONCE
        )
    );

    private final AzCommand tailCommand = AzCommand.compose(
        fadeInAttackCommand,
        AzCommand.create(
            CommonStrings.ATTACK_CONTROLLER,
            "tail_attack",
            AzPlayBehaviors.PLAY_ONCE
        )
    );

    private final AzCommand windUpCommand = AzCommand.compose(
        stopAttackCommand,
        fadeInAttackCommand,
        AzCommand.create(
            CommonStrings.ATTACK_CONTROLLER,
            "windup",
            AzPlayBehaviors.HOLD_ON_LAST_FRAME
        )
    );

    private final AzCommand inAirCommand = AzCommand.create(
        CommonStrings.ATTACK_CONTROLLER,
        "in_air",
        AzPlayBehaviors.LOOP
    );

    private final AzCommand chrysalisCommand = AzCommand.create(
        CommonStrings.BASE_CONTROLLER,
        "chrysalispose",
        AzPlayBehaviors.LOOP
    );

    private final RunnerEntity runner;

    public RunnerAnimationDispatcher(RunnerEntity runner) {
        this.runner = runner;
    }

    public void clientIdle() {
        idleCommand.sendForEntity(runner);
    }

    public void clientDeath() {
        deathCommand.sendForEntity(runner);
    }

    public void clientCrawling() {
        crawlingCommand.sendForEntity(runner);
    }

    public void clientCrawlHold() {
        crawlHoldCommand.sendForEntity(runner);
    }

    public void clientWalk() {
        walkCommand.sendForEntity(runner);
    }

    public void clientRun() {
        runCommand.sendForEntity(runner);
    }

    public void clientSwim() {
        swimCommand.sendForEntity(runner);
    }

    public void clientSleep() {
        sleepCommand.sendForEntity(runner);
    }

    public void clientChrysalispose() {
        chrysalisCommand.sendForEntity(runner);
    }

    public void clientHide() {
        hideCommand.sendForEntity(runner);
    }

    public void clientBurning() {
        burningCommand.sendForEntity(runner);
    }

    public void clientBurningDeath() {
        burningDeathCommand.sendForEntity(runner);
    }

    public void serverAlert() {
        alertCommand.sendForEntity(runner);
    }

    public void serverAttack() {
        attackCommand.sendForEntity(runner);
    }

    public void serverTailAttack() {
        tailCommand.sendForEntity(runner);
    }

    public void serverWindUp() {
        windUpCommand.sendForEntity(runner);
    }

    public void serverInAir() {
        inAirCommand.sendForEntity(runner);
    }

    public void serverStopAttack() {
        fadeOutAttackCommand.sendForEntity(runner);
    }
}
