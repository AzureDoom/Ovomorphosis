package mod.azure.ovomorphosis.platform;

import net.minecraft.entity.Entity;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;

import javax.annotation.Nullable;

public class CommonProxy {

    public void preInit() {}

    public void init() {}

    public void postInit() {}

    public void runOnClient(MessageContext context, Runnable task) {}

    @Nullable
    public Entity getClientEntity(int entityId) {
        return null;
    }
}
