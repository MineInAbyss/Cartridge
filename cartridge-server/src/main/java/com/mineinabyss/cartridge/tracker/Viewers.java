package com.mineinabyss.cartridge.tracker;

import ca.spottedleaf.moonrise.common.PlatformHooks;
import ca.spottedleaf.moonrise.common.list.ReferenceList;
import ca.spottedleaf.moonrise.common.misc.NearbyPlayers;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/**
 * What a visibility check reads from the players near a chunk, read once per pass for all entities of that chunk.
 * Gives the same answer as TrackedEntity#isVisibleTo as long as trackingRangeY is off
 */
@NullMarked
public final class Viewers {
    // Below this most chunks hold about as many entities as players, and reading the players up front saves nothing
    private static final int MIN_PLAYERS = 16;

    private final ServerPlayer[] players;
    private final int chunkX;
    private final int chunkZ;
    private final double[] x;
    private final double[] z;
    private final int[] viewRange;
    private final boolean[] chunkSent;
    private final boolean[] spectator;
    private final boolean[] hidesNobody;

    private Viewers(final ServerLevel level, final ReferenceList<ServerPlayer> nearby, final int chunkX, final int chunkZ) {
        final int size = nearby.size();
        this.players = nearby.getRawDataUnchecked();
        this.chunkX = chunkX;
        this.chunkZ = chunkZ;
        this.x = new double[size];
        this.z = new double[size];
        this.viewRange = new int[size];
        this.chunkSent = new boolean[size];
        this.spectator = new boolean[size];
        this.hidesNobody = new boolean[size];
        for (int i = 0; i < size; ++i) {
            final ServerPlayer player = this.players[i];
            this.x[i] = player.getX();
            this.z[i] = player.getZ();
            this.viewRange[i] = PlatformHooks.get().getSendViewDistance(player) * 16;
            this.chunkSent[i] = level.getChunkSource().chunkMap.isChunkTracked(player, chunkX, chunkZ);
            this.spectator[i] = player.isSpectator();
            this.hidesNobody[i] = player.getBukkitEntity().cartridge$hidesNobody();
        }
    }

    public boolean canSee(final int index, final Entity entity, final int entityRange) {
        final double dx = this.x[index] - entity.getX();
        final double dz = this.z[index] - entity.getZ();
        final double range = Math.min(entityRange, this.viewRange[index]);
        if (!this.chunkSent[index] || dx * dx + dz * dz > range * range) {
            return false;
        }

        final ServerPlayer viewer = this.players[index];
        final boolean plainPlayers = entity.getClass() == ServerPlayer.class && !this.spectator[index] && !entity.isSpectator();
        if (!plainPlayers && !entity.broadcastToPlayer(viewer)) {
            return false;
        }
        return this.hidesNobody[index]
            ? entity.getBukkitEntity().isVisibleByDefault()
            : viewer.getBukkitEntity().canSee(entity.getBukkitEntity());
    }

    public static final class Cache {
        private final ServerLevel level;
        private final boolean usable;
        private final ConcurrentHashMap<NearbyPlayers.TrackedChunk, Viewers> byChunk = new ConcurrentHashMap<>();

        Cache(final ServerLevel level) {
            this.level = level;
            this.usable = !level.paperConfig().entities.trackingRangeY.enabled;
        }

        /**
         * Returns null when each player has to be checked on its own
         */
        public @Nullable Viewers get(final NearbyPlayers.TrackedChunk chunk, final ReferenceList<ServerPlayer> players, final Entity entity) {
            if (!this.usable || players.size() < MIN_PLAYERS) {
                return null;
            }
            final int chunkX = entity.chunkPosition().x();
            final int chunkZ = entity.chunkPosition().z();
            @Nullable Viewers viewers = this.byChunk.get(chunk);
            if (viewers == null) {
                viewers = this.byChunk.computeIfAbsent(chunk, key -> new Viewers(this.level, players, chunkX, chunkZ));
            }
            return viewers.chunkX == chunkX && viewers.chunkZ == chunkZ ? viewers : null;
        }
    }
}
