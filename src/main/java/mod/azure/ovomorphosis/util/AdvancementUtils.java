package mod.azure.ovomorphosis.util;

import net.minecraft.advancements.Advancement;
import net.minecraft.entity.player.EntityPlayerMP;

import mod.azure.ovomorphosis.CommonMod;

public class AdvancementUtils {

    public static void triggerAdvancement(EntityPlayerMP serverPlayer, String advancementId) {
        Advancement advancement = serverPlayer.mcServer.getAdvancementManager()
            .getAdvancement(CommonMod.modResource(advancementId));
        if (
            advancement != null
                && !serverPlayer.getAdvancements().getProgress(advancement).isDone()
        ) {
            for (
                String s : serverPlayer.getAdvancements()
                    .getProgress(advancement)
                    .getRemaningCriteria()
            ) {
                serverPlayer.getAdvancements().grantCriterion(advancement, s);
            }
        }
    }
}
