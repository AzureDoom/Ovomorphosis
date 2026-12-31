package mod.azure.ovomorphosis.entities;

import com.azure.azurecortex.util.McCompat;
import net.minecraft.entity.Entity;
import net.minecraft.init.Blocks;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import javax.annotation.Nullable;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.config.AcidStyle;
import mod.azure.ovomorphosis.util.AcidSplatter;
import mod.azure.ovomorphosis.util.MobUtils;
import mod.azure.ovomorphosis.util.VecCompat;

public class AcidEntity extends Entity {

    public static final double SPLATTER_RANGE = 3.5D;

    public int age = 0;

    private @Nullable AcidSplatter splatter;

    public AcidEntity(World level) {
        super(level);
        this.setSize(0.8F, 0.05F);
        McCompat.setMotion(this, Vec3d.ZERO);
    }

    @Override
    protected void entityInit() {}

    @Override
    protected void readEntityFromNBT(NBTTagCompound compoundTag) {
        if (compoundTag.hasKey("aliveTicks")) {
            age = compoundTag.getInteger("aliveTicks");
        }
    }

    @Override
    protected void writeEntityToNBT(NBTTagCompound compoundTag) {
        compoundTag.setInteger("aliveTicks", age);
    }

    private void tickAppearance() {
        AcidStyle style = CommonMod.getConfig().acidStyle;

        if (style.showsParticles()) {
            MobUtils.applyParticles(rand, this);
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

    @SideOnly(Side.CLIENT)
    @Override
    public AxisAlignedBB getRenderBoundingBox() {
        return super.getRenderBoundingBox().grow(SPLATTER_RANGE);
    }

    @Override
    public void onUpdate() {
        super.onUpdate();
        age++;
        if (this.world.isRemote) {
            tickAppearance();
            return;
        }
        if (age == 1) {
            this.moveToBlockPosAndAngles(new BlockPos(this), this.rotationYaw, this.rotationPitch);
        }
        MobUtils.applyCustomGravity(this);
        MobUtils.applyBlockBreaking(age, this);
        MobUtils.applyContactEffects(age, rand, this);
        MobUtils.applySounds(age, rand, this);

        if (
            age >= VecCompat.nextInt(rand, 400, 800) || (this.world.getBlockState(new BlockPos(this))
                .getBlock() == Blocks.LAVA)
        ) {
            this.onKillCommand();
        }
    }
}
