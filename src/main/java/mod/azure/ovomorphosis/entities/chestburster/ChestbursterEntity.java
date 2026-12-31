package mod.azure.ovomorphosis.entities.chestburster;

import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.api.goal.GoalUrgency;
import com.azure.azurecortex.goap.EmergencyDetector;
import com.azure.azurecortex.goap.GoalExecutor;
import com.azure.azurecortex.goap.PlannedGoal;
import com.azure.azurecortex.runtime.CooldownTracker;
import com.azure.azurecortex.runtime.CortexRuntime;
import com.azure.azurecortex.sensing.TargetSensor;
import mod.azure.azurelib.hitbox.AzHitboxHolder;
import mod.azure.azurelib.hitbox.AzHitboxSet;
import mod.azure.azurelib.hitbox.AzHitboxes;
import mod.azure.azurelib.util.MoveAnalysis;
import net.minecraft.block.Block;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.datasync.DataParameter;
import net.minecraft.network.datasync.DataSerializers;
import net.minecraft.network.datasync.EntityDataManager;
import net.minecraft.util.DamageSource;
import net.minecraft.util.SoundEvent;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.ai.actions.chestburster.EatFoodAction;
import mod.azure.ovomorphosis.ai.goap.AiGoalType;
import mod.azure.ovomorphosis.ai.util.TargetingUtils;
import mod.azure.ovomorphosis.blocks.ShedHuskBlock;
import mod.azure.ovomorphosis.config.OvomorphosisConfig;
import mod.azure.ovomorphosis.entities.AbstractAlienEntity;
import mod.azure.ovomorphosis.entities.AlienHitboxes;
import mod.azure.ovomorphosis.entities.xenomorph.XenomorphEntity;
import mod.azure.ovomorphosis.registry.SoundRegistry;
import mod.azure.ovomorphosis.util.ClientAnimState;
import mod.azure.ovomorphosis.util.EntityCompat;
import mod.azure.ovomorphosis.util.Growable;

public class ChestbursterEntity extends AbstractAlienEntity implements Growable, AzHitboxHolder {

    private static final AzHitboxSet HITBOXES = AlienHitboxes.chestburster();

    protected static final DataParameter<Float> GROWTH = EntityDataManager.createKey(
        ChestbursterEntity.class,
        DataSerializers.FLOAT
    );

    private static final double RUN_SPEED = 0.14D;

    private final CortexRuntime<ChestbursterEntity, AiGoalType> brainRuntime;

    public final ChestbursterAnimationDispatcher animationDispatcher;

    private final ChestbursterGoalPlanner goalPlanner;

    private final EatFoodAction<AiGoalType> eatAction = new EatFoodAction<>(
        16.0,
        0.5,
        0.22,
        15,
        85,
        65,
        mob -> mob.animationDispatcher.serverEating(),
        mob -> mob.animationDispatcher.serverStopEating()
    );

    public ChestbursterEntity(World level) {
        super(level, 0.5F, 0.25F);
        this.animationDispatcher = new ChestbursterAnimationDispatcher(this);
        this.moveAnalysis = new MoveAnalysis(this);
        this.goalPlanner = new ChestbursterGoalPlanner(eatAction);
        this.brainRuntime = new CortexRuntime<>(
            this,
            new TargetSensor<>(
                TargetSensor.nearestMatching(32.0D, TargetingUtils.validTarget(this)),
                10,
                TargetSensor.lineOfSight()
            ),
            ChestbursterTree.create(eatAction)
        );
    }

    @Override
    public AzHitboxSet getHitboxSet() {
        return HITBOXES;
    }

    @SideOnly(Side.CLIENT)
    @Override
    public AxisAlignedBB getRenderBoundingBox() {
        return AzHitboxes.getCullingBox(this, super.getRenderBoundingBox());
    }

    @Override
    public void onUpdate() {
        super.onUpdate();
        moveAnalysis.update();
        if (!this.world.isRemote) {
            tickGoalPlanner();
            brainRuntime.tick();
            if (this.isEntityAlive()) {
                float before = this.getGrowth();
                grow(this, 1);

                if (before < this.getMaxGrowth() * 0.5F && this.getGrowth() >= this.getMaxGrowth() * 0.5F) {
                    ShedHuskBlock.shed(this.world, new BlockPos(this));
                }
            }
        }
    }

