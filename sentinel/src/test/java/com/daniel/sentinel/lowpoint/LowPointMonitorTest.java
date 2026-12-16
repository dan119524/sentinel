package com.daniel.sentinel.lowpoint;

import com.daniel.sentinel.diagnosis.Problem;
import com.daniel.sentinel.prometheus.Point;
import com.daniel.sentinel.prometheus.PrometheusClient;
import com.daniel.sentinel.storage.WarningStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.web.client.ResourceAccessException;

import java.net.ConnectException;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalDouble;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.AdditionalMatchers.eq;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(OutputCaptureExtension.class)
class LowPointMonitorTest {

    private static final Instant START = Instant.ofEpochSecond(1796347800);
    private static final String HOLD_TIME_NOW = "sum(rate(hikaricp_connections_usage_seconds_sum[6m]))"
            + " / sum(rate(hikaricp_connections_usage_seconds_count[6m]))";
    private static final String HOLD_TIME_NORMAL = "quantile_over_time(0.5, "
            + "(sum(rate(hikaricp_connections_usage_seconds_sum[1m]))"
            + " / sum(rate(hikaricp_connections_usage_seconds_count[1m])) > 0)[60m:30s] offset 6m)";
    private static final String HOLD_TIME_HISTORY = "quantile_over_time(0.25, "
            + "(sum(rate(hikaricp_connections_usage_seconds_sum[1m]))"
            + " / sum(rate(hikaricp_connections_usage_seconds_count[1m])) > 0)[24h:1m] offset 6m)";
    private static final String NEEDED =
            "quantile_over_time(0.9, sum(rate(hikaricp_connections_usage_seconds_sum[1m]))[60m:30s])";
    private static final String WORST_WAIT = "max(hikaricp_connections_acquire_seconds_max)";

    private PrometheusClient prometheus;
    private WarningStore store;
    private LowPointMonitor monitor;

    @BeforeEach
    void setUp() {
        prometheus = mock(PrometheusClient.class);
        store = mock(WarningStore.class);
        monitor = newMonitor();
    }

    private LowPointMonitor newMonitor() {
        return new LowPointMonitor(prometheus, store, Duration.ofMinutes(6), Duration.ofMinutes(10), Duration.ofHours(1),
                Duration.ZERO);
    }

    @Test
    void saysTheAppIsNotAnsweringInsteadOfForecasting(CapturedOutput output) {
        when(prometheus.query("min(up{job=\"monitor-demo\"})")).thenReturn(OptionalDouble.of(0));
        givenLowPoints(2, 2.5, 3, 3.5, 4, 4.5, 5, 5.5, 6);

        monitor.logLowPoints();

        assertThat(output).contains("WARN")
                .contains("App is not answering Prometheus (up == 0); skipping the forecast")
                .doesNotContain("No pool size")
                .doesNotContain("Low points");
    }

    @Test
    void warnsOnceThatTheAppIsDownThenSaysWhenItIsBack(CapturedOutput output) {
        when(prometheus.query("min(up{job=\"monitor-demo\"})"))
                .thenReturn(OptionalDouble.of(0), OptionalDouble.of(0), OptionalDouble.of(1));
        when(prometheus.query("max(hikaricp_connections_max)")).thenReturn(OptionalDouble.of(10));
        givenLowPoints(0, 0, 0, 0, 0, 0, 0, 0, 0);

        monitor.logLowPoints();
        monitor.logLowPoints();
        monitor.logLowPoints();

        assertThat(output.getOut().split("App is not answering", -1)).hasSize(2);
        assertThat(output).contains("App is still not answering Prometheus")
                .contains("App is answering Prometheus again")
                .contains("Forecast: stable");
    }

    @Test
    void readsTheLowPointAsOneSeriesEvenIfPrometheusHasSeveral() {
        givenLowPoints();

        monitor.logLowPoints();

        verify(prometheus).queryRange(eq("max(min_over_time(hikaricp_connections_active[2m]))"), any(), any(), any());
    }

    @Test
    void saysWhyPrometheusCouldNotBeReadInsteadOfNull(CapturedOutput output) {
        when(prometheus.queryRange(anyString(), any(), any(), any()))
                .thenThrow(new ResourceAccessException(null, new ConnectException("Connection refused")));

        monitor.logLowPoints();

        assertThat(output).contains("Could not read from Prometheus: Connection refused")
                .doesNotContain("Prometheus: null");
    }

