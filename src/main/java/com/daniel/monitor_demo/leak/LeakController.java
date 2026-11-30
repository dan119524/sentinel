package com.daniel.monitor_demo.leak;

import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Simulates a connection leak for testing Sentinel's predictions.
 *
 * Each call to POST /test/leak borrows one connection from the pool and never
 * returns it, like a patient who goes home while their bed still shows as occupied.
 *
 * Only active with the "leak-test" profile, so it never runs in normal use:
 *   ./mvnw spring-boot:run -Dspring-boot.run.profiles=leak-test
 */
@RestController
@RequestMapping("/test/leak")
@Profile("leak-test")
public class LeakController {

    private final DataSource dataSource;

    // Holds the leaked connections so they stay checked out of the pool.
    private final List<Connection> leaked = new ArrayList<>();

    public LeakController(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /** POST /test/leak: borrows one connection and never returns it. */
    @PostMapping
    public ResponseEntity<Map<String, Integer>> leak() {
        try {
            Connection connection = dataSource.getConnection();
            synchronized (leaked) {
                leaked.add(connection);
                return ResponseEntity.ok(Map.of("leaked", leaked.size()));
            }
        } catch (SQLException e) {
            // The pool is exhausted: no connection became free before the timeout.
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("leaked", count()));
        }
    }

    /** GET /test/leak: shows how many connections are currently leaked. */
    @GetMapping
    public Map<String, Integer> status() {
        return Map.of("leaked", count());
    }

    /** DELETE /test/leak: returns every leaked connection to the pool, to reset between test runs. */
    @DeleteMapping
    public Map<String, Integer> releaseAll() {
        int released;
        synchronized (leaked) {
            released = leaked.size();
            for (Connection connection : leaked) {
                try {
                    connection.close();
                } catch (SQLException ignored) {
                    // Already closed or broken: nothing more to release.
                }
            }
            leaked.clear();
        }
        return Map.of("released", released);
    }

    private int count() {
        synchronized (leaked) {
            return leaked.size();
        }
    }
}
