package com.daniel.monitor_demo.leak;

import com.zaxxer.hikari.HikariDataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLTransientConnectionException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/test/leak")
@Profile("leak-test")
public class LeakController {

    private static final Logger log = LoggerFactory.getLogger(LeakController.class);

    private final HikariDataSource dataSource;

    private final List<Connection> leaked = new ArrayList<>();

    public LeakController(HikariDataSource dataSource) {
        this.dataSource = dataSource;
    }

    @PostMapping
    public ResponseEntity<Map<String, Integer>> leak() {
        try {
            Connection connection = dataSource.getConnection();
            synchronized (leaked) {
                leaked.add(connection);
                return ResponseEntity.ok(Map.of("leaked", leaked.size()));
            }
        } catch (SQLTransientConnectionException e) {
            if (poolIsFull()) {
                return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                        .body(Map.of("leaked", count()));
            }
            return connectionFailed(e);
        } catch (SQLException e) {
            return connectionFailed(e);
        }
    }

    private boolean poolIsFull() {
        return dataSource.getHikariPoolMXBean().getActiveConnections() >= dataSource.getMaximumPoolSize();
    }

    private ResponseEntity<Map<String, Integer>> connectionFailed(SQLException e) {
        log.error("Could not borrow a connection, and the pool is not full", e);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Map.of("leaked", count()));
    }

    @GetMapping
    public Map<String, Integer> status() {
        return Map.of("leaked", count());
    }

    @DeleteMapping
    public Map<String, Integer> releaseAll() {
        int released = 0;
        synchronized (leaked) {
            for (Connection connection : leaked) {
                try {
                    connection.close();
                    released++;
                } catch (SQLException e) {
                    log.warn("Could not close a leaked connection", e);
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
