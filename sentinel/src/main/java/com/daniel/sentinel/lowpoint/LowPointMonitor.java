package com.daniel.sentinel.lowpoint;

import com.daniel.sentinel.diagnosis.Diagnosis;
import com.daniel.sentinel.diagnosis.FrozenNormal;
import com.daniel.sentinel.diagnosis.Problem;
import com.daniel.sentinel.diagnosis.SlowdownTracker;
import com.daniel.sentinel.forecast.EffectivelyFull;
import com.daniel.sentinel.forecast.Forecast;
import com.daniel.sentinel.forecast.Trend;
import com.daniel.sentinel.forecast.WarningTracker;
import com.daniel.sentinel.prometheus.Point;
import com.daniel.sentinel.prometheus.PrometheusClient;
import com.daniel.sentinel.storage.WarningStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.stream.Collectors;

@Component
public class LowPointMonitor {

    private static final Duration LOW_POINT_WINDOW = Duration.ofMinutes(2);
    private static final String LOW_POINT_QUERY =
            "max(min_over_time(hikaricp_connections_active[" + LOW_POINT_WINDOW.toMinutes() + "m]))";
    private static final String AVERAGE_BUSY_QUERY = "max(avg_over_time(hikaricp_connections_active[1m]))";
    private static final String POOL_SIZE_QUERY = "max(hikaricp_connections_max)";
    private static final String APP_UP_QUERY = "min(up{job=\"monitor-demo\"})";
    private static final String WORST_WAIT_QUERY = "max(hikaricp_connections_acquire_seconds_max)";
    private static final Duration STEP = Duration.ofSeconds(30);
    private static final Duration NORMAL_HOLD_WINDOW = Duration.ofHours(1);
    private static final Duration HOLD_HISTORY_WINDOW = Duration.ofHours(24);

    private static final Logger log = LoggerFactory.getLogger(LowPointMonitor.class);

    private final PrometheusClient prometheus;
    private final Duration lookback;
    private final WarningTracker warnings;
    private final WarningStore store;
    private final String connectionsNeededQuery;
    private final String holdTimeNowQuery;
    private final String holdTimeNormalQuery;
    private final String holdTimeHistoryQuery;
    private final SlowdownTracker slowdowns;
    private final Duration slowdownTimeLimit;
    private final FrozenNormal frozenNormal;
    private boolean appWasDown;
    private boolean slowdownsRefilled;
    private Instant noHistoryUntil;

    public LowPointMonitor(PrometheusClient prometheus,
                           WarningStore store,
                           @Value("${sentinel.forecast.lookback}") Duration lookback,
                           @Value("${sentinel.forecast.warn-within}") Duration warnWithin,
                           @Value("${sentinel.forecast.busy-window}") Duration busyWindow,
                           @Value("${sentinel.slowdown.time-limit}") Duration slowdownTimeLimit) {
        this.prometheus = prometheus;
        this.store = store;
        this.lookback = lookback;
        this.connectionsNeededQuery = "quantile_over_time(0.9, sum(rate(hikaricp_connections_usage_seconds_sum[1m]))["
                + busyWindow.toMinutes() + "m:30s])";
        this.holdTimeNowQuery = holdTimeQuery("[" + lookback.toMinutes() + "m]");
        this.holdTimeNormalQuery = "quantile_over_time(0.5, (" + holdTimeQuery("[1m]") + " > 0)["
                + NORMAL_HOLD_WINDOW.toMinutes() + "m:30s] offset " + lookback.toMinutes() + "m)";
        this.holdTimeHistoryQuery = "quantile_over_time(0.25, (" + holdTimeQuery("[1m]") + " > 0)["
                + HOLD_HISTORY_WINDOW.toHours() + "h:1m] offset " + lookback.toMinutes() + "m)";
        this.warnings = new WarningTracker(warnWithin);
        this.slowdowns = new SlowdownTracker(slowdownTimeLimit);
        this.slowdownTimeLimit = slowdownTimeLimit;
        this.frozenNormal = new FrozenNormal(NORMAL_HOLD_WINDOW.plus(lookback));
        resumeActiveWarning();
    }

