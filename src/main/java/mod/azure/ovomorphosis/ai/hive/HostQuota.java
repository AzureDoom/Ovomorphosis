package mod.azure.ovomorphosis.ai.hive;

import net.minecraft.util.math.BlockPos;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;

public final class HostQuota {

    public enum Use {
        EGGMORPH,
        IMPREGNATE
    }

    public static final class Census {

        private final int xenomorphs;

        private final int runners;

        private final int growing;

        private final int readyEggs;

        private final int looseHuggers;

        private final int restrained;

        public Census(int xenomorphs, int runners, int growing, int readyEggs, int looseHuggers, int restrained) {
            this.xenomorphs = xenomorphs;
            this.runners = runners;
            this.growing = growing;
            this.readyEggs = readyEggs;
            this.looseHuggers = looseHuggers;
            this.restrained = restrained;
        }

        public int xenomorphs() {
            return xenomorphs;
        }

        public int runners() {
            return runners;
        }

        public int growing() {
            return growing;
        }

        public int readyEggs() {
            return readyEggs;
        }

        public int looseHuggers() {
            return looseHuggers;
        }

        public int restrained() {
            return restrained;
        }
    }

    private static final class Claim {

        private final Use use;

        private final UUID host;

        private final BlockPos destination;

        private final long expiry;

        private Claim(Use use, @Nullable UUID host, @Nullable BlockPos destination, long expiry) {
            this.use = use;
            this.host = host;
            this.destination = destination;
            this.expiry = expiry;
        }

        public Use use() {
            return use;
        }

        @Nullable
        public UUID host() {
            return host;
        }

        @Nullable
        public BlockPos destination() {
            return destination;
        }

        public long expiry() {
            return expiry;
        }
    }

    private static final int CLAIM_TICKS = 100;

    private static final class Delivery {

        private final Use use;

        private final long tick;

        private Delivery(Use use, long tick) {
            this.use = use;
            this.tick = tick;
        }

        public Use use() {
            return use;
        }

        public long tick() {
            return tick;
        }
    }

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

        int stock = eggStock(hunter);
        boolean canImpregnate = hasVessel(hunter) && hasRoomForYoung(hunter, targetPopulation);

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

        boolean spare = hasLooseHugger(hunter)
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
        int spokenFor = Math.max(0, countClaims(hunter, Use.IMPREGNATE) - census.looseHuggers());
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
        Claim claim = claims.get(hunter);
        return claim != null && claim.expiry() > tick;
    }

    public void deliver(UUID hunter, Use use, UUID host, long tick) {
        claims.remove(hunter);
        delivered.put(host, new Delivery(use, tick));
        boolean eggmorphing = use == Use.EGGMORPH;
        boolean hugger = !eggmorphing && census.looseHuggers() > 0;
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
        Delivery delivery = delivered.get(host);

        return delivery != null
            ? delivery.use() == Use.EGGMORPH || tick - delivery.tick() < EXCLUSIVE_TICKS
            : isReserved(host, null, tick);
    }

    public boolean isReserved(UUID host, @Nullable UUID hunter, long tick) {
        Delivery delivery = delivered.get(host);

        if (delivery != null && delivery.tick() + DELIVERED_TICKS > tick) {
            return true;
        }

        for (Map.Entry<UUID, Claim> entry : claims.entrySet()) {
            Claim claim = entry.getValue();

            if (host.equals(claim.host()) && claim.expiry() > tick && !entry.getKey().equals(hunter)) {
                return true;
            }
        }

        return false;
    }

    public boolean isDestinationTaken(BlockPos destination, UUID hunter, long tick) {
        for (Map.Entry<UUID, Claim> entry : claims.entrySet()) {
            Claim claim = entry.getValue();

            if (
                destination.equals(claim.destination()) && claim.expiry() > tick && !entry.getKey().equals(hunter)
            ) {
                return true;
            }
        }

        return false;
    }

    public void rememberHuntingGround(BlockPos pos) {
        huntingGrounds.removeIf(known -> known.distanceSq(pos) < HUNTING_GROUND_SPACING_SQR);

        if (huntingGrounds.size() >= MAX_HUNTING_GROUNDS) {
            huntingGrounds.pollFirst();
        }

        huntingGrounds.addLast(pos.toImmutable());
    }

    public @Nullable BlockPos nextHuntingGround(BlockPos from) {
        huntingGrounds.removeIf(known -> known.distanceSq(from) < HUNTING_GROUND_SPACING_SQR);
        return huntingGrounds.pollLast();
    }

    private int countClaims(UUID except, Use use) {
        int count = 0;

        for (Map.Entry<UUID, Claim> entry : claims.entrySet()) {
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
