# Mistakes

Newest first. Read the rules before starting a task. If the same mistake happens twice, turn its rule into a test or a Checkstyle rule and set "Locked in" to yes.

## 2026-12-25: Planned a check for something Sentinel does not do

- What happened: Claude suggested stopping the database and checking that Sentinel names it as the failure. Sentinel predicts when the connection pool runs out. It does not detect a stopped database.
- Why: Claude guessed what Sentinel does from its name, without reading the README or the code.
- Fix: the verification skill uses the leak and slow-query tests instead.
- Rule: read the README and the code before saying what Sentinel does or planning a test for it.
- Locked in: no

## 2026-12-16: Crash on the first tick after a restart

- What happened: a refill point with no normal hold time threw a NullPointerException and ended the refill early.
- Why: PR #40 mixed a `double` and a `Double` in one ternary, so Java unboxed a null.
- Fix: PR #41 skips points with no normal.
- Rule: never mix `double` and `Double` in a ternary. Use `OptionalDouble` when a value can be missing, and test the missing case.
- Locked in: no
