---
name: verify-sentinel
description: Prove a change to monitor-demo or sentinel works by running both real apps. Use before saying a code, config or SQL change is done, fixed or ready for a PR, or when the user asks to verify Sentinel.
---

# Verify Sentinel

`verification-before-completion` says you need evidence. This skill is how you get it here.

Run from the repository root. Docker Desktop must be running, and ports 8080, 8081 and 8082 must be free. If one is in use, ask the user to stop their app. Never kill it yourself.

## 1. Pick the check

| What changed | Run | Time |
|---|---|---|
| Any code, config or SQL | `.claude/skills/verify-sentinel/scripts/verify.sh check` | a few minutes |
| Leak forecast, target, warnings or scoring | `check`, then `verify.sh leak` | about 25 minutes more |
| Slow-query forecast, hold times or slowdowns | `check`, then `verify.sh slow` | about 35 minutes more |
| Only docs | nothing | |

Run `leak` and `slow` in the background and read their output when they end. Ask the user before starting one. Leave at least an hour between `slow` and `leak`, because Sentinel compares hold times with the last hour.

## 2. Feature map

| Feature | Proof | Command |
|---|---|---|
| Orders API saves to PostgreSQL | The new order is read back from the database | `check` |
| Prometheus collects metrics | `up{job="monitor-demo"}` is 1 | `check` |
| Sentinel reads the pool | `Low points` or `Average busy` in its log | `check` |
| Leak warning | First warning is `LEAK`, scored `CORRECT` | `leak` |
| Slow-query warning | First warning is `SLOW_QUERIES`, scored `CORRECT` | `slow` |

Not covered: heavy traffic, Grafana alerts, restarts in the middle of a warning, and a stopped database. Say so if the change touches one of these. When a feature is added or changed, update this table and the script.

## 3. Report

Paste the PASS and FAIL lines. If anything failed, say it is not done, read the logs in the folder the script prints, fix the cause and run it again. Never loosen a check to make it pass.

If the failure came from a mistake in the change, add it to `MISTAKES.md`.
