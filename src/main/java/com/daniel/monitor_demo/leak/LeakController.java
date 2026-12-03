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

@RestController
@RequestMapping("/test/leak")
@Profile("leak-test")
public class LeakController {

    private final DataSource dataSource;

    private final List<Connection> leaked = new ArrayList<>();

    public LeakController(DataSource dataSource) {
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
        } catch (SQLException e) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("leaked", count()));
        }
    }

    @GetMapping
    public Map<String, Integer> status() {
        return Map.of("leaked", count());
    }

    @DeleteMapping
    public Map<String, Integer> releaseAll() {
        int released;
        synchronized (leaked) {
            released = leaked.size();
            for (Connection connection : leaked) {
                try {
                    connection.close();
                } catch (SQLException ignored) {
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
