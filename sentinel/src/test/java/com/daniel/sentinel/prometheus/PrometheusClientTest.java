package com.daniel.sentinel.prometheus;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.OptionalDouble;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class PrometheusClientTest {

    private MockRestServiceServer server;
    private PrometheusClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://prometheus.test");
        server = MockRestServiceServer.bindTo(builder).build();
        client = new PrometheusClient(builder.build());
    }

    @Test
    void readsTheValueOfTheFirstSample() {
        server.expect(requestTo(startsWith("http://prometheus.test/api/v1/query")))
                .andExpect(queryParam("query", "min_over_time%28hikaricp_connections_active%5B2m%5D%29"))
                .andRespond(withSuccess("""
                        {"status":"success","data":{"resultType":"vector","result":[
                          {"metric":{"pool":"HikariPool-1"},"value":[1796347893.530,"3"]}
                        ]}}
                        """, MediaType.APPLICATION_JSON));

        OptionalDouble lowPoint = client.query("min_over_time(hikaricp_connections_active[2m])");

        assertThat(lowPoint).hasValue(3.0);
        server.verify();
    }

    @Test
    void returnsEmptyWhenThereIsNoData() {
        server.expect(requestTo(startsWith("http://prometheus.test/api/v1/query")))
                .andRespond(withSuccess("""
                        {"status":"success","data":{"resultType":"vector","result":[]}}
                        """, MediaType.APPLICATION_JSON));

        assertThat(client.query("up")).isEmpty();
    }
}
