package com.daniel.sentinel.diagnosis;

import java.time.Duration;
import java.time.Instant;
import java.util.OptionalDouble;

public class FrozenNormal {

    public static final double MAX_TIMES_HISTORY = 3;

    private final Duration keepAfterSlowdown;
    private OptionalDouble frozen = OptionalDouble.empty();
    private Instant slowdownEndedAt;

    public FrozenNormal(Duration keepAfterSlowdown) {
        this.keepAfterSlowdown = keepAfterSlowdown;
    }

    public boolean isFrozen() {
        return frozen.isPresent();
    }

    public OptionalDouble frozenValue() {
        return frozen;
    }

    public OptionalDouble normal(Instant now, OptionalDouble measured) {
        if (frozen.isPresent() && slowdownEndedAt != null
                && !now.isBefore(slowdownEndedAt.plus(keepAfterSlowdown))) {
            frozen = OptionalDouble.empty();
            slowdownEndedAt = null;
        }
        return frozen.isPresent() ? frozen : measured;
    }

    public boolean restore(Instant now, OptionalDouble measured, OptionalDouble history) {
        if (frozen.isPresent() || measured.isEmpty() || history.isEmpty() || history.getAsDouble() <= 0
                || measured.getAsDouble() <= MAX_TIMES_HISTORY * history.getAsDouble()) {
            return false;
        }
        frozen = history;
        slowdownEndedAt = now;
        return true;
    }

    public void onTick(Instant now, Problem problem, double normalUsed, OptionalDouble history) {
        if (problem == Problem.SLOW_QUERIES) {
            if (frozen.isEmpty() && !Double.isNaN(normalUsed)) {
                frozen = OptionalDouble.of(believable(normalUsed, history));
            }
            slowdownEndedAt = null;
        } else if (problem == Problem.LEAK && frozen.isPresent() && slowdownEndedAt == null) {
            slowdownEndedAt = now;
        }
    }

    private static double believable(double normalUsed, OptionalDouble history) {
        if (history.isPresent() && history.getAsDouble() > 0
                && normalUsed > MAX_TIMES_HISTORY * history.getAsDouble()) {
            return history.getAsDouble();
        }
        return normalUsed;
    }
}
