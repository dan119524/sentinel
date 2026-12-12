package com.daniel.sentinel.forecast;

import java.util.OptionalDouble;

public final class EffectivelyFull {

    private EffectivelyFull() {
    }

    public static double at(double poolSize, OptionalDouble connectionsNeeded) {
        double freeNeeded = Math.max(1, Math.ceil(connectionsNeeded.orElse(0)));
        return poolSize - freeNeeded + 1;
    }
}