    @Test
    void doesNotWarnAgainAfterScoringWhileThePoolStaysFull(CapturedOutput output) {
        givenLowPoints(2, 2.5, 3, 3.5, 4, 4.5, 5, 5.5, 6);
        when(prometheus.query("max(hikaricp_connections_max)")).thenReturn(OptionalDouble.of(10));

        monitor.logLowPoints();
        monitor.endWarning();
        monitor.logLowPoints();
        monitor.logLowPoints();

        verify(store, times(1)).warningStarted(any(), anyDouble(), anyDouble(), anyDouble(), any());
        assertThat(output.getOut().split("WARN", -1)).hasSize(2);
        assertThat(output).contains("Failure already scored, holding the next warning");
    }

    @Test
    void savesTheWarningOnceWhenItStarts() {
        givenLowPoints(2, 2.5, 3, 3.5, 4, 4.5, 5, 5.5, 6);
        when(prometheus.query("max(hikaricp_connections_max)")).thenReturn(OptionalDouble.of(10));

        monitor.logLowPoints();
        monitor.logLowPoints();

        verify(store, times(1)).warningStarted(any(), eq(2.0, 1e-9), eq(6.0, 1e-9), eq(1.0, 1e-9), eq(Problem.UNKNOWN));
    }

    @Test
    void savesTheClearWhenTheWarningClears() {
        List<Point> filling = points(2, 2.5, 3, 3.5, 4, 4.5, 5, 5.5, 6);
        List<Point> flat = points(6, 6, 6, 6, 6, 6, 6, 6, 6);
        when(prometheus.queryRange(anyString(), any(), any(), any())).thenReturn(filling, flat, flat, flat);
        when(prometheus.query("max(hikaricp_connections_max)")).thenReturn(OptionalDouble.of(10));

        for (int tick = 0; tick < 4; tick++) {
            monitor.logLowPoints();
        }

        verify(store, times(1)).warningCleared(any());
    }

    @Test
    void anActiveWarningInTheDatabaseIsNotRaisedAgainAfterARestart(CapturedOutput output) {
        when(store.hasActiveWarning()).thenReturn(true);
        LowPointMonitor restarted = newMonitor();
        givenLowPoints(2, 2.5, 3, 3.5, 4, 4.5, 5, 5.5, 6);
        when(prometheus.query("max(hikaricp_connections_max)")).thenReturn(OptionalDouble.of(10));

        restarted.logLowPoints();

        assertThat(output).contains("Resumed an active warning from the database")
                .contains("Warning active: pool full in 2.0 min")
                .doesNotContain("WARN");
        verify(store, never()).warningStarted(any(), anyDouble(), anyDouble(), anyDouble(), any());
    }

    @Test
    void stillWarnsWhenTheDatabaseIsDown(CapturedOutput output) {
        givenLowPoints(2, 2.5, 3, 3.5, 4, 4.5, 5, 5.5, 6);
        when(prometheus.query("max(hikaricp_connections_max)")).thenReturn(OptionalDouble.of(10));
        when(store.warningStarted(any(), anyDouble(), anyDouble(), anyDouble(), any()))
                .thenThrow(new DataAccessResourceFailureException("sentinel-db is down"));

        monitor.logLowPoints();

        assertThat(output).contains("Warning: pool full in 2.0 min")
                .contains("Could not save the warning");
    }

    @Test
    void aWarningWithNormalHoldTimeSaysLeakAndSavesIt(CapturedOutput output) {
        givenLowPoints(2, 2.5, 3, 3.5, 4, 4.5, 5, 5.5, 6);
        when(prometheus.query("max(hikaricp_connections_max)")).thenReturn(OptionalDouble.of(10));
        givenHoldTimes(0.004, 0.004);

        monitor.logLowPoints();

        assertThat(output).contains("Warning: pool full in 2.0 min (low point 6, fails at 10 of 10, no traffic data, "
                + "slope +1.00/min), looks like a leak (hold time 4.0 ms, normal 4.0 ms)");
        verify(store).warningStarted(any(), anyDouble(), anyDouble(), anyDouble(), eq(Problem.LEAK));
    }

