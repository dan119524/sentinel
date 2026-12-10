package com.daniel.sentinel.forecast;

import java.time.Duration;
import java.util.OptionalDouble;

public class WarningTracker {

    public static final int CLEAR_TICKS = 3;

    public enum Event { NONE, STARTED, ACTIVE, CLEARING, CLEARED }

    private final double warnWithinMinutes;
    private boolean active;
    private int clearTicks;

    public WarningTracker(Duration warnWithin) {
        this.warnWithinMinutes = warnWithin.toMillis() / (double) Duration.ofMinutes(1).toMillis();
    }

    public synchronized void resume() {
        active = true;
        clearTicks = 0;
    }

    public synchronized void end() {
        active = false;
        clearTicks = 0;
    }

    public synchronized Event onForecast(OptionalDouble minutesLeft) {
        boolean failureSoon = minutesLeft.isPresent() && minutesLeft.getAsDouble() <= warnWithinMinutes;

        if (failureSoon) {
            clearTicks = 0;
            if (active) {
                return Event.ACTIVE;
            }
            active = true;
            return Event.STARTED;
        }

        if (!active) {
            return Event.NONE;
        }
        clearTicks++;
        if (clearTicks < CLEAR_TICKS) {
            return Event.CLEARING;
        }
        active = false;
        clearTicks = 0;
        return Event.CLEARED;
    }

    public synchronized int clearTicks() {
        return clearTicks;
    }
}
