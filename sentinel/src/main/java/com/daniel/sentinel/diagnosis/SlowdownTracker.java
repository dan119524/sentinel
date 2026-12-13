package com.daniel.sentinel.diagnosis;

import java.time.Duration;
import java.time.Instant;

public class SlowdownTracker {

    public enum Event {
        NONE,
        STARTED,
        ACTIVE,
        ENDED
    }

    private final Duration timeLimit;
    private Instant slowSince;
    private boolean reported;

    public SlowdownTracker(Duration timeLimit) {
        this.timeLimit = timeLimit;
    }

    public boolean isSlow() {
        return reported;
    }

    public Event onTick(Instant now, Problem problem) {
        if (problem == Problem.UNKNOWN) {
            return reported ? Event.ACTIVE : Event.NONE;
        }
        if (problem != Problem.SLOW_QUERIES) {
            boolean wasReported = reported;
            slowSince = null;
            reported = false;
            return wasReported ? Event.ENDED : Event.NONE;
        }
        if (slowSince == null) {
            slowSince = now;
        }
        if (reported) {
            return Event.ACTIVE;
        }
        if (Duration.between(slowSince, now).compareTo(timeLimit) >= 0) {
            reported = true;
            return Event.STARTED;
        }
        return Event.NONE;
    }
}
