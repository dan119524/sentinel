package com.daniel.sentinel.scoring;

import com.daniel.sentinel.diagnosis.Problem;
import com.daniel.sentinel.lowpoint.LowPointMonitor;
import com.daniel.sentinel.storage.Outcome;
import com.daniel.sentinel.storage.Prediction;
import com.daniel.sentinel.storage.WarningStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.ResourceAccessException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(OutputCaptureExtension.class)
class ScoringJobTest {

    private static final Instant MADE_AT = Instant.parse("2026-12-09T10:00:00Z");

    private WarningStore store;
    private FailureDetector failures;
    private LowPointMonitor monitor;

    @BeforeEach
    void setUp() {
        store = mock(WarningStore.class);
        failures = mock(FailureDetector.class);
        monitor = mock(LowPointMonitor.class);
    }

    private ScoringJob jobAt(Instant now) {
        return new ScoringJob(store, failures, monitor, Clock.fixed(now, ZoneOffset.UTC));
    }

    private Prediction prediction(long id) {
        Prediction prediction = new Prediction(MADE_AT, MADE_AT.plusSeconds(600), 5, 0.5, Problem.LEAK);
        ReflectionTestUtils.setField(prediction, "id", id);
        return prediction;
    }

    @Test
    void scoresAPredictionOnceItsFailureIsSeenAndEndsTheWarning(CapturedOutput output) {
        Instant failure = MADE_AT.plusSeconds(540);
        when(store.unscored()).thenReturn(List.of(prediction(1)));
        when(failures.firstFailure(MADE_AT, MADE_AT.plusSeconds(560))).thenReturn(Optional.of(failure));

        jobAt(MADE_AT.plusSeconds(560)).scorePredictions();

        verify(store).score(1L, Outcome.CORRECT, failure);
        verify(monitor).endWarning();
        assertThat(output).contains("Prediction 1 scored CORRECT (predicted 10.0 min, failed after 9.0 min)");
    }

    @Test
    void leavesAPredictionUnscoredWhileItIsTooEarlyToTell() {
        when(store.unscored()).thenReturn(List.of(prediction(1)));
        when(failures.firstFailure(any(), any())).thenReturn(Optional.empty());

        jobAt(MADE_AT.plusSeconds(300)).scorePredictions();

        verify(store, never()).score(anyLong(), any(), any());
        verify(monitor, never()).endWarning();
    }

    @Test
    void searchesOnlyUpToTheDeadlineAndThenCallsItAFalseAlarm(CapturedOutput output) {
        when(store.unscored()).thenReturn(List.of(prediction(1)));
        when(failures.firstFailure(MADE_AT, MADE_AT.plusSeconds(1200))).thenReturn(Optional.empty());

        jobAt(MADE_AT.plusSeconds(5000)).scorePredictions();

        verify(store).score(1L, Outcome.FALSE_ALARM, null);
        assertThat(output).contains("Prediction 1 scored FALSE_ALARM (predicted 10.0 min, no failure within 20.0 min)");
    }

    @Test
    void aWarningRaisedWhenThePoolIsAlreadyFullIsScoredMissed(CapturedOutput output) {
        Prediction tooLate = new Prediction(MADE_AT, MADE_AT, 10, 0.5, Problem.LEAK);
        ReflectionTestUtils.setField(tooLate, "id", 2L);
        when(store.unscored()).thenReturn(List.of(tooLate));
        when(failures.firstFailure(any(), any())).thenReturn(Optional.empty());

        jobAt(MADE_AT.plusSeconds(30)).scorePredictions();

        verify(store).score(2L, Outcome.MISSED, null);
        assertThat(output).contains("Prediction 2 scored MISSED (warned with 0.0 min left, too late to act)");
    }

    @Test
    void doesNotEndTheWarningWhenScoringAnAlreadyClearedPrediction() {
        Prediction cleared = prediction(1);
        cleared.clear(MADE_AT.plusSeconds(120));
        when(store.unscored()).thenReturn(List.of(cleared));
        when(failures.firstFailure(any(), any())).thenReturn(Optional.of(MADE_AT.plusSeconds(540)));

        jobAt(MADE_AT.plusSeconds(560)).scorePredictions();

        verify(store).score(1L, Outcome.CORRECT, MADE_AT.plusSeconds(540));
        verify(monitor, never()).endWarning();
    }

    @Test
    void skipsWhenPrometheusIsDown(CapturedOutput output) {
        when(store.unscored()).thenReturn(List.of(prediction(1)));
        when(failures.firstFailure(any(), any())).thenThrow(new ResourceAccessException("connection refused"));

        jobAt(MADE_AT.plusSeconds(560)).scorePredictions();

        verify(store, never()).score(anyLong(), any(), any());
        assertThat(output).contains("Could not read from Prometheus to score prediction 1");
    }
}