    private void tickGoalPlanner() {
        Blackboard blackboard = brainRuntime.getBlackboard();
        CooldownTracker cooldowns = brainRuntime.getCooldowns();

        int currentTick = (int) this.world.getTotalWorldTime();

        @SuppressWarnings("unchecked")
        PlannedGoal<ChestbursterEntity, AiGoalType> activeGoal =
            (PlannedGoal<ChestbursterEntity, AiGoalType>) blackboard.get(CommonBlackboardKeys.ACTIVE_GOAL);

        AiGoalType goalType = activeGoal != null ? activeGoal.type() : AiGoalType.NONE;
        boolean isPassive = goalType == AiGoalType.GROW_SAFE
            || goalType == AiGoalType.WANDER
            || goalType == AiGoalType.NONE;

        boolean reactiveReplan = (isPassive && blackboard.has(CommonBlackboardKeys.TARGET))
            || (goalType == AiGoalType.GROW_SAFE && eatAction.canStart(this, blackboard));

        GoalUrgency preplanUrgency = EmergencyDetector.detectPreplanUrgency(this, EmergencyDetector.defaultProbes());

        if (!reactiveReplan && preplanUrgency == null && cooldowns.isOnCooldown(CommonBlackboardKeys.GOAL_REPLAN))
            return;

        if (!reactiveReplan && !GoalExecutor.shouldReplan(blackboard, currentTick, preplanUrgency, this))
            return;

        cooldowns.set(CommonBlackboardKeys.GOAL_REPLAN, 20);
        PlannedGoal<ChestbursterEntity, AiGoalType> newGoal = goalPlanner.chooseGoal(this, blackboard, cooldowns);
        GoalExecutor.apply(this, blackboard, newGoal);
    }

    @Override
    public SoundEvent getDeathSound() {
        return null;
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return SoundRegistry.CHESTBUSTER_IDLE;
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource damageSourceIn) {
        return SoundRegistry.CHESTBUSTER_PAIN;
    }

    @Override
    protected void playStepSound(BlockPos pos, Block blockIn) {
        this.playSound(SoundRegistry.CHESTBUSTER_FOOTSTEP, 0.15F, 1.0F);
    }

    @Override
    public float getGrowth() {
        return dataManager.get(GROWTH);
    }

    @Override
    public void setGrowth(float growth) {
        dataManager.set(GROWTH, growth);
    }

    @Override
    public float getMaxGrowth() {
        return 1400;
    }

    @Override
    public void growUp(Entity entity) {
        ShedHuskBlock.shed(this.world, new BlockPos(this));
        Growable.super.growUp(entity);
    }

    @Override
    public EntityLivingBase growInto() {
        return new XenomorphEntity(this.world);
    }

    @Override
    protected void applyEntityAttributes() {
        super.applyEntityAttributes();
        OvomorphosisConfig.EntityConfigs.ChestbursterConfigs config = CommonMod
            .getConfig().entityConfigs.chestbursterConfigs;
        this.getEntityAttribute(SharedMonsterAttributes.MAX_HEALTH).setBaseValue(config.chestbursterHealth);
        this.getEntityAttribute(SharedMonsterAttributes.ARMOR).setBaseValue(config.chestbursterArmor);
        this.getEntityAttribute(SharedMonsterAttributes.ARMOR_TOUGHNESS)
            .setBaseValue(config.chestbursterArmorToughness);
        this.getEntityAttribute(SharedMonsterAttributes.KNOCKBACK_RESISTANCE)
            .setBaseValue(config.chestbursterKnockbackRes);
        this.getEntityAttribute(SharedMonsterAttributes.FOLLOW_RANGE).setBaseValue(32.0D);
        this.getEntityAttribute(SharedMonsterAttributes.MOVEMENT_SPEED).setBaseValue(0.25D);
    }

    @Override
    protected void entityInit() {
        super.entityInit();

        this.dataManager.register(GROWTH, 0.0F);
    }

    @Override
    public void writeEntityToNBT(NBTTagCompound tag) {
        super.writeEntityToNBT(tag);
        tag.setFloat("growth", getGrowth());
    }

    @Override
    public void readEntityFromNBT(NBTTagCompound tag) {
        super.readEntityFromNBT(tag);
        this.setGrowth(tag.getFloat("growth"));
    }

    private void playAnimation(ClientAnimState next) {
        if (
            currentClientAnim == next && (next == ClientAnimState.DEATH || lastAnimationTick == this.ticksExisted)
        ) {
            return;
        }

        currentClientAnim = next;
        lastAnimationTick = this.ticksExisted;

        switch (next) {
            case DEATH:
                animationDispatcher.clientDeath();
                break;
            case WALK:
                animationDispatcher.clientWalk();
                break;
            case RUN:
                animationDispatcher.clientRun();
                break;
            case IDLE:
                animationDispatcher.clientIdle();
                break;
        }
    }

    private boolean isMovingFast() {
        double deltaX = this.posX - this.prevPosX;
        double deltaZ = this.posZ - this.prevPosZ;
        return EntityCompat.isAggressive(this) || deltaX * deltaX + deltaZ * deltaZ > RUN_SPEED * RUN_SPEED;
    }

    public void updateAnimations() {
        boolean isMovingOnGround = moveAnalysis.isMovingHorizontally() && this.onGround;

        if (EntityCompat.isDying(this) || this.getHealth() <= 0) {
            playAnimation(ClientAnimState.DEATH);
            return;
        }

        if (this.isInWater()) {
            playAnimation(ClientAnimState.RUN);
            return;
        }

        if (isMovingOnGround) {
            playAnimation(this.isMovingFast() ? ClientAnimState.RUN : ClientAnimState.WALK);
            return;
        }

        playAnimation(ClientAnimState.IDLE);
    }

}
