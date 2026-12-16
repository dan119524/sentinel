![Sentinel](images/sentinel-banner.png)

# Sentinel

**A monitoring platform that predicts system failures before they happen.**

Most monitoring tools tell you something broke. Sentinel warns you *before* it breaks — for example:
> "Your database will hit its connection limit in 6 hours."

## How it works

```
App (Spring Boot)  →  Database (PostgreSQL)
        ↓
Metrics (Prometheus)  →  Sentinel (prediction)  →  Alerts (Grafana)
```

## Why not just use Prometheus?

Prometheus collects the metrics and can do simple math, like `predict_linear`, which draws a straight line through recent data. Sentinel builds on top of Prometheus and holds the smarter prediction logic.

Think of a hospital ward:

| Hospital | Sentinel system |
|---|---|
| Beds | Database connections |
| Patients | Requests |
| Bed manager | HikariCP, which hands out connections and takes them back |
| Nurse | Prometheus, which checks every 15 seconds and writes it down |
| Doctor | Sentinel, which reads the chart and predicts what happens next |
| The chart the doctor hands over | Grafana, which shows the prediction as a graph |
| Admin | The engineer who gets the alert and fixes the problem |

On a busy afternoon the beds fill up. A straight line drawn at 2 PM says, "The ward will be full by tonight!" But a good doctor knows the afternoon rush always ends and the beds empty again, so there's no panic.

The real danger is a **leak**: a patient goes home, but their bed still shows as occupied. Those ghost beds never empty, so the ward slowly fills up for no reason. The doctor spots them by checking at 3 AM, when the ward should be nearly empty. If 4 beds show occupied one night and 5 the next, something is wrong.

Sentinel is meant to be that doctor. It learns the system's normal daily patterns so it doesn't raise false alarms during routine busy periods, while still catching a slow leak hidden underneath them.

False alarms matter because when a system cries wolf too often, people start ignoring its alerts, including the real ones. So Sentinel is judged on two things: how early it catches real failures, and how few false alarms it raises.

Sentinel also runs as a separate service from the app. If the app crashes, Sentinel keeps running and can still raise the alert.

### How predictions are scored

A prediction counts as correct if the failure happens within ±25% of the predicted time. For example, if Sentinel predicts a failure in 6 hours, it's correct if the failure happens between 4.5 and 7.5 hours later.

If nothing fails within 2× the predicted time (12 hours, for a 6-hour prediction), the warning counts as a false alarm.

A warning must come at least 1/6 of the prediction window before the failure to count (1 hour, for a 6-hour prediction), since anything later leaves too little time to act. A failure with a later warning, or none at all, counts as missed.

Every rule is a share of the prediction window, not a fixed number of hours. That way the same rules work for both a full 6-hour run and a sped-up test:

| Rule | 6-hour prediction | 8-minute test |
|---|---|---|
| Correct window (±25%) | 4.5–7.5 hours | 6–10 minutes |
| False alarm cutoff (2×) | 12 hours | 16 minutes |
| Minimum warning (1/6) | 1 hour | about 1 minute 20 seconds |

Every prediction falls into one of four outcomes:

| Outcome | What happened |
|---|---|
| Correct | The failure happened within the ±25% window |
| Inaccurate | The failure happened outside the window, but within 2× the predicted time |
| False alarm | Sentinel warned, but nothing failed within 2× the predicted time |
| Missed | Something failed, and Sentinel either never warned or warned too late (less than 1/6 of the prediction window before) |

## First target: database connection pool exhaustion

The app borrows database connections from a pool (HikariCP, which holds 10 connections by default). When every connection is in use, new requests have to wait for one to free up.

Waiting on its own isn't a failure. During a busy period, requests may wait a second or two and then get served. What matters is **how long** they wait:

