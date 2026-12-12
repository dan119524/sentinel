package com.daniel.sentinel.diagnosis;

import java.util.OptionalDouble;

public record Diagnosis(Problem problem, double holdSecondsNow, double holdSecondsNormal) {

    public static final double SLOW_FACTOR = 2;

    public static Diagnosis of(OptionalDouble holdSecondsNow, OptionalDouble holdSecondsNormal) {
        double now = holdSecondsNow.orElse(Double.NaN);
        double normal = holdSecondsNormal.orElse(Double.NaN);
        if (Double.isNaN(now) || Double.isNaN(normal) || normal <= 0) {
            return new Diagnosis(Problem.UNKNOWN, now, normal);
        }
        Problem problem = now >= SLOW_FACTOR * normal ? Problem.SLOW_QUERIES : Problem.LEAK;
        return new Diagnosis(problem, now, normal);
    }

    public String holdTimes() {
        return String.format("hold time %.1f ms, normal %.1f ms", holdSecondsNow * 1000, holdSecondsNormal * 1000);
    }

    public String describe() {
        String holdTimes = "(" + holdTimes() + ")";
        return switch (problem) {
            case LEAK -> "looks like a leak " + holdTimes;
            case SLOW_QUERIES -> "looks like slow queries " + holdTimes;
            case UNKNOWN -> "problem unknown (not enough hold time data)";
        };
    }
}
