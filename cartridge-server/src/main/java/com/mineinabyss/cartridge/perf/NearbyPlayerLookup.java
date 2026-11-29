package com.mineinabyss.cartridge.perf;

import ca.spottedleaf.moonrise.common.list.ReferenceList;
import ca.spottedleaf.moonrise.common.misc.NearbyPlayers;
import java.util.function.Predicate;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import net.minecraft.world.entity.player.Player;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/**
 * Nearest player searches over the players Moonrise tracks around the searcher's chunk instead of every player in the level.
 * A chunk's list for a map type of radius R chunks holds every player whose chunk is at most R chunks away on both axes, which covers every player less than 16 * R blocks away
 */
@NullMarked
public final class NearbyPlayerLookup {
    // 16 * (R - 1) for the GENERAL_REALLY_SMALL (3) and GENERAL_SMALL (10) radii, one chunk below the exact bound
    private static final double REALLY_SMALL_RANGE = 32.0;
    public static final double MAX_RANGE = 144.0;

    private NearbyPlayerLookup() {
    }

    public static boolean applies(final double range) {
        return range >= 0.0 && range <= MAX_RANGE;
    }

    public static @Nullable ReferenceList<ServerPlayer> candidates(final ServerLevel level, final double x, final double z, final double range) {
        final NearbyPlayers.NearbyMapType type = range <= REALLY_SMALL_RANGE ? NearbyPlayers.NearbyMapType.GENERAL_REALLY_SMALL : NearbyPlayers.NearbyMapType.GENERAL_SMALL;
        return level.moonrise$getNearbyPlayers().getPlayersByBlock(Mth.floor(x), Mth.floor(z), type);
    }

    public static @Nullable Player nearest(
        final ServerLevel level, final TargetingConditions conditions, final LivingEntity source,
        final double x, final double y, final double z, final double range
    ) {
        final ReferenceList<ServerPlayer> players = candidates(level, source.getX(), source.getZ(), range);
        if (players == null) {
            return null;
        }
        final ServerPlayer[] raw = players.getRawDataUnchecked();
        double best = -1.0;
        Player result = null;
        for (int i = 0, size = players.size(); i < size; i++) {
            final ServerPlayer player = raw[i];
            if (conditions.test(level, source, player)) {
                final double dist = player.distanceToSqr(x, y, z);
                if (best == -1.0 || dist < best) {
                    best = dist;
                    result = player;
                }
            }
        }
        return result;
    }

    public static @Nullable Player nearest(
        final ServerLevel level, final double x, final double y, final double z, final double range, final @Nullable Predicate<Entity> predicate
    ) {
        final ReferenceList<ServerPlayer> players = candidates(level, x, z, range);
        if (players == null) {
            return null;
        }
        final ServerPlayer[] raw = players.getRawDataUnchecked();
        final double rangeSqr = range * range;
        double best = -1.0;
        Player result = null;
        for (int i = 0, size = players.size(); i < size; i++) {
            final ServerPlayer player = raw[i];
            final double dist = player.distanceToSqr(x, y, z);
            if (dist < rangeSqr && (best == -1.0 || dist < best) && (predicate == null || predicate.test(player))) {
                best = dist;
                result = player;
            }
        }
        return result;
    }
}
