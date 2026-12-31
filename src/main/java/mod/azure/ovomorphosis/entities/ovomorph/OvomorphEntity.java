package mod.azure.ovomorphosis.entities.ovomorph;

import com.azure.azurecortex.runtime.CortexRuntime;
import com.azure.azurecortex.sensing.TargetSensor;
import com.azure.azurecortex.util.McCompat;
import mod.azure.azurelib.util.math.Mth;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.IEntityLivingData;
import net.minecraft.entity.MoverType;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.datasync.DataParameter;
import net.minecraft.network.datasync.DataSerializers;
import net.minecraft.network.datasync.EntityDataManager;
import net.minecraft.util.DamageSource;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.SoundEvent;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.EnumDifficulty;
import net.minecraft.world.World;

import javax.annotation.Nullable;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.ai.goap.AiGoalType;
import mod.azure.ovomorphosis.ai.util.OvomorphHostTargetSelector;
import mod.azure.ovomorphosis.ai.util.TargetingUtils;
import mod.azure.ovomorphosis.config.OvomorphosisConfig;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.registry.BlockRegistry;
import mod.azure.ovomorphosis.util.ClientAnimState;
import mod.azure.ovomorphosis.util.EntityCompat;
import mod.azure.ovomorphosis.util.SpawnRules;

public class OvomorphEntity extends AbstractAlienEntity {

    private static final DataParameter<Boolean> HAS_FACEHUGGER = EntityDataManager.createKey(
        OvomorphEntity.class,
        DataSerializers.BOOLEAN
    );

    private static final DataParameter<Integer> EGG_STATE = EntityDataManager.createKey(
        OvomorphEntity.class,
        DataSerializers.VARINT
    );

    private static final DataParameter<Integer> CLIMB_SIDE = EntityDataManager.createKey(
        OvomorphEntity.class,
        DataSerializers.VARINT
    );

    private static final DataParameter<Boolean> FACEHUGGER_EMERGED = EntityDataManager.createKey(
        OvomorphEntity.class,
        DataSerializers.BOOLEAN
    );

    private static final DataParameter<Boolean> FACEHUGGER_OUT = EntityDataManager.createKey(
        OvomorphEntity.class,
        DataSerializers.BOOLEAN
    );

    private static final int NO_CLIMB_SIDE = -1;

    private static final EnumFacing FRONT = EnumFacing.WEST;

    private static final double HOST_SEARCH_RANGE = 8.0D;

    private static final double FALL_ACCELERATION = 0.08D;

    private static final double MAX_FALL_SPEED = 2.0D;

    private static final double FLUID_FALL_SPEED = 0.1D;

    private int deathTickCounter;

    private int animatedClimbSide = NO_CLIMB_SIDE;

    private boolean curledUp;

    private final CortexRuntime<OvomorphEntity, AiGoalType> brainRuntime;

    public final OvomorphAnimationDispatcher animationDispatcher;

    public OvomorphEntity(World level) {
        super(level, 1.0F, 1.0F);
        this.brainRuntime = new CortexRuntime<>(
            this,
            new TargetSensor<>(new OvomorphHostTargetSelector<>(), 10, TargetSensor.lineOfSight()),
            OvomorphTree.create()
        );
        this.animationDispatcher = new OvomorphAnimationDispatcher(this);
    }

    public void setEggState(int value) {
        if (
            value == EggStates.HATCHING.ordinal() && getEggState() != value && hasFacehugger()
                && !this.world.isRemote
        ) {
            dataManager.set(CLIMB_SIDE, findClimbSide());
        }

        dataManager.set(EGG_STATE, value);
    }

    public int getClimbSide() {
        return dataManager.get(CLIMB_SIDE);
    }

    public @Nullable EnumFacing getClimbDirection() {
        return getClimbSide() == NO_CLIMB_SIDE ? null : sideDirection(getClimbSide());
    }

    private static EnumFacing sideDirection(int side) {
        EnumFacing direction = FRONT;

        for (int i = 0; i < side; i++) {
            direction = direction.rotateY();
        }

        return direction;
    }

