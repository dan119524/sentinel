# 1. Simulate connection leaks with an endpoint behind a Spring profile

Date: 2026-12-03

## Status

Accepted

## Context

Sentinel's first prediction target is database connection pool exhaustion caused by a leak. To test the prediction, the app has to leak connections on demand, at a controlled rate, and be reset between test runs.

An endpoint that drains the connection pool must never be reachable in normal use.

## Decision

`LeakController` exposes `/test/leak`:

- `POST` borrows one connection from the pool and keeps a reference to it so it is never returned.
- `GET` reports how many connections are currently leaked.
- `DELETE` closes every leaked connection, returning them to the pool, so each test run starts from a clean pool.

The controller is annotated `@Profile("leak-test")`, so the bean only exists when that profile is active:

```bash
./mvnw spring-boot:run -Dspring-boot.run.profiles=leak-test
```

## Consequences

- Running the app without the profile has no leak endpoint at all; `scripts/traffic.sh` checks for it and exits with the command above if it is missing.
- When the pool is full, `POST` blocks for HikariCP's connection timeout (30 seconds by default) before failing with 503.
