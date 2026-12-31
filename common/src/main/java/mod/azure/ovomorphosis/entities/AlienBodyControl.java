package mod.azure.ovomorphosis.entities;

import net.minecraft.util.Mth;
import net.minecraft.world.entity.ai.control.BodyRotationControl;

public class AlienBodyControl extends BodyRotationControl {

    private static final float TURN_SPEED = 40.0F;

    private final AbstractAlienEntity alien;

    public AlienBodyControl(AbstractAlienEntity alien) {
        super(alien);
        this.alien = alien;
    }

    @Override
    public void clientTick() {
        if (!alien.isFacingTarget()) {
            super.clientTick();
            return;
        }

        alien.yBodyRot = Mth.approachDegrees(alien.yBodyRot, alien.getYRot(), TURN_SPEED);
        alien.yHeadRot = Mth.rotateIfNecessary(alien.yHeadRot, alien.yBodyRot, alien.getMaxHeadYRot());
    }
}