- **The failure** is whichever comes first:
  - the worst (max) wait time for a connection reaches 3 seconds (`hikaricp_connections_acquire_seconds_max ≥ 3`). A wait that long is too slow for users, even if the request is eventually served.
  - Prometheus can't reach the app (`up == 0`). When the pool runs out under heavy traffic, every request thread ends up waiting for a connection, so the app can't even answer Prometheus, and the 3-second wait may never be recorded. In the leak test on December 8, 2026, the last reading before the app went silent showed a worst wait of 0.1 seconds with 150 requests already waiting.
- **The prediction** follows the low points: the lowest number of connections in use during each cycle. With a leak, they rise steadily (2, then 4, then 6) hours before anyone has to wait.

Why not predict from wait time directly? Because with a leak, wait time stays near zero while there are still free connections, then jumps once only one or two are left. Both the p95 and the worst wait time are flat for hours and then rise suddenly, often with less than an hour to go. A trend line drawn on a flat line predicts nothing. The rising low points give the early, steady signal, and the worst wait (or the app going silent) marks the moment of failure.

So Sentinel answers one question: *at the current rate, when will the pool run out of free connections, so that the worst wait reaches 3 seconds?*

### When is the pool effectively full?

Requests start waiting too long before all 10 connections are leaked, because the busy periods need a few free connections at the same time. So the pool is effectively full when:

> **leaked connections = pool size − connections the busy period needs at once**

Sentinel calculates the second number from the traffic it sees instead of using a fixed value. If traffic grows, it automatically knows the pool will fill sooner.

It uses **Little's Law**:

> **connections needed = requests per second during the busy period × average seconds each request holds a connection**

Sentinel multiplies the two in one step: it adds up the seconds that returned connections were held, per second (`rate(hikaricp_connections_usage_seconds_sum[1m])`). These records come only from returned connections, so they aren't capped by the pool size, and leaked connections don't count. It takes a busy minute of the last hour (`sentinel.forecast.busy-window=1h`), so a quiet moment right now doesn't hide the next rush: the 90th percentile of the minutes, not the single busiest one (see below).

Connections come in whole numbers, so Sentinel rounds up: a busy period needing 2.3 connections on average needs 3 free ones. It always keeps at least 1 free, since a request can't run without one. The pool fails when the leak leaves fewer free connections than that, so:

> **effectively full = pool size − free connections needed + 1**

For example, with a pool of 10:

| Busy period needs | Free connections needed | Fails at |
|---|---|---|
| 0.24 (the leak tests) | 1 | 10 leaked connections |
| 2.3 | 3 | 8 leaked connections |

An earlier plan added a safety margin of 1 connection on top of the average, which gave 10 − (0.24 + 1) ≈ 8.8 for the leak tests. That would have warned about 2.4 minutes early, enough for the warning to be scored inaccurate, while the pool really failed at 10. Rounding up to whole connections matches what happened.

#### One strange minute must not decide

A connection's hold time is only recorded when it comes back. In the first slow-query test (December 11), the 10 connections leaked in the leak test half an hour earlier came back in the same minute, after about 20 minutes each. That one minute looked like 215 connections were needed, so taking the busiest minute of the hour gave a target of 10 − 215 + 1 = −205, and Sentinel warned "full in 0 minutes" while 8 connections were still free. The same minute pushed the average "normal" hold time to 366 ms, so the slowdown it was meant to catch looked normal.

Sentinel now uses typical minutes instead:

- **Connections needed:** the 90th percentile of the last hour's minutes. A spike of a minute or two is ignored, while a real busy period of several minutes still counts. In that test it gives 0.19 instead of 215.
- **Normal hold time:** the median minute of the hour before (3.9 ms instead of 366 ms in that test).

As a safety net, Sentinel checks the target against what it can see. If the trend line is already past the target but the worst wait is still under 3 seconds, the pool can't really be effectively full, so the traffic number must be wrong. Sentinel then logs `Traffic data looks wrong` and uses the whole pool as the target.

