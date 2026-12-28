package com.mineinabyss.cartridge.combat;

import com.mineinabyss.cartridge.config.CartridgeGlobalConfig;
import java.util.Arrays;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.player.Player;
import org.jspecify.annotations.NullMarked;

@NullMarked
public final class PlayerDamageCooldowns {

    private static final int VANILLA_DURATION = 20;

    private enum Group {
        PLAYERS, ENTITIES, ENVIRONMENT, EFFECTS
    }

    private final int[] ticks = new int[Group.values().length];
    private final float[] lastHurt = new float[Group.values().length];
    private final Player player;
    private float latestLastHurt;

    public PlayerDamageCooldowns(final Player player) {
        this.player = player;
    }

    public static boolean isEffectDamage(final DamageSource source) {
        return source.is(DamageTypes.MAGIC) || source.is(DamageTypes.INDIRECT_MAGIC) || source.is(DamageTypes.WITHER);
    }

    private Group groupOf(final DamageSource source) {
        if (isEffectDamage(source)) return Group.EFFECTS;
        // Self damage must not start the timer for other players, or shooting yourself would block their hits
        if (source.getEntity() == this.player) return Group.ENVIRONMENT;
        if (source.getEntity() instanceof Player) return Group.PLAYERS;
        return source.getEntity() != null || source.getDirectEntity() != null ? Group.ENTITIES : Group.ENVIRONMENT;
    }

    public void tick() {
        for (int i = 0; i < this.ticks.length; i++) {
            if (this.ticks[i] > 0) this.ticks[i]--;
        }
    }

    public int ticks(final DamageSource source) {
        return this.ticks[this.groupOf(source).ordinal()];
    }

    public void setTicks(final DamageSource source, final int ticks) {
        this.ticks[this.groupOf(source).ordinal()] = ticks;
    }

    public float lastHurt(final DamageSource source) {
        return this.lastHurt[this.groupOf(source).ordinal()];
    }

    public void setLastHurt(final DamageSource source, final float damage) {
        this.lastHurt[this.groupOf(source).ordinal()] = damage;
        this.latestLastHurt = damage;
    }

    public int longestTicks() {
        return Arrays.stream(this.ticks).max().orElse(0);
    }

    public void setAllTicks(final int ticks) {
        Arrays.fill(this.ticks, ticks);
    }

    public float latestLastHurt() {
        return this.latestLastHurt;
    }

    public void setAllLastHurt(final float damage) {
        Arrays.fill(this.lastHurt, damage);
        this.latestLastHurt = damage;
    }

    // Hits are only blocked while more than half of the invulnerable duration is left, so the configured ticks go on top of that half.
    // A duration changed by a plugin wins over the config
    public int duration(final DamageSource source, final int invulnerableDuration) {
        if (invulnerableDuration != VANILLA_DURATION) return invulnerableDuration;
        final CartridgeGlobalConfig.IFrames iFrames = CartridgeGlobalConfig.get().combat.playerIFrames;
        return invulnerableDuration / 2 + switch (this.groupOf(source)) {
            case PLAYERS -> iFrames.fromPlayers;
            case ENTITIES -> iFrames.fromEntities;
            case ENVIRONMENT -> iFrames.fromEnvironment;
            case EFFECTS -> iFrames.fromEffects;
        };
    }
}
