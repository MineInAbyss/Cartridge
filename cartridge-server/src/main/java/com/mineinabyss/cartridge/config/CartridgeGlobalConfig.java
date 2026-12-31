package com.mineinabyss.cartridge.config;

import com.mineinabyss.cartridge.perf.PushCandidates;
import com.mineinabyss.cartridge.perf.RandomTickOverrides;
import com.mineinabyss.cartridge.recipe.DisabledRecipes;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.Set;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

@NullMarked
public final class CartridgeGlobalConfig {

    private static final Logger LOGGER = LogUtils.getClassLogger();
    private static final String FILE_NAME = "cartridge-global.yml";

    private static volatile CartridgeGlobalConfig instance = new CartridgeGlobalConfig(new YamlConfiguration());
    private static @Nullable Path file;

    public final DoorAutoClose doorAutoClose;
    public final DoubleDoors doubleDoors;
    public final Combat combat;
    public final Gameplay gameplay;
    public final StripLighting stripLighting;
    public final Performance performance;

    private CartridgeGlobalConfig(final ConfigurationSection config) {
        this.doorAutoClose = new DoorAutoClose(config.getConfigurationSection("doorAutoClose"));
        this.doubleDoors = new DoubleDoors(config.getConfigurationSection("doubleDoors"));
        this.combat = new Combat(config.getConfigurationSection("combat"));
        this.gameplay = new Gameplay(config.getConfigurationSection("gameplay"));
        this.stripLighting = StripLighting.read(config.getConfigurationSection("stripLighting"));
        this.performance = new Performance(config.getConfigurationSection("performance"));
    }

    public static CartridgeGlobalConfig get() {
        return instance;
    }

    public static void init(final Path configDir) {
        file = configDir.resolve(FILE_NAME);
        try {
            reload();
        } catch (final IOException | InvalidConfigurationException e) {
            LOGGER.error("Could not load {}, using defaults", file, e);
            RandomTickOverrides.apply(List.of());
        }
        PushCandidates.configureOnce(instance.performance.neverPushableClasses);
    }

    /**
     * Keeps the previous config when the file fails to parse
     */
    public static void reload() throws IOException, InvalidConfigurationException {
        if (file == null) throw new IllegalStateException("Cartridge global config is not initialized");
        final YamlConfiguration config = new YamlConfiguration();
        if (Files.exists(file)) {
            config.loadFromString(Files.readString(file));
        }

        final CartridgeGlobalConfig loaded = new CartridgeGlobalConfig(config);
        if (Files.notExists(file)) {
            loaded.save(file);
        } else {
            warnUnknownKeys(config);
        }
        loaded.performance.warnMissingDependencies();
        instance = loaded;
        RandomTickOverrides.apply(loaded.performance.noRandomTickBlocks);
    }

    public static void set(final String key, final Object value) throws IOException, InvalidConfigurationException {
        if (file == null) throw new IllegalStateException("Cartridge global config is not initialized");
        final YamlConfiguration config = new YamlConfiguration();
        config.loadFromString(Files.readString(file));
        config.set(key, value);
        Files.writeString(file, config.saveToString());
        reload();
    }

    private static void warnUnknownKeys(final YamlConfiguration config) {
        final YamlConfiguration defaults = new CartridgeGlobalConfig(new YamlConfiguration()).toYaml();
        final Set<String> known = defaults.getKeys(true);
        final List<String> unknown = new ArrayList<>();
        for (final String key : config.getKeys(true)) {
            if (!known.contains(key)) {
                unknown.add(key);
            }
        }
        if (!unknown.isEmpty()) {
            LOGGER.warn("Unknown keys in {} are ignored: {}", FILE_NAME, unknown);
        }
    }

    private void save(final Path path) throws IOException {
        Files.writeString(path, this.toYaml().saveToString());
    }

    private YamlConfiguration toYaml() {
        final YamlConfiguration config = new YamlConfiguration();
        config.options().setHeader(List.of("Cartridge server settings, reload with /cartridge reload"));
        this.doorAutoClose.write(config.createSection("doorAutoClose"));
        config.setComments("doorAutoClose", List.of(
            "Closes doors opened by hand after a delay",
            "The autoCloseDoors region flag overrides enabled, allow turns it on and deny turns it off inside a region"
        ));
        this.doubleDoors.write(config.createSection("doubleDoors"));
        this.combat.write(config.createSection("combat"));
        this.gameplay.write(config.createSection("gameplay"));
        config.setComments("gameplay", List.of("Vanilla content that is turned off, a missing key counts as its default"));
        this.stripLighting.write(config.createSection("stripLighting"));
        config.setComments("stripLighting", List.of(
            "Sky light in worlds where strips along the x axis are stacked sections of one deep hole",
            "Needs a map of the world, made with /cartridge light scan and made again after big changes to it"
        ));
        this.performance.write(config.createSection("performance"));
        config.setComments("performance", List.of("Changes to vanilla behaviour for performance, all off by default"));
        return config;
    }

