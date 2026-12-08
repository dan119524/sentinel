package com.daniel.sentinel.lowpoint;

import com.daniel.sentinel.forecast.Trend;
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
    private static final Duration STEP = Duration.ofSeconds(30);

    private static final Logger log = LoggerFactory.getLogger(LowPointMonitor.class);

    private final PrometheusClient prometheus;
    private final Duration lookback;

    public LowPointMonitor(PrometheusClient prometheus,
                           @Value("${sentinel.forecast.lookback}") Duration lookback) {
        this.prometheus = prometheus;
        this.lookback = lookback;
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
            if (slope.isPresent()) {
                log.info("Slope: {} connections/min", String.format("%+.2f", slope.getAsDouble()));
            } else {
                log.info("Not enough data for a slope ({} of {} points)", lowPoints.size(), Trend.MIN_POINTS);
            }
        } catch (RestClientException e) {
            log.warn("Could not read from Prometheus: {}", e.getMessage());
        }
    }
}
