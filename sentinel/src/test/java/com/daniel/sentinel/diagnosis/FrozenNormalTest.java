package com.daniel.sentinel.diagnosis;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.OptionalDouble;

import static org.assertj.core.api.Assertions.assertThat;

class FrozenNormalTest {

    private static final Instant START = Instant.parse("2026-12-14T21:15:00Z");
    private static final OptionalDouble USUAL = OptionalDouble.of(0.0047);
    private static final OptionalDouble CREPT_UP = OptionalDouble.of(1.5);
    private static final OptionalDouble NO_HISTORY = OptionalDouble.empty();

    private FrozenNormal normal;

    @BeforeEach
    void setUp() {
        normal = new FrozenNormal(Duration.ofMinutes(66));
    }

    private static Instant after(int minutes) {
        return START.plus(Duration.ofMinutes(minutes));
    }

    @Test
    void usesTheMeasuredNormalWhenQueriesAreFine() {
        normal.onTick(after(0), Problem.LEAK, USUAL.getAsDouble(), NO_HISTORY);

        assertThat(normal.normal(after(1), CREPT_UP)).isEqualTo(CREPT_UP);
        assertThat(normal.isFrozen()).isFalse();
    }

    @Test
    void freezesTheNormalFromTheFirstSlowTick() {
        normal.onTick(after(0), Problem.SLOW_QUERIES, USUAL.getAsDouble(), NO_HISTORY);

        assertThat(normal.isFrozen()).isTrue();
        assertThat(normal.normal(after(20), CREPT_UP)).isEqualTo(USUAL);
    }

    @Test
    void laterSlowTicksDoNotMoveTheFrozenValue() {
        normal.onTick(after(0), Problem.SLOW_QUERIES, USUAL.getAsDouble(), NO_HISTORY);
        normal.onTick(after(10), Problem.SLOW_QUERIES, CREPT_UP.getAsDouble(), NO_HISTORY);

        assertThat(normal.normal(after(11), CREPT_UP)).isEqualTo(USUAL);
    }

    @Test
    void staysFrozenUntilTheSlowMinutesHaveLeftTheWindow() {
        normal.onTick(after(0), Problem.SLOW_QUERIES, USUAL.getAsDouble(), NO_HISTORY);
        normal.onTick(after(30), Problem.LEAK, USUAL.getAsDouble(), NO_HISTORY);

        assertThat(normal.normal(after(95), CREPT_UP)).isEqualTo(USUAL);
        assertThat(normal.normal(after(96), CREPT_UP)).isEqualTo(CREPT_UP);
        assertThat(normal.isFrozen()).isFalse();
    }

    @Test
    void aNewSlowdownBeforeThawingKeepsTheOldValue() {
        normal.onTick(after(0), Problem.SLOW_QUERIES, USUAL.getAsDouble(), NO_HISTORY);
        normal.onTick(after(30), Problem.LEAK, USUAL.getAsDouble(), NO_HISTORY);
        normal.onTick(after(60), Problem.SLOW_QUERIES, USUAL.getAsDouble(), NO_HISTORY);

        assertThat(normal.normal(after(130), CREPT_UP)).isEqualTo(USUAL);
    }

    @Test
    void unknownTicksNeitherFreezeNorStartTheThaw() {
        normal.onTick(after(0), Problem.UNKNOWN, USUAL.getAsDouble(), NO_HISTORY);
        assertThat(normal.isFrozen()).isFalse();

        normal.onTick(after(1), Problem.SLOW_QUERIES, USUAL.getAsDouble(), NO_HISTORY);
        normal.onTick(after(2), Problem.UNKNOWN, USUAL.getAsDouble(), NO_HISTORY);

        assertThat(normal.normal(after(200), CREPT_UP)).isEqualTo(USUAL);
    }

    @Test
    void freezesTheHistoryWhenTheNormalIsOverThreeTimesIt() {
        normal.onTick(after(0), Problem.SLOW_QUERIES, 2.0124, OptionalDouble.of(0.0042));

        assertThat(normal.frozenValue()).isEqualTo(OptionalDouble.of(0.0042));
    }

    @Test
    void keepsABelievableNormalEvenWhenItIsAboveTheHistory() {
        normal.onTick(after(0), Problem.SLOW_QUERIES, 0.0077, OptionalDouble.of(0.0036));

        assertThat(normal.frozenValue()).isEqualTo(OptionalDouble.of(0.0077));
    }

    @Test
    void freezesTheNormalWhenThereIsNoHistory() {
        normal.onTick(after(0), Problem.SLOW_QUERIES, 2.0124, NO_HISTORY);

        assertThat(normal.frozenValue()).isEqualTo(OptionalDouble.of(2.0124));
    }

    @Test
    void doesNotFreezeANumberThatIsNotThere() {
        normal.onTick(after(0), Problem.SLOW_QUERIES, Double.NaN, NO_HISTORY);

        assertThat(normal.isFrozen()).isFalse();
    }

    @Test
    void afterARestartInsideASlowHourFreezesTheHistoryUntilTheSlowMinutesHaveLeft() {
        assertThat(normal.restore(after(0), CREPT_UP, USUAL)).isTrue();

        assertThat(normal.normal(after(65), CREPT_UP)).isEqualTo(USUAL);
        assertThat(normal.normal(after(66), CREPT_UP)).isEqualTo(CREPT_UP);
    }

    @Test
    void afterARestartInsideASlowHourStaysFrozenWhileQueriesAreStillSlow() {
        normal.restore(after(0), CREPT_UP, USUAL);
        normal.onTick(after(1), Problem.SLOW_QUERIES, USUAL.getAsDouble(), NO_HISTORY);

        assertThat(normal.normal(after(90), CREPT_UP)).isEqualTo(USUAL);
    }

    @Test
    void afterARestartWithANormalHourNothingIsFrozen() {
        assertThat(normal.restore(after(0), OptionalDouble.of(0.006), USUAL)).isFalse();
        assertThat(normal.restore(after(0), CREPT_UP, NO_HISTORY)).isFalse();

        assertThat(normal.isFrozen()).isFalse();
    }
}
