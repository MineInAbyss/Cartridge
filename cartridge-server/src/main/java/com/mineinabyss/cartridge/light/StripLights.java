package com.mineinabyss.cartridge.light;

import ca.spottedleaf.moonrise.common.util.WorldUtil;
import ca.spottedleaf.moonrise.patches.starlight.light.StarLightLightingProvider;
import com.mineinabyss.cartridge.config.CartridgeGlobalConfig;
import com.mojang.logging.LogUtils;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import org.jspecify.annotations.NullMarked;
import org.slf4j.Logger;

@NullMarked
public final class StripLights {
    private static final Logger LOGGER = LogUtils.getClassLogger();
    private static final String FILE_NAME = "strip-light.bin";
    private static final int FULL_LIGHT = 15;
    private static final int RECHECK_SECONDS = 5;
    private static final int RESENDS_PER_TICK = 100;

    private static final Map<ResourceKey<Level>, StripLight> BY_WORLD = new ConcurrentHashMap<>();

    private StripLights() {
    }

    public static StripLight of(final Level level) {
        final StripLight known = BY_WORLD.get(level.dimension());
        if (known != null) return known;
        return level instanceof final ServerLevel serverLevel ? BY_WORLD.computeIfAbsent(level.dimension(), _ -> load(serverLevel)) : StripLight.NONE;
    }

    public static boolean isEnabledIn(final ServerLevel level) {
        return CartridgeGlobalConfig.get().stripLighting.worlds().contains(level.getWorld().getName());
    }

    public static boolean hasMap(final ServerLevel level) {
        return Files.exists(file(level));
    }

    private static Path file(final ServerLevel level) {
        return level.getServer().storageSource.getDimensionPath(level.dimension()).resolve(FILE_NAME);
    }

    private static StripLight load(final ServerLevel level) {
        final CartridgeGlobalConfig.StripLighting config = CartridgeGlobalConfig.get().stripLighting;
        if (!config.enabled() || !isEnabledIn(level)) return StripLight.NONE;
        final Path file = file(level);
        if (Files.notExists(file)) {
            LOGGER.warn("stripLighting does nothing in {} yet, run /cartridge light scan first", level.getWorld().getName());
            return StripLight.NONE;
        }
        try {
            final int minY = level.getMinY();
            final StripLight light = StripLight.create(StripMap.load(file), minY, sourceLevels(config, minY, level.getMaxY()), config.clientRoof());
            LOGGER.info("Strip lighting is on in {}, {} chunks are shaded", level.getWorld().getName(), light.shadedChunks());
            return light;
        } catch (final IOException e) {
            LOGGER.error("Could not read {}, strip lighting is off in {}", file, level.getWorld().getName(), e);
            return StripLight.NONE;
        }
    }

    private static byte[] sourceLevels(final CartridgeGlobalConfig.StripLighting config, final int minY, final int maxY) {
        final byte[] levels = new byte[maxY - minY + 1];
        final int fadeStart = minY + config.stripHeight();
        // The top block is the roof itself
        for (int y = minY; y < maxY; y++) {
            final int faded = Math.max(0, fadeStart - y) * (FULL_LIGHT - config.shadowLight()) / config.fadeBlocks();
            levels[y - minY] = (byte) Math.min(FULL_LIGHT, config.shadowLight() + faded);
        }
        return levels;
    }

    /**
     * @param report called on the main thread for every world that had chunks to relight
     */
    public static void apply(final MinecraftServer server, final Consumer<String> report) {
        for (final ServerLevel level : server.getAllLevels()) {
            CompletableFuture.supplyAsync(() -> load(level)).thenAcceptAsync(light -> {
                final StripLight previous = Objects.requireNonNullElse(BY_WORLD.put(level.dimension(), light), StripLight.NONE);
                relight(level, light, report);
                resendRoofs(level, previous, light);
            }, server).exceptionally(e -> {
                LOGGER.error("Could not change strip lighting in {}", level.getWorld().getName(), e);
                return null;
            });
        }
    }

