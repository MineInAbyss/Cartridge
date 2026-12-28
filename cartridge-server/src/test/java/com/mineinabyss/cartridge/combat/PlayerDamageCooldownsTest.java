package com.mineinabyss.cartridge.combat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.mineinabyss.cartridge.config.CartridgeGlobalConfig;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.bukkit.support.environment.Normal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

@Normal
class PlayerDamageCooldownsTest {

    private static final Player VICTIM = mock(Player.class);
    private static final DamageSource SELF = source(VICTIM, mock(Entity.class));
    private static final DamageSource PLAYER = source(mock(Player.class), mock(Entity.class));
    private static final DamageSource MOB = source(mock(Entity.class), mock(Entity.class));
    private static final DamageSource UNOWNED_PROJECTILE = source(null, mock(Entity.class));
    private static final DamageSource LAVA = source(null, null);
    private static final DamageSource POISON = effect(null, DamageTypes.MAGIC);
    private static final DamageSource THROWN_HARMING = effect(mock(Player.class), DamageTypes.INDIRECT_MAGIC);
    private static final DamageSource WITHER = effect(null, DamageTypes.WITHER);

    @TempDir
    Path configDir;

    private final PlayerDamageCooldowns cooldowns = new PlayerDamageCooldowns(VICTIM);

    private static DamageSource source(final Entity attacker, final Entity direct) {
        final DamageSource source = mock(DamageSource.class);
        when(source.getEntity()).thenReturn(attacker);
        when(source.getDirectEntity()).thenReturn(direct);
        return source;
    }

    private static DamageSource effect(final Entity attacker, final ResourceKey<DamageType> type) {
        final DamageSource source = source(attacker, attacker);
        when(source.is(type)).thenReturn(true);
        return source;
    }

    private void load(final String yaml) throws IOException {
        Files.writeString(this.configDir.resolve("cartridge-global.yml"), yaml);
        CartridgeGlobalConfig.init(this.configDir);
    }

    @AfterEach
    void reset() throws IOException {
        this.load("");
    }

    @Test
    void groupsAreSeparate() {
        this.cooldowns.setTicks(MOB, 20);
        this.cooldowns.setLastHurt(MOB, 7.0F);
        this.cooldowns.tick();
        assertEquals(19, this.cooldowns.ticks(MOB));
        assertEquals(19, this.cooldowns.ticks(UNOWNED_PROJECTILE));
        assertEquals(0, this.cooldowns.ticks(PLAYER));
        assertEquals(0, this.cooldowns.ticks(LAVA));
        assertEquals(7.0F, this.cooldowns.lastHurt(UNOWNED_PROJECTILE));
        assertEquals(0.0F, this.cooldowns.lastHurt(PLAYER));
        assertEquals(19, this.cooldowns.longestTicks());
        assertEquals(7.0F, this.cooldowns.latestLastHurt());
    }

    @Test
    void effectsShareATimerThatIsSeparateFromHits() {
        this.cooldowns.setTicks(POISON, 20);
        this.cooldowns.setLastHurt(POISON, 1.0F);
        for (final DamageSource source : List.of(THROWN_HARMING, WITHER)) {
            assertEquals(20, this.cooldowns.ticks(source));
            assertEquals(1.0F, this.cooldowns.lastHurt(source));
        }
        for (final DamageSource source : List.of(PLAYER, MOB, LAVA)) {
            assertEquals(0, this.cooldowns.ticks(source));
        }
    }

    @Test
    void selfDamageCountsAsEnvironment() {
        this.cooldowns.setTicks(SELF, 20);
        assertEquals(0, this.cooldowns.ticks(PLAYER));
        assertEquals(20, this.cooldowns.ticks(LAVA));
    }

    @Test
    void pluginValuesApplyToEveryGroup() {
        this.cooldowns.setAllTicks(15);
        this.cooldowns.setAllLastHurt(3.0F);
        for (final DamageSource source : List.of(PLAYER, MOB, LAVA)) {
            assertEquals(15, this.cooldowns.ticks(source));
            assertEquals(3.0F, this.cooldowns.lastHurt(source));
        }
        assertEquals(3.0F, this.cooldowns.latestLastHurt());
    }

    @Test
    void defaultsMatchVanilla() throws IOException {
        this.load("");
        for (final DamageSource source : List.of(PLAYER, MOB, LAVA)) {
            assertEquals(20, this.cooldowns.duration(source, 20));
        }
        assertEquals(9.0F, CartridgeGlobalConfig.get().combat.critDamage(7.0F, true));
        assertEquals(10.5F, CartridgeGlobalConfig.get().combat.critDamage(7.0F, false));
    }

    @Test
    void configuredValuesApplyUnlessAPluginChangedTheDuration() throws IOException {
        this.load("combat:\n  pvpCritBonus: 3.5\n  pveCritMultiplier: 2\n  playerIFrames:\n    fromPlayers: 200ms\n    fromEntities: 0s\n    fromEnvironment: soon\n    fromEffects: 1s\n");
        assertEquals(14, this.cooldowns.duration(PLAYER, 20));
        assertEquals(10, this.cooldowns.duration(MOB, 20));
        assertEquals(20, this.cooldowns.duration(LAVA, 20));
        assertEquals(30, this.cooldowns.duration(POISON, 20));
        assertEquals(30, this.cooldowns.duration(PLAYER, 30));
        assertEquals(10.5F, CartridgeGlobalConfig.get().combat.critDamage(7.0F, true));
        assertEquals(14.0F, CartridgeGlobalConfig.get().combat.critDamage(7.0F, false));
    }
}
