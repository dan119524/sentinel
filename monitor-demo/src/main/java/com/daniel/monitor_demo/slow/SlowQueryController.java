package com.daniel.monitor_demo.slow;

import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/test/slow")
@Profile("slow-test")
public class SlowQueryController {

    private final QueryDelay delay;

    public SlowQueryController(QueryDelay delay) {
        this.delay = delay;
    }

    @PostMapping
    public Map<String, Long> slowDown() {
        return Map.of("delayMs", delay.increase());
    }

    @GetMapping
    public Map<String, Long> status() {
        return Map.of("delayMs", delay.millis());
    }

    @DeleteMapping
    public Map<String, Long> reset() {
        delay.reset();
        return Map.of("delayMs", delay.millis());
    }
}