    @Test
    void aWarningWithDoubledHoldTimeSaysSlowQueriesAndSavesIt(CapturedOutput output) {
        givenLowPoints(2, 2.5, 3, 3.5, 4, 4.5, 5, 5.5, 6);
        when(prometheus.query("max(hikaricp_connections_max)")).thenReturn(OptionalDouble.of(10));
        givenHoldTimes(0.250, 0.004);

        monitor.logLowPoints();

        assertThat(output).contains("looks like slow queries (hold time 250.0 ms, normal 4.0 ms)");
        verify(store).warningStarted(any(), anyDouble(), anyDouble(), anyDouble(), eq(Problem.SLOW_QUERIES));
    }

    @Test
    void aWarningWithoutHoldTimeDataSaysUnknown(CapturedOutput output) {
        givenLowPoints(2, 2.5, 3, 3.5, 4, 4.5, 5, 5.5, 6);
        when(prometheus.query("max(hikaricp_connections_max)")).thenReturn(OptionalDouble.of(10));

        monitor.logLowPoints();

        assertThat(output).contains("problem unknown (not enough hold time data)");
        verify(store).warningStarted(any(), anyDouble(), anyDouble(), anyDouble(), eq(Problem.UNKNOWN));
    }

    @Test
    void readsHoldTimesOnceATickEvenWhenAWarningStarts() {
        givenLowPoints(2, 2.5, 3, 3.5, 4, 4.5, 5, 5.5, 6);
        when(prometheus.query("max(hikaricp_connections_max)")).thenReturn(OptionalDouble.of(10));
        givenHoldTimes(0.004, 0.004);

        monitor.logLowPoints();

        verify(prometheus, times(1)).query(HOLD_TIME_NOW);
        verify(prometheus, times(1)).query(HOLD_TIME_NORMAL);
    }

    @Test
    void warnsOnceWhenQueriesStaySlowEvenIfThePoolIsFine(CapturedOutput output) {
        givenLowPoints(0, 0, 0, 0, 0, 0, 0, 0, 0);
        when(prometheus.query("max(hikaricp_connections_max)")).thenReturn(OptionalDouble.of(10));
        givenHoldTimes(0.5, 0.006);

        monitor.logLowPoints();
        monitor.logLowPoints();

        assertThat(output.getOut().split("WARN", -1)).hasSize(2);
        assertThat(output).contains("Queries are slower: hold time 500.0 ms, normal 6.0 ms "
                        + "(2x normal or more for 0 min)")
                .contains("Queries still slower: hold time 500.0 ms, normal 6.0 ms")
                .contains("Forecast: stable");
    }

    @Test
    void whileQueriesAreSlowTheAverageBusyLineRunsToTheWholePoolPlusTheQueue(CapturedOutput output) {
        givenLowPoints(0, 0, 0, 0, 0, 0, 0, 0, 0);
        when(prometheus.queryRange(eq("max(avg_over_time(hikaricp_connections_active[1m]))"), any(), any(), any()))
                .thenReturn(points(2, 2.5, 3, 3.5, 4, 4.5, 5, 5.5, 6));
        when(prometheus.query("max(hikaricp_connections_max)")).thenReturn(OptionalDouble.of(10));
        when(prometheus.query(NEEDED)).thenReturn(OptionalDouble.of(3.04));
        givenHoldTimes(0.5, 0.006);

        monitor.logLowPoints();

        assertThat(output).contains("Average busy (last 6m, 9 points): 2.0, 2.5, 3.0")
                .contains("Warning: pool full in 4.8 min (average busy 6.0, fails at 10 of 10, "
                        + "queries are slow so the whole pool counts, +20% for the queue, slope +1.00/min), "
                        + "looks like slow queries");
        verify(store).warningStarted(any(), eq(4.8, 1e-9), anyDouble(), anyDouble(), eq(Problem.SLOW_QUERIES));
    }

