package com.daniel.sentinel.prometheus;

import java.time.Instant;

public record Point(Instant time, double value) {
}
