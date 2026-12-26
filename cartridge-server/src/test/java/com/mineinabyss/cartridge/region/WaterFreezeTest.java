package com.mineinabyss.cartridge.region;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.bukkit.support.environment.Normal;
import org.junit.jupiter.api.Test;

@Normal
class WaterFreezeTest {

    private static final int REQUIRED = 140;

    @Test
    void staysCompletelyFrozenUntilDefrosted() {
        for (final int time : new int[]{1, 20, 99, 140, 200, 6000}) {
            for (final int start : new int[]{1, 37, 5_000_000}) {
                final WaterFreeze freeze = new WaterFreeze();
                int tick = start;
                int frozen = 0;
                for (int i = 1; i <= time; i++) {
                    frozen = freeze.freeze(frozen, REQUIRED, tick++, time);
                    // The last whole freeze tick can land up to one freeze tick's worth of time early
                    if (i <= time - Math.ceilDiv(time, REQUIRED)) assertTrue(frozen < REQUIRED, time + " ticks from " + start);
                }
                assertEquals(REQUIRED, frozen, time + " ticks from " + start);
                assertFalse(freeze.isDefrosting());

                for (int i = 1; i < time; i++) {
                    frozen = freeze.defrost(frozen, REQUIRED, tick++);
                    assertEquals(REQUIRED, frozen);
                    assertTrue(freeze.isDefrosting());
                }
                assertEquals(0, freeze.defrost(frozen, REQUIRED, tick));
                assertFalse(freeze.isDefrosting());
            }
        }
    }

    @Test
    void partlyFrozenFadesAsFastAsItFroze() {
        final WaterFreeze freeze = new WaterFreeze();
        int frozen = 0;
        for (int tick = 1; tick <= 100; tick++) frozen = freeze.freeze(frozen, REQUIRED, tick, 200);
        assertEquals(70, frozen);
        for (int tick = 101; tick <= 150; tick++) frozen = freeze.defrost(frozen, REQUIRED, tick);
        assertEquals(35, frozen);
        for (int tick = 151; tick <= 200; tick++) frozen = freeze.defrost(frozen, REQUIRED, tick);
        assertEquals(0, frozen);
    }

    @Test
    void returningToTheWaterRestartsTheDefrosting() {
        final WaterFreeze freeze = new WaterFreeze();
        int frozen = freeze.freeze(REQUIRED, REQUIRED, 1, 20);
        for (int tick = 2; tick <= 11; tick++) frozen = freeze.defrost(frozen, REQUIRED, tick);
        assertTrue(freeze.isDefrosting());
        frozen = freeze.freeze(frozen, REQUIRED, 12, 20);
        assertFalse(freeze.isDefrosting());
        for (int tick = 13; tick <= 31; tick++) frozen = freeze.defrost(frozen, REQUIRED, tick);
        assertEquals(REQUIRED, frozen);
        assertEquals(0, freeze.defrost(frozen, REQUIRED, 32));
    }

    @Test
    void readsTheSettingAsADuration() {
        assertEquals(140, RegionSetting.WATER_FREEZE_TIME.convert("7s"));
        assertEquals(140, RegionSetting.WATER_FREEZE_TIME.convert(140));
        assertEquals(0, RegionSetting.WATER_FREEZE_TIME.convert(0));
        assertNull(RegionSetting.WATER_FREEZE_TIME.convert(null));
        assertNull(RegionSetting.WATER_FREEZE_TIME.convert("cold"));
    }
}