Each low point is the lowest value over the previous 2 minutes, so it describes the pool as it was about 2 minutes earlier. Sentinel takes those 2 minutes off its forecast. Replaying the December 8 leak test, this moved the first warning from 1.4 minutes late to 0.5 minutes early.

The low points rise in steps, one per cycle, so the latest point jumps right after each step and then sits still while time passes. Sentinel therefore measures where the pool is now from the fitted trend line, not from the latest point. Replaying the three leak tests, this cut the tick-to-tick swing of the forecast by about 30%.

The simpler option, measuring the busy period as the peak minus the low point, would fail at the worst moment. Once the pool is nearly full, the peak can't go above 10, so the busy period would look smaller exactly when the danger is highest.

### What the alert tells the engineer

A prediction is only useful if the engineer can act on it. So each alert says:

- **How much time is left** before the worst wait reaches 3 seconds, for example "about 4h 20m".
- **What kind of problem it is:** a leak, slow queries or heavy traffic (see below for how Sentinel tells them apart).

Showing **where in the code** a leak comes from is planned for phase 2. It will use HikariCP's leak detection, which logs the line of code that borrowed a connection and held on to it too long.

### How Sentinel tells the problems apart

Sentinel reads two signals together, the way a doctor reads two charts.

**1. The low points.** Sentinel looks at the lowest number of connections in use during each cycle, not the peaks. Heavy traffic raises the peaks, but the low point falls back to normal afterwards. If the low points keep rising (2, then 4, then 6), the pool is filling up for some other reason. This works even when the system is busy all day and never has a quiet moment.

**2. The discharge records.** Every connection that is returned leaves a record of how long it was held (`hikaricp_connections_usage_seconds`). A leaked connection is never returned, so it never shows up in these records, just as a ghost patient never checks out.

| Low points | How long returned connections were held | Diagnosis |
|---|---|---|
| Rising | Normal | **Leak:** the real connections come back on time, so the extra ones were never returned |
| Rising | Getting longer | **Slow queries:** every request holds its connection longer |
| Falling back to normal | Normal | **Heavy traffic:** busy, but nothing is stuck |

The difference matters because the fixes are completely different: a leak is a bug in the code, while slow queries need database tuning.

Sentinel tells a leak from slow queries when a warning starts, since both make the low points rise. It compares the average time returned connections were held in the last 6 minutes with the median minute of the hour before that:

- **At least 2× the hour before:** slow queries.
- **Less than that:** a leak.
- **No hold times for the hour before yet** (for example, the app has just started): unknown.

Comparing the app with its own past works for any app, while a fixed limit such as "over 50 ms is slow" would be wrong for apps whose queries are naturally longer. The answer goes at the end of the warning, for example `looks like a leak (hold time 4.0 ms, normal 5.0 ms)` (what Sentinel would have said in the December 11 leak test), and is saved with the prediction (`problem`: LEAK, SLOW_QUERIES or UNKNOWN), so the diagnoses can be checked later.

Sentinel also checks the hold times on every tick, not only when a warning starts. If they stay at 2× normal or more for 3 minutes (`sentinel.slowdown.time-limit=3m`), it warns `Queries are slower` once, even if the pool is still fine, and says when they are back to normal. The time limit keeps a single slow minute, such as one big report, from raising an alarm. In the December 11 slow-query test, this would have warned at 19:57:09, 3.5 minutes before the pool warning.

While queries are slow, Sentinel changes how it forecasts, because slow queries fill the pool differently from a leak:

- **The whole pool counts.** With slow queries, the connections in the low point are the same ones the traffic needs, so subtracting "busy period needs" would count them twice. In the December 12 slow-query test this made the target 7 instead of 10.
- **Follow the average, not the low point.** Leaked connections never come back, so even the quietest moment shows them. With slow queries the busy count goes up and down, and the pool fills at its busy moments while the quietest moment is still below the pool size: in the December 14 test the pool failed at low point 9 of 10. So while queries are slow, Sentinel fits its trend to the average busy connections per minute (`avg_over_time(hikaricp_connections_active[1m])`), which reached 10.0 exactly when the pool failed.
- **No 2-minute lag correction.** A leak jams the pool the moment the last connection is stuck, before the low point shows it. Slow queries only jam once every connection is busy the whole time, which is exactly when the average reaches the pool size.

