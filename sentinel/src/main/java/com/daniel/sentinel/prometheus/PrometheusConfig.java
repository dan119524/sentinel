package com.daniel.sentinel.prometheus;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration
public class PrometheusConfig {

    @Bean
    PrometheusClient prometheusClient(@Value("${sentinel.prometheus.url}") String url) {
        return new PrometheusClient(RestClient.builder().baseUrl(url).build());
    }
}
