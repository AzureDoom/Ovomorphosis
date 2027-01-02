package mod.azure.ovomorphosis.entities.xenomorph;

import mod.azure.azurelib.common.animation.dispatch.command.AzCommand;
import mod.azure.azurelib.common.animation.play_behavior.AzPlayBehaviors;

import mod.azure.ovomorphosis.util.CommonStrings;

public class XenomorphAnimationDispatcher {

    private final AzCommand idleCommand = AzCommand.create(
        CommonStrings.BASE_CONTROLLER,
        CommonStrings.IDLE_ANIMATION_NAME,
        AzPlayBehaviors.LOOP
    );

    private final AzCommand idle2Command = AzCommand.create(
        CommonStrings.BASE_CONTROLLER,
        "look_around",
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
                "hide",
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
            "Drone_Alert_v1",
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

    private final AzCommand digCommand = AzCommand.compose(
        fadeInAttackCommand,
        AzCommand.controllerBuilder()
            .playSequence(
                CommonStrings.ATTACK_CONTROLLER,
                sequence -> sequence.queue(
                    CommonStrings.ATTACK_ANIMATION_NAME,
                    properties -> properties.withPlayBehavior(AzPlayBehaviors.PLAY_ONCE).withAnimationSpeed(1.5D)
                )
            )
            .build()
    );

    private final AzCommand tailCommand = AzCommand.compose(
        fadeInAttackCommand,
        AzCommand.create(
            CommonStrings.ATTACK_CONTROLLER,
            "tail_attack",
            AzPlayBehaviors.PLAY_ONCE
        )
    );

    private final AzCommand executeCommand = AzCommand.create(
        CommonStrings.ATTACK_CONTROLLER,
        "execute",
        AzPlayBehaviors.PLAY_ONCE
    );

    private final AzCommand carryingCommand = AzCommand.compose(
        fadeInAttackCommand,
        AzCommand.create(
            CommonStrings.ATTACK_CONTROLLER,
            "carrying",
            AzPlayBehaviors.LOOP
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

    private final XenomorphEntity xenomorph;

    public XenomorphAnimationDispatcher(XenomorphEntity xenomorph) {
        this.xenomorph = xenomorph;
    }

    public void clientIdle() {
        idleCommand.sendForEntity(xenomorph);
    }

    public void clientIdle2() {
        idle2Command.sendForEntity(xenomorph);
    }

    public void clientDeath() {
        deathCommand.sendForEntity(xenomorph);
    }

    public void clientCrawling() {
        crawlingCommand.sendForEntity(xenomorph);
    }

    public void clientCrawlHold() {
        crawlHoldCommand.sendForEntity(xenomorph);
    }

    public void clientWalk() {
        walkCommand.sendForEntity(xenomorph);
    }

    public void clientRun() {
        runCommand.sendForEntity(xenomorph);
    }

    public void clientSwim() {
        swimCommand.sendForEntity(xenomorph);
    }

    public void clientHide() {
        hideCommand.sendForEntity(xenomorph);
    }

    public void clientBurning() {
        burningCommand.sendForEntity(xenomorph);
    }

    public void clientBurningDeath() {
        burningDeathCommand.sendForEntity(xenomorph);
    }

    public void serverAlert() {
        alertCommand.sendForEntity(xenomorph);
    }

    public void serverAttack() {
        attackCommand.sendForEntity(xenomorph);
    }

    public void serverDig() {
        digCommand.sendForEntity(xenomorph);
    }

    public void serverTailAttack() {
        tailCommand.sendForEntity(xenomorph);
    }

    public void serverExecute() {
        executeCommand.sendForEntity(xenomorph);
    }

    public void serverCarry() {
        carryingCommand.sendForEntity(xenomorph);
    }

    public void serverWindUp() {
        windUpCommand.sendForEntity(xenomorph);
    }

    public void serverInAir() {
        inAirCommand.sendForEntity(xenomorph);
    }

    public void serverStopAttack() {
        fadeOutAttackCommand.sendForEntity(xenomorph);
    }
}