    private int findClimbSide() {
        if (getOpenSpaceAbove() < 1) {
            return NO_CLIMB_SIDE;
        }

        EntityLivingBase host = nearestHost();
        int best = NO_CLIMB_SIDE;
        double bestScore = Double.NEGATIVE_INFINITY;

        for (int side = 0; side < 4; side++) {
            EnumFacing direction = sideDirection(side);

            if (!isClimbable(direction)) {
                continue;
            }

            double score = host == null
                ? this.getRNG().nextDouble()
                : (host.posX - this.posX) * direction.getFrontOffsetX()
                    + (host.posZ - this.posZ) * direction.getFrontOffsetZ();

            if (score > bestScore) {
                bestScore = score;
                best = side;
            }
        }

        return best;
    }

    private @Nullable EntityLivingBase nearestHost() {
        EntityLivingBase nearest = null;

        for (
            EntityLivingBase candidate : this.world.getEntitiesWithinAABB(
                EntityLivingBase.class,
                this.getEntityBoundingBox().grow(HOST_SEARCH_RANGE),
                entity -> TargetingUtils.faceHuggerTest(this, entity)
            )
        ) {
            if (nearest == null || this.getDistanceSq(candidate) < this.getDistanceSq(nearest)) {
                nearest = candidate;
            }
        }

        return nearest;
    }

    public boolean isClimbable(EnumFacing direction) {
        double x = this.posX + direction.getFrontOffsetX();
        double z = this.posZ + direction.getFrontOffsetZ();
        AxisAlignedBB space = new AxisAlignedBB(
            x - 0.45D,
            this.posY + 0.05D,
            z - 0.45D,
            x + 0.45D,
            this.posY + 1.5D,
            z + 0.45D
        );
        AxisAlignedBB ground = new AxisAlignedBB(
            x - 0.2D,
            this.posY - 0.3D,
            z - 0.2D,
            x + 0.2D,
            this.posY - 0.05D,
            z + 0.2D
        );
        return this.world.getCollisionBoxes(this, space).isEmpty() && !this.world.getCollisionBoxes(this, ground)
            .isEmpty();
    }

    public int getEggState() {
        return dataManager.get(EGG_STATE);
    }

    public boolean hasFacehugger() {
        return dataManager.get(HAS_FACEHUGGER);
    }

    public void setHasFacehugger(boolean value) {
        dataManager.set(HAS_FACEHUGGER, value);
    }

    public void setFacehuggerEmerged(boolean value) {
        dataManager.set(FACEHUGGER_EMERGED, value);
    }

    public void setFacehuggerOut(boolean value) {
        dataManager.set(FACEHUGGER_OUT, value);
    }

    private boolean isHatchingStopped() {
        return EntityCompat.isDying(this) && !dataManager.get(FACEHUGGER_OUT);
    }

    public boolean isFacehuggerVisible() {
        return hasFacehugger()
            && !dataManager.get(FACEHUGGER_EMERGED)
            && (getEggState() == EggStates.HATCHING.ordinal() || EntityCompat.isDying(this));
    }

    public boolean isReadyToHatch() {
        return this.isEntityAlive() && hasFacehugger() && getEggState() == EggStates.IDLE.ordinal();
    }

    public void beginHatching() {
        if (isReadyToHatch()) {
            setEggState(EggStates.HATCHING.ordinal());
        }
    }

    @Override
    protected void applyEntityAttributes() {
        super.applyEntityAttributes();
        OvomorphosisConfig.EntityConfigs.OvomorphConfigs config = CommonMod.getConfig().entityConfigs.ovomorphConfigs;
        this.getEntityAttribute(SharedMonsterAttributes.MAX_HEALTH).setBaseValue(config.ovomorphHealth);
        this.getEntityAttribute(SharedMonsterAttributes.ARMOR).setBaseValue(config.ovomorphArmor);
        this.getEntityAttribute(SharedMonsterAttributes.ARMOR_TOUGHNESS).setBaseValue(config.ovomorphArmorToughness);
        this.getEntityAttribute(SharedMonsterAttributes.KNOCKBACK_RESISTANCE).setBaseValue(1.0D);
        this.getEntityAttribute(SharedMonsterAttributes.FOLLOW_RANGE).setBaseValue(0.0D);
        this.getEntityAttribute(SharedMonsterAttributes.MOVEMENT_SPEED).setBaseValue(0.0D);
    }

