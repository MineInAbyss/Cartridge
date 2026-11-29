package com.mineinabyss.cartridge.perf;

import java.util.Arrays;
import java.util.List;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySelector;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/**
 * Snapshot of the players that affect spawning, taken once per entity tick loop so each mob's despawn check finds its nearest player through a k-d tree.
 * Only valid between {@link #build} and {@link #clear}, outside of that callers fall back to the vanilla player scan.
 * <p>
 * Also bounds where players can be relative to a mob's last lookup, so the lookup can be skipped while its outcome cannot change.
 * Upper bound: the player that was nearest has moved at most its own {@link Tracked#odometer} since.
 * Lower bound: players that move at most {@link #JUMP_DISTANCE} between snapshots add their largest move to {@link #movedBudget}.
 * A player that moves farther, joins or comes back is recorded as an arrival at its new position instead, so one teleport does not loosen every mob's bound
 */
@NullMarked
public final class DespawnPlayers {
    public static final int UNKNOWN = 0;
    public static final int INSIDE_SOFT = 1;
    public static final int BETWEEN_SOFT_AND_HARD = 2;

    // Faster than any walking, swimming or riding player per tick, elytra flight and teleports count as arrivals
    static final double JUMP_DISTANCE = 1.0;
    // A mob that would have to check more arrivals than this looks its nearest player up again
    static final int MAX_ARRIVALS_CHECKED = 16;
    private static final int ARRIVAL_CAPACITY = 64;
    // Guards against rounding in the distance and movement sums
    private static final double MARGIN = 1.0E-3;
    private static final ServerPlayer[] EMPTY_PLAYERS = {};

    public static final class Tracked {
        @Nullable DespawnPlayers source;
        long seenBuild = -1;
        double lastX;
        double lastY;
        double lastZ;
        double odometer;
        int odometerEpoch;
    }

    private final KDTree3D tree = new KDTree3D();
    private ServerPlayer[] players = EMPTY_PLAYERS;
    private double[] x = new double[0];
    private double[] y = new double[0];
    private double[] z = new double[0];
    private int count;
    private boolean active;

    private long build;
    private double movedBudget;
    private long arrivals;
    private final double[] arrivalX = new double[ARRIVAL_CAPACITY];
    private final double[] arrivalY = new double[ARRIVAL_CAPACITY];
    private final double[] arrivalZ = new double[ARRIVAL_CAPACITY];
    private final double[] arrivalBudget = new double[ARRIVAL_CAPACITY];
    private double[] moves = new double[0];

    public void build(final List<ServerPlayer> levelPlayers) {
        final int size = levelPlayers.size();
        if (this.players.length < size) {
            this.players = new ServerPlayer[size];
            this.x = new double[size];
            this.y = new double[size];
            this.z = new double[size];
        }
        int count = 0;
        for (int i = 0; i < size; i++) {
            final ServerPlayer player = levelPlayers.get(i);
            if (EntitySelector.PLAYER_AFFECTS_SPAWNING.test(player)) {
                this.players[count] = player;
                this.x[count] = player.getX();
                this.y[count] = player.getY();
                this.z[count] = player.getZ();
                count++;
            }
        }
        this.count = count;
        this.tree.build(new double[][]{this.x, this.y, this.z}, new int[count]);
        this.track(count, i -> this.players[i].cartridge$despawnTracked, this.x, this.y, this.z);
        this.active = true;
    }

    interface TrackedSource {
        Tracked get(int index);
    }

    void track(final int count, final TrackedSource trackedSource, final double[] x, final double[] y, final double[] z) {
        final long previous = this.build++;
        if (this.moves.length < count) {
            this.moves = new double[count];
        }
        double maxSlowMove = 0.0;
        for (int i = 0; i < count; i++) {
            final Tracked tracked = trackedSource.get(i);
            if (tracked.source == this && tracked.seenBuild == previous) {
                final double move = distance(x[i] - tracked.lastX, y[i] - tracked.lastY, z[i] - tracked.lastZ);
                tracked.odometer += move;
                this.moves[i] = move;
                if (move <= JUMP_DISTANCE) {
                    maxSlowMove = Math.max(maxSlowMove, move);
                }
            } else {
                tracked.source = this;
                tracked.odometer = 0.0;
                tracked.odometerEpoch++;
                this.moves[i] = Double.POSITIVE_INFINITY;
            }
            tracked.seenBuild = this.build;
            tracked.lastX = x[i];
            tracked.lastY = y[i];
            tracked.lastZ = z[i];
        }
        this.movedBudget += maxSlowMove;
        for (int i = 0; i < count; i++) {
            if (this.moves[i] > JUMP_DISTANCE) {
                final int slot = (int) (this.arrivals++ % ARRIVAL_CAPACITY);
                this.arrivalX[slot] = x[i];
                this.arrivalY[slot] = y[i];
                this.arrivalZ[slot] = z[i];
                this.arrivalBudget[slot] = this.movedBudget;
            }
        }
    }