    public static final class DoorAutoClose {
        public final boolean enabled;
        public final int closeAfterTicks;
        public final boolean ignoreCreative;
        public final boolean ignoreSneaking;

        private DoorAutoClose(final @Nullable ConfigurationSection section) {
            this.enabled = section != null && section.getBoolean("enabled", false);
            this.closeAfterTicks = Math.max(1, section == null ? 100 : section.getInt("closeAfterTicks", 100));
            this.ignoreCreative = section == null || section.getBoolean("ignoreCreative", true);
            this.ignoreSneaking = section != null && section.getBoolean("ignoreSneaking", false);
        }

        private void write(final ConfigurationSection section) {
            section.set("enabled", this.enabled);
            section.set("closeAfterTicks", this.closeAfterTicks);
            section.set("ignoreCreative", this.ignoreCreative);
            section.set("ignoreSneaking", this.ignoreSneaking);
        }
    }

    public static final class Combat {
        private final float pvpCritBonus;
        private final float pveCritMultiplier;
        public final float pvpMinChargeDamage;
        private final double pvpChargeExponent;
        public final boolean applyArmorOnceDuringIFrames;
        public final IFrames playerIFrames;

        private Combat(final @Nullable ConfigurationSection section) {
            this.pvpCritBonus = (float) Math.max(0.0, section == null ? 2.0 : section.getDouble("pvpCritBonus", 2.0));
            this.pveCritMultiplier = (float) Math.max(0.0, section == null ? 1.5 : section.getDouble("pveCritMultiplier", 1.5));
            this.pvpMinChargeDamage = (float) Math.max(0.0, section == null ? 0.5 : section.getDouble("pvpMinChargeDamage", 0.5));
            this.pvpChargeExponent = Math.max(0.0, section == null ? 2.0 : section.getDouble("pvpChargeExponent", 2.0));
            this.applyArmorOnceDuringIFrames = section == null || section.getBoolean("applyArmorOnceDuringIFrames", true);
            this.playerIFrames = new IFrames(section == null ? null : section.getConfigurationSection("playerIFrames"));
        }

        public float critDamage(final float damage, final boolean againstPlayer) {
            return againstPlayer ? damage + this.pvpCritBonus : damage * this.pveCritMultiplier;
        }

        public float chargeFactor(final float attackStrength) {
            return (float) Math.pow(attackStrength, this.pvpChargeExponent);
        }

        private void write(final ConfigurationSection section) {
            section.set("pvpCritBonus", (double) this.pvpCritBonus);
            section.setComments("pvpCritBonus", List.of("Flat damage a melee crit adds against another player, before armor"));
            section.set("pveCritMultiplier", (double) this.pveCritMultiplier);
            section.setComments("pveCritMultiplier", List.of("Damage multiplier of a melee crit against anything that is not a player, vanilla is 1.5"));
            section.set("pvpMinChargeDamage", (double) this.pvpMinChargeDamage);
            section.setComments("pvpMinChargeDamage", List.of("Damage a melee hit with no charge deals to another player, after armor", "It grows from here to the damage of a full hit as the weapon charges"));
            section.set("pvpChargeExponent", this.pvpChargeExponent);
            section.setComments("pvpChargeExponent", List.of("Shape of that growth, 1 is linear and higher values reward waiting for a full charge more"));
            section.set("applyArmorOnceDuringIFrames", this.applyArmorOnceDuringIFrames);
            section.setComments("applyArmorOnceDuringIFrames", List.of("When a stronger hit lands on a player during i-frames, true makes both hits together deal what the stronger hit would have dealt alone", "false takes the player's armor off both hits"));
            this.playerIFrames.write(section.createSection("playerIFrames"));
            section.setComments("playerIFrames", List.of("How long a player who was hit is immune to more damage from the same kind of source, vanilla is 0.5s and 0s turns it off", "Takes s, t for ticks, m or ms, rounded to whole ticks of 0.05s", "Each kind has its own timer, so a hit from a player does not block a hit from a mob", "As in vanilla a stronger hit still deals the difference"));
        }
    }

    public static final class IFrames {
        private static final int DEFAULT_TICKS = 10;

        public final int fromPlayers;
        public final int fromEntities;
        public final int fromEnvironment;
        public final int fromEffects;

        private IFrames(final @Nullable ConfigurationSection section) {
            this.fromPlayers = ticks(section, "fromPlayers");
            this.fromEntities = ticks(section, "fromEntities");
            this.fromEnvironment = ticks(section, "fromEnvironment");
            this.fromEffects = ticks(section, "fromEffects");
        }

        private static int ticks(final @Nullable ConfigurationSection section, final String key) {
            final String text = section == null ? null : section.getString(key);
            if (text == null) return DEFAULT_TICKS;
            final OptionalInt ticks = TickDuration.parse(text);
            if (ticks.isEmpty()) {
                LOGGER.warn("combat.playerIFrames.{} is not a duration like 0.5s or 10t, using the default", key);
            }
            return ticks.orElse(DEFAULT_TICKS);
        }

