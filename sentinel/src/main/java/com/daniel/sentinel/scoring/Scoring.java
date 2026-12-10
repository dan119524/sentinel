package com.daniel.sentinel.scoring;

import com.daniel.sentinel.storage.Outcome;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

public final class Scoring {

    private Scoring() {
    }

    public static Instant deadline(Instant madeAt, Instant predictedFailureAt) {
        return madeAt.plus(Duration.between(madeAt, predictedFailureAt).multipliedBy(2));
    }

    public static Optional<Outcome> score(Instant madeAt, Instant predictedFailureAt,
                                          Optional<Instant> failureAt, Instant now) {
        long window = Duration.between(madeAt, predictedFailureAt).toMillis();

        if (window <= 0) {
            return Optional.of(Outcome.MISSED);
        }

        if (failureAt.isEmpty()) {
            return now.isBefore(deadline(madeAt, predictedFailureAt))
                    ? Optional.empty()
                    : Optional.of(Outcome.FALSE_ALARM);
        }

        long lead = Duration.between(madeAt, failureAt.get()).toMillis();
        if (lead * 6 < window) {
            return Optional.of(Outcome.MISSED);
        }
        if (lead * 4 >= window * 3 && lead * 4 <= window * 5) {
            return Optional.of(Outcome.CORRECT);
        }
        if (lead <= window * 2) {
            return Optional.of(Outcome.INACCURATE);
        }
        return Optional.of(Outcome.FALSE_ALARM);
    }
}
