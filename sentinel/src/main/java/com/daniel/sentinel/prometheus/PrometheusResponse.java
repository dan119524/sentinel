package com.daniel.sentinel.prometheus;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public record PrometheusResponse(String status, Data data) {

    public record Data(String resultType, List<Sample> result) {
    }

    public record Sample(Map<String, String> metric, List<Object> value, List<List<Object>> values) {

        public double number() {
            return Double.parseDouble(value.get(1).toString());
        }

        public List<Point> points() {
            return values.stream().map(Sample::toPoint).toList();
        }

        private static Point toPoint(List<Object> pair) {
            double seconds = Double.parseDouble(pair.get(0).toString());
            Instant time = Instant.ofEpochMilli(Math.round(seconds * 1000));
            return new Point(time, Double.parseDouble(pair.get(1).toString()));
        }
    }
}
