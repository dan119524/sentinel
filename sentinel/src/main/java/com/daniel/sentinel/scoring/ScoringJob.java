package com.daniel.sentinel.scoring;

import com.daniel.sentinel.lowpoint.LowPointMonitor;
import com.daniel.sentinel.prometheus.PrometheusClient;
import com.daniel.sentinel.storage.Outcome;
import com.daniel.sentinel.storage.Prediction;
import com.daniel.sentinel.storage.WarningStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Component
public class ScoringJob {

    private static final Logger log = LoggerFactory.getLogger(ScoringJob.class);

    private final WarningStore store;
    private final FailureDetector failures;
    private final LowPointMonitor monitor;
    private final Clock clock;

    @Autowired
    public ScoringJob(WarningStore store, FailureDetector failures, LowPointMonitor monitor) {
        this(store, failures, monitor, Clock.systemUTC());
    }

    ScoringJob(WarningStore store, FailureDetector failures, LowPointMonitor monitor, Clock clock) {
        this.store = store;
        this.failures = failures;
        this.monitor = monitor;
        this.clock = clock;
    }

    @Scheduled(fixedRate = 30_000)
    public void scorePredictions() {
        Instant now = clock.instant();
        List<Prediction> unscored;
        try {
            unscored = store.unscored();
        } catch (DataAccessException e) {
            log.error("Could not read predictions to score", e);
            return;
        }
        for (Prediction prediction : unscored) {
            try {
                scoreOne(prediction, now);
            } catch (RestClientException e) {
                log.warn("Could not read from Prometheus to score prediction {}: {}",
                        prediction.getId(), PrometheusClient.describe(e));
                return;
            } catch (DataAccessException e) {
                log.error("Could not save the score of prediction {}", prediction.getId(), e);
            }
        }
    }

    private void scoreOne(Prediction prediction, Instant now) {
        Instant deadline = Scoring.deadline(prediction.getMadeAt(), prediction.getPredictedFailureAt());
        Instant searchUntil = now.isBefore(deadline) ? now : deadline;
        Optional<Instant> failureAt = failures.firstFailure(prediction.getMadeAt(), searchUntil);

        Optional<Outcome> outcome = Scoring.score(
                prediction.getMadeAt(), prediction.getPredictedFailureAt(), failureAt, now);
        if (outcome.isEmpty()) {
            return;
        }

        store.score(prediction.getId(), outcome.get(), failureAt.orElse(null));
        log.info("Prediction {} scored {} ({})", prediction.getId(), outcome.get(), describe(prediction, failureAt));

        if (prediction.isActive()) {
            monitor.endWarning();
        }
    }

    private static String describe(Prediction prediction, Optional<Instant> failureAt) {
        Duration window = Duration.between(prediction.getMadeAt(), prediction.getPredictedFailureAt());
        String predicted = minutes(window);
        if (window.isZero() || window.isNegative()) {
            return "warned with " + predicted + " min left, too late to act";
        }
        if (failureAt.isEmpty()) {
            return "predicted " + predicted + " min, no failure within "
                    + minutes(Duration.between(prediction.getMadeAt(),
                            Scoring.deadline(prediction.getMadeAt(), prediction.getPredictedFailureAt()))) + " min";
        }
        return "predicted " + predicted + " min, failed after "
                + minutes(Duration.between(prediction.getMadeAt(), failureAt.get())) + " min";
    }

    private static String minutes(Duration duration) {
        return String.format("%.1f", duration.toMillis() / 60_000.0);
    }
}
