package com.daniel.sentinel.forecast;

import java.time.Duration;
import java.util.OptionalDouble;

public final class Forecast {

    public static final double QUEUE_STRETCH = 1.2;

    private Forecast() {
    }

    public static OptionalDouble minutesLeft(double lowPoint, double poolSize, double slopePerMinute, Duration lag) {
        if (slopePerMinute <= 0) {
            return OptionalDouble.empty();
        }
        double room = Math.max(0, poolSize - lowPoint);
        double lagMinutes = lag.toMillis() / (double) Duration.ofMinutes(1).toMillis();
        return OptionalDouble.of(Math.max(0, room / slopePerMinute - lagMinutes));
    }

    public static OptionalDouble slowQueryMinutesLeft(double averageBusy, double poolSize, double slopePerMinute) {
        OptionalDouble untilFull = minutesLeft(averageBusy, poolSize, slopePerMinute, Duration.ZERO);
        return untilFull.isPresent() ? OptionalDouble.of(untilFull.getAsDouble() * QUEUE_STRETCH) : untilFull;
    }
}
