package com.mineinabyss.cartridge.tracker;

import ca.spottedleaf.moonrise.patches.chunk_system.level.chunk.ChunkData;
import com.mineinabyss.cartridge.config.CartridgeGlobalConfig;
import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

/**
 * Runs the per-entity part of the Moonrise tracker tick on worker threads while the main thread waits, or takes batches too with mainThreadWorks.
 * Workers only read shared state and write to the tracker and ServerEntity they own.
 * Anything that can reach plugins (track and untrack events, startSeenByPlayer, PlayerVelocityEvent) or touches shared map data is handed back to the main thread
 */
@NullMarked
public final class AsyncTracker {
    public static final int DEFER_ITEM_FRAME_MAP = 1;
    public static final int DEFER_PLAYER_VELOCITY = 1 << 1;
    public static final int DEFER_ATTRIBUTES = 1 << 2;
    public static final int DEFER_FRAME_MAP_VIEWERS = 1 << 3;

    private static final Logger LOGGER = LogUtils.getClassLogger();
    private static final int BATCH_SIZE = 16;
    private static final ClassValue<Boolean> VANILLA_CLASS = new ClassValue<>() {
        @Override
        protected Boolean computeValue(final Class<?> type) {
            return type.getName().startsWith("net.minecraft.");
        }
    };

    // Waking a parked thread costs more than most of the waits at the end of a pass, and the next world's pass usually starts within this
    private static final long SPIN_NANOS = TimeUnit.MICROSECONDS.toNanos(50);

    private static @Nullable Workers workers;
    private static @Nullable MainBatch mainBatch;

    private AsyncTracker() {
    }

    public static boolean isWorkerThread() {
        return Thread.currentThread() instanceof WorkerThread;
    }

    /**
     * Returns null when the current thread is not working on a tracker pass that batches its packets
     */
    public static @Nullable SendBatch currentBatch() {
        final Thread thread = Thread.currentThread();
        if (thread instanceof final WorkerThread worker) {
            return worker.batch;
        }
        final MainBatch batch = mainBatch;
        return batch != null && batch.thread == thread ? batch.packets : null;
    }

    private record MainBatch(Thread thread, SendBatch packets) {
    }

    /**
     * Returns false when the caller should run the regular tracker tick instead
     */
    public static boolean tick(final ServerLevel level, final Entity[] entities, final int size) {
        final CartridgeGlobalConfig.AsyncEntityTracker config = CartridgeGlobalConfig.get().performance.asyncEntityTracker;
        if (!config.enabled || size == 0 || size < config.minEntities) {
            return false;
        }

        new Pass(level, entities, size).run(workers(config.resolvedThreads()), config.mainThreadWorks);
        return true;
    }

    private static Workers workers(final int threads) {
        Workers current = workers;
        if (current == null || current.threads.length != threads) {
            if (current != null) {
                current.stop();
            }
            current = workers = new Workers(threads);
            LOGGER.info("Using {} threads for the async entity tracker", threads);
        }
        return current;
    }

    // Only the config can change the answer, the tracker, its server entity and the entity keep their classes
    private static boolean canTrackOffMain(final Entity entity, final ChunkMap.TrackedEntity tracker) {
        final Set<String> offMainClasses = CartridgeGlobalConfig.get().performance.asyncEntityTracker.offMainClasses;
        if (tracker.cartridge$offMainClasses != offMainClasses) {
            tracker.cartridge$offMain = tracker.getClass() == ChunkMap.TrackedEntity.class
                && tracker.serverEntity.getClass() == ServerEntity.class
                && (VANILLA_CLASS.get(entity.getClass()) || offMainClasses.contains(entity.getClass().getName()));
            tracker.cartridge$offMainClasses = offMainClasses;
        }
        return tracker.cartridge$offMain;
    }

    private static long lastFailureLog;

    private static void logEntityFailure(final Throwable failure) {
        final long now = System.nanoTime();
        if (lastFailureLog != 0 && now - lastFailureLog < TimeUnit.MINUTES.toNanos(1)) {
            return;
        }
        lastFailureLog = now;
        LOGGER.warn("Async entity tracker failed for an entity and tracked it on the main thread instead, further failures are logged at most once a minute", failure);
    }

