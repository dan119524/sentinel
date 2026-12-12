package com.daniel.sentinel.prometheus;

import org.springframework.core.NestedExceptionUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.OptionalDouble;

public class PrometheusClient {

    private final RestClient restClient;

    public PrometheusClient(RestClient restClient) {
        this.restClient = restClient;
    }

    public OptionalDouble query(String promql) {
        PrometheusResponse response = restClient.get()
                .uri(builder -> builder.path("/api/v1/query").queryParam("query", "{q}").build(promql))
                .retrieve()
                .body(PrometheusResponse.class);

        if (response == null || response.data() == null || response.data().result().isEmpty()) {
            return OptionalDouble.empty();
        }
        return OptionalDouble.of(response.data().result().get(0).number());
    }

    public static String describe(RestClientException error) {
        if (error.getMessage() != null && !error.getMessage().isBlank()) {
            return error.getMessage();
        }
        Throwable cause = NestedExceptionUtils.getMostSpecificCause(error);
        if (cause.getMessage() != null && !cause.getMessage().isBlank()) {
            return cause.getMessage();
        }
        return cause.getClass().getSimpleName();
    }

    public List<Point> queryRange(String promql, Instant start, Instant end, Duration step) {
        PrometheusResponse response = restClient.get()
                .uri(builder -> builder.path("/api/v1/query_range")
                        .queryParam("query", "{q}")
                        .queryParam("start", start.getEpochSecond())
                        .queryParam("end", end.getEpochSecond())
                        .queryParam("step", step.toSeconds() + "s")
                        .build(promql))
                .retrieve()
                .body(PrometheusResponse.class);

        if (response == null || response.data() == null || response.data().result().isEmpty()) {
            return List.of();
        }
        return response.data().result().get(0).points();
    }
}
