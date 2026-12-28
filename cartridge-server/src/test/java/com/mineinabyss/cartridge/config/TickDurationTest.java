package com.mineinabyss.cartridge.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.bukkit.support.environment.Normal;
import org.junit.jupiter.api.Test;

@Normal
class TickDurationTest {

    @Test
    void readsEverySuffix() {
        for (final String text : List.of("500ms", "0.5s", "10t", "10", " 510ms ")) {
            assertEquals(10, TickDuration.parse(text).orElseThrow(), text);
        }
        assertEquals(1200, TickDuration.parse("1m").orElseThrow());
        assertEquals(0, TickDuration.parse("0s").orElseThrow());
        assertEquals("0.5s", TickDuration.format(10));
        assertEquals("0.05s", TickDuration.format(1));
        assertEquals("0s", TickDuration.format(0));
        assertEquals("100s", TickDuration.format(2000));
    }

    @Test
    void rejectsOtherText() {
        for (final String text : List.of("", "fast", "-1s", "5x", "s")) {
            assertTrue(TickDuration.parse(text).isEmpty(), text);
        }
    }
}
