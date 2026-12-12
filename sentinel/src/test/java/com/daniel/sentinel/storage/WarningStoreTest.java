package com.daniel.sentinel.storage;

import com.daniel.sentinel.TestcontainersConfiguration;
import com.daniel.sentinel.diagnosis.Problem;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@Import({TestcontainersConfiguration.class, WarningStore.class})
class WarningStoreTest {

    private static final Instant NOW = Instant.parse("2026-12-08T10:00:00Z");

    @Autowired
    private WarningStore store;

    @Autowired
    private PredictionRepository predictions;

    @Autowired
    private AlertRepository alerts;

    @Test
    void noActiveWarningInAnEmptyDatabase() {
        assertThat(store.hasActiveWarning()).isFalse();
    }

    @Test
    void aStartedWarningSavesAPredictionAndAnAlert() {
        Prediction saved = store.warningStarted(NOW, 9.5, 5, 0.5, Problem.LEAK);

        Prediction prediction = predictions.findById(saved.getId()).orElseThrow();
        assertThat(prediction.getMadeAt()).isEqualTo(NOW);
        assertThat(prediction.getPredictedFailureAt()).isEqualTo(Instant.parse("2026-12-08T10:09:30Z"));
        assertThat(prediction.getLowPoint()).isEqualTo(5);
        assertThat(prediction.getSlopePerMinute()).isEqualTo(0.5);
        assertThat(prediction.getClearedAt()).isNull();
        assertThat(prediction.getOutcome()).isNull();

        List<Alert> sent = alerts.findByPredictionId(saved.getId());
        assertThat(sent).hasSize(1);
        assertThat(sent.get(0).getSentAt()).isEqualTo(NOW);

        assertThat(store.hasActiveWarning()).isTrue();
    }

    @Test
    void aScoredPredictionIsSavedAndNoLongerActiveOrUnscored() {
        Prediction saved = store.warningStarted(NOW, 9.5, 5, 0.5, Problem.LEAK);
        Instant failure = NOW.plusSeconds(500);

        store.score(saved.getId(), Outcome.MISSED, failure);

        Prediction scored = predictions.findById(saved.getId()).orElseThrow();
        assertThat(scored.getOutcome()).isEqualTo(Outcome.MISSED);
        assertThat(scored.getActualFailureAt()).isEqualTo(failure);
        assertThat(store.hasActiveWarning()).isFalse();
        assertThat(store.unscored()).isEmpty();
        predictions.flush();
    }

    @Test
    void everyOutcomeIsAllowedByTheDatabase() {
        for (Outcome outcome : Outcome.values()) {
            Prediction saved = store.warningStarted(NOW, 9.5, 5, 0.5, Problem.LEAK);
            store.score(saved.getId(), outcome, null);
            predictions.flush();
        }

        assertThat(predictions.findAll()).extracting(Prediction::getOutcome).containsExactly(Outcome.values());
    }

    @Test
    void aStartedWarningSavesTheDiagnosedProblem() {
        Prediction saved = store.warningStarted(NOW, 9.5, 5, 0.5, Problem.SLOW_QUERIES);

        assertThat(predictions.findById(saved.getId()).orElseThrow().getProblem()).isEqualTo(Problem.SLOW_QUERIES);
    }

    @Test
    void everyProblemIsAllowedByTheDatabase() {
        for (Problem problem : Problem.values()) {
            store.warningStarted(NOW, 9.5, 5, 0.5, problem);
            predictions.flush();
        }

        assertThat(predictions.findAll()).extracting(Prediction::getProblem).containsExactly(Problem.values());
    }

    @Test
    void aClearedWarningIsNoLongerActive() {
        Prediction saved = store.warningStarted(NOW, 9.5, 5, 0.5, Problem.LEAK);
        Instant later = NOW.plusSeconds(90);

        store.warningCleared(later);

        assertThat(predictions.findById(saved.getId()).orElseThrow().getClearedAt()).isEqualTo(later);
        assertThat(store.hasActiveWarning()).isFalse();
    }
}
