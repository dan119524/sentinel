package com.daniel.sentinel.diagnosis;

import org.junit.jupiter.api.Test;

import java.util.OptionalDouble;

import static org.assertj.core.api.Assertions.assertThat;

class DiagnosisTest {

    @Test
    void normalHoldTimeMeansALeak() {
        Diagnosis diagnosis = Diagnosis.of(OptionalDouble.of(0.004), OptionalDouble.of(0.004));

        assertThat(diagnosis.problem()).isEqualTo(Problem.LEAK);
        assertThat(diagnosis.describe()).isEqualTo("looks like a leak (hold time 4.0 ms, normal 4.0 ms)");
    }

    @Test
    void holdTimeAtLeastTwiceNormalMeansSlowQueries() {
        Diagnosis diagnosis = Diagnosis.of(OptionalDouble.of(0.008), OptionalDouble.of(0.004));

        assertThat(diagnosis.problem()).isEqualTo(Problem.SLOW_QUERIES);
        assertThat(diagnosis.describe()).isEqualTo("looks like slow queries (hold time 8.0 ms, normal 4.0 ms)");
    }

    @Test
    void holdTimeJustUnderTwiceNormalIsStillALeak() {
        assertThat(Diagnosis.of(OptionalDouble.of(0.0079), OptionalDouble.of(0.004)).problem())
                .isEqualTo(Problem.LEAK);
    }

    @Test
    void noNormalYetMeansUnknown() {
        Diagnosis diagnosis = Diagnosis.of(OptionalDouble.of(0.004), OptionalDouble.empty());

        assertThat(diagnosis.problem()).isEqualTo(Problem.UNKNOWN);
        assertThat(diagnosis.describe()).isEqualTo("problem unknown (not enough hold time data)");
    }

    @Test
    void noRecentHoldTimeMeansUnknown() {
        assertThat(Diagnosis.of(OptionalDouble.empty(), OptionalDouble.of(0.004)).problem())
                .isEqualTo(Problem.UNKNOWN);
    }

    @Test
    void noConnectionsReturnedInTheHourBeforeMeansUnknown() {
        assertThat(Diagnosis.of(OptionalDouble.of(0.004), OptionalDouble.of(Double.NaN)).problem())
                .isEqualTo(Problem.UNKNOWN);
    }

    @Test
    void noConnectionsReturnedRecentlyMeansUnknown() {
        assertThat(Diagnosis.of(OptionalDouble.of(Double.NaN), OptionalDouble.of(0.004)).problem())
                .isEqualTo(Problem.UNKNOWN);
    }

    @Test
    void zeroNormalHoldTimeMeansUnknown() {
        assertThat(Diagnosis.of(OptionalDouble.of(0.004), OptionalDouble.of(0)).problem())
                .isEqualTo(Problem.UNKNOWN);
    }
}
