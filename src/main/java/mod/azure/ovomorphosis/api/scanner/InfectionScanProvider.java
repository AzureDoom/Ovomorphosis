package mod.azure.ovomorphosis.api.scanner;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;

import javax.annotation.Nullable;

@FunctionalInterface
public interface InfectionScanProvider {

    @Nullable
    ScanReading scan(EntityLivingBase target, EntityPlayer scanner, boolean detailed);
}
