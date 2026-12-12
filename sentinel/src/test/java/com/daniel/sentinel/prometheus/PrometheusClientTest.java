package com.daniel.sentinel.prometheus;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.net.ConnectException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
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

    @Test
    void readsARangeAsPointsInOrder() {
        server.expect(requestTo(startsWith("http://prometheus.test/api/v1/query_range")))
                .andExpect(queryParam("query", "min_over_time%28hikaricp_connections_active%5B2m%5D%29"))
                .andExpect(queryParam("start", "1796347800"))
                .andExpect(queryParam("end", "1796348160"))
                .andExpect(queryParam("step", "30s"))
                .andRespond(withSuccess("""
                        {"status":"success","data":{"resultType":"matrix","result":[
                          {"metric":{"pool":"HikariPool-1"},"values":[
                            [1796347800,"3"],[1796347830.5,"4"],[1796347860,"5"]
                          ]}
                        ]}}
                        """, MediaType.APPLICATION_JSON));

        List<Point> points = client.queryRange(
                "min_over_time(hikaricp_connections_active[2m])",
                Instant.ofEpochSecond(1796347800),
                Instant.ofEpochSecond(1796348160),
                Duration.ofSeconds(30));

        assertThat(points).containsExactly(
                new Point(Instant.ofEpochSecond(1796347800), 3.0),
                new Point(Instant.ofEpochMilli(1796347830500L), 4.0),
                new Point(Instant.ofEpochSecond(1796347860), 5.0));
        server.verify();
    }

    @Test
    void describesAnErrorByItsMessage() {
        assertThat(PrometheusClient.describe(new ResourceAccessException("I/O error: Connection refused")))
                .isEqualTo("I/O error: Connection refused");
    }

    @Test
    void describesAnErrorWithoutAMessageByItsCause() {
        ResourceAccessException error = new ResourceAccessException(null, new ConnectException("Connection refused"));

        assertThat(PrometheusClient.describe(error)).isEqualTo("Connection refused");
    }

    @Test
    void describesAnErrorWithNoMessagesAtAllByItsType() {
        ResourceAccessException error = new ResourceAccessException(null, new ConnectException());

        assertThat(PrometheusClient.describe(error)).isEqualTo("ConnectException");
    }

    @Test
    void returnsNoPointsWhenTheRangeIsEmpty() {
        server.expect(requestTo(startsWith("http://prometheus.test/api/v1/query_range")))
                .andRespond(withSuccess("""
                        {"status":"success","data":{"resultType":"matrix","result":[]}}
                        """, MediaType.APPLICATION_JSON));

        assertThat(client.queryRange("up", Instant.EPOCH, Instant.EPOCH, Duration.ofSeconds(30))).isEmpty();
    }
}
