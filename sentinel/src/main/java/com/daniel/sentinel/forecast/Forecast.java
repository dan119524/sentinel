package com.daniel.sentinel.forecast;

import java.util.OptionalDouble;

public final class Forecast {

    private Forecast() {
    }

    public static OptionalDouble minutesLeft(double lowPoint, double poolSize, double slopePerMinute) {
        if (slopePerMinute <= 0) {
            return OptionalDouble.empty();
        }
        double room = Math.max(0, poolSize - lowPoint);
        return OptionalDouble.of(room / slopePerMinute);
    }
}
