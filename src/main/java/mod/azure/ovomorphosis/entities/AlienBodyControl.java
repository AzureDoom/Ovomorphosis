package mod.azure.ovomorphosis.entities;

import net.minecraft.entity.EntityBodyHelper;

import mod.azure.ovomorphosis.util.AngleCompat;

public class AlienBodyControl extends EntityBodyHelper {

    private static final float TURN_SPEED = 40.0F;

    private final AbstractAlienEntity alien;

    public AlienBodyControl(AbstractAlienEntity alien) {
        super(alien);
        this.alien = alien;
    }

    @Override
    public void updateRenderAngles() {
        if (!alien.isFacingTarget()) {
            super.updateRenderAngles();
            return;
        }

        alien.renderYawOffset = AngleCompat.approachDegrees(alien.renderYawOffset, alien.rotationYaw, TURN_SPEED);
        alien.rotationYawHead = AngleCompat.rotateIfNecessary(
            alien.rotationYawHead,
            alien.renderYawOffset,
            alien.getHorizontalFaceSpeed()
        );
    }
}
