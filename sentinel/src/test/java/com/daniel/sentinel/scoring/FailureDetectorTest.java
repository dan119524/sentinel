package com.daniel.sentinel.scoring;

import com.daniel.sentinel.prometheus.Point;
import com.daniel.sentinel.prometheus.PrometheusClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class FailureDetectorTest {

    private static final Instant FROM = Instant.parse("2026-12-09T10:00:00Z");
    private static final Instant TO = FROM.plusSeconds(1200);

    private PrometheusClient prometheus;
    private FailureDetector detector;

    @BeforeEach
    void setUp() {
        prometheus = mock(PrometheusClient.class);
        detector = new FailureDetector(prometheus);
        when(prometheus.queryRange(anyString(), any(), any(), any())).thenReturn(List.of());
    }

    private void givenFailures(String query, long... secondsAfterFrom) {
        List<Point> points = java.util.Arrays.stream(secondsAfterFrom)
                .mapToObj(s -> new Point(FROM.plusSeconds(s), 1))
                .toList();
        when(prometheus.queryRange(eq(query), eq(FROM), eq(TO), eq(Duration.ofSeconds(15)))).thenReturn(points);
    }

    @Test
    void noFailureWhenNeitherSignalFires() {
        assertThat(detector.firstFailure(FROM, TO)).isEmpty();
    }

    @Test
    void aSlowWaitIsAFailure() {
        givenFailures(FailureDetector.SLOW_WAIT_QUERY, 300, 315);

        assertThat(detector.firstFailure(FROM, TO)).contains(FROM.plusSeconds(300));
    }

    @Test
    void theAppBecomingUnreachableIsAFailure() {
        givenFailures(FailureDetector.UNREACHABLE_QUERY, 500);

        assertThat(detector.firstFailure(FROM, TO)).contains(FROM.plusSeconds(500));
    }

    @Test
    void whicheverSignalComesFirstWins() {
        givenFailures(FailureDetector.SLOW_WAIT_QUERY, 600);
        givenFailures(FailureDetector.UNREACHABLE_QUERY, 495, 510);

        assertThat(detector.firstFailure(FROM, TO)).contains(FROM.plusSeconds(495));
    }

    @Test
    void anEmptyRangeDoesNotQueryPrometheus() {
        PrometheusClient untouched = mock(PrometheusClient.class);

        assertThat(new FailureDetector(untouched).firstFailure(TO, TO)).isEmpty();
        verifyNoInteractions(untouched);
    }
}
