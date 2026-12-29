package com.mineinabyss.cartridge.tracker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import ca.spottedleaf.moonrise.common.PlatformHooks;
import ca.spottedleaf.moonrise.common.list.ReferenceList;
import ca.spottedleaf.moonrise.common.misc.NearbyPlayers;
import com.google.common.collect.ImmutableList;
import io.papermc.paper.configuration.WorldConfiguration;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.UpdateInterval;
import net.minecraft.world.level.ChunkPos;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.support.environment.Normal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

@Normal
class ViewersTest {
    private static final int VIEW_DISTANCE = 5;

    private final Random random = new Random(7);
    private final List<ServerPlayer> players = new ArrayList<>();
    private final List<Boolean> sent = new ArrayList<>();
    private WorldConfiguration.Entities.TrackingRangeY rangeY;
    private ServerLevel level;
    private ChunkMap chunkMap;

    @BeforeEach
    void setUp() throws ReflectiveOperationException {
        this.level = mock(ServerLevel.class);
        this.chunkMap = mock(ChunkMap.class);
        set(ChunkMap.class, "level", this.chunkMap, this.level);
        final ServerChunkCache chunkSource = mock(ServerChunkCache.class);
        set(ServerChunkCache.class, "chunkMap", chunkSource, this.chunkMap);
        when(this.level.getChunkSource()).thenReturn(chunkSource);

        final DedicatedServer server = mock(DedicatedServer.class);
        when(server.getScaledTrackingDistance(anyInt())).thenAnswer(call -> call.getArgument(0));
        when(this.level.getServer()).thenReturn(server);

        final WorldConfiguration config = mock(WorldConfiguration.class);
        config.entities = mock(WorldConfiguration.Entities.class);
        config.entities.trackingRangeY = this.rangeY = mock(WorldConfiguration.Entities.TrackingRangeY.class);
        when(this.level.paperConfig()).thenReturn(config);
        when(this.chunkMap.isChunkTracked(any(), anyInt(), anyInt())).thenAnswer(call -> this.sent.get(this.players.indexOf(call.<ServerPlayer>getArgument(0))));
    }

    private static void set(final Class<?> owner, final String name, final Object target, final Object value) throws ReflectiveOperationException {
        final Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private ServerPlayer addPlayer() {
        final ServerPlayer player = mock(ServerPlayer.class, RETURNS_DEEP_STUBS);
        final double x = this.random.nextDouble() * 240 - 120;
        final double z = this.random.nextDouble() * 240 - 120;
        when(player.getX()).thenReturn(x);
        when(player.getZ()).thenReturn(z);
        when(player.chunkPosition()).thenReturn(new ChunkPos(0, 0));
        when(player.getPassengers()).thenReturn(ImmutableList.of());
        when(player.isSpectator()).thenReturn(this.random.nextInt(5) == 0);
        when(player.getCamera()).thenReturn(this.random.nextInt(5) == 0 ? mock(Entity.class) : player);
        when(player.broadcastToPlayer(any())).thenCallRealMethod();
        player.connection = mock(ServerGamePacketListenerImpl.class);
        when(player.connection.getPlayer()).thenReturn(player);

        final CraftPlayer bukkit = mock(CraftPlayer.class);
        final boolean hidesNobody = this.random.nextInt(4) != 0;
        when(bukkit.isVisibleByDefault()).thenReturn(this.random.nextInt(6) != 0);
        when(bukkit.cartridge$hidesNobody()).thenReturn(hidesNobody);
        final Random hidden = new Random(this.random.nextLong());
        final Map<Object, Boolean> hides = new HashMap<>();
        when(bukkit.canSee(any(org.bukkit.entity.Entity.class))).thenAnswer(call -> {
            final org.bukkit.entity.Entity other = call.getArgument(0);
            return other.isVisibleByDefault() ^ (!hidesNobody && hides.computeIfAbsent(other, key -> hidden.nextBoolean()));
        });
        when(player.getBukkitEntity()).thenReturn(bukkit);

        this.players.add(player);
        this.sent.add(this.random.nextInt(6) != 0);
        return player;
    }

    private static String describe(final AsyncTracker.Changes changes) throws ReflectiveOperationException {
        if (changes == null) {
            return "none";
        }
        final StringBuilder text = new StringBuilder();
        for (final String name : List.of("visibilityChanged", "outOfRange")) {
            final Field field = AsyncTracker.Changes.class.getDeclaredField(name);
            field.setAccessible(true);
            text.append(name).append(field.get(changes).hashCode()).append(((List<?>) field.get(changes)).size()).append(' ');
        }
        return text.toString();
    }

    @Test
    void changesMatchTheCheckPerPlayer() throws ReflectiveOperationException {
        for (int i = 0; i < 60; ++i) {
            this.addPlayer();
        }
        final ReferenceList<ServerPlayer> list = new ReferenceList<>(new ServerPlayer[0]);
        this.players.subList(0, 50).forEach(list::add);
        final NearbyPlayers.TrackedChunk chunk = mock(NearbyPlayers.TrackedChunk.class);
        when(chunk.getPlayers(NearbyPlayers.NearbyMapType.VIEW_DISTANCE)).thenReturn(list);

        final PlatformHooks hooks = mock(PlatformHooks.class);
        when(hooks.getSendViewDistance(any())).thenReturn(VIEW_DISTANCE);
        int changed = 0;
        try (final MockedStatic<PlatformHooks> platform = mockStatic(PlatformHooks.class)) {
            platform.when(PlatformHooks::get).thenReturn(hooks);
            this.rangeY.enabled = true;
            final Viewers.Cache perPlayer = new Viewers.Cache(this.level);
            this.rangeY.enabled = false;
            assertNull(perPlayer.get(chunk, list, this.players.getFirst()));

            for (final ServerPlayer entity : this.players.subList(0, 30)) {
                final ChunkMap.TrackedEntity expected = this.chunkMap.new TrackedEntity(entity, 64, mock(UpdateInterval.class), false);
                final ChunkMap.TrackedEntity actual = this.chunkMap.new TrackedEntity(entity, 64, mock(UpdateInterval.class), false);
                for (int round = 0; round < 12; ++round) {
                    when(chunk.getUpdateCount()).thenReturn((long) (round / 4));
                    final Viewers.Cache shared = new Viewers.Cache(this.level);
                    assertNotNull(shared.get(chunk, list, entity));
                    final AsyncTracker.Changes expectedChanges = expected.cartridge$collectChanges(chunk, true, perPlayer);
                    final AsyncTracker.Changes actualChanges = actual.cartridge$collectChanges(chunk, true, shared);
                    assertEquals(describe(expectedChanges), describe(actualChanges));
                    changed += expectedChanges == null ? 0 : 1;

                    // Rounds 4 to 7 hold exactly the listed players, the others a mix of listed and unlisted ones
                    for (final ServerPlayer viewer : this.players) {
                        final boolean seen = round >= 4 && round < 8 ? list.contains(viewer) && viewer != entity : this.random.nextInt(3) == 0 && viewer != entity;
                        for (final ChunkMap.TrackedEntity tracker : List.of(expected, actual)) {
                            if (seen) {
                                tracker.seenBy.add(viewer.connection);
                            } else {
                                tracker.seenBy.remove(viewer.connection);
                            }
                        }
                    }
                    final double x = this.random.nextDouble() * 240 - 120;
                    when(entity.getX()).thenReturn(x);
                }
            }
        }
        assertTrue(changed > 100);
    }
}