        private void write(final ConfigurationSection section) {
            section.set("fromPlayers", TickDuration.format(this.fromPlayers));
            section.set("fromEntities", TickDuration.format(this.fromEntities));
            section.set("fromEnvironment", TickDuration.format(this.fromEnvironment));
            section.set("fromEffects", TickDuration.format(this.fromEffects));
            section.setComments("fromEffects", List.of("Poison, wither and other magic damage"));
        }
    }

    public static final class Gameplay {
        public final List<String> disabledRecipes;
        public final boolean disableVanillaAdvancements;
        public final boolean disableEnchantingTable;
        public final boolean disableWitherSummoning;

        private Gameplay(final @Nullable ConfigurationSection section) {
            this.disabledRecipes = section == null || !section.isList("disabledRecipes") ? DisabledRecipes.DEFAULTS : List.copyOf(section.getStringList("disabledRecipes"));
            this.disableVanillaAdvancements = section == null || section.getBoolean("disableVanillaAdvancements", true);
            this.disableEnchantingTable = section == null || section.getBoolean("disableEnchantingTable", true);
            this.disableWitherSummoning = section == null || section.getBoolean("disableWitherSummoning", true);

            if (section == null) return;
            warnIfInvalid(section, "disabledRecipes", section.isList("disabledRecipes"), "a list");
            warnIfInvalid(section, "disableVanillaAdvancements", section.isBoolean("disableVanillaAdvancements"), "true or false");
            warnIfInvalid(section, "disableEnchantingTable", section.isBoolean("disableEnchantingTable"), "true or false");
            warnIfInvalid(section, "disableWitherSummoning", section.isBoolean("disableWitherSummoning"), "true or false");
        }

        private static void warnIfInvalid(final ConfigurationSection section, final String key, final boolean valid, final String expected) {
            if (section.isSet(key) && !valid) {
                LOGGER.warn("gameplay.{} is not {}, using the default", key, expected);
            }
        }

        private void write(final ConfigurationSection section) {
            section.set("disabledRecipes", this.disabledRecipes);
            section.setComments("disabledRecipes", List.of("Datapack recipes removed by full id, * matches any text, an empty list keeps them all", "Recipes added by plugins are not affected", "A change needs a restart or a data reload with /minecraft:reload"));
            section.set("disableVanillaAdvancements", this.disableVanillaAdvancements);
            section.setComments("disableVanillaAdvancements", List.of("Removes the vanilla advancement tabs, advancements that unlock recipes stay", "A change needs a restart or a data reload with /minecraft:reload"));
            section.set("disableEnchantingTable", this.disableEnchantingTable);
            section.setComments("disableEnchantingTable", List.of("Using an enchanting table does nothing, plugins can still open its menu"));
            section.set("disableWitherSummoning", this.disableWitherSummoning);
            section.setComments("disableWitherSummoning", List.of("Building a wither does not spawn it, spawn eggs, commands and plugins still do"));
        }
    }

    public record StripLighting(boolean enabled, List<String> worlds, int shadowLight, int fadeBlocks, boolean clientRoof, int stripWidth, int stripHeight, int firstStrip, int lastStrip) {
        private static final int MIN_FADE_BLOCKS = 16;

        private static StripLighting read(final @Nullable ConfigurationSection section) {
            final ConfigurationSection config = section == null ? new YamlConfiguration() : section;
            final int firstStrip = config.getInt("firstStrip", 0);
            return new StripLighting(
                config.getBoolean("enabled", false),
                config.isList("worlds") ? List.copyOf(config.getStringList("worlds")) : List.of("world"),
                Math.clamp(config.getInt("shadowLight", 0), 0, 15),
                Math.max(MIN_FADE_BLOCKS, config.getInt("fadeBlocks", 240)),
                config.getBoolean("clientRoof", true),
                Math.max(16, config.getInt("stripWidth", 16384)),
                Math.max(1, config.getInt("stripHeight", 480)),
                firstStrip,
                Math.max(firstStrip, config.getInt("lastStrip", 19))
            );
        }

        private void write(final ConfigurationSection section) {
            section.set("enabled", this.enabled);
            section.setComments("enabled", List.of("Strips cast shadows on the ones below, which fade back to full daylight further down", "Change it live with /cartridge light on and off"));
            section.set("worlds", this.worlds);
            section.set("shadowLight", this.shadowLight);
            section.setComments("shadowLight", List.of("Sky light of open air in full shadow, 0 to 15"));
            section.set("fadeBlocks", this.fadeBlocks);
            section.setComments("fadeBlocks", List.of("Blocks the fade takes to get from shadowLight at the top of a strip back to 15"));
            section.set("clientRoof", this.clientRoof);
            section.setComments("clientRoof", List.of("Tells clients which columns are shaded, without it their light flashes around changed blocks until the server corrects it"));
            section.set("stripWidth", this.stripWidth);
            section.setComments("stripWidth", List.of("Blocks between a strip and the one below it on the x axis, strip 0 is centered on x 0"));
            section.set("stripHeight", this.stripHeight);
            section.setComments("stripHeight", List.of("Blocks of depth each strip adds, the rest of the world height overlaps with the strip above"));
            section.set("firstStrip", this.firstStrip);
            section.setComments("firstStrip", List.of("The strip with the real sky, strips outside firstStrip to lastStrip keep normal light"));
            section.set("lastStrip", this.lastStrip);
        }
    }

