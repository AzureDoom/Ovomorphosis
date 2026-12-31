package mod.azure.ovomorphosis.api.scanner;

import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public final class InfectionScanners {

    private static final List<InfectionScanProvider> PROVIDERS = new CopyOnWriteArrayList<>();

    private InfectionScanners() {}

    public static void register(InfectionScanProvider provider) {
        PROVIDERS.add(provider);
    }

    public static List<ScanReading> collect(EntityLivingBase target, EntityPlayer scanner, boolean detailed) {
        ArrayList<ScanReading> readings = new ArrayList<ScanReading>();
        for (InfectionScanProvider provider : PROVIDERS) {
            ScanReading reading = provider.scan(target, scanner, detailed);
            if (reading != null) {
                readings.add(reading);
            }
        }
        return readings;
    }
}
