package com.daniel.sentinel.forecast;

import java.util.OptionalDouble;

public final class EffectivelyFull {

    public static final double FAILURE_WAIT_SECONDS = 3;

    private EffectivelyFull() {
    }

    public static double at(double poolSize, OptionalDouble connectionsNeeded) {
        double freeNeeded = Math.max(1, Math.ceil(connectionsNeeded.orElse(0)));
        return poolSize - freeNeeded + 1;
    }

    public static boolean contradicted(double target, double poolSize, double lineNow, OptionalDouble worstWaitSeconds) {
        return target < poolSize && lineNow >= target && worstWaitSeconds.orElse(0) < FAILURE_WAIT_SECONDS;
    }
}
