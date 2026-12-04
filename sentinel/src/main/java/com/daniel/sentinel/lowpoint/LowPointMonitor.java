package com.daniel.sentinel.lowpoint;

import com.daniel.sentinel.prometheus.PrometheusClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

import java.util.OptionalDouble;

@Component
public class LowPointMonitor {

    private static final String LOW_POINT_QUERY = "min_over_time(hikaricp_connections_active[2m])";

    private static final Logger log = LoggerFactory.getLogger(LowPointMonitor.class);

    private final PrometheusClient prometheus;

    public LowPointMonitor(PrometheusClient prometheus) {
        this.prometheus = prometheus;
    }

    @Scheduled(fixedRate = 30_000)
    public void logLowPoint() {
        try {
            OptionalDouble lowPoint = prometheus.query(LOW_POINT_QUERY);
            if (lowPoint.isPresent()) {
                log.info("Low point (last 2m): {} connections", (long) lowPoint.getAsDouble());
            } else {
                log.info("No connection data from the app in the last 2m");
            }
        } catch (RestClientException e) {
            log.warn("Could not read from Prometheus: {}", e.getMessage());
        }
    }
}