    public static final class Performance {
        public final boolean optimizeRandomTick;
        public final boolean optimizeMobDespawn;
        public final int ticketExpiryInterval;
        public final boolean inactiveDistantOrbs;
        public final boolean cacheFluidCheckChunk;
        public final boolean fastPushableCheck;
        public final boolean disableRaids;
        public final boolean fastChunkPacketWrite;
        public final boolean shareEncodedChunkSections;
        public final boolean skipInsideBlockChecksWithoutEffects;
        public final boolean nearbyPlayerLookup;
        public final boolean nearbyPlayerBroadcast;
        public final List<String> noRandomTickBlocks;
        public final boolean skipZeroMovement;
        public final boolean optimizeGoalSelector;
        public final boolean disableRavagerVanillaBehaviour;
        public final boolean fastActivationRange;
        public final int inWallCheckInterval;
        public final boolean skipUnusedSpawnState;
        public final boolean cacheDespawnDistance;
        public final boolean sectionCellMasks;
        public final boolean asyncProtocolSwitch;
        public final boolean batchRecipeUnlockTriggers;
        public final boolean cacheRegistrySync;
        public final boolean lazyPacketSends;
        public final boolean inactiveIdleMobs;
        public final boolean cacheDryFluidChecks;
        public final boolean skipRestingMobMoves;
        public final int idlePushCheckInterval;
        public final boolean skipInertWaterAndTripwireCells;
        public final boolean mirrorEntityDataFields;
        public final boolean cacheMaxStackSize;
        public final boolean skipIdleFrostChecks;
        public final boolean pushCandidateLists;
        public final List<String> neverPushableClasses;
        public final boolean fastBlockEntityTickGate;
        public final boolean cacheTickerBlockState;
        public final boolean cacheHopperLookups;
        public final boolean sleepIdleBlockEntities;
        public final boolean verifyBlockEntityFastPaths;
        public final boolean indexInventoryChangeTriggers;
        public final AsyncEntityTracker asyncEntityTracker;

        private Performance(final @Nullable ConfigurationSection section) {
            this.asyncEntityTracker = new AsyncEntityTracker(section == null ? null : section.getConfigurationSection("asyncEntityTracker"));
            this.optimizeRandomTick = section != null && section.getBoolean("optimizeRandomTick", false);
            this.optimizeMobDespawn = section != null && section.getBoolean("optimizeMobDespawn", false);
            this.ticketExpiryInterval = section == null ? 1 : Math.max(1, section.getInt("ticketExpiryInterval", 1));
            this.inactiveDistantOrbs = section != null && section.getBoolean("inactiveDistantOrbs", false);
            this.cacheFluidCheckChunk = section != null && section.getBoolean("cacheFluidCheckChunk", false);
            this.fastPushableCheck = section != null && section.getBoolean("fastPushableCheck", false);
            this.disableRaids = section != null && section.getBoolean("disableRaids", false);
            this.fastChunkPacketWrite = section != null && section.getBoolean("fastChunkPacketWrite", false);
            this.shareEncodedChunkSections = section != null && section.getBoolean("shareEncodedChunkSections", false);
            this.skipInsideBlockChecksWithoutEffects = section != null && section.getBoolean("skipInsideBlockChecksWithoutEffects", false);
            this.nearbyPlayerLookup = section != null && section.getBoolean("nearbyPlayerLookup", false);
            this.nearbyPlayerBroadcast = section != null && section.getBoolean("nearbyPlayerBroadcast", false);
            this.noRandomTickBlocks = section == null ? List.of() : List.copyOf(section.getStringList("noRandomTickBlocks"));
            this.skipZeroMovement = section != null && section.getBoolean("skipZeroMovement", false);
            this.optimizeGoalSelector = section != null && section.getBoolean("optimizeGoalSelector", false);
            this.disableRavagerVanillaBehaviour = section != null && section.getBoolean("disableRavagerVanillaBehaviour", false);
            this.fastActivationRange = section != null && section.getBoolean("fastActivationRange", false);
            this.inWallCheckInterval = section == null ? 1 : Math.max(1, section.getInt("inWallCheckInterval", 1));
            this.skipUnusedSpawnState = section != null && section.getBoolean("skipUnusedSpawnState", false);
            this.cacheDespawnDistance = section != null && section.getBoolean("cacheDespawnDistance", false);
            this.sectionCellMasks = section != null && section.getBoolean("sectionCellMasks", false);
            this.asyncProtocolSwitch = section != null && section.getBoolean("asyncProtocolSwitch", false);
            this.batchRecipeUnlockTriggers = section != null && section.getBoolean("batchRecipeUnlockTriggers", false);
            this.cacheRegistrySync = section != null && section.getBoolean("cacheRegistrySync", false);
            this.lazyPacketSends = section != null && section.getBoolean("lazyPacketSends", false);
            this.inactiveIdleMobs = section != null && section.getBoolean("inactiveIdleMobs", false);
            this.cacheDryFluidChecks = section != null && section.getBoolean("cacheDryFluidChecks", false);
            this.skipRestingMobMoves = section != null && section.getBoolean("skipRestingMobMoves", false);
            this.idlePushCheckInterval = section == null ? 1 : Math.max(1, section.getInt("idlePushCheckInterval", 1));
            this.skipInertWaterAndTripwireCells = section != null && section.getBoolean("skipInertWaterAndTripwireCells", false);
            this.mirrorEntityDataFields = section != null && section.getBoolean("mirrorEntityDataFields", false);
            this.cacheMaxStackSize = section != null && section.getBoolean("cacheMaxStackSize", false);
            this.skipIdleFrostChecks = section != null && section.getBoolean("skipIdleFrostChecks", false);
            this.pushCandidateLists = section != null && section.getBoolean("pushCandidateLists", false);
            this.neverPushableClasses = section == null ? List.of() : List.copyOf(section.getStringList("neverPushableClasses"));
            this.fastBlockEntityTickGate = section != null && section.getBoolean("fastBlockEntityTickGate", false);
            this.cacheTickerBlockState = section != null && section.getBoolean("cacheTickerBlockState", false);
            this.cacheHopperLookups = section != null && section.getBoolean("cacheHopperLookups", false);
            this.sleepIdleBlockEntities = section != null && section.getBoolean("sleepIdleBlockEntities", false);
            this.verifyBlockEntityFastPaths = section != null && section.getBoolean("verifyBlockEntityFastPaths", false);
            this.indexInventoryChangeTriggers = section != null && section.getBoolean("indexInventoryChangeTriggers", false);
        }

