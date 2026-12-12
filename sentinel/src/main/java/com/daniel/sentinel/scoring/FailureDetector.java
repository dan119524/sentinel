package com.daniel.sentinel.scoring;

import com.daniel.sentinel.forecast.EffectivelyFull;
import com.daniel.sentinel.prometheus.Point;
import com.daniel.sentinel.prometheus.PrometheusClient;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

@Component
public class FailureDetector {

    static final String SLOW_WAIT_QUERY =
            "max(hikaricp_connections_acquire_seconds_max) >= " + (long) EffectivelyFull.FAILURE_WAIT_SECONDS;
    static final String UNREACHABLE_QUERY = "min(up{job=\"monitor-demo\"}) == 0";
    private static final Duration STEP = Duration.ofSeconds(15);

    private final PrometheusClient prometheus;

    public FailureDetector(PrometheusClient prometheus) {
        this.prometheus = prometheus;
    }

    public Optional<Instant> firstFailure(Instant from, Instant to) {
        if (!from.isBefore(to)) {
            return Optional.empty();
        }
        return Stream.of(SLOW_WAIT_QUERY, UNREACHABLE_QUERY)
                .map(query -> first(prometheus.queryRange(query, from, to, STEP)))
                .flatMap(Optional::stream)
                .min(Instant::compareTo);
    }

    private static Optional<Instant> first(List<Point> points) {
        return points.stream().map(Point::time).min(Instant::compareTo);
    }
}