| Slow-query test | Low point | Average busy |
|---|---|---|
| December 11 (replay) | 40% off, inaccurate | 5% off, correct |
| December 12 (replay) | 20% off, correct | 15% off, correct |
| December 14 (replay) | 30% off, inaccurate | 7% off, correct |
| December 14 evening (live) | | 25.1% off, inaccurate by seconds |

The four leak tests are unchanged (all correct). In the live run the line climbed more slowly as the pool neared full, so the failure came 2.4 minutes after the forecast.

- **Add 20% for the queue.** Every live slow-query run after that failed late too, never early: 1.2 to 2.6 minutes after the forecast, at 1.13 to 1.27 times the predicted time. Two things add up. The average busy line slows for the last connection or so, and a pool that is busy on average is not yet failing: requests still have to queue until the worst wait reaches 3 seconds, which took up to 2 more minutes. So while queries are slow, Sentinel multiplies the time until the pool is full by 1.2 (`Forecast.QUEUE_STRETCH`). Leaks keep the plain forecast.

| Slow-query runs, replayed (December 11 to 16) | Correct |
|---|---|
| Until the pool is full | 5 of 10 |
| Plus 20% for the queue | 10 of 10 |

Every stretch from 1.1 to 1.3 scored 10 of 10, so 1.2 is not tuned to a knife edge. The warning now comes 8 to 10 minutes ahead instead of 10 to 12, still far more than the 1/6 of the window a warning needs.

The live run on December 16 confirmed it. Sentinel saw the slowdown at 14:02:47 (hold time 483.6 ms, normal 10.4 ms) and warned at 14:10:47: `pool full in 9.7 min (average busy 6.0, fails at 10 of 10, queries are slow so the whole pool counts, +20% for the queue, slope +0.49/min), looks like slow queries`. The pool failed at 14:20:32, 2 seconds after the forecast: correct.

Heavy traffic is not diagnosed yet. Its low points fall back to normal, so it never starts a warning; catching it needs its own signal, which comes in a later step.

### The first test: a sped-up leak

A real 6-hour prediction takes 6+ hours per test run, so the first tests run on a shorter clock to prove the method works before a full run. The leak is tested first; slow queries and heavy traffic come later.

- **Traffic:** 1 minute busy, then 1 minute quiet, repeating. That's one 2-minute cycle, with about 4 Prometheus readings in each phase.
- **Leak:** 1 connection is borrowed and never returned every 2 minutes, so once per cycle. Each cycle's low point should be one higher than the last.
- **Timeline:** orders hold a connection for only about 4 ms, so the busy period needs very few connections (see the results below). The pool fails at 10 leaked connections, about 21 minutes in. Sentinel draws its trend from the last 6 minutes of low points and needs at least 4 minutes of them before it trusts the trend. It warns once the forecast says 10 minutes or less are left (`sentinel.forecast.warn-within`), about 11 minutes in.
- **Scoring:** the same rules as above, scaled to a 12-minute prediction window.

### Results of the first leak test

The test ran twice on November 30, 2026, with the same results. In the second run:

| Minutes in | Low point (connections in use) | Worst wait |
|---|---|---|
| 1 | 1 | 0.22 s |
| 5 | 3 | 0.05 s |
| 10 | 5 | 0.06 s |
| 14 | 7 | 0.16 s |
| 18 | 9 | 0.17 s |
| **21** | **10** | **30 s (failure)** |

What it showed:

- **The low points are a reliable signal.** They rose by 1 every cycle, as planned, in both runs.
- **Wait time can't give an early warning.** The worst wait stayed under 0.2 seconds until the pool was completely full, then jumped straight to 30 seconds, HikariCP's default timeout, where requests fail. So the low points give the warning, and the wait time only marks the moment of failure, which is used to score the warning.
- **The "effectively full" formula works, but the first guess was wrong.** The plan assumed the busy period needs 2 connections, so the pool would fail at 7 leaked connections after about 14 minutes. In reality, orders arrived at about 45 per second and each held a connection for about 0.004 seconds:

  > connections needed = 45 × 0.004 ≈ 0.2, which rounds up to 1 free connection, so effectively full = 10 − 1 + 1 = 10 leaked connections

  The pool actually failed at 10 leaked connections, after about 21 minutes, just as the formula says. This is why Sentinel measures the number from live traffic instead of using a fixed guess.

### The slow-query test

To see Sentinel diagnose slow queries, the app can also get slower on demand. Start it with the `slow-test` profile and run `scripts/slow-traffic.sh`:

```bash
./mvnw spring-boot:run -Dspring-boot.run.profiles=slow-test
./scripts/slow-traffic.sh
```

- **Traffic:** a steady 2 orders per second. The leak test's busy phase would jam the pool before the low points rise (see [ADR 3](monitor-demo/docs/adr/0003-slow-query-test-mode.md)).
- **Warm-up:** 6 minutes with no delay, so Sentinel has normal hold times to compare with.
- **Slowdown:** every 2 minutes, each order holds its connection 0.5 seconds longer (`pg_sleep`). Each step keeps about one more connection busy, so the low point rises by about 1 per cycle, and the pool is used up at about 5 seconds, around 26 minutes in.

## Tech stack

- Java 17, Spring Boot
- PostgreSQL (runs in Docker)
- Micrometer + Prometheus (runs in Docker) for metrics
- Coming next: Grafana

## Repository layout

| Folder | What it is |
|---|---|
| [`monitor-demo/`](monitor-demo) | The app being monitored: an orders API on PostgreSQL, with Prometheus and the leak-test tools |
| [`sentinel/`](sentinel) | Sentinel itself: reads metrics from Prometheus and predicts failures |

## Run it locally

Requirements: Java 17, Docker Desktop

```bash
cd monitor-demo
docker compose up -d
./mvnw spring-boot:run
```

The app runs at `http://localhost:8080`. Its metrics and health endpoints (`/actuator`) run on a separate port, `http://localhost:8082`, with their own threads, so Prometheus can still read them when the app's request threads are all stuck waiting for database connections.

Then start Sentinel, which has its own PostgreSQL on port 5433 to store its warnings:

```bash
cd sentinel
docker compose up -d
./mvnw spring-boot:run
```

Sentinel runs at `http://localhost:8081`. Its tests use Testcontainers, so Docker must be running for `./mvnw verify`.

## Roadmap

- [x] Spring Boot app connected to PostgreSQL in Docker
- [x] Orders API (`/orders`)
- [x] Traffic generator
- [x] Collect metrics with Micrometer + Prometheus
- [x] Predict leaks with a trend line (low points → minutes until the pool is full), proven in a live leak test on December 8, 2026: warned about 8 minutes before failure
- [x] Store each warning in Sentinel's own PostgreSQL and score it (Correct, Inaccurate, False alarm, Missed)
- [x] Target "effectively full" (Little's Law) instead of the whole pool
- [x] Tell a leak from slow queries when a warning starts
- [x] Slow-query test mode (`slow-test` profile, `scripts/slow-traffic.sh`)
- [x] Live slow-query test run, to see the slow-queries diagnosis: correct on December 16, 2026, 2 seconds from the forecast
- [ ] Tell heavy traffic apart
- [ ] Anomaly detection
- [ ] Alerts and Grafana dashboard
- [ ] Phase 2: show where in the code a leak comes from (HikariCP leak detection)
- [ ] CI with GitHub Actions
- [ ] Benchmarks: how early failures are caught and how many false alarms are raised, compared to `predict_linear`