    @Test
    void normalQueriesKeepTheTrafficTargetAndTheLag(CapturedOutput output) {
        givenLowPoints(2, 2.5, 3, 3.5, 4, 4.5, 5, 5.5, 6);
        when(prometheus.query("max(hikaricp_connections_max)")).thenReturn(OptionalDouble.of(10));
        when(prometheus.query(NEEDED)).thenReturn(OptionalDouble.of(1.5));
        givenHoldTimes(0.006, 0.006);

        monitor.logLowPoints();

        assertThat(output).contains("Warning: pool full in 1.0 min (low point 6, fails at 9 of 10, busy period needs 1.50");
        verify(prometheus, never()).queryRange(eq("max(avg_over_time(hikaricp_connections_active[1m]))"),
                any(), any(), any());
    }

    @Test
    void theNormalHoldTimeStaysFrozenWhileQueriesAreSlow(CapturedOutput output) {
        givenLowPoints(0, 0, 0, 0, 0, 0, 0, 0, 0);
        when(prometheus.query("max(hikaricp_connections_max)")).thenReturn(OptionalDouble.of(10));
        when(prometheus.query(HOLD_TIME_NOW)).thenReturn(OptionalDouble.of(0.5));
        when(prometheus.query(HOLD_TIME_NORMAL)).thenReturn(OptionalDouble.of(0.006), OptionalDouble.of(0.4));

        monitor.logLowPoints();
        monitor.logLowPoints();

        assertThat(output).contains("Normal hold time frozen at 6.0 ms while queries are slow")
                .contains("Queries still slower: hold time 500.0 ms, normal 6.0 ms")
                .doesNotContain("back to normal");
    }

    @Test
    void afterARestartInsideASlowHourFreezesTheHistorySoTheNextSlowdownIsSeen(CapturedOutput output) {
        givenLowPoints(0, 0, 0, 0, 0, 0, 0, 0, 0);
        when(prometheus.query("max(hikaricp_connections_max)")).thenReturn(OptionalDouble.of(10));
        givenHoldTimes(0.5, 2.4355);
        when(prometheus.query(HOLD_TIME_HISTORY)).thenReturn(OptionalDouble.of(0.172));

        monitor.logLowPoints();

        assertThat(output).contains("Normal hold time 2435.5 ms is over 3x the 24h history after a restart; "
                        + "frozen at the history 172.0 ms until the last hour is clear")
                .contains("Queries are slower: hold time 500.0 ms, normal 172.0 ms");
    }

    @Test
    void afterARestartTheRefillSkipsPointsWithNoNormal(CapturedOutput output) {
        LowPointMonitor restarted = monitorWithTimeLimit();
        givenLowPoints(0, 0, 0, 0, 0, 0, 0, 0, 0);
        givenHoldTimeHistory(points(0.006, 0.006, 0.006, 0.006, 0.006, 0.006, 0.006), List.of());
        when(prometheus.query("max(hikaricp_connections_max)")).thenReturn(OptionalDouble.of(10));
        givenHoldTimes(0.006, 0.006);

        restarted.logLowPoints();

        assertThat(output).contains("Refilled the slowdown notes from the last 3 min");
    }

    @Test
    void afterARestartInsideASlowHourTheRefillUsesTheFrozenNormal(CapturedOutput output) {
        LowPointMonitor restarted = monitorWithTimeLimit();
        givenLowPoints(0, 0, 0, 0, 0, 0, 0, 0, 0);
        givenHoldTimeHistory(points(0.5, 0.5, 0.5, 0.5, 0.5, 0.5, 0.5),
                points(2.4, 2.4, 2.4, 2.4, 2.4, 2.4, 2.4));
        when(prometheus.query("max(hikaricp_connections_max)")).thenReturn(OptionalDouble.of(10));
        givenHoldTimes(0.5, 2.4);
        when(prometheus.query(HOLD_TIME_HISTORY)).thenReturn(OptionalDouble.of(0.172));

        restarted.logLowPoints();

        assertThat(output).contains("Resumed a slowdown: queries were slow for the last 3 min");
    }

    @Test
    void freezesTheHistoryInsteadOfAPollutedNormal(CapturedOutput output) {
        givenLowPoints(0, 0, 0, 0, 0, 0, 0, 0, 0);
        when(prometheus.query("max(hikaricp_connections_max)")).thenReturn(OptionalDouble.of(10));
        when(prometheus.query(HOLD_TIME_NOW)).thenReturn(OptionalDouble.of(0.0042), OptionalDouble.of(5.0));
        when(prometheus.query(HOLD_TIME_NORMAL)).thenReturn(OptionalDouble.of(0.0042), OptionalDouble.of(2.0124));
        when(prometheus.query(HOLD_TIME_HISTORY)).thenReturn(OptionalDouble.of(0.0042));

        monitor.logLowPoints();
        monitor.logLowPoints();

        assertThat(output).contains("Normal hold time 2012.4 ms is over 3x the 24h history; frozen at the history 4.2 ms instead");
    }

