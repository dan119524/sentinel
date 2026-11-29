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

A warning must come at least 1 hour before the failure to count, since anything later leaves too little time to act. A failure with a later warning, or none at all, counts as missed.

Every prediction falls into one of four outcomes:

| Outcome | What happened |
|---|---|
| Correct | The failure happened within the ±25% window |
| Inaccurate | The failure happened outside the window, but within 2× the predicted time |
| False alarm | Sentinel warned, but nothing failed within 2× the predicted time |
| Missed | Something failed, and Sentinel either never warned or warned less than 1 hour before |

## First target: database connection pool exhaustion

The app borrows database connections from a pool (HikariCP, which holds 10 connections by default). When every connection is in use, new requests have to wait for one to free up.

Waiting on its own isn't a failure. During a busy period, requests may wait a second or two and then get served. What matters is **how long** they wait:

- **The failure** is the moment the worst (max) wait time for a connection reaches 3 seconds. A wait that long is too slow for users, even if the request is eventually served.
- **The prediction** follows the trend of the 95th percentile (p95) wait time, the wait that 95% of requests stay under. p95 is stable enough to show the real trend without jumping on one unlucky request.

So Sentinel answers one question: *at the current trend, when will the worst wait reach 3 seconds?*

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

## Tech stack

- Java 17, Spring Boot
- PostgreSQL (runs in Docker)
- Coming next: Micrometer, Prometheus, Grafana

## Run it locally

Requirements: Java 17, Docker Desktop

```bash
docker compose up -d
./mvnw spring-boot:run
```

The app runs at `http://localhost:8080`.

## Roadmap

- [x] Spring Boot app connected to PostgreSQL in Docker
- [ ] Orders API (`/orders`)
- [ ] Traffic generator
- [ ] Collect metrics with Micrometer + Prometheus
- [ ] Predict failures (trend lines + anomaly detection)
- [ ] Alerts and Grafana dashboard
- [ ] Phase 2: show where in the code a leak comes from (HikariCP leak detection)
- [ ] CI with GitHub Actions
- [ ] Benchmarks: how early failures are caught and how many false alarms are raised, compared to `predict_linear`
