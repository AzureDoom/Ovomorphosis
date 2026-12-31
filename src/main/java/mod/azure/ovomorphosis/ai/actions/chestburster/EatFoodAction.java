package mod.azure.ovomorphosis.ai.actions.chestburster;

import com.azure.azurecortex.api.action.Action;
import com.azure.azurecortex.api.action.ActionOutcome;
import com.azure.azurecortex.api.action.ActionStatus;
import com.azure.azurecortex.api.blackboard.Blackboard;
import com.azure.azurecortex.api.blackboard.CommonBlackboardKeys;
import com.azure.azurecortex.config.CortexConfig;
import com.azure.azurecortex.navigation.movement.MovementController;
import com.azure.azurecortex.runtime.CooldownTracker;
import com.azure.azurecortex.runtime.CortexDebug;
import com.azure.azurecortex.util.McCompat;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.init.SoundEvents;
import net.minecraft.item.ItemFood;
import net.minecraft.item.ItemStack;
import net.minecraft.potion.PotionEffect;
import net.minecraft.potion.PotionUtils;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import mod.azure.ovomorphosis.CommonMod;
import mod.azure.ovomorphosis.ai.core.AiKeys;
import mod.azure.ovomorphosis.entities.chestburster.ChestbursterEntity;
import mod.azure.ovomorphosis.util.ModTags;

public class EatFoodAction<G> implements Action<ChestbursterEntity, G> {

    private final double searchRange;

    private final double eatDistanceSqr;

    private final double speed;

    private final int priority;

    private final int animationTicks;

    private final int consumeTick;

    private final Consumer<ChestbursterEntity> eatAnimation;

    private final Consumer<ChestbursterEntity> stopAnimation;

    private final int[] steerBias = { 0 };

    private EntityItem food;

    private int eatTicks;

    private boolean eatingStarted;

    private boolean consumed;

    private double bestDistSqr = Double.MAX_VALUE;

    private int noProgressTicks;

    public EatFoodAction(
        double searchRange,
        double eatDistance,
        double speed,
        int priority,
        int animationTicks,
        int consumeTick,
        Consumer<ChestbursterEntity> eatAnimation,
        Consumer<ChestbursterEntity> stopAnimation
    ) {
        this.searchRange = searchRange;
        this.eatDistanceSqr = eatDistance * eatDistance;
        this.speed = speed;
        this.priority = priority;
        this.animationTicks = animationTicks;
        this.consumeTick = consumeTick;
        this.eatAnimation = eatAnimation;
        this.stopAnimation = stopAnimation;
    }

    @Override
    public void start(ChestbursterEntity mob, Blackboard blackboard, CooldownTracker cooldowns) {
        cooldowns.set(CommonBlackboardKeys.PASSIVE_DECISION, 1);
        this.food = findNearestCookedFood(mob, ignoredFood(blackboard));
        this.eatTicks = 0;
        this.eatingStarted = false;
        this.consumed = false;
    }

    @Override
    public ActionOutcome<G> tick(ChestbursterEntity mob, Blackboard blackboard, CooldownTracker cooldowns) {
        if (!this.eatingStarted) {
            if (this.food == null || !this.food.isEntityAlive() || this.food.getItem().isEmpty()) {
                return ActionOutcome.success();
            }

            double d = mob.getDistanceSq(this.food);

            if (d <= this.eatDistanceSqr) {
                beginEating(mob);
            } else {
                if (d < this.bestDistSqr - 0.02D) {
                    this.bestDistSqr = d;
                    this.noProgressTicks = 0;
                } else {
                    this.noProgressTicks++;
                }

                if (this.noProgressTicks > 20 && d <= 1.44) {
                    beginEating(mob);
                } else if (this.noProgressTicks > 40) {
                    ignoredFood(blackboard).put(this.food.getEntityId(), mob.world.getTotalWorldTime() + 200);
                    cooldowns.set(CommonBlackboardKeys.PASSIVE_DECISION, 60);
                    return ActionOutcome.success();
                } else {
                    moveTowardFood(mob);
                    return ActionOutcome.running();
                }
            }
        }

        this.eatTicks++;
        McCompat.setMotion(mob, 0.0D, McCompat.motion(mob).y, 0.0D);
        mob.isAirBorne = true;

        if (!this.consumed && this.eatTicks >= consumeTick) {
            if (this.food != null && this.food.isEntityAlive() && !this.food.getItem().isEmpty()) {
                boolean isPotion = ModTags.POTIONS.contains(this.food.getItem());
                consumeOneFoodItem(mob, this.food);
                if (isPotion) {
                    mob.playSound(SoundEvents.BLOCK_GLASS_BREAK, 1.0F, 1.0F);
                } else {
                    mob.playSound(SoundEvents.ENTITY_GENERIC_EAT, 1.0F, 1.0F);
                }
            }
            this.consumed = true;
        }

        if (this.eatTicks >= animationTicks) {
            return ActionOutcome.success();
        }

        return ActionOutcome.running();
    }