    @Test
    void saysWhenQueriesAreBackToNormal(CapturedOutput output) {
        givenLowPoints(0, 0, 0, 0, 0, 0, 0, 0, 0);
        when(prometheus.query("max(hikaricp_connections_max)")).thenReturn(OptionalDouble.of(10));
        when(prometheus.query(HOLD_TIME_NOW)).thenReturn(OptionalDouble.of(0.5), OptionalDouble.of(0.006));
        when(prometheus.query(HOLD_TIME_NORMAL)).thenReturn(OptionalDouble.of(0.006));

        monitor.logLowPoints();
        monitor.logLowPoints();

        assertThat(output).contains("Queries are back to normal: hold time 6.0 ms, normal 6.0 ms");
    }

    @Test
    void normalQueriesSayNothingAboutSlowdowns(CapturedOutput output) {
        givenLowPoints(0, 0, 0, 0, 0, 0, 0, 0, 0);
        when(prometheus.query("max(hikaricp_connections_max)")).thenReturn(OptionalDouble.of(10));
        givenHoldTimes(0.006, 0.006);

        monitor.logLowPoints();

        assertThat(output).doesNotContain("Queries");
    }

    @Test
    void heavyTrafficMovesTheTargetBeforeTheWholePool(CapturedOutput output) {
        givenLowPoints(0, 0.5, 1, 1.5, 2, 2.5, 3, 3.5, 4);
        when(prometheus.query("max(hikaricp_connections_max)")).thenReturn(OptionalDouble.of(10));
        when(prometheus.query(NEEDED))
                .thenReturn(OptionalDouble.of(2.3));

        monitor.logLowPoints();

        assertThat(output).contains(
                "Warning: pool full in 2.0 min (low point 4, fails at 8 of 10, busy period needs 2.30, slope +1.00/min)");
    }

    @Test
    void aTargetTheLineHasPassedWithNoOneWaitingFallsBackToTheWholePool(CapturedOutput output) {
        givenLowPoints(0, 0.25, 0.5, 0.75, 1, 1.25, 1.5, 1.75, 2);
        when(prometheus.query("max(hikaricp_connections_max)")).thenReturn(OptionalDouble.of(10));
        when(prometheus.query(NEEDED)).thenReturn(OptionalDouble.of(215.25));
        when(prometheus.query(WORST_WAIT)).thenReturn(OptionalDouble.of(0.004));

        monitor.logLowPoints();

        assertThat(output).contains("Traffic data looks wrong (fails at -205 of 10, but the worst wait is 0.00 s); "
                        + "using the whole pool")
                .contains("Forecast: pool full in 14.0 min (low point 2, fails at 10 of 10, "
                        + "busy period needs 215.25, slope +0.50/min)")
                .doesNotContain("WARN");
    }

    @Test
    void aTargetTheLineHasPassedWithRealWaitingIsKept(CapturedOutput output) {
        givenLowPoints(0, 0.25, 0.5, 0.75, 1, 1.25, 1.5, 1.75, 2);
        when(prometheus.query("max(hikaricp_connections_max)")).thenReturn(OptionalDouble.of(10));
        when(prometheus.query(NEEDED)).thenReturn(OptionalDouble.of(9.3));
        when(prometheus.query(WORST_WAIT)).thenReturn(OptionalDouble.of(3.2));

        monitor.logLowPoints();

        assertThat(output).contains("Warning: pool full in 0.0 min (low point 2, fails at 1 of 10")
                .doesNotContain("Traffic data looks wrong");
    }

    @Test
    void theWorstWaitIsOnlyReadWhenTheLineHasPassedTheTarget() {
        givenLowPoints(0, 0.25, 0.5, 0.75, 1, 1.25, 1.5, 1.75, 2);
        when(prometheus.query("max(hikaricp_connections_max)")).thenReturn(OptionalDouble.of(10));

        monitor.logLowPoints();

        verify(prometheus, never()).query(WORST_WAIT);
    }