    private static boolean isEntityTicking(final Entity entity) {
        final FullChunkStatus status = entity.moonrise$getChunkStatus();
        return status != null && status.isOrAfter(FullChunkStatus.ENTITY_TICKING);
    }

    private static final class Workers {
        private final WorkerThread[] threads;
        private volatile @Nullable Pass pass;
        private volatile boolean stopped;

        private Workers(final int count) {
            this.threads = new WorkerThread[count];
            for (int i = 0; i < count; ++i) {
                this.threads[i] = new WorkerThread(this, i);
            }
            for (final WorkerThread thread : this.threads) {
                thread.start();
            }
        }

        // The main thread only wakes the first worker, which wakes the others it needs
        private void publish(final Pass pass) {
            this.pass = pass;
            if (pass.threadsNeeded > 0) {
                this.threads[0].wake();
            }
        }

        private void stop() {
            this.stopped = true;
            for (final WorkerThread thread : this.threads) {
                LockSupport.unpark(thread);
            }
        }
    }

    private static final class WorkerThread extends Thread {
        private final Workers owner;
        private final int index;
        private volatile boolean parked;
        private @Nullable SendBatch batch;

        private WorkerThread(final Workers owner, final int index) {
            super("Cartridge Async Entity Tracker #" + (index + 1));
            this.owner = owner;
            this.index = index;
            this.setDaemon(true);
        }

        private void wake() {
            if (this.parked) {
                LockSupport.unpark(this);
            }
        }

        @Override
        public void run() {
            @Nullable Pass seen = null;
            while (true) {
                final @Nullable Pass pass = this.awaitPass(seen);
                if (pass == null) {
                    return;
                }
                seen = pass;
                if (this.index == 0) {
                    for (int i = 1; i < pass.threadsNeeded; ++i) {
                        this.owner.threads[i].wake();
                    }
                }
                this.batch = pass.batchSends ? new SendBatch() : null;
                try {
                    pass.work(this.batch);
                } catch (final Throwable t) {
                    LOGGER.error("Async entity tracker worker failed outside a batch", t);
                } finally {
                    this.batch = null;
                }
            }
        }

        // Returns null once the workers are stopped
        private @Nullable Pass awaitPass(final @Nullable Pass seen) {
            final long spinUntil = System.nanoTime() + SPIN_NANOS;
            while (true) {
                @Nullable Pass pass = this.owner.pass;
                if (pass != null && pass != seen) {
                    return pass;
                }
                if (this.owner.stopped) {
                    return null;
                }
                if (System.nanoTime() < spinUntil) {
                    Thread.onSpinWait();
                    continue;
                }
                // parked is set before the pass is read again and publish sets the pass before reading parked, so one of them sees the other
                this.parked = true;
                pass = this.owner.pass;
                if ((pass == null || pass == seen) && !this.owner.stopped) {
                    LockSupport.park(this);
                }
                this.parked = false;
            }
        }
    }

    public static final class Changes {
        private final ChunkMap.TrackedEntity tracker;
        private final List<ServerPlayer> visibilityChanged = new ArrayList<>(2);
        private final List<ServerPlayer> outOfRange = new ArrayList<>(2);
        private int seenByDelta;
        private int deferred;

        private Changes(final ChunkMap.TrackedEntity tracker) {
            this.tracker = tracker;
        }

        private static Changes of(final @Nullable Changes changes, final ChunkMap.TrackedEntity tracker) {
            return changes != null ? changes : new Changes(tracker);
        }

        public static Changes visibilityChanged(final @Nullable Changes changes, final ChunkMap.TrackedEntity tracker, final ServerPlayer player, final boolean visible) {
            final Changes ret = of(changes, tracker);
            ret.visibilityChanged.add(player);
            ret.seenByDelta += visible ? 1 : -1;
            return ret;
        }

        public static Changes outOfRange(final @Nullable Changes changes, final ChunkMap.TrackedEntity tracker, final ServerPlayer player) {
            final Changes ret = of(changes, tracker);
            ret.outOfRange.add(player);
            --ret.seenByDelta;
            return ret;
        }
    }

