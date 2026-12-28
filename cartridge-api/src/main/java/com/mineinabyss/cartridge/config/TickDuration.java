package com.mineinabyss.cartridge.config;

import java.math.BigDecimal;
import java.util.OptionalInt;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.NullMarked;

@NullMarked
public final class TickDuration {

    private static final Pattern FORMAT = Pattern.compile("(\\d+(?:\\.\\d+)?)(ms|t|s|m)?");

    private TickDuration() {}

    /**
     * Uses the suffixes of Idofront's DurationSerializer, a plain number counts as ticks.
     * Rounds to the nearest tick, empty when the text is not a duration
     */
    public static OptionalInt parse(final String text) {
        final Matcher matcher = FORMAT.matcher(text.trim());
        if (!matcher.matches()) return OptionalInt.empty();
        final double value = Double.parseDouble(matcher.group(1));
        final double ticks = switch (matcher.group(2)) {
            case "ms" -> value / 50.0;
            case "s" -> value * 20.0;
            case "m" -> value * 1200.0;
            case null, default -> value;
        };
        // Bounded so callers can add to the result without overflowing
        return OptionalInt.of((int) Math.min(Math.round(ticks), Integer.MAX_VALUE / 2));
    }

    public static String format(final int ticks) {
        return BigDecimal.valueOf(ticks * 5L, 2).stripTrailingZeros().toPlainString() + "s";
    }
}