    @Override
    protected void entityInit() {
        super.entityInit();

        this.dataManager.register(HAS_FACEHUGGER, true);
        this.dataManager.register(EGG_STATE, 0);
        this.dataManager.register(CLIMB_SIDE, NO_CLIMB_SIDE);
        this.dataManager.register(FACEHUGGER_EMERGED, false);
        this.dataManager.register(FACEHUGGER_OUT, false);
    }

    @Override
    public void writeEntityToNBT(NBTTagCompound nbt) {
        super.writeEntityToNBT(nbt);
        nbt.setBoolean("hasFacehugger", hasFacehugger());
        nbt.setInteger("eggState", getEggState());
        nbt.setInteger("climbSide", getClimbSide());
    }

    @Override
    public void readEntityFromNBT(NBTTagCompound nbt) {
        super.readEntityFromNBT(nbt);
        setHasFacehugger(nbt.getBoolean("hasFacehugger"));
        dataManager.set(CLIMB_SIDE, nbt.hasKey("climbSide") ? nbt.getInteger("climbSide") : NO_CLIMB_SIDE);
        dataManager.set(EGG_STATE, nbt.getInteger("eggState"));
    }

    @Override
    public SoundEvent getDeathSound() {
        return null;
    }

    @Override
    public void doWaterSplashEffect() {}

    @Override
    protected void collideWithEntity(Entity entity) {
        if (entity instanceof OvomorphEntity) {
            return;
        }

        if (
            !this.world.isRemote &&
                hasFacehugger() &&
                entity instanceof EntityLivingBase &&
                TargetingUtils.faceHuggerTest(this, ((EntityLivingBase) entity))
        ) {
            this.setEggState(EggStates.HATCHING.ordinal());
        }
    }

    @Override
    public boolean canBePushed() {
        return false;
    }

    @Override
    public boolean canBeCollidedWith() {
        return !this.isDead;
    }

    @Override
    public @Nullable AxisAlignedBB getCollisionBoundingBox() {
        return this.isEntityAlive() ? this.getEntityBoundingBox() : null;
    }

    @Override
    public boolean isPushedByWater() {
        return false;
    }

    @Override
    public @Nullable IEntityLivingData onInitialSpawn(
        DifficultyInstance difficulty,
        @Nullable IEntityLivingData livingData
    ) {
        float yaw = this.getRNG().nextInt(4) * 90.0F;
        this.rotationYaw = yaw;
        this.prevRotationYaw = yaw;
        this.renderYawOffset = yaw;
        this.prevRenderYawOffset = yaw;
        this.rotationYawHead = yaw;
        return super.onInitialSpawn(difficulty, livingData);
    }

    @Override
    public void setRenderYawOffset(float yaw) {}

    @Override
    public void setRotationYawHead(float yaw) {}

    @Override
    public void knockBack(Entity attacker, float strength, double x, double z) {}

    @Override
    public void travel(float strafe, float vertical, float forward) {
        if (this.isServerWorld() || this.canPassengerSteer()) {
            double maxFallSpeed = this.isInWater() || this.isInLava() ? FLUID_FALL_SPEED : MAX_FALL_SPEED;
            double fallSpeed = this.hasNoGravity()
                ? 0.0D
                : Math.max(Math.min(McCompat.motion(this).y, 0.0D) - FALL_ACCELERATION, -maxFallSpeed);

            this.move(
                MoverType.SELF,
                (new Vec3d(0.0D, fallSpeed, 0.0D)).x,
                (new Vec3d(0.0D, fallSpeed, 0.0D)).y,
                (new Vec3d(0.0D, fallSpeed, 0.0D)).z
            );
            McCompat.setMotion(this, 0.0D, this.onGround ? 0.0D : fallSpeed, 0.0D);
            this.fallDistance = 0.0F;
        }

        this.updateLimbSwing();
    }