        private void warnMissingDependencies() {
            warnIfMissing(this.cacheDespawnDistance, "cacheDespawnDistance", this.optimizeMobDespawn, "optimizeMobDespawn");
            warnIfMissing(this.shareEncodedChunkSections, "shareEncodedChunkSections", this.fastChunkPacketWrite, "fastChunkPacketWrite");
            warnIfMissing(this.sectionCellMasks, "sectionCellMasks", this.cacheFluidCheckChunk || this.skipInsideBlockChecksWithoutEffects, "cacheFluidCheckChunk or skipInsideBlockChecksWithoutEffects");
            warnIfMissing(this.cacheDryFluidChecks, "cacheDryFluidChecks", this.cacheFluidCheckChunk && this.sectionCellMasks, "cacheFluidCheckChunk and performance.sectionCellMasks");
            warnIfMissing(this.skipInertWaterAndTripwireCells, "skipInertWaterAndTripwireCells", this.skipInsideBlockChecksWithoutEffects && this.sectionCellMasks, "skipInsideBlockChecksWithoutEffects and performance.sectionCellMasks");
        }

        private static void warnIfMissing(final boolean enabled, final String key, final boolean dependency, final String dependencyKey) {
            if (enabled && !dependency) {
                LOGGER.warn("performance.{} does nothing without performance.{}", key, dependencyKey);
            }
        }

