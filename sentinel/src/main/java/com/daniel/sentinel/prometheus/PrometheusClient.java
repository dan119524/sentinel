package com.daniel.sentinel.prometheus;

import org.springframework.web.client.RestClient;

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
}