    @Scheduled(fixedRate = 30_000)
    public void logLowPoints() {
        Instant end = Instant.now();
        try {
            if (appIsDown()) {
                return;
            }
            OptionalDouble holdTimeNow = prometheus.query(holdTimeNowQuery);
            OptionalDouble measuredNormal = prometheus.query(holdTimeNormalQuery);
            if (!slowdownsRefilled) {
                restoreFrozenNormal(end, measuredNormal);
                refillSlowdowns(end);
            }
            Diagnosis diagnosis = Diagnosis.of(holdTimeNow, normalHoldTime(end, measuredNormal));
            logSlowdown(end, diagnosis);
            freezeNormal(end, diagnosis);
            boolean slowQueries = slowdowns.isSlow();
            List<Point> lowPoints = prometheus.queryRange(
                    slowQueries ? AVERAGE_BUSY_QUERY : LOW_POINT_QUERY, end.minus(lookback), end, STEP);
            if (lowPoints.isEmpty()) {
                log.info("No connection data from the app in the last {}m", lookback.toMinutes());
                return;
            }
            String values = lowPoints.stream()
                    .map(point -> slowQueries ? String.format("%.1f", point.value()) : String.valueOf((long) point.value()))
                    .collect(Collectors.joining(", "));
            log.info("{} (last {}m, {} points): {}", slowQueries ? "Average busy" : "Low points",
                    lookback.toMinutes(), lowPoints.size(), values);

            Optional<Trend.Line> line = Trend.fit(lowPoints);
            OptionalDouble slope = line.map(l -> OptionalDouble.of(l.slopePerMinute())).orElse(OptionalDouble.empty());
            if (slope.isEmpty()) {
                log.info("Not enough data for a slope ({} of {} points)", lowPoints.size(), Trend.MIN_POINTS);
                return;
            }
            log.info("Slope: {} connections/min", String.format("%+.2f", slope.getAsDouble()));

            OptionalDouble poolSize = prometheus.query(POOL_SIZE_QUERY);
            if (poolSize.isEmpty()) {
                log.info("No pool size from the app");
                return;
            }

            OptionalDouble connectionsNeeded = prometheus.query(connectionsNeededQuery);
            double failsAt = slowQueries ? poolSize.getAsDouble() : checkedTarget(
                    EffectivelyFull.at(poolSize.getAsDouble(), connectionsNeeded), poolSize.getAsDouble(), line.get());

            double lowPoint = lowPoints.get(lowPoints.size() - 1).value();
            OptionalDouble minutesLeft = slowQueries
                    ? Forecast.slowQueryMinutesLeft(line.get().latest(), failsAt, slope.getAsDouble())
                    : Forecast.minutesLeft(line.get().latest(), failsAt, slope.getAsDouble(), LOW_POINT_WINDOW);
            String forecast = describe(minutesLeft, lowPoint, failsAt, poolSize.getAsDouble(),
                    connectionsNeeded, slowQueries, slope.getAsDouble());

            if (!slowQueries && diagnosis.problem() == Problem.SLOW_QUERIES
                    && noHistoryUntil != null && end.isBefore(noHistoryUntil)) {
                log.info("Holding the warning: queries look slow, but there is no hold time history from before "
                        + "the restart yet: {}", forecast);
                return;
            }
            switch (warnings.onForecast(minutesLeft)) {
                case STARTED -> {
                    log.warn("Warning: {}, {}", forecast, diagnosis.describe());
                    saveWarning(end, minutesLeft.getAsDouble(), lowPoint, slope.getAsDouble(), diagnosis.problem());
                }
                case ACTIVE -> log.info("Warning active: {}", forecast);
                case CLEARING -> log.info("Warning active, clear for {} of {} ticks: {}",
                        warnings.clearTicks(), WarningTracker.CLEAR_TICKS, forecast);
                case CLEARED -> {
                    log.info("Warning cleared: {}", forecast);
                    saveClear(end);
                }
                case HELD -> log.info("Failure already scored, holding the next warning until {} clear ticks: {}",
                        WarningTracker.CLEAR_TICKS, forecast);
                case NONE -> log.info("Forecast: {}", forecast);
            }
        } catch (RestClientException e) {
            log.warn("Could not read from Prometheus: {}", PrometheusClient.describe(e));
        }
    }

