package com.daniel.sentinel.prometheus;

import java.util.List;
import java.util.Map;

public record PrometheusResponse(String status, Data data) {

    public record Data(String resultType, List<Sample> result) {
    }

    public record Sample(Map<String, String> metric, List<Object> value) {

        public double number() {
            return Double.parseDouble(value.get(1).toString());
        }
    }
}
