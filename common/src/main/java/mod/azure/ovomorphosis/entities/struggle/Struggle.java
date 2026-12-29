package mod.azure.ovomorphosis.entities.struggle;

import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;

public final class Struggle {

    public static final float ESCAPE_PROGRESS = 100.0F;

    private static final float STARTING_PROGRESS = 15.0F;

    private static final float CONFINED_PROGRESS = 95.0F;

    private static final float GAIN = 3.0F;

    private static final float DECAY = 0.25F;

    private static final float RESCUE_PROGRESS_PER_DAMAGE = 5.0F;

    private final AbstractAlienEntity mob;

    private final Player victim;

    private float progress = STARTING_PROGRESS;

    private int previouslyHeld;

    public Struggle(AbstractAlienEntity mob, Player victim) {
        this.mob = mob;
        this.victim = victim;
        this.previouslyHeld = StruggleInput.readHeld(victim);
    }

    public Player getVictim() {
        return victim;
    }

    public float getProgress() {
        return progress;
    }

    public boolean tick() {
        var difficulty = (float) CommonMod.getConfig().struggleDifficulty;
        progress -= DECAY * difficulty;

        var held = StruggleInput.readHeld(victim);

        if ((held & ~previouslyHeld) != 0) {
            progress += GAIN / difficulty;
            mob.level()
                .playSound(
                    null,
                    mob.blockPosition(),
                    SoundEvents.PLAYER_ATTACK_WEAK,
                    SoundSource.PLAYERS,
                    0.4F,
                    0.6F + progress * 0.006F
                );
        }

        previouslyHeld = held;
        progress = Mth.clamp(progress, 0.0F, mob.noPhysics ? CONFINED_PROGRESS : ESCAPE_PROGRESS);
        return progress >= ESCAPE_PROGRESS;
    }

    public void onMobHurt(@Nullable Entity attacker, float amount) {
        if (attacker != null && attacker != victim) {
            progress += amount * RESCUE_PROGRESS_PER_DAMAGE;
        }
    }
}