    @Override
    public void stop(ChestbursterEntity mob, Blackboard blackboard, CooldownTracker cooldowns, ActionStatus reason) {
        McCompat.setMotion(mob, 0.0D, McCompat.motion(mob).y, 0.0D);
        mob.isAirBorne = true;
        if (this.eatingStarted && reason != ActionStatus.SUCCESS) {
            stopAnimation.accept(mob);
        }
        this.food = null;
        this.eatTicks = 0;
        this.eatingStarted = false;
        this.consumed = false;
    }

    @Override
    public boolean isInterruptible() {
        return false;
    }

    @Override
    public int priority() {
        return this.priority;
    }

    private void beginEating(ChestbursterEntity mob) {
        this.eatingStarted = true;
        this.eatTicks = 0;
        McCompat.setMotion(mob, 0.0D, McCompat.motion(mob).y, 0.0D);
        mob.isAirBorne = true;
        this.eatAnimation.accept(mob);
    }

    public boolean canStart(ChestbursterEntity mob, Blackboard blackboard) {
        return findNearestCookedFood(mob, ignoredFood(blackboard)) != null;
    }

    private void moveTowardFood(ChestbursterEntity mob) {
        BlockPos destination = new BlockPos(this.food);
        Vec3d destVec = McCompat.atBottomCenterOf(destination);
        Vec3d horizontal = new Vec3d(
            destVec.x - mob.posX,
            0.0D,
            destVec.z - mob.posZ
        );

        if (McCompat.lengthSqr(horizontal) < 0.0001D) {
            McCompat.setMotion(
                mob,
                McCompat.motion(mob).x * 0.4D,
                McCompat.motion(mob).y,
                McCompat.motion(mob).z * 0.4D
            );
            return;
        }

        Vec3d movement = MovementController.steerAwayFromDangerEntities(
            mob,
            horizontal.normalize().scale(speed)
        );
        Vec3d safe = MovementController.findSafeMovement(mob, movement, steerBias);

        if (safe.equals(Vec3d.ZERO)) {
            McCompat.setMotion(mob, 0.0D, McCompat.motion(mob).y, 0.0D);
            mob.isAirBorne = false;
            return;
        }

        McCompat.setMotion(mob, safe.x, McCompat.motion(mob).y, safe.z);
        mob.isAirBorne = true;

        double dx = destination.getX() + 0.5D - mob.posX;
        double dz = destination.getZ() + 0.5D - mob.posZ;
        float yaw = (float) (Math.atan2(dz, dx) * (180.0D / Math.PI)) - 90.0F;
        mob.rotationYaw = yaw;
        mob.renderYawOffset = yaw;
        mob.rotationYawHead = yaw;

        if (CortexConfig.get().enablePathfindingDebug)
            CortexDebug.sendParticlePath(mob, mob.getPositionVector(), destVec);
    }

    private EntityItem findNearestCookedFood(ChestbursterEntity mob, Map<Integer, Long> ignored) {
        long now = mob.world.getTotalWorldTime();
        ignored.values().removeIf(expiry -> expiry <= now);

        List<EntityItem> items = mob.world.getEntitiesWithinAABB(
            EntityItem.class,
            mob.getEntityBoundingBox().grow(this.searchRange),
            item -> item.isEntityAlive()
                && !item.getItem().isEmpty()
                && ModTags.BURSTER_FOOD.contains(item.getItem())
                && !ignored.containsKey(item.getEntityId())
        );

        EntityItem nearest = null;
        double nearestDist = Double.MAX_VALUE;
        for (EntityItem item : items) {
            double d = mob.getDistanceSq(item);
            if (d < nearestDist) {
                nearestDist = d;
                nearest = item;
            }
        }
        return nearest;
    }

    private void consumeOneFoodItem(ChestbursterEntity mob, EntityItem itemEntity) {
        if (mob.world.isRemote)
            return;
        ItemStack stack = itemEntity.getItem();
        ItemStack eaten = stack.splitStack(1);

        if (stack.isEmpty()) {
            itemEntity.setDead();
        } else {
            itemEntity.setItem(stack);
        }

        if (eaten.getItem() instanceof ItemFood) {
            ItemFood food = (ItemFood) eaten.getItem();
            mob.grow(
                mob,
                food.getHealAmount(eaten)
                    + CommonMod.getConfig().entityConfigs.chestbursterConfigs.chestbursterFoodGrowthValue
            );
        }

        if (ModTags.POTIONS.contains(eaten)) {
            for (PotionEffect effect : PotionUtils.getEffectsFromStack(eaten)) {
                mob.addPotionEffect(new PotionEffect(effect));
            }
        }
    }

    @SuppressWarnings("unchecked")
    private Map<Integer, Long> ignoredFood(Blackboard blackboard) {
        Map map = blackboard.get(AiKeys.IGNORED_FOOD, Map.class);
        if (map == null) {
            map = new HashMap<Integer, Long>();
            blackboard.set(AiKeys.IGNORED_FOOD, map);
        }
        return (Map<Integer, Long>) map;
    }
}