    public void clear() {
        this.active = false;
        Arrays.fill(this.players, null);
    }

    public boolean isActive() {
        return this.active;
    }

    public boolean hasPlayers() {
        return this.count > 0;
    }

    public @Nullable ServerPlayer nearest(final Entity entity) {
        final int index = this.nearestIndex(entity);
        return index < 0 ? null : this.players[index];
    }

    /**
     * @return index into the snapshot, -1 when it holds no players
     */
    public int nearestIndex(final Entity entity) {
        return this.tree.nearestIdx(entity.getX(), entity.getY(), entity.getZ(), Double.POSITIVE_INFINITY);
    }

    public ServerPlayer player(final int index) {
        return this.players[index];
    }

    public static final class Cache {
        @Nullable DespawnPlayers source;
        @Nullable Tracked nearest;
        int nearestOdometerEpoch;
        double nearestOdometer;
        double distance;
        double budget;
        long arrivals;
        double mobX;
        double mobY;
        double mobZ;
    }

    /**
     * Remembers the lookup that found {@code index} as the entity's nearest player
     */
    public void remember(final Cache cache, final int index, final Entity entity) {
        this.remember(cache, this.players[index].cartridge$despawnTracked, this.x[index], this.y[index], this.z[index], entity.getX(), entity.getY(), entity.getZ());
    }

    void remember(final Cache cache, final Tracked nearest, final double playerX, final double playerY, final double playerZ, final double mobX, final double mobY, final double mobZ) {
        cache.source = this;
        cache.nearest = nearest;
        cache.nearestOdometerEpoch = nearest.odometerEpoch;
        cache.nearestOdometer = nearest.odometer;
        cache.distance = distance(playerX - mobX, playerY - mobY, playerZ - mobZ);
        cache.budget = this.movedBudget;
        cache.arrivals = this.arrivals;
        cache.mobX = mobX;
        cache.mobY = mobY;
        cache.mobZ = mobZ;
    }

    /**
     * @return {@link #INSIDE_SOFT} when the nearest player is inside both ranges for sure,
     * {@link #BETWEEN_SOFT_AND_HARD} when it is outside the soft range and inside the hard range for sure, otherwise {@link #UNKNOWN}
     */
    public int classify(final Cache cache, final double mobX, final double mobY, final double mobZ, final double softInner, final double softOuter, final double hardInner) {
        final Tracked nearest = cache.nearest;
        if (cache.source != this || nearest == null || nearest.source != this || nearest.seenBuild != this.build || nearest.odometerEpoch != cache.nearestOdometerEpoch) {
            return UNKNOWN;
        }
        final double mobMoved = distance(mobX - cache.mobX, mobY - cache.mobY, mobZ - cache.mobZ);
        final double highest = cache.distance + (nearest.odometer - cache.nearestOdometer) + mobMoved + MARGIN;
        if (highest >= hardInner) {
            return UNKNOWN;
        }
        if (highest < softInner) {
            return INSIDE_SOFT;
        }
        final long newArrivals = this.arrivals - cache.arrivals;
        if (newArrivals > MAX_ARRIVALS_CHECKED) {
            return UNKNOWN;
        }
        double lowest = cache.distance - (this.movedBudget - cache.budget) - mobMoved - MARGIN;
        for (long a = cache.arrivals; a < this.arrivals && lowest > softOuter; a++) {
            final int slot = (int) (a % ARRIVAL_CAPACITY);
            final double fromArrival = distance(this.arrivalX[slot] - mobX, this.arrivalY[slot] - mobY, this.arrivalZ[slot] - mobZ)
                - (this.movedBudget - this.arrivalBudget[slot]) - MARGIN;
            lowest = Math.min(lowest, fromArrival);
        }
        return lowest > softOuter ? BETWEEN_SOFT_AND_HARD : UNKNOWN;
    }

    private static double distance(final double dx, final double dy, final double dz) {
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }
}
