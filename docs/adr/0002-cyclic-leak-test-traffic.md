# 2. Cyclic traffic with one leak per cycle for the sped-up leak test

Date: 2026-12-03

## Status

Accepted

## Context

Sentinel predicts pool exhaustion from the low points of connections in use (see the README). The test traffic has to produce clear low points, and the leak has to raise them by a known amount, on a clock short enough to run in minutes.

## Decision

`scripts/traffic.sh` runs repeating cycles of a busy phase followed by a quiet phase (60 seconds each by default, at 50 and 1 orders per second). One connection is leaked at the start of every cycle, so each cycle's low point should be one higher than the last.

The leak request runs in the background. Once the pool is full it can block for up to 30 seconds (HikariCP's connection timeout), and running it in the foreground would stretch the cycle and shift every later low point.

Every setting is an environment variable, for example `RATE=100 CYCLES=5 ./scripts/traffic.sh`, and the script releases leftover leaks before starting.

## Consequences

- The default of 10 cycles (20 minutes) was chosen to run past the originally expected failure at about 14 minutes. The first measured run failed at about 21 minutes (README, "Results of the first leak test"), so the default no longer clearly runs past the failure.
