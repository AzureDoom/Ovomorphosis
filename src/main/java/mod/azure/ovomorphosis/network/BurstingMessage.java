package mod.azure.ovomorphosis.network;

import io.netty.buffer.ByteBuf;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;

import mod.azure.ovomorphosis.Ovomorphosis;
import mod.azure.ovomorphosis.infection.BurstingHosts;

public class BurstingMessage implements IMessage {

    private int entityId;

    private boolean bursting;

    public BurstingMessage() {}

    public BurstingMessage(int entityId, boolean bursting) {
        this.entityId = entityId;
        this.bursting = bursting;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        entityId = buf.readInt();
        bursting = buf.readBoolean();
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeInt(entityId);
        buf.writeBoolean(bursting);
    }

    public static class Handler implements IMessageHandler<BurstingMessage, IMessage> {

        @Override
        public IMessage onMessage(BurstingMessage message, MessageContext context) {
            Ovomorphosis.proxy.runOnClient(context, () -> {
                Entity entity = Ovomorphosis.proxy.getClientEntity(message.entityId);
                if (entity instanceof EntityLivingBase) {
                    BurstingHosts.setBursting((EntityLivingBase) entity, message.bursting);
                }
            });
            return null;
        }
    }
}
