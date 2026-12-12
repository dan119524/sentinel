package com.daniel.sentinel.forecast;

import com.daniel.sentinel.prometheus.Point;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class TrendTest {

    private static final Instant START = Instant.ofEpochSecond(1796347800);

    @Test
    void aSteadyRiseGivesItsRatePerMinute() {
        List<Point> points = everyThirtySeconds(0, 0.5, 1, 1.5, 2, 2.5, 3, 3.5, 4);

        assertThat(Trend.slopePerMinute(points)).hasValueCloseTo(1.0, within(1e-9));
    }

    @Test
    void theFittedLineOfAStraightRiseEndsAtTheLastPoint() {
        List<Point> points = everyThirtySeconds(0, 0.5, 1, 1.5, 2, 2.5, 3, 3.5, 4);

        assertThat(Trend.fit(points)).hasValueSatisfying(line -> {
            assertThat(line.slopePerMinute()).isCloseTo(1.0, within(1e-9));
            assertThat(line.latest()).isCloseTo(4.0, within(1e-9));
        });
    }

    @Test
    void theFittedLineSmoothsAStepThatJustHappened() {
        List<Point> points = everyThirtySeconds(0, 0, 0, 0, 1, 1, 1, 1, 2);

        assertThat(Trend.fit(points)).hasValueSatisfying(line -> {
            assertThat(line.slopePerMinute()).isCloseTo(7.0 / 15, within(1e-9));
            assertThat(line.latest()).isCloseTo(1.6, within(1e-9));
        });
    }

    @Test
    void noLineFromTooFewPoints() {
        assertThat(Trend.fit(everyThirtySeconds(0, 1, 2, 3, 4, 5, 6, 7))).isEmpty();
    }

    @Test
    void aFlatLineHasNoSlope() {
        List<Point> points = everyThirtySeconds(3, 3, 3, 3, 3, 3, 3, 3, 3);

        assertThat(Trend.slopePerMinute(points)).hasValueCloseTo(0.0, within(1e-9));
    }

    @Test
    void aStaircaseRisingOneStepPerTwoMinutesGivesHalfAConnectionPerMinute() {
        List<Point> points = everyThirtySeconds(0, 0, 0, 0, 1, 1, 1, 1, 2, 2, 2, 2, 3);

        assertThat(Trend.slopePerMinute(points)).hasValueCloseTo(0.5, within(0.05));
    }

    @Test
    void aFallGivesANegativeSlope() {
        List<Point> points = everyThirtySeconds(8, 7, 6, 5, 4, 3, 2, 1, 0);

        assertThat(Trend.slopePerMinute(points)).hasValueCloseTo(-2.0, within(1e-9));
    }

    @Test
    void fewerThanNinePointsGiveNoSlope() {
        List<Point> points = everyThirtySeconds(0, 1, 2, 3, 4, 5, 6, 7);

        assertThat(Trend.slopePerMinute(points)).isEmpty();
    }

    @Test
    void ninePointsAreEnough() {
        List<Point> points = everyThirtySeconds(0, 1, 2, 3, 4, 5, 6, 7, 8);

        assertThat(Trend.slopePerMinute(points)).isPresent();
    }

    @Test
    void pointsAllAtTheSameTimeGiveNoSlope() {
        List<Point> points = new ArrayList<>();
        for (int i = 0; i < Trend.MIN_POINTS; i++) {
            points.add(new Point(START, i));
        }

        assertThat(Trend.slopePerMinute(points)).isEmpty();
    }

    private static List<Point> everyThirtySeconds(double... values) {
        List<Point> points = new ArrayList<>();
        for (int i = 0; i < values.length; i++) {
            points.add(new Point(START.plusSeconds(30L * i), values[i]));
        }
        return points;
    }
}
