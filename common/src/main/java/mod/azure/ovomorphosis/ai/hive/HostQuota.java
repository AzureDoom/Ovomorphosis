package mod.azure.ovomorphosis.ai.hive;

import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class HostQuota {

    public enum Use {
        EGGMORPH,
        IMPREGNATE
    }

    public record Census(
        int xenomorphs,
        int runners,
        int growing,
        int readyEggs,
        int looseHuggers,
        int restrained
    ) {}

    private record Claim(
        Use use,
        @Nullable UUID host,
        @Nullable BlockPos destination,
        long expiry
    ) {}

    private static final int CLAIM_TICKS = 100;

    private record Delivery(
        Use use,
        long tick
    ) {}

    private static final int DELIVERED_TICKS = 600;

    private static final int EXCLUSIVE_TICKS = 160;

    private static final int EGG_RESERVE = 2;

    private static final int MAX_HUNTING_GROUNDS = 8;

    private static final double HUNTING_GROUND_SPACING_SQR = 16.0D * 16.0D;

    private final Map<UUID, Claim> claims = new HashMap<>();

    private final Map<UUID, Delivery> delivered = new HashMap<>();

    private final Deque<BlockPos> huntingGrounds = new ArrayDeque<>();

    private Census census = new Census(0, 0, 0, 0, 0, 0);

    public void updateCensus(Census census) {
        this.census = census;
    }

    public Census census() {
        return census;
    }

    public @Nullable Use needed(
        UUID hunter,
        long tick,
        int targetEggs,
        int targetPopulation,
        int maxHunters
    ) {
        expire(tick);

        if (claims.size() - (claims.containsKey(hunter) ? 1 : 0) >= maxHunters) {
            return null;
        }

        if (hasLooseHugger(hunter)) {
            return Use.IMPREGNATE;
        }

        var stock = eggStock(hunter);
        var canImpregnate = hasVessel(hunter) && hasRoomForYoung(hunter, targetPopulation);

        if (canImpregnate && stock >= Math.min(EGG_RESERVE, targetEggs)) {
            return Use.IMPREGNATE;
        }

        if (stock < targetEggs) {
            return Use.EGGMORPH;
        }

        return canImpregnate ? Use.IMPREGNATE : null;
    }

    public Use useFor(UUID hunter, boolean bearsXenomorph, int targetEggs, int targetPopulation) {
        if (!hasVessel(hunter)) {
            return Use.EGGMORPH;
        }

        if (bearsXenomorph) {
            return hasRoomForYoung(hunter, targetPopulation) || hasLooseHugger(hunter) ? Use.IMPREGNATE : Use.EGGMORPH;
        }

        var spare = hasLooseHugger(hunter)
            || wantsRunners(targetPopulation) && eggStock(hunter) >= Math.min(EGG_RESERVE, targetEggs);
        return spare ? Use.IMPREGNATE : Use.EGGMORPH;
    }

    public boolean hasLooseHugger(UUID hunter) {
        return census.looseHuggers() > countClaims(hunter, Use.IMPREGNATE);
    }

    private boolean hasVessel(UUID hunter) {
        return census.readyEggs() + census.looseHuggers() > countClaims(hunter, Use.IMPREGNATE);
    }

    private boolean hasRoomForYoung(UUID hunter, int targetPopulation) {
        return census.xenomorphs() + census.growing() + countClaims(hunter, Use.IMPREGNATE) < targetPopulation;
    }

    private int eggStock(UUID hunter) {
        var spokenFor = Math.max(0, countClaims(hunter, Use.IMPREGNATE) - census.looseHuggers());
        return Math.max(0, census.readyEggs() - spokenFor) + census.restrained() + countClaims(hunter, Use.EGGMORPH);
    }

    public boolean wantsRunners(int targetPopulation) {
        return census.runners() < targetPopulation / 2;
    }

    public void claim(UUID hunter, Use use, @Nullable UUID host, @Nullable BlockPos destination, long tick) {
        claims.put(hunter, new Claim(use, host, destination, tick + CLAIM_TICKS));
    }

    public void release(UUID hunter) {
        claims.remove(hunter);
    }

    public boolean isHunting(UUID hunter, long tick) {
        var claim = claims.get(hunter);
        return claim != null && claim.expiry() > tick;
    }

    public void deliver(UUID hunter, Use use, UUID host, long tick) {
        claims.remove(hunter);
        delivered.put(host, new Delivery(use, tick));
        var eggmorphing = use == Use.EGGMORPH;
        var hugger = !eggmorphing && census.looseHuggers() > 0;
        census = new Census(
            census.xenomorphs(),
            census.runners(),
            census.growing() + (eggmorphing ? 0 : 1),
            Math.max(0, census.readyEggs() - (eggmorphing || hugger ? 0 : 1)),
            census.looseHuggers() - (hugger ? 1 : 0),
            census.restrained() + (eggmorphing ? 1 : 0)
        );
    }

    public boolean isOffLimitsToEggs(UUID host, long tick) {
        var delivery = delivered.get(host);

        return delivery != null
            ? delivery.use() == Use.EGGMORPH || tick - delivery.tick() < EXCLUSIVE_TICKS
            : isReserved(host, null, tick);
    }

    public boolean isReserved(UUID host, @Nullable UUID hunter, long tick) {
        var delivery = delivered.get(host);

        if (delivery != null && delivery.tick() + DELIVERED_TICKS > tick) {
            return true;
        }

        for (var entry : claims.entrySet()) {
            var claim = entry.getValue();

            if (host.equals(claim.host()) && claim.expiry() > tick && !entry.getKey().equals(hunter)) {
                return true;
            }
        }

        return false;
    }

    public boolean isDestinationTaken(BlockPos destination, UUID hunter, long tick) {
        for (var entry : claims.entrySet()) {
            var claim = entry.getValue();

            if (
                destination.equals(claim.destination()) && claim.expiry() > tick && !entry.getKey().equals(hunter)
            ) {
                return true;
            }
        }

        return false;
    }

    public void rememberHuntingGround(BlockPos pos) {
        huntingGrounds.removeIf(known -> known.distSqr(pos) < HUNTING_GROUND_SPACING_SQR);

        if (huntingGrounds.size() >= MAX_HUNTING_GROUNDS) {
            huntingGrounds.pollFirst();
        }

        huntingGrounds.addLast(pos.immutable());
    }

    public @Nullable BlockPos nextHuntingGround(BlockPos from) {
        huntingGrounds.removeIf(known -> known.distSqr(from) < HUNTING_GROUND_SPACING_SQR);
        return huntingGrounds.pollLast();
    }

    private int countClaims(UUID except, Use use) {
        var count = 0;

        for (var entry : claims.entrySet()) {
            if (entry.getValue().use() == use && !entry.getKey().equals(except)) {
                count++;
            }
        }

        return count;
    }

    private void expire(long tick) {
        claims.values().removeIf(claim -> claim.expiry() <= tick);
        delivered.values().removeIf(delivery -> delivery.tick() + DELIVERED_TICKS <= tick);
    }
}
