package com.daniel.monitor_demo.slow;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class QueryDelayTest {

    private JdbcTemplate jdbc;
    private QueryDelay delay;

    @BeforeEach
    void setUp() {
        jdbc = mock(JdbcTemplate.class);
        delay = new QueryDelay(jdbc, Duration.ofMillis(500));
    }

    @Test
    void startsWithNoDelay() {
        assertThat(delay.millis()).isZero();
    }

    @Test
    void eachIncreaseAddsOneStep() {
        delay.increase();

        assertThat(delay.increase()).isEqualTo(1000);
        assertThat(delay.millis()).isEqualTo(1000);
    }

    @Test
    void resetRemovesTheDelay() {
        delay.increase();

        delay.reset();

        assertThat(delay.millis()).isZero();
    }

    @Test
    void noDelayMeansNoSleepQuery() {
        delay.slowDown();

        verify(jdbc, never()).execute(anyString());
    }

    @Test
    void slowDownSleepsInTheDatabaseForTheCurrentDelay() {
        delay.increase();
        delay.increase();
        delay.increase();

        delay.slowDown();

        verify(jdbc).execute("SELECT pg_sleep(1.500)");
    }
}
