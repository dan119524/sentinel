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

Think of a coffee shop that's packed from 8 to 9 AM and empty by noon. A straight line drawn at 8:30 says, "We'll run out of cups by 10!" A smart manager knows the rush always ends, so there's no panic.

Sentinel is meant to be that manager. It learns the system's normal daily patterns so it doesn't raise false alarms during routine peaks, while still warning when something really breaks the pattern.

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
- [ ] CI with GitHub Actions
- [ ] Benchmarks: how early failures are caught and how many false alarms are raised, compared to `predict_linear`