        private void write(final ConfigurationSection section) {
            section.set("optimizeRandomTick", this.optimizeRandomTick);
            section.setComments("optimizeRandomTick", List.of("Random ticks pick a quarter of the ticking chunks each tick at four times the rate and sample ticking blocks directly", "The expected tick rate per block is unchanged, but ticks within a chunk come in bursts"));
            section.set("optimizeMobDespawn", this.optimizeMobDespawn);
            section.setComments("optimizeMobDespawn", List.of("Mob despawn checks find the nearest player through a k-d tree built once per tick instead of scanning every player", "Player positions are taken before entity ticking, so a player moved by an entity tick counts at their old position for the rest of that tick"));
            section.set("ticketExpiryInterval", this.ticketExpiryInterval);
            section.setComments("ticketExpiryInterval", List.of("Timed chunk tickets are counted down every this many ticks instead of every tick", "A timed ticket then lasts up to twice this many ticks minus two longer, never shorter"));
            section.set("inactiveDistantOrbs", this.inactiveDistantOrbs);
            section.setComments("inactiveDistantOrbs", List.of("XP orbs that follow no player go inactive outside the misc activation range like other entities, and still age and despawn on time", "They stop drifting and merging until a player comes near, keep misc activation range at 8 or more so orbs a player could attract stay active"));
            section.set("cacheFluidCheckChunk", this.cacheFluidCheckChunk);
            section.setComments("cacheFluidCheckChunk", List.of("Entity fluid checks reuse the chunk they looked at last instead of looking it up every tick"));
            section.set("fastPushableCheck", this.fastPushableCheck);
            section.setComments("fastPushableCheck", List.of("Pushing checks read the chunk status the entity already stores instead of looking up its chunk holder"));
            section.set("disableRaids", this.disableRaids);
            section.setComments("disableRaids", List.of("No raid can start or keep running in any world whatever the raids gamerule says, and raider mobs skip their raid join checks"));
            section.set("fastChunkPacketWrite", this.fastChunkPacketWrite);
            section.setComments("fastChunkPacketWrite", List.of("Chunk packets write block data in bulk into a reused buffer instead of sizing it first and writing it one long at a time", "The section bytes are unchanged, heightmaps are written in a fixed order, and chunks with Anti-Xray keep the old path"));
            section.set("shareEncodedChunkSections", this.shareEncodedChunkSections);
            section.setComments("shareEncodedChunkSections", List.of("Needs fastChunkPacketWrite", "Players who are sent the same unchanged chunk within 5 seconds share its encoded blocks and biomes instead of encoding them once per player, light and block entities are still read for every player", "A plugin writing section storage directly, without marking the chunk unsaved, is seen up to 5 seconds late"));
            section.set("skipInsideBlockChecksWithoutEffects", this.skipInsideBlockChecksWithoutEffects);
            section.setComments("skipInsideBlockChecksWithoutEffects", List.of("Entity inside block checks are skipped when every chunk section they could touch holds no fluid and no block that reacts to entities inside it", "Players only skip while each of their enter_block advancement criteria names blocks that always stop the skip"));
            section.set("nearbyPlayerLookup", this.nearbyPlayerLookup);
            section.setComments("nearbyPlayerLookup", List.of("Nearest player lookups with a range of up to 144 blocks only look at players tracked in nearby chunks instead of every player in the world", "When two players are at exactly the same distance a different one of them can be picked"));
            section.set("nearbyPlayerBroadcast", this.nearbyPlayerBroadcast);
            section.setComments("nearbyPlayerBroadcast", List.of("Sounds and other packets sent to players within a range of up to 144 blocks only look at players tracked in nearby chunks instead of every online player", "The same players get the same packets, only the order in which players are visited differs", "A broadcast from another thread visits every player as before"));
            section.set("noRandomTickBlocks", this.noRandomTickBlocks);
            section.setComments("noRandomTickBlocks", List.of("Blocks that never random tick, for example minecraft:grass_block and minecraft:mycelium to stop grass spreading and dying, bonemeal still works", "Read at startup only, a change needs a restart"));
            section.set("skipZeroMovement", this.skipZeroMovement);
            section.setComments("skipZeroMovement", List.of("Entity moves with a zero delta and an unchanged bounding box skip collision, and only reset the collision and ground flags as a zero move would"));
            section.set("optimizeGoalSelector", this.optimizeGoalSelector);
            section.setComments("optimizeGoalSelector", List.of("Mob goals are kept sorted by priority and picked with flag bitmasks, goals of equal priority keep their order", "A lower priority goal is no longer started and then replaced by a higher one in the same tick, so it skips that start and stop and its canUse call", "Applies to mobs created after it is turned on"));
            section.set("disableRavagerVanillaBehaviour", this.disableRavagerVanillaBehaviour);
            section.setComments("disableRavagerVanillaBehaviour", List.of("Ravagers keep the movement speed they were given instead of easing it toward 0.3 every tick, do not break leaves or jump when they bump into blocks, and a shield block no longer stuns them or makes them roar"));
            section.set("fastActivationRange", this.fastActivationRange);
            section.setComments("fastActivationRange", List.of("Entity activation looks up nearby players in a grid once per ticking entity instead of collecting every entity around each player, with the same result"));
            section.set("inWallCheckInterval", this.inWallCheckInterval);
            section.setComments("inWallCheckInterval", List.of("Suffocation is checked every this many ticks instead of every tick, and only when the entity could take the damage", "Suffocation damage can land up to this many ticks later, 1 keeps the vanilla check"));
            section.set("skipUnusedSpawnState", this.skipUnusedSpawnState);
            section.setComments("skipUnusedSpawnState", List.of("Vanilla mob counting for natural spawning is skipped on ticks where natural spawning cannot run, the mobcaps command then shows no counts for that world"));
            section.set("cacheDespawnDistance", this.cacheDespawnDistance);
            section.setComments("cacheDespawnDistance", List.of("Needs optimizeMobDespawn", "Despawn checks skip the nearest player lookup while the mob and every player have moved too little since the last lookup to cross a despawn range", "Despawns, the despawn roll and the no action timer stay the same"));
            section.set("sectionCellMasks", this.sectionCellMasks);
            section.setComments("sectionCellMasks", List.of("Needs cacheFluidCheckChunk or skipInsideBlockChecksWithoutEffects, and speeds up whichever of them is on", "Entity fluid checks and skipInsideBlockChecksWithoutEffects look at which 4x4x4 block cells of a chunk section hold fluid or blocks with inside effects instead of the whole section, with the same result"));
            section.set("asyncProtocolSwitch", this.asyncProtocolSwitch);
            section.setComments("asyncProtocolSwitch", List.of("The main thread no longer waits for a connection's netty thread when a joining player switches between login, configuration and play", "A failed switch closes the connection instead of throwing on the main thread"));
            section.set("batchRecipeUnlockTriggers", this.batchRecipeUnlockTriggers);
            section.setComments("batchRecipeUnlockTriggers", List.of("Unlocking many recipes at once checks each recipe advancement criterion once against all of them instead of once per recipe", "The criteria are awarded after every recipe in the batch has been added instead of in between"));
            section.set("cacheRegistrySync", this.cacheRegistrySync);
            section.setComments("cacheRegistrySync", List.of("Joining players reuse the registry data packets built for the previous player with the same known packs instead of encoding every registry again", "Biome previews rebuild them, tags are still encoded for every player"));
            section.set("lazyPacketSends", this.lazyPacketSends);
            section.setComments("lazyPacketSends", List.of("Packets sent without a flush, which is every packet the tick sends to a player in play, are queued on the player's network thread without waking it", "The thread picks them up in the same order when the end of tick flush wakes it or when it is awake anyway"));
            section.set("inactiveIdleMobs", this.inactiveIdleMobs);
            section.setComments("inactiveIdleMobs", List.of("Mobs that hover or fly and mobs walking on the ground can go inactive outside their activation range, where vanilla keeps them active for not being on the ground or for moving", "Effects that are infinite, last over 20 minutes or are Invisibility no longer keep a mob active"));
            section.set("cacheDryFluidChecks", this.cacheDryFluidChecks);
            section.setComments("cacheDryFluidChecks", List.of("Needs cacheFluidCheckChunk and sectionCellMasks", "An entity whose last fluid check found no fluid skips the chunk lookups while it stays in the same chunk section and no fluid block in that section changed", "A plugin that replaces section objects or writes palette storage directly is seen up to 20 ticks late"));
            section.set("skipRestingMobMoves", this.skipRestingMobMoves);
            section.setComments("skipRestingMobMoves", List.of("Ground mobs standing still on a block skip the collision, supporting block and block friction lookups of their move while their box, velocity and supporting block stay the same, and redo the full move at least every 20 ticks", "Mobs that can fly or have no gravity keep the vanilla move", "Another block changing under a resting mob, or a fluid placed into it during the same tick, is seen up to 20 ticks or 1 tick late"));
            section.set("idlePushCheckInterval", this.idlePushCheckInterval);
            section.setComments("idlePushCheckInterval", List.of("Ground mobs that have not moved since their last push check found nothing to push look again every this many ticks instead of every tick, 1 keeps the vanilla check", "A mob that walks into one of them still pushes both, so the resting mob only misses its own half of the first push, and one moved in by a plugin or carried by something that does not push is pushed up to this many ticks later", "Mobs that can fly or have no gravity check every tick"));
            section.set("skipInertWaterAndTripwireCells", this.skipInertWaterAndTripwireCells);
            section.setComments("skipInertWaterAndTripwireCells", List.of("Needs skipInsideBlockChecksWithoutEffects and sectionCellMasks", "Non player entities that are not burning also skip the inside block check next to water, whose only effect is putting out fire, and next to tripwire while tripwire updates are disabled and no tripwire state fires EntityInsideBlockEvent, with the same result", "Entity classes that override collidedWithFluid or the fire tick methods keep the full check near water"));
            section.set("mirrorEntityDataFields", this.mirrorEntityDataFields);
            section.setComments("mirrorEntityDataFields", List.of("Health, no gravity and the shared entity flags are read from a plain field that every entity data write keeps in step, instead of from the entity data, with the same result"));
            section.set("cacheMaxStackSize", this.cacheMaxStackSize);
            section.setComments("cacheMaxStackSize", List.of("Item stacks remember their max stack size until one of their components changes, instead of looking it up in the components on every call, with the same result"));
            section.set("skipIdleFrostChecks", this.skipIdleFrostChecks);
            section.setComments("skipIdleFrostChecks", List.of("Entities that are not freezing and have no powder snow slowdown of their own skip the slowdown checks and the block read below them", "A minecraft:powder_snow movement speed modifier added by a command or a plugin is then only removed while the entity is freezing"));
            section.set("pushCandidateLists", this.pushCandidateLists);
            section.setComments("pushCandidateLists", List.of("Entity pushing only looks at entities whose class can be pushable, so items, XP orbs, displays and other entities that never push are left out of the scan, with the same result"));
            section.set("neverPushableClasses", this.neverPushableClasses);
            section.setComments("neverPushableClasses", List.of("Plugin entity classes, by exact class name, that are never pushable although they override isPushable, such as com.ticxo.modelengine.v26_3.entity.hitbox.HitboxEntityImpl", "Read at startup only, a change needs a restart"));
            section.set("fastBlockEntityTickGate", this.fastBlockEntityTickGate);
            section.setComments("fastBlockEntityTickGate", List.of("Block entity tickers check their own chunk holder, cached position, cached world border and a per block type lookup instead of the chunk map and block set lookups before each tick, with the same result"));
            section.set("cacheTickerBlockState", this.cacheTickerBlockState);
            section.setComments("cacheTickerBlockState", List.of("Block entity tickers reuse the block state they read last tick while their chunk section has not changed, with the same result", "A plugin writing section storage directly, without going through the section or its palette, is not seen"));
            section.set("cacheHopperLookups", this.cacheHopperLookups);
            section.setComments("cacheHopperLookups", List.of("Hoppers reuse the block state and container block entity they found above and in front of them while that chunk section has not changed and the block entity is not removed, with the same result", "Composters and minecarts are looked up every time", "A plugin writing section storage directly, without going through the section or its palette, is not seen"));
            section.set("sleepIdleBlockEntities", this.sleepIdleBlockEntities);
            section.setComments("sleepIdleBlockEntities", List.of("Furnaces, blast furnaces and smokers that are out of fuel with nothing cooking and an empty input or fuel slot, campfires with no food and empty beehives stop ticking until their items, data or block change", "A plugin holding an old Bukkit mirror of a furnace slot stack and changing its amount in place does not wake the furnace"));
            section.set("verifyBlockEntityFastPaths", this.verifyBlockEntityFastPaths);
            section.setComments("verifyBlockEntityFastPaths", List.of("Debug only, costs time", "Checks fastBlockEntityTickGate, cacheTickerBlockState, cacheHopperLookups and sleepIdleBlockEntities against the vanilla answer every tick, logs a missed wake or fast path mismatch line at most once a minute per position and uses the vanilla answer"));
            section.set("indexInventoryChangeTriggers", this.indexInventoryChangeTriggers);
            section.setComments("indexInventoryChangeTriggers", List.of("Inventory change advancement triggers only test criteria that can match the changed item"));
            this.asyncEntityTracker.write(section.createSection("asyncEntityTracker"));
            section.setComments("asyncEntityTracker", List.of(
                "Splits entity tracking and movement packet work across worker threads",
                "Entities with plugin-replaced trackers or plugin-defined entity classes stay on the main thread"
            ));
        }
    }