    private static final class Pass {
        private final ServerLevel level;
        private final Entity[] entities;
        private final int size;
        private final boolean[] mainThreadOnly;
        private final boolean[] failed;
        private final @Nullable Changes[] changes;
        private final AtomicInteger cursor = new AtomicInteger();
        private final AtomicInteger done = new AtomicInteger();
        private final AtomicReference<@Nullable Throwable> workerFailure = new AtomicReference<>();
        private volatile @Nullable Thread waiter;
        private int threadsNeeded;
        private final AtomicReference<@Nullable Throwable> firstFailure = new AtomicReference<>();
        // -1 checks every entity, otherwise the entity id parity whose visibility check is skipped this tick
        private final int skippedParity;
        private final boolean batchSends;
        private final Viewers.Cache viewers;

        private Pass(final ServerLevel level, final Entity[] entities, final int size) {
            this.level = level;
            this.entities = entities;
            this.size = size;
            this.mainThreadOnly = new boolean[size];
            this.failed = new boolean[size];
            this.changes = new Changes[size];
            this.skippedParity = CartridgeGlobalConfig.get().performance.asyncEntityTracker.staggerVisibility ? MinecraftServer.currentTick & 1 : -1;
            this.batchSends = CartridgeGlobalConfig.get().performance.asyncEntityTracker.batchSends;
            this.viewers = new Viewers.Cache(level);
        }

        private void run(final Workers pool, final boolean mainThreadWorks) {
            this.prepare();

            this.threadsNeeded = Math.min(pool.threads.length, (this.size + BATCH_SIZE - 1) / BATCH_SIZE);
            pool.publish(this);
            if (mainThreadWorks) {
                this.workOnMain();
            }

            // Apart from its own batches, the main thread must not send packets while workers run, see Connection#send
            this.awaitDone();
            pool.pass = null;

            final Throwable failure = this.workerFailure.get();
            if (failure != null) {
                throw new IllegalStateException("Async entity tracker worker failed", failure);
            }

            final Throwable entityFailure = this.firstFailure.get();
            if (entityFailure != null) {
                logEntityFailure(entityFailure);
            }

            this.apply();
        }

        // A worker that wakes after the last batch is done only reads the cursor, so the pass is over once every batch is counted
        private void awaitDone() {
            final long spinUntil = System.nanoTime() + SPIN_NANOS;
            while (this.done.get() != this.size) {
                if (System.nanoTime() < spinUntil) {
                    Thread.onSpinWait();
                    continue;
                }
                this.waiter = Thread.currentThread();
                if (this.done.get() != this.size) {
                    LockSupport.parkNanos(this, TimeUnit.MILLISECONDS.toNanos(1));
                }
            }
            this.waiter = null;
        }

        private void prepare() {
            for (int i = 0; i < this.size; ++i) {
                final Entity entity = this.entities[i];
                final ChunkMap.TrackedEntity tracker = entity.moonrise$getTrackedEntity();
                if (tracker == null) {
                    continue;
                }
                if (!canTrackOffMain(entity, tracker)) {
                    this.mainThreadOnly[i] = true;
                    continue;
                }
                entity.updateDataBeforeSync();
            }
        }

        private void workOnMain() {
            final SendBatch batch = this.batchSends ? new SendBatch() : null;
            mainBatch = batch == null ? null : new MainBatch(Thread.currentThread(), batch);
            try {
                this.work(batch);
            } finally {
                mainBatch = null;
            }
        }

        // Entities only count as done once their packets are handed over, the main thread sends its own packets for them right after
        private void work(final @Nullable SendBatch batch) {
            int processed = 0;
            try {
                processed = this.trackBatches();
            } finally {
                if (batch != null) {
                    batch.flush(t -> this.firstFailure.compareAndSet(null, t));
                }
                if (processed != 0 && this.done.addAndGet(processed) == this.size) {
                    final Thread waiter = this.waiter;
                    if (waiter != null) {
                        LockSupport.unpark(waiter);
                    }
                }
            }
        }

