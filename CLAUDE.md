# Sentinel

Two apps in one repo: `monitor-demo/` is the app being watched, `sentinel/` predicts when its database connection pool will run out. Read `README.md` before describing what Sentinel does.

## Before a task

Read `MISTAKES.md` and follow every rule in it.

## While working

- Daniel writes Sentinel's code himself. Explain and review, and only change Java code when he asks.
- No code comments. Checkstyle fails the build. Put the "why" in the app's `docs/adr/`.

## Before saying it is done

Use the `verify-sentinel` skill and show its PASS lines.

## When something goes wrong

When Daniel corrects you or a check fails because of your change, fix it, then add an entry to the top of `MISTAKES.md`: date, what happened, why, fix, rule, locked in.