    private void logSlowdown(Instant now, Diagnosis diagnosis) {
        switch (slowdowns.onTick(now, diagnosis.problem())) {
            case STARTED -> log.warn("Queries are slower: {} ({}x normal or more for {} min)", diagnosis.holdTimes(),
                    (long) Diagnosis.SLOW_FACTOR, slowdownTimeLimit.toMinutes());
            case ACTIVE -> log.info("Queries still slower: {}", diagnosis.holdTimes());
            case ENDED -> log.info("Queries are back to normal: {}", diagnosis.holdTimes());
            case NONE -> {
            }
        }
    }

    private OptionalDouble normalHoldTime(Instant now, OptionalDouble measured) {
        boolean wasFrozen = frozenNormal.isFrozen();
        OptionalDouble normal = frozenNormal.normal(now, measured);
        if (wasFrozen && !frozenNormal.isFrozen()) {
            log.info("Normal hold time unfrozen: the slow minutes have left the last hour");
        }
        return normal;
    }

    private void freezeNormal(Instant now, Diagnosis diagnosis) {
        boolean wasFrozen = frozenNormal.isFrozen();
        OptionalDouble history = !wasFrozen && diagnosis.problem() == Problem.SLOW_QUERIES
                ? prometheus.query(holdTimeHistoryQuery) : OptionalDouble.empty();
        frozenNormal.onTick(now, diagnosis.problem(), diagnosis.holdSecondsNormal(), history);
        if (wasFrozen || !frozenNormal.isFrozen()) {
            return;
        }
        double frozen = frozenNormal.frozenValue().getAsDouble();
        if (frozen == diagnosis.holdSecondsNormal()) {
            log.info("Normal hold time frozen at {} ms while queries are slow", String.format("%.1f", frozen * 1000));
        } else {
            log.info("Normal hold time {} ms is over {}x the 24h history; frozen at the history {} ms instead",
                    String.format("%.1f", diagnosis.holdSecondsNormal() * 1000),
                    (long) FrozenNormal.MAX_TIMES_HISTORY, String.format("%.1f", frozen * 1000));
        }
    }

    private boolean appIsDown() {
        OptionalDouble up = prometheus.query(APP_UP_QUERY);
        boolean down = up.isPresent() && up.getAsDouble() == 0;
        if (down && !appWasDown) {
            log.warn("App is not answering Prometheus (up == 0); skipping the forecast");
        } else if (down) {
            log.info("App is still not answering Prometheus (up == 0); skipping the forecast");
        } else if (appWasDown) {
            log.info("App is answering Prometheus again");
        }
        appWasDown = down;
        return down;
    }

    public void endWarning() {
        warnings.end();
        log.info("Warning ended: its prediction has been scored");
    }

    private void restoreFrozenNormal(Instant now, OptionalDouble measured) {
        OptionalDouble history = prometheus.query(holdTimeHistoryQuery);
        if (frozenNormal.restore(now, measured, history)) {
            log.info("Normal hold time {} ms is over {}x the 24h history after a restart; "
                            + "frozen at the history {} ms until the last hour is clear",
                    String.format("%.1f", measured.getAsDouble() * 1000), (long) FrozenNormal.MAX_TIMES_HISTORY,
                    String.format("%.1f", history.getAsDouble() * 1000));
        }
    }

