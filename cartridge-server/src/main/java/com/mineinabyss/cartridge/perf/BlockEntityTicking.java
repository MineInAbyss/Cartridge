package com.mineinabyss.cartridge.perf;

import com.mineinabyss.cartridge.config.CartridgeGlobalConfig;
import com.mojang.logging.LogUtils;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import org.jspecify.annotations.NullMarked;
import org.slf4j.Logger;

/**
 * The flags are refreshed at the top of every {@code Level.tickBlockEntities}, so a config reload applies from the next world tick.
 * Main thread only
 */
@NullMarked
public final class BlockEntityTicking {
    private static final Logger LOGGER = LogUtils.getClassLogger();
    private static final long REPORT_INTERVAL_MILLIS = 60_000L;
    private static final Map<String, Long> LAST_REPORT = new HashMap<>();

    public static boolean gateEnabled;
    public static boolean stateCacheEnabled;
    public static boolean hopperLookupEnabled;
    public static boolean sleepEnabled;
    public static boolean verify;

    private BlockEntityTicking() {
    }

    public static void refresh() {
        final CartridgeGlobalConfig.Performance performance = CartridgeGlobalConfig.get().performance;
        gateEnabled = performance.fastBlockEntityTickGate;
        stateCacheEnabled = performance.cacheTickerBlockState;
        hopperLookupEnabled = performance.cacheHopperLookups;
        sleepEnabled = performance.sleepIdleBlockEntities;
        verify = performance.verifyBlockEntityFastPaths;
    }

    /**
     * Wakes the sleeper and returns true when it should not be asleep
     */
    public static boolean checkSleeper(final LevelChunk.RebindableTickingBlockEntityWrapper wrapper) {
        final BlockEntity blockEntity = wrapper.cartridge$blockEntity;
        if (blockEntity != null && !blockEntity.isRemoved() && blockEntity.cartridge$idle()) {
            return false;
        }
        wrapper.cartridge$sleeping = false;
        final String where = wrapper.getPos().toShortString();
        if (shouldReport("wake", where)) {
            LOGGER.warn("missed wake {} {}", wrapper.getType(), where);
        }
        return true;
    }

    public static void mismatch(final String item, final BlockPos pos, final Object expected, final Object got) {
        final String where = pos.toShortString();
        if (shouldReport(item, where)) {
            LOGGER.warn("fast path mismatch {} {} {} {}", item, where, expected, got);
        }
    }

    private static boolean shouldReport(final String item, final String where) {
        final long now = System.currentTimeMillis();
        final String key = item + " " + where;
        final Long last = LAST_REPORT.get(key);
        if (last != null && now - last < REPORT_INTERVAL_MILLIS) {
            return false;
        }
        LAST_REPORT.put(key, now);
        return true;
    }
}
