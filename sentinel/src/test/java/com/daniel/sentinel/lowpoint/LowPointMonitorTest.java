package com.daniel.sentinel.lowpoint;

import com.daniel.sentinel.prometheus.Point;
import com.daniel.sentinel.prometheus.PrometheusClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalDouble;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(OutputCaptureExtension.class)
class LowPointMonitorTest {

    private static final Instant START = Instant.ofEpochSecond(1796347800);

    private PrometheusClient prometheus;
    private LowPointMonitor monitor;

    @BeforeEach
    void setUp() {
        prometheus = mock(PrometheusClient.class);
        monitor = new LowPointMonitor(prometheus, Duration.ofMinutes(6), Duration.ofMinutes(10));
    }

    @Test
    void forecastsWithoutWarningWhenFailureIsFarAway(CapturedOutput output) {
        givenLowPoints(0, 0.25, 0.5, 0.75, 1, 1.25, 1.5, 1.75, 2);
        when(prometheus.query("hikaricp_connections_max")).thenReturn(OptionalDouble.of(10));

        monitor.logLowPoints();

        assertThat(output).contains("Forecast: pool full in 16.0 min (low point 2 of 10, slope +0.50/min)")
                .doesNotContain("WARN");
    }

    @Test
    void warnsWhenThePoolIsFullWithinTenMinutes(CapturedOutput output) {
        givenLowPoints(2, 2.5, 3, 3.5, 4, 4.5, 5, 5.5, 6);
        when(prometheus.query("hikaricp_connections_max")).thenReturn(OptionalDouble.of(10));

        monitor.logLowPoints();
        monitor.logLowPoints();

        assertThat(output).contains("WARN")
                .contains("Warning: pool full in 4.0 min (low point 6 of 10, slope +1.00/min)")
                .contains("Warning active: pool full in 4.0 min");
    }

    @Test
    void saysStableWhenThePoolIsNotFilling(CapturedOutput output) {
        givenLowPoints(3, 3, 3, 3, 3, 3, 3, 3, 3);
        when(prometheus.query("hikaricp_connections_max")).thenReturn(OptionalDouble.of(10));

        monitor.logLowPoints();

        assertThat(output).contains("Forecast: stable, no failure predicted (slope +0.00/min)");
    }

    @Test
    void ticksWithoutDataDoNotClearAWarning(CapturedOutput output) {
        List<Point> filling = points(2, 2.5, 3, 3.5, 4, 4.5, 5, 5.5, 6);
        when(prometheus.queryRange(anyString(), any(), any(), any()))
                .thenReturn(filling, List.of(), List.of(), List.of(), filling);
        when(prometheus.query("hikaricp_connections_max")).thenReturn(OptionalDouble.of(10));

        for (int tick = 0; tick < 5; tick++) {
            monitor.logLowPoints();
        }

        assertThat(output).contains("Warning active: pool full in 4.0 min")
                .doesNotContain("Warning cleared");
    }

    @Test
    void skipsTheForecastWhenThePoolSizeIsMissing(CapturedOutput output) {
        givenLowPoints(2, 2.5, 3, 3.5, 4, 4.5, 5, 5.5, 6);
        when(prometheus.query(anyString())).thenReturn(OptionalDouble.empty());

        monitor.logLowPoints();

        assertThat(output).contains("No pool size from the app").doesNotContain("Forecast:");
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
