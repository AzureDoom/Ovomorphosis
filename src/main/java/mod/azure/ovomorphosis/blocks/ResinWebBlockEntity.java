package mod.azure.ovomorphosis.blocks;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ITickable;
import net.minecraft.util.math.AxisAlignedBB;

import java.util.List;

import mod.azure.ovomorphosis.ai.util.TargetingUtils;
import mod.azure.ovomorphosis.infection.EggmorphTracker;

public class ResinWebBlockEntity extends TileEntity implements ITickable {

    @Override
    public void update() {
        if (world.isRemote)
            return;

        List<EntityLivingBase> hosts = world.getEntitiesWithinAABB(
            EntityLivingBase.class,
            new AxisAlignedBB(pos),
            TargetingUtils.eggmorphValid()::test
        );
        if (hosts.isEmpty())
            return;

        EggmorphTracker tracker = EggmorphTracker.getOrCreate(world, pos);
        for (EntityLivingBase host : hosts) {
            tracker.onEntityInside(host);
        }
    }
}
