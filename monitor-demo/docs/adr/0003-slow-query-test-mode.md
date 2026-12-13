# 3. Simulate slow queries with a growing delay behind a Spring profile

Date: 2026-12-11

## Status

Accepted

## Context

Sentinel diagnoses a warning as slow queries when connections are held at least twice as long as in the hour before (see the README). To see that in a live run, the app has to get slower on demand, at a controlled rate, and be reset between runs, like the leak test (ADR 1).

The leak test's traffic (50 orders per second busy, 1 per second quiet) does not work for this. At 50 orders per second the busy phase needs all 10 connections once each order holds one for about 0.2 seconds, while the quiet phase's low point only rises once an order holds its connection for more than 1 second. The pool would jam with flat low points, so Sentinel would never warn and there would be nothing to diagnose.

## Decision

`QueryDelay` and `SlowQueryController` expose `/test/slow`, only with the `slow-test` profile:

- `POST` adds one step (`slow-test.step`, 500 ms by default) to the delay.
- `GET` reports the current delay.
- `DELETE` sets it back to 0.

While the delay is above 0, `POST /orders` runs `SELECT pg_sleep(delay)` in the same transaction as the insert, so the order holds its connection for that long.

`scripts/slow-traffic.sh` sends steady traffic, 2 orders per second, with no busy or quiet phases. It first runs a 6-minute warm-up with no delay, so the hour before has normal hold times to compare with. Then it adds one step every 2-minute cycle. At 2 orders per second, each 0.5 seconds of delay keeps about one more connection busy, so the low point rises by about 1 per cycle, like the leak. The pool is used up at about 5 seconds of delay, around cycle 10.

## Consequences

- Running the app without the profile has no `/test/slow` endpoint and no delay; `OrderController` only slows down when the `QueryDelay` bean exists.
- Orders now run in a transaction, so the sleep and the insert share one connection.
- Sentinel's "effectively full" target also falls as the delay grows, because the traffic needs more connections, so the slow test may warn earlier than the leak test.
- The orders are spread evenly, one every 0.5 seconds. The first version sent both orders of each second at the same moment, so connections got busy in pairs and the low point jumped by 2 every other cycle (2, 4, 6, 8, 10). The early jumps made Sentinel's trend line too steep, and the December 11 run's warning came about 4 minutes early.