    @Test
    void lightTrafficStillTargetsTheWholePool(CapturedOutput output) {
        givenLowPoints(0, 0.25, 0.5, 0.75, 1, 1.25, 1.5, 1.75, 2);
        when(prometheus.query("max(hikaricp_connections_max)")).thenReturn(OptionalDouble.of(10));
        when(prometheus.query(NEEDED))
                .thenReturn(OptionalDouble.of(0.24));

        monitor.logLowPoints();

        assertThat(output).contains(
                "Forecast: pool full in 14.0 min (low point 2, fails at 10 of 10, busy period needs 0.24, slope +0.50/min)");
    }

    @Test
    void forecastsFromTheFittedLineNotTheStepThatJustHappened(CapturedOutput output) {
        givenLowPoints(0, 0, 0, 0, 1, 1, 1, 1, 2);
        when(prometheus.query("max(hikaricp_connections_max)")).thenReturn(OptionalDouble.of(10));

        monitor.logLowPoints();

        assertThat(output).contains("Forecast: pool full in 16.0 min (low point 2, fails at 10 of 10, no traffic data, slope +0.47/min)");
    }

    @Test
    void forecastsWithoutWarningWhenFailureIsFarAway(CapturedOutput output) {
        givenLowPoints(0, 0.25, 0.5, 0.75, 1, 1.25, 1.5, 1.75, 2);
        when(prometheus.query("max(hikaricp_connections_max)")).thenReturn(OptionalDouble.of(10));

        monitor.logLowPoints();

        assertThat(output).contains("Forecast: pool full in 14.0 min (low point 2, fails at 10 of 10, no traffic data, slope +0.50/min)")
                .doesNotContain("WARN");
    }

    @Test
    void warnsWhenThePoolIsFullWithinTenMinutes(CapturedOutput output) {
        givenLowPoints(2, 2.5, 3, 3.5, 4, 4.5, 5, 5.5, 6);
        when(prometheus.query("max(hikaricp_connections_max)")).thenReturn(OptionalDouble.of(10));

        monitor.logLowPoints();
        monitor.logLowPoints();

        assertThat(output).contains("WARN")
                .contains("Warning: pool full in 2.0 min (low point 6, fails at 10 of 10, no traffic data, slope +1.00/min)")
                .contains("Warning active: pool full in 2.0 min");
    }

    @Test
    void saysStableWhenThePoolIsNotFilling(CapturedOutput output) {
        givenLowPoints(3, 3, 3, 3, 3, 3, 3, 3, 3);
        when(prometheus.query("max(hikaricp_connections_max)")).thenReturn(OptionalDouble.of(10));

        monitor.logLowPoints();

        assertThat(output).contains("Forecast: stable, no failure predicted (slope +0.00/min)");
    }

    @Test
    void ticksWithoutDataDoNotClearAWarning(CapturedOutput output) {
        List<Point> filling = points(2, 2.5, 3, 3.5, 4, 4.5, 5, 5.5, 6);
        when(prometheus.queryRange(anyString(), any(), any(), any()))
                .thenReturn(filling, List.of(), List.of(), List.of(), filling);
        when(prometheus.query("max(hikaricp_connections_max)")).thenReturn(OptionalDouble.of(10));

        for (int tick = 0; tick < 5; tick++) {
            monitor.logLowPoints();
        }

        assertThat(output).contains("Warning active: pool full in 2.0 min")
                .doesNotContain("Warning cleared");
    }

    @Test
    void skipsTheForecastWhenThePoolSizeIsMissing(CapturedOutput output) {
        givenLowPoints(2, 2.5, 3, 3.5, 4, 4.5, 5, 5.5, 6);
        when(prometheus.query(anyString())).thenReturn(OptionalDouble.empty());

        monitor.logLowPoints();

        assertThat(output).contains("No pool size from the app").doesNotContain("Forecast:");
    }