    @Override
    public void onUpdate() {
        super.onUpdate();
        if (!this.world.isRemote) {
            if (this.getEggState() == EggStates.HATCHED.ordinal()) {
                deathTickCounter++;
            }
            if (deathTickCounter >= 600) {
                this.world.setBlockState(new BlockPos(this), BlockRegistry.RESIN_WEB_CROSS.getDefaultState());
                this.setDead();
            }

            if (!isHatchingStopped()) {
                brainRuntime.tick();
            }
        }
        if (this.ticksExisted == 1) {
            this.setLocationAndAngles(
                Mth.floor(this.posX) + 0.5,
                this.posY,
                Mth.floor(this.posZ) + 0.5,
                this.rotationYaw,
                this.rotationPitch
            );
        }
        McCompat.setMotion(this, 0.0D, McCompat.motion(this).y, 0.0D);
        this.isAirBorne = false;

        float yaw = 90.0f;
        this.rotationYaw = yaw;
        this.prevRotationYaw = yaw;
        this.renderYawOffset = yaw;
        this.prevRenderYawOffset = yaw;
    }

    @Override
    public boolean attackEntityFrom(DamageSource source, float amount) {
        if (!this.world.isRemote && hasFacehugger() && amount > 0) {
            this.setEggState(EggStates.HATCHING.ordinal());
        }
        return super.attackEntityFrom(source, amount);
    }

    public boolean isEnclosed() {
        World level = this.world;
        BlockPos pos = new BlockPos(this);

        for (EnumFacing dir : EnumFacing.values()) {
            if (!level.getBlockState(pos.offset(dir)).isOpaqueCube()) {
                return false;
            }
        }

        BlockPos above = pos.up();
        for (int dx : new int[] { -1, 1 }) {
            for (int dz : new int[] { -1, 1 }) {
                BlockPos diag = above.add(dx, 0, dz);
                if (!level.getBlockState(diag).isOpaqueCube()) {
                    return false;
                }
            }
        }

        return true;
    }

    public int getOpenSpaceAbove() {
        World level = this.world;
        BlockPos pos = new BlockPos(this);
        int count = 0;
        for (int i = 1; i <= 3; i++) {
            BlockPos check = pos.up(i);
            if (level.getBlockState(check).isOpaqueCube())
                break;
            count++;
        }
        return count;
    }

    private void playAnimation(ClientAnimState next) {
        int climbSide = getClimbSide();

        if (currentClientAnim == next && (next != ClientAnimState.HATCHING || animatedClimbSide == climbSide)) {
            return;
        }

        currentClientAnim = next;
        animatedClimbSide = climbSide;

        switch (next) {
            case IDLE:
                animationDispatcher.clientIdle();
                break;
            case HATCHING:
                animationDispatcher.clientHatching(climbSide);
                break;
            case HATCHED:
                animationDispatcher.clientHatched(climbSide != NO_CLIMB_SIDE);
                break;
        }
    }

    public void updateAnimations() {
        if (currentClientAnim == ClientAnimState.HATCHING && EntityCompat.isDying(this) && hasFacehugger()) {
            if (isHatchingStopped() && !curledUp) {
                curledUp = true;
                animationDispatcher.clientCurlUp();
            }
            return;
        }

        if (EntityCompat.isDying(this) || this.getHealth() <= 0 || this.getEggState() == EggStates.HATCHED.ordinal()) {
            playAnimation(ClientAnimState.HATCHED);
            return;
        }

        if (this.getEggState() == EggStates.HATCHING.ordinal()) {
            playAnimation(ClientAnimState.HATCHING);
            return;
        }

        playAnimation(ClientAnimState.IDLE);
    }

    @Override
    public boolean getCanSpawnHere() {
        BlockPos pos = new BlockPos(this);
        BlockPos below = pos.down();

        if (this.world.getDifficulty() == EnumDifficulty.PEACEFUL || !SpawnRules.isDarkEnough(this.world, pos)) {
            return false;
        }

        if (!this.world.getBlockState(below).isSideSolid(this.world, below, EnumFacing.UP)) {
            return false;
        }

        if (
            !this.world.getEntitiesWithinAABB(
                OvomorphEntity.class,
                new AxisAlignedBB(pos).grow(10.0D),
                egg -> egg != this
            )
                .isEmpty()
        ) {
            return false;
        }

        return SpawnRules.canOvomorphSpawnAt(this.world, pos) && this.isNotColliding();
    }

}