    public static CompletableFuture<StripMap.Scan> scan(final ServerLevel level) {
        final CartridgeGlobalConfig.StripLighting config = CartridgeGlobalConfig.get().stripLighting;
        final Path file = file(level);
        return CompletableFuture.supplyAsync(() -> {
            try {
                return StripMap.scan(file.resolveSibling("region"), file, config, WorldUtil.getMinSection(level), WorldUtil.getMaxSection(level));
            } catch (final IOException e) {
                throw new CompletionException(e);
            }
        });
    }

    public static int outdatedChunks(final ServerLevel level) {
        return outdated(level, of(level)).size();
    }

    private static List<ChunkPos> outdated(final ServerLevel level, final StripLight light) {
        final List<ChunkPos> chunks = new ArrayList<>();
        for (final LevelChunk chunk : level.getChunkSource().fullChunks.values()) {
            final ChunkPos pos = chunk.getPos();
            if (chunk.isLightCorrect() && chunk.cartridge$getLightVersion() != light.version(pos.x(), pos.z())) chunks.add(pos);
        }
        return chunks;
    }

    /**
     * Chunks that were loading while the light changed can still finish with the old light, so this repeats until none are left
     */
    private static void relight(final ServerLevel level, final StripLight light, final Consumer<String> report) {
        if (BY_WORLD.get(level.dimension()) != light) return;
        final List<ChunkPos> outdated = outdated(level, light);
        if (outdated.isEmpty()) return;

        final long start = System.nanoTime();
        sortNearestFirst(level, outdated);
        final Map<ChunkPos, List<ChunkPos>> groups = new LinkedHashMap<>();
        for (final ChunkPos pos : outdated) {
            groups.computeIfAbsent(new ChunkPos(pos.x() >> 3, pos.z() >> 3), _ -> new ArrayList<>()).add(pos);
        }

        final StarLightLightingProvider lightEngine = (StarLightLightingProvider) level.getChunkSource().getLightEngine();
        final List<CompletableFuture<Integer>> relit = new ArrayList<>();
        for (final List<ChunkPos> group : groups.values()) {
            final CompletableFuture<Integer> done = new CompletableFuture<>();
            relit.add(done);
            lightEngine.starlight$serverRelightChunks(group, null, done::complete);
        }

        CompletableFuture.allOf(relit.toArray(CompletableFuture[]::new)).thenRunAsync(() -> {
            final int count = relit.stream().mapToInt(CompletableFuture::join).sum();
            final String result = "Relit " + count + " chunks in " + level.getWorld().getName() + " in " + TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start) + " ms";
            LOGGER.info(result);
            report.accept(result);
        }, level.getServer()).thenRunAsync(() -> relight(level, light, report), CompletableFuture.delayedExecutor(RECHECK_SECONDS, TimeUnit.SECONDS, level.getServer()));
    }

    private static void resendRoofs(final ServerLevel level, final StripLight previous, final StripLight light) {
        final List<ChunkPos> changed = new ArrayList<>();
        for (final LevelChunk chunk : level.getChunkSource().fullChunks.values()) {
            if (!light.hasSameClientRoof(previous, chunk.getPos())) changed.add(chunk.getPos());
        }
        sortNearestFirst(level, changed);
        resend(level, changed.iterator());
    }

    private static void resend(final ServerLevel level, final Iterator<ChunkPos> chunks) {
        for (int i = 0; i < RESENDS_PER_TICK && chunks.hasNext(); i++) {
            final ChunkPos pos = chunks.next();
            level.getWorld().refreshChunk(pos.x(), pos.z());
        }
        if (chunks.hasNext()) CompletableFuture.delayedExecutor(50, TimeUnit.MILLISECONDS, level.getServer()).execute(() -> resend(level, chunks));
    }

    private static void sortNearestFirst(final ServerLevel level, final List<ChunkPos> chunks) {
        final Object2IntMap<ChunkPos> distances = new Object2IntOpenHashMap<>();
        for (final ChunkPos pos : chunks) distances.put(pos, distanceToPlayer(level, pos));
        chunks.sort(Comparator.comparingInt(distances::getInt));
    }

    private static int distanceToPlayer(final ServerLevel level, final ChunkPos pos) {
        int nearest = Integer.MAX_VALUE;
        for (final ServerPlayer player : level.players()) {
            nearest = Math.min(nearest, player.chunkPosition().getChessboardDistance(pos));
        }
        return nearest;
    }
}
