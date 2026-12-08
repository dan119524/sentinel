package com.daniel.sentinel.lowpoint;

import com.daniel.sentinel.forecast.Forecast;
import com.daniel.sentinel.forecast.Trend;
import com.daniel.sentinel.forecast.WarningTracker;
import com.daniel.sentinel.prometheus.Point;
import com.daniel.sentinel.prometheus.PrometheusClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.OptionalDouble;
import java.util.stream.Collectors;

@Component
public class LowPointMonitor {

    private static final String LOW_POINT_QUERY = "min_over_time(hikaricp_connections_active[2m])";
    private static final String POOL_SIZE_QUERY = "hikaricp_connections_max";
    private static final Duration STEP = Duration.ofSeconds(30);

    private static final Logger log = LoggerFactory.getLogger(LowPointMonitor.class);

    private final PrometheusClient prometheus;
    private final Duration lookback;
    private final WarningTracker warnings;

    public LowPointMonitor(PrometheusClient prometheus,
                           @Value("${sentinel.forecast.lookback}") Duration lookback,
                           @Value("${sentinel.forecast.warn-within}") Duration warnWithin) {
        this.prometheus = prometheus;
        this.lookback = lookback;
        this.warnings = new WarningTracker(warnWithin);
    }

    @Scheduled(fixedRate = 30_000)
    public void logLowPoints() {
        Instant end = Instant.now();
        try {
            List<Point> lowPoints = prometheus.queryRange(LOW_POINT_QUERY, end.minus(lookback), end, STEP);
            if (lowPoints.isEmpty()) {
                log.info("No connection data from the app in the last {}m", lookback.toMinutes());
                return;
            }
            String values = lowPoints.stream()
                    .map(point -> String.valueOf((long) point.value()))
                    .collect(Collectors.joining(", "));
            log.info("Low points (last {}m, {} points): {}", lookback.toMinutes(), lowPoints.size(), values);

            OptionalDouble slope = Trend.slopePerMinute(lowPoints);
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

            double lowPoint = lowPoints.get(lowPoints.size() - 1).value();
            OptionalDouble minutesLeft = Forecast.minutesLeft(lowPoint, poolSize.getAsDouble(), slope.getAsDouble());
            String forecast = describe(minutesLeft, lowPoint, poolSize.getAsDouble(), slope.getAsDouble());

            switch (warnings.onForecast(minutesLeft)) {
                case STARTED -> log.warn("Warning: {}", forecast);
                case ACTIVE -> log.info("Warning active: {}", forecast);
                case CLEARING -> log.info("Warning active, clear for {} of {} ticks: {}",
                        warnings.clearTicks(), WarningTracker.CLEAR_TICKS, forecast);
                case CLEARED -> log.info("Warning cleared: {}", forecast);
                case NONE -> log.info("Forecast: {}", forecast);
            }
        } catch (RestClientException e) {
            log.warn("Could not read from Prometheus: {}", e.getMessage());
        }
    }

    private static String describe(OptionalDouble minutesLeft, double lowPoint, double poolSize, double slope) {
        String slopeText = String.format("%+.2f", slope);
        if (minutesLeft.isEmpty()) {
            return "stable, no failure predicted (slope " + slopeText + "/min)";
        }
        return String.format("pool full in %.1f min (low point %d of %d, slope %s/min)",
                minutesLeft.getAsDouble(), (long) lowPoint, (long) poolSize, slopeText);
    }
}