    public static final class AsyncEntityTracker {
        public final boolean enabled;
        public final int threads;
        public final int minEntities;
        public final boolean mainThreadWorks;
        public final boolean staggerVisibility;
        public final boolean batchSends;
        public final Set<String> offMainClasses;

        private AsyncEntityTracker(final @Nullable ConfigurationSection section) {
            this.enabled = section != null && section.getBoolean("enabled", false);
            this.threads = section == null ? 0 : Math.max(0, section.getInt("threads", 0));
            this.minEntities = section == null ? 64 : Math.max(0, section.getInt("minEntities", 64));
            this.mainThreadWorks = section != null && section.getBoolean("mainThreadWorks", false);
            this.staggerVisibility = section != null && section.getBoolean("staggerVisibility", false);
            this.batchSends = section != null && section.getBoolean("batchSends", false);
            this.offMainClasses = section == null ? Set.of() : Set.copyOf(section.getStringList("offMainClasses"));
        }

        // availableProcessors follows the calling thread's CPU affinity, so it is read once before anything can pin the main thread
        private static final int AUTO_THREADS = Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() / 2));

        public int resolvedThreads() {
            return this.threads > 0 ? this.threads : AUTO_THREADS;
        }

        private void write(final ConfigurationSection section) {
            section.set("enabled", this.enabled);
            section.set("threads", this.threads);
            section.setComments("threads", List.of("Worker thread count, 0 picks half the cores available at startup, capped at 4"));
            section.set("minEntities", this.minEntities);
            section.setComments("minEntities", List.of("Worlds with fewer tracked entities than this are tracked on the main thread"));
            section.set("mainThreadWorks", this.mainThreadWorks);
            section.setComments("mainThreadWorks", List.of("The main thread takes entity batches alongside the workers instead of waiting for them", "Entities it takes send their attribute changes right away instead of after the pass"));
            section.set("staggerVisibility", this.staggerVisibility);
            section.setComments("staggerVisibility", List.of("Each entity checks which players can see it every second tick, half of the entities per tick, instead of every tick", "An entity can appear or disappear one tick late at the edge of its tracking range or after its chunk is sent", "New entities and entities whose chunk gained or lost a nearby player are still checked at once, and movement and data packets are sent every tick"));
            section.set("batchSends", this.batchSends);
            section.setComments("batchSends", List.of("Each tracker thread collects its packets per player and hands them to the player's network thread in one go at the end of the pass instead of one by one", "The packets about one entity keep their order"));
            section.set("offMainClasses", List.copyOf(this.offMainClasses));
            section.setComments("offMainClasses", List.of("Plugin entity classes, by exact class name, that are tracked on the workers like vanilla ones", "Only list classes whose overrides of vanilla entity methods are safe to call from another thread, such as ModelEngine's HitboxEntityImpl"));
        }
    }

    public static final class DoubleDoors {
        public final boolean synchronize;

        private DoubleDoors(final @Nullable ConfigurationSection section) {
            this.synchronize = section != null && section.getBoolean("synchronize", false);
        }

        private void write(final ConfigurationSection section) {
            section.set("synchronize", this.synchronize);
            section.setComments("synchronize", List.of("Opening or closing one door of a double door by hand does the same to the other"));
        }
    }
}