        private int trackBatches() {
            int processed = 0;
            int start;
            while ((start = this.cursor.getAndAdd(BATCH_SIZE)) < this.size) {
                final int end = Math.min(this.size, start + BATCH_SIZE);
                try {
                    for (int i = start; i < end; ++i) {
                        if (!this.mainThreadOnly[i]) {
                            // A plugin touching entity state off the main thread can break one entity's pass, which then retries on the main thread instead of crashing the server
                            try {
                                this.changes[i] = this.track(this.entities[i]);
                            } catch (final Throwable t) {
                                // The lost out of range list is only rebuilt by a purge, which needs a changed chunk update
                                final ChunkMap.TrackedEntity tracker = this.entities[i].moonrise$getTrackedEntity();
                                if (tracker != null) {
                                    tracker.cartridge$forgetChunkUpdate();
                                }
                                this.failed[i] = true;
                                this.firstFailure.compareAndSet(null, t);
                            }
                        }
                    }
                } catch (final Throwable t) {
                    if (!this.workerFailure.compareAndSet(null, t)) {
                        this.workerFailure.get().addSuppressed(t);
                    }
                }
                processed += end - start;
            }
            return processed;
        }

        private @Nullable Changes track(final Entity entity) {
            final ChunkMap.TrackedEntity tracker = entity.moonrise$getTrackedEntity();
            if (tracker == null) {
                return null;
            }

            final ChunkData chunkData = entity.moonrise$getChunkData();
            Changes changes = tracker.cartridge$collectChanges(chunkData == null ? null : chunkData.nearbyPlayers, (entity.getId() & 1) != this.skippedParity, this.viewers);
            final int expectedViewers = tracker.seenBy.size() + (changes == null ? 0 : changes.seenByDelta);
            if (expectedViewers > 0 || isEntityTicking(entity)) {
                final int deferred = tracker.serverEntity.sendChanges(true);
                if (deferred != 0) {
                    changes = Changes.of(changes, tracker);
                    changes.deferred = deferred;
                }
            }
            return changes;
        }

        private void apply() {
            for (int i = 0; i < this.size; ++i) {
                if (this.mainThreadOnly[i] || this.failed[i]) {
                    this.tickOnMain(this.entities[i]);
                    continue;
                }

                final Changes changes = this.changes[i];
                if (changes == null) {
                    continue;
                }
                final ChunkMap.TrackedEntity tracker = changes.tracker;
                if (this.entities[i].moonrise$getTrackedEntity() != tracker) {
                    continue;
                }

                for (final ServerPlayer player : changes.outOfRange) {
                    tracker.removePlayer(player);
                }
                // Earlier events this pass may have moved, hidden or disconnected the player, so visibility is checked again
                for (final ServerPlayer player : changes.visibilityChanged) {
                    if (player.isRemoved() || player.hasDisconnected() || player.level() != this.level) {
                        tracker.removePlayer(player);
                    } else {
                        tracker.updatePlayer(player);
                    }
                }
                if ((changes.deferred & DEFER_FRAME_MAP_VIEWERS) != 0) {
                    tracker.serverEntity.updateFrameMapViewers();
                }
                if ((changes.deferred & DEFER_ITEM_FRAME_MAP) != 0) {
                    tracker.serverEntity.tickItemFrameMap();
                }
                if ((changes.deferred & DEFER_PLAYER_VELOCITY) != 0) {
                    tracker.serverEntity.sendVelocityChanges();
                }
                if ((changes.deferred & DEFER_ATTRIBUTES) != 0) {
                    tracker.serverEntity.cartridge$sendDirtyAttributes();
                }
            }
        }

        private void tickOnMain(final Entity entity) {
            final ChunkMap.TrackedEntity tracker = entity.moonrise$getTrackedEntity();
            if (tracker == null) {
                return;
            }
            final ChunkData chunkData = entity.moonrise$getChunkData();
            tracker.moonrise$tick(chunkData == null ? null : chunkData.nearbyPlayers);
            if ((tracker.moonrise$hasPlayers() || isEntityTicking(entity)) && entity.moonrise$getTrackedEntity() == tracker) {
                tracker.serverEntity.sendChanges();
            }
        }
    }
}
