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
        return FlatArmor.reduce(first, 0.0F, armor, 1.0F) + FlatArmor.reduce(second - first, first, armor, 1.0F);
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
            assertEquals(22.0F, FlatArmor.reduce(30.0F, 0.0F, 8.0F, 1.0F));
            assertEquals(1.0F, FlatArmor.reduce(5.0F, 0.0F, 20.0F, 1.0F));
            assertEquals(0.5F, FlatArmor.reduce(0.5F, 0.0F, 20.0F, 1.0F));
        }
    }

    private static float charged(final float full, final float armor, final float strength) {
        final float charge = CartridgeGlobalConfig.get().combat.chargeFactor(strength);
        return FlatArmor.reduce(FlatArmor.beforeArmor(full, armor, charge), 0.0F, armor, charge);
    }

    @Test
    void chargeScalesTheDamageLeftAfterArmor() throws IOException {
        this.load("");
        assertEquals(0.5F, charged(28.0F, 24.0F, 0.0F), 1.0E-4F);
        assertEquals(1.375F, charged(28.0F, 24.0F, 0.5F), 1.0E-4F);
        assertEquals(4.0F, charged(28.0F, 24.0F, 1.0F), 1.0E-4F);
        assertEquals(7.375F, charged(28.0F, 0.0F, 0.5F), 1.0E-4F);
        assertEquals(0.625F, charged(10.0F, 24.0F, 0.5F), 1.0E-4F);
        assertEquals(1.0F, charged(10.0F, 24.0F, 1.0F), 1.0E-4F);
    }

    @Test
    void chargeCurveIsConfigurable() throws IOException {
        this.load("combat:\n  pvpMinChargeDamage: 1\n  pvpChargeExponent: 1\n");
        assertEquals(2.5F, charged(28.0F, 24.0F, 0.5F), 1.0E-4F);
    }

    @Test
    void fullHitDuringIFramesOfAWeakHitAddsUpToTheFullHit() throws IOException {
        this.load("");
        final float charge = CartridgeGlobalConfig.get().combat.chargeFactor(0.5F);
        final float weak = FlatArmor.beforeArmor(28.0F, 24.0F, charge);
        assertEquals(4.0F, FlatArmor.reduce(weak, 0.0F, 24.0F, charge) + FlatArmor.reduce(28.0F - weak, weak, 24.0F, 1.0F), 1.0E-4F);
    }
}
