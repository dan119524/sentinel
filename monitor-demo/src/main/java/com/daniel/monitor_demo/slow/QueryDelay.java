package com.daniel.monitor_demo.slow;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;

@Component
@Profile("slow-test")
public class QueryDelay {

    private final JdbcTemplate jdbc;
    private final Duration step;
    private final AtomicLong millis = new AtomicLong();

    public QueryDelay(JdbcTemplate jdbc, @Value("${slow-test.step:500ms}") Duration step) {
        this.jdbc = jdbc;
        this.step = step;
    }

    public long increase() {
        return millis.addAndGet(step.toMillis());
    }

    public long millis() {
        return millis.get();
    }

    public void reset() {
        millis.set(0);
    }

    public void slowDown() {
        long current = millis.get();
        if (current > 0) {
            jdbc.execute(String.format(Locale.ROOT, "SELECT pg_sleep(%.3f)", current / 1000.0));
        }
    }
}
