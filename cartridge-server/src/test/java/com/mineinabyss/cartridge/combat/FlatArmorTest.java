package com.mineinabyss.cartridge.combat;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.mineinabyss.cartridge.config.CartridgeGlobalConfig;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.bukkit.support.environment.Normal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

@Normal
class FlatArmorTest {

    @TempDir
    Path configDir;

    private void load(final String yaml) throws IOException {
        Files.writeString(this.configDir.resolve("cartridge-global.yml"), yaml);
        CartridgeGlobalConfig.init(this.configDir);
    }

    @AfterEach
    void reset() throws IOException {
        this.load("");
    }

    private static float total(final float first, final float second, final float armor) {
        return FlatArmor.reduce(first, 0.0F, armor) + FlatArmor.reduce(second - first, first, armor);
    }

    @Test
    void strongerHitAddsUpToItsOwnDamage() throws IOException {
        this.load("");
        assertEquals(22.0F, total(10.0F, 30.0F, 8.0F));
        assertEquals(10.0F, total(25.0F, 30.0F, 20.0F));
        assertEquals(1.0F, total(7.0F, 9.0F, 20.0F));
    }

    @Test
    void toggleOffAppliesArmorToEveryHit() throws IOException {
        this.load("combat:\n  applyArmorOnceDuringIFrames: false\n");
        assertEquals(14.0F, total(10.0F, 30.0F, 8.0F));
        assertEquals(6.0F, total(25.0F, 30.0F, 20.0F));
        assertEquals(2.0F, total(7.0F, 9.0F, 20.0F));
    }

    @Test
    void hitsOutsideIFramesIgnoreTheToggle() throws IOException {
        for (final boolean once : new boolean[]{true, false}) {
            this.load("combat:\n  applyArmorOnceDuringIFrames: " + once + "\n");
            assertEquals(22.0F, FlatArmor.reduce(30.0F, 0.0F, 8.0F));
            assertEquals(1.0F, FlatArmor.reduce(5.0F, 0.0F, 20.0F));
            assertEquals(0.5F, FlatArmor.reduce(0.5F, 0.0F, 20.0F));
        }
    }
}
