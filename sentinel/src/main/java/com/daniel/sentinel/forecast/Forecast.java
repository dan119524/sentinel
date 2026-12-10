package com.daniel.sentinel.forecast;

import java.time.Duration;
import java.util.OptionalDouble;

public final class Forecast {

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
}
