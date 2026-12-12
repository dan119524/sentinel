package com.daniel.sentinel.forecast;

import org.junit.jupiter.api.Test;

import java.util.OptionalDouble;

import static org.assertj.core.api.Assertions.assertThat;

class EffectivelyFullTest {

    @Test
    void lightTrafficNeedsOneFreeConnectionSoTheWholePoolCounts() {
        assertThat(EffectivelyFull.at(10, OptionalDouble.of(0.24))).isEqualTo(10);
    }

    @Test
    void exactlyOneConnectionNeededStillCountsTheWholePool() {
        assertThat(EffectivelyFull.at(10, OptionalDouble.of(1.0))).isEqualTo(10);
    }

    @Test
    void heavyTrafficRoundsUpToWholeConnections() {
        assertThat(EffectivelyFull.at(10, OptionalDouble.of(2.3))).isEqualTo(8);
    }

    @Test
    void noTrafficNeverTargetsMoreThanThePool() {
        assertThat(EffectivelyFull.at(10, OptionalDouble.of(0))).isEqualTo(10);
    }

    @Test
    void missingTrafficDataFallsBackToThePool() {
        assertThat(EffectivelyFull.at(10, OptionalDouble.empty())).isEqualTo(10);
    }
}
