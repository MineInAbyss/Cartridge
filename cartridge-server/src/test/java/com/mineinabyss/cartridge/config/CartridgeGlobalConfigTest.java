package com.mineinabyss.cartridge.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.support.environment.Normal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

@Normal
class CartridgeGlobalConfigTest {

    @TempDir
    Path configDir;

    @AfterEach
    void reset() throws IOException {
        Files.writeString(this.configDir.resolve("cartridge-global.yml"), "");
        CartridgeGlobalConfig.init(this.configDir);
    }

    private CartridgeGlobalConfig load(final String yaml) throws IOException {
        Files.writeString(this.configDir.resolve("cartridge-global.yml"), yaml);
        CartridgeGlobalConfig.init(this.configDir);
        return CartridgeGlobalConfig.get();
    }

    @Test
    void missingFileIsWrittenWithEveryToggleOff() throws IOException, InvalidConfigurationException {
        final Path file = this.configDir.resolve("cartridge-global.yml");
        Files.deleteIfExists(file);
        CartridgeGlobalConfig.init(this.configDir);

        final YamlConfiguration written = new YamlConfiguration();
        written.loadFromString(Files.readString(file));
        for (final String key : written.getConfigurationSection("performance").getKeys(true)) {
            final Object value = written.get("performance." + key);
            if (value instanceof Boolean enabled) {
                assertFalse(enabled, key);
            }
        }
        assertEquals(1, written.getInt("performance.ticketExpiryInterval"));
        assertEquals(1, written.getInt("performance.inWallCheckInterval"));
        assertEquals(1, written.getInt("performance.idlePushCheckInterval"));
        assertTrue(written.getStringList("performance.neverPushableClasses").isEmpty());
        for (final String key : List.of("fastBlockEntityTickGate", "cacheTickerBlockState", "cacheHopperLookups", "sleepIdleBlockEntities", "verifyBlockEntityFastPaths", "indexInventoryChangeTriggers")) {
            assertTrue(written.isBoolean("performance." + key), key);
            assertFalse(written.getBoolean("performance." + key), key);
        }
    }

    @Test
    void intervalsAreAtLeastOne() throws IOException {
        final CartridgeGlobalConfig config = this.load("performance:\n  ticketExpiryInterval: 0\n  inWallCheckInterval: -5\n  idlePushCheckInterval: 0\n");
        assertEquals(1, config.performance.ticketExpiryInterval);
        assertEquals(1, config.performance.inWallCheckInterval);
        assertEquals(1, config.performance.idlePushCheckInterval);
    }
}
