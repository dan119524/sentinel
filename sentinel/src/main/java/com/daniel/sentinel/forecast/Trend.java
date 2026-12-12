package com.daniel.sentinel.forecast;

import com.daniel.sentinel.prometheus.Point;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;

public final class Trend {

    public static final int MIN_POINTS = 9;

    private static final double MILLIS_PER_MINUTE = Duration.ofMinutes(1).toMillis();

    private Trend() {
    }

    public record Line(double slopePerMinute, double latest) {
    }

    public static OptionalDouble slopePerMinute(List<Point> points) {
        return fit(points).map(line -> OptionalDouble.of(line.slopePerMinute())).orElse(OptionalDouble.empty());
    }

    public static Optional<Line> fit(List<Point> points) {
        if (points.size() < MIN_POINTS) {
            return Optional.empty();
        }

        Instant origin = points.get(0).time();
        double meanX = points.stream().mapToDouble(point -> minutesSince(origin, point)).average().orElseThrow();
        double meanY = points.stream().mapToDouble(Point::value).average().orElseThrow();

        double covariance = 0;
        double variance = 0;
        for (Point point : points) {
            double dx = minutesSince(origin, point) - meanX;
            covariance += dx * (point.value() - meanY);
            variance += dx * dx;
        }

        if (variance == 0) {
            return Optional.empty();
        }
        double slope = covariance / variance;
        double lastX = minutesSince(origin, points.get(points.size() - 1));
        return Optional.of(new Line(slope, meanY + slope * (lastX - meanX)));
    }

    private static double minutesSince(Instant origin, Point point) {
        return Duration.between(origin, point.time()).toMillis() / MILLIS_PER_MINUTE;
    }
}