    private void refillSlowdowns(Instant now) {
        if (slowdownTimeLimit.isZero()) {
            slowdownsRefilled = true;
            return;
        }
        Instant start = now.minus(slowdownTimeLimit);
        List<Point> holdTimesNow = prometheus.queryRange(holdTimeNowQuery, start, now, STEP);
        Map<Instant, Double> normals = prometheus.queryRange(holdTimeNormalQuery, start, now, STEP).stream()
                .collect(Collectors.toMap(Point::time, Point::value, (first, second) -> second));
        slowdownsRefilled = true;
        for (Point point : holdTimesNow) {
            Double measured = normals.get(point.time());
            OptionalDouble normal = frozenNormal.isFrozen() ? frozenNormal.frozenValue()
                    : measured == null ? OptionalDouble.empty() : OptionalDouble.of(measured);
            Diagnosis past = Diagnosis.of(OptionalDouble.of(point.value()), normal);
            slowdowns.onTick(point.time(), past.problem());
        }
        if (holdTimesNow.isEmpty() || Duration.between(holdTimesNow.get(0).time(),
                holdTimesNow.get(holdTimesNow.size() - 1).time()).compareTo(slowdownTimeLimit) < 0) {
            noHistoryUntil = now.plus(slowdownTimeLimit);
            log.info("Not enough hold time history for the last {} min; holding slow-query warnings for {} min",
                    slowdownTimeLimit.toMinutes(), slowdownTimeLimit.toMinutes());
        } else if (slowdowns.isSlow()) {
            log.warn("Resumed a slowdown: queries were slow for the last {} min", slowdownTimeLimit.toMinutes());
        } else {
            log.info("Refilled the slowdown notes from the last {} min", slowdownTimeLimit.toMinutes());
        }
    }

    private void resumeActiveWarning() {
        try {
            if (store.hasActiveWarning()) {
                warnings.resume();
                log.info("Resumed an active warning from the database");
            }
        } catch (DataAccessException e) {
            log.error("Could not check the database for an active warning", e);
        }
    }

    private void saveWarning(Instant now, double minutesLeft, double lowPoint, double slope, Problem problem) {
        try {
            store.warningStarted(now, minutesLeft, lowPoint, slope, problem);
        } catch (DataAccessException e) {
            log.error("Could not save the warning", e);
        }
    }

    private void saveClear(Instant now) {
        try {
            store.warningCleared(now);
        } catch (DataAccessException e) {
            log.error("Could not save that the warning cleared", e);
        }
    }

    private double checkedTarget(double target, double poolSize, Trend.Line line) {
        if (target >= poolSize || line.latest() < target) {
            return target;
        }
        OptionalDouble worstWait = prometheus.query(WORST_WAIT_QUERY);
        if (!EffectivelyFull.contradicted(target, poolSize, line.latest(), worstWait)) {
            return target;
        }
        log.info("Traffic data looks wrong (fails at {} of {}, but the worst wait is {} s); using the whole pool",
                (long) target, (long) poolSize, String.format("%.2f", worstWait.orElse(0)));
        return poolSize;
    }

    private static String holdTimeQuery(String range) {
        return "sum(rate(hikaricp_connections_usage_seconds_sum" + range + "))"
                + " / sum(rate(hikaricp_connections_usage_seconds_count" + range + "))";
    }

    private static String describe(OptionalDouble minutesLeft, double lowPoint, double failsAt, double poolSize,
                                   OptionalDouble connectionsNeeded, boolean slowQueries, double slope) {
        String slopeText = String.format("%+.2f", slope);
        if (minutesLeft.isEmpty()) {
            return "stable, no failure predicted (slope " + slopeText + "/min)";
        }
        if (slowQueries) {
            return String.format("pool full in %.1f min (average busy %.1f, fails at %d of %d, "
                            + "queries are slow so the whole pool counts, +%d%% for the queue, slope %s/min)",
                    minutesLeft.getAsDouble(), lowPoint, (long) failsAt, (long) poolSize,
                    Math.round((Forecast.QUEUE_STRETCH - 1) * 100), slopeText);
        }
        String traffic = "no traffic data";
        if (connectionsNeeded.isPresent()) {
            traffic = String.format("busy period needs %.2f", connectionsNeeded.getAsDouble());
        }
        return String.format("pool full in %.1f min (low point %d, fails at %d of %d, %s, slope %s/min)",
                minutesLeft.getAsDouble(), (long) lowPoint, (long) failsAt, (long) poolSize, traffic, slopeText);
    }
}