    @Test
    void afterARestartRefillsASlowdownFromPrometheusAndUsesTheSlowQueryMathOnTheFirstTick(CapturedOutput output) {
        LowPointMonitor restarted = monitorWithTimeLimit();
        givenLowPoints(0, 0, 0, 0, 0, 0, 0, 0, 0);
        givenHoldTimeHistory(points(0.5, 0.5, 0.5, 0.5, 0.5, 0.5, 0.5),
                points(0.006, 0.006, 0.006, 0.006, 0.006, 0.006, 0.006));
        when(prometheus.queryRange(eq("max(avg_over_time(hikaricp_connections_active[1m]))"), any(), any(), any()))
                .thenReturn(points(2, 2.5, 3, 3.5, 4, 4.5, 5, 5.5, 6));
        when(prometheus.query("max(hikaricp_connections_max)")).thenReturn(OptionalDouble.of(10));
        givenHoldTimes(0.5, 0.006);

        restarted.logLowPoints();

        assertThat(output).contains("Resumed a slowdown: queries were slow for the last 3 min");
        verify(store).warningStarted(any(), eq(4.8, 1e-9), anyDouble(), anyDouble(), eq(Problem.SLOW_QUERIES));
    }

    @Test
    void afterARestartWithNormalHoldTimesKeepsTheLeakMath() {
        LowPointMonitor restarted = monitorWithTimeLimit();
        givenLowPoints(2, 2.5, 3, 3.5, 4, 4.5, 5, 5.5, 6);
        givenHoldTimeHistory(points(0.006, 0.006, 0.006, 0.006, 0.006, 0.006, 0.006),
                points(0.006, 0.006, 0.006, 0.006, 0.006, 0.006, 0.006));
        givenHoldTimes(0.006, 0.006);

        restarted.logLowPoints();

        verify(prometheus, never()).queryRange(eq("max(avg_over_time(hikaricp_connections_active[1m]))"),
                any(), any(), any());
    }

    @Test
    void afterARestartWithNoHoldTimeHistoryHoldsASlowQueryWarning(CapturedOutput output) {
        LowPointMonitor restarted = monitorWithTimeLimit();
        givenLowPoints(2, 2.5, 3, 3.5, 4, 4.5, 5, 5.5, 6);
        givenHoldTimeHistory(List.of(), List.of());
        when(prometheus.query("max(hikaricp_connections_max)")).thenReturn(OptionalDouble.of(10));
        givenHoldTimes(0.5, 0.006);

        restarted.logLowPoints();

        assertThat(output).contains("Holding the warning: queries look slow");
        verify(store, never()).warningStarted(any(), anyDouble(), anyDouble(), anyDouble(), any());
    }

    @Test
    void afterARestartWithNoHoldTimeHistoryStillWarnsAboutALeak() {
        LowPointMonitor restarted = monitorWithTimeLimit();
        givenLowPoints(2, 2.5, 3, 3.5, 4, 4.5, 5, 5.5, 6);
        givenHoldTimeHistory(List.of(), List.of());
        when(prometheus.query("max(hikaricp_connections_max)")).thenReturn(OptionalDouble.of(10));
        givenHoldTimes(0.006, 0.006);

        restarted.logLowPoints();

        verify(store).warningStarted(any(), anyDouble(), anyDouble(), anyDouble(), eq(Problem.LEAK));
    }

    private LowPointMonitor monitorWithTimeLimit() {
        return new LowPointMonitor(prometheus, store, Duration.ofMinutes(6), Duration.ofMinutes(10), Duration.ofHours(1),
                Duration.ofMinutes(3));
    }

    private void givenHoldTimeHistory(List<Point> now, List<Point> normal) {
        when(prometheus.queryRange(eq(HOLD_TIME_NOW), any(), any(), any())).thenReturn(now);
        when(prometheus.queryRange(eq(HOLD_TIME_NORMAL), any(), any(), any())).thenReturn(normal);
    }

    private void givenHoldTimes(double now, double normal) {
        when(prometheus.query(HOLD_TIME_NOW)).thenReturn(OptionalDouble.of(now));
        when(prometheus.query(HOLD_TIME_NORMAL)).thenReturn(OptionalDouble.of(normal));
    }

    private void givenLowPoints(double... values) {
        when(prometheus.queryRange(anyString(), any(), any(), any())).thenReturn(points(values));
    }

    private static List<Point> points(double... values) {
        List<Point> points = new ArrayList<>();
        for (int i = 0; i < values.length; i++) {
            points.add(new Point(START.plusSeconds(30L * i), values[i]));
        }
        return points;
    }
}
