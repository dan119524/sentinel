package com.daniel.sentinel.lowpoint;

import com.daniel.sentinel.forecast.Forecast;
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
    private static final String POOL_SIZE_QUERY = "hikaricp_connections_max";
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
            if (minutesLeft.isPresent()) {
                log.info("Forecast: pool full in {} min (low point {} of {}, slope {}/min)",
                        String.format("%.1f", minutesLeft.getAsDouble()), (long) lowPoint,
                        (long) poolSize.getAsDouble(), String.format("%+.2f", slope.getAsDouble()));
            } else {
                log.info("Forecast: stable, no failure predicted (slope {}/min)",
                        String.format("%+.2f", slope.getAsDouble()));
            }
        } catch (RestClientException e) {
            log.warn("Could not read from Prometheus: {}", e.getMessage());
        }
    }
}
