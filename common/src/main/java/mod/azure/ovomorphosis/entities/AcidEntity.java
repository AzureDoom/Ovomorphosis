package mod.azure.ovomorphosis.entities;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.util.AcidSplatter;
import mod.azure.ovomorphosis.util.MobUtils;

public class AcidEntity extends Entity {

    public static final double SPLATTER_RANGE = 3.5D;

    public int age = 0;

    private @Nullable AcidSplatter splatter;

    public AcidEntity(EntityType<? extends Entity> entityType, Level level) {
        super(entityType, level);
        this.setDeltaMovement(Vec3.ZERO);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.@NotNull Builder builder) {}

    @Override
    protected void readAdditionalSaveData(CompoundTag compoundTag) {
        if (compoundTag.contains("aliveTicks")) {
            age = compoundTag.getInt("aliveTicks");
        }
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag compoundTag) {
        compoundTag.putInt("aliveTicks", age);
    }

    @Override
    public boolean dampensVibrations() {
        return true;
    }

    @Override
    protected double getDefaultGravity() {
        return 0.04;
    }

    private void tickAppearance() {
        var style = CommonMod.getConfig().acidStyle;

        if (style.showsParticles()) {
            MobUtils.applyParticles(random, this);
        }

        if (!style.showsSplatter()) {
            splatter = null;
            return;
        }

        if (splatter == null) {
            splatter = new AcidSplatter(this);
        }

        splatter.tick();
    }

    public @Nullable AcidSplatter getSplatter() {
        return splatter;
    }

    @Override
    public @NotNull AABB getBoundingBoxForCulling() {
        return super.getBoundingBoxForCulling().inflate(SPLATTER_RANGE);
    }

    @Override
    public void tick() {
        super.tick();
        age++;
        if (level().isClientSide()) {
            tickAppearance();
            return;
        }
        if (age == 1) {
            moveTo(blockPosition().offset(0, 0, 0), getYRot(), getXRot());
        }
        MobUtils.applyCustomGravity(this);
        MobUtils.applyBlockBreaking(age, this);
        MobUtils.applyContactEffects(age, random, this);
        MobUtils.applySounds(age, random, this);

        if (
            age >= random.nextIntBetweenInclusive(400, 800) || level().getBlockState(blockPosition())
                .is(Blocks.LAVA)
        ) {
            kill();
        }
    }
}
