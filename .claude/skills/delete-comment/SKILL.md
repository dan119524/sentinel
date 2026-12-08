---
name: delete-comment
description: Find every code comment in the monitor-demo app, sort each one into tautology, stale, excuse or decision record, act on it, and lower the comment ratchet. Use when the user runs /delete-comment or asks to clean up comments.
---

# Delete comments

Run every command from the repository root. All paths below are relative to it.

The comment ban currently covers `monitor-demo/` only. Checkstyle enforces it (`monitor-demo/config/checkstyle/checkstyle.xml`, run in the `validate` phase), and `comments.allowed` in `monitor-demo/pom.xml` is a ratchet: the build fails if there are more comments than that number. `sentinel/` has no Checkstyle yet, so it is out of scope.

## 1. Find the comments

```bash
(cd monitor-demo && ./mvnw -q validate -Dcomments.allowed=0)
```

Every `[ERROR]` line is one comment. Checkstyle prints paths relative to `monitor-demo/`, so add that prefix when you report them. Also check files Checkstyle does not cover (`monitor-demo/pom.xml`, `monitor-demo/*.yml`, `monitor-demo/src/main/resources/*.properties`) by eye. `.gitignore` files are out of scope: leave their comments alone and don't report them.

## 2. Sort each comment

Read the code around each comment, plus `README.md` and `monitor-demo/docs/adr/`, then pick one:

| Category | Test | Action |
|---|---|---|
| Tautology | Says what the code already shows | Delete |
| Stale | Refers to code, numbers or plans that are no longer true (check the README and git history) | Delete |
| Excuse | Justifies a shortcut: swallowed exceptions, catch-alls, hard-coded values, "for now" | Draft an issue, ask the user before filing it with `gh issue create`, delete the comment once filed |
| Decision record | Explains a non-obvious *why* that the code and README don't | Move into an ADR, then delete |

When a comment mixes categories, split it: the decision part goes to an ADR, the rest is deleted.

## 3. Write ADRs

Add `monitor-demo/docs/adr/NNNN-short-title.md`, numbered after the highest existing one, with the sections Status, Context, Decision, Consequences. Extend an existing ADR instead when the comment belongs to a decision already recorded.

## 4. Lower the ratchet

Set `comments.allowed` in `monitor-demo/pom.xml` to the number of comments left (run the step 1 command again and count). It must never go up.

## 5. Report

Give the user a table of every comment (file:line, category, action), the issues filed, the ADRs written, the new ratchet value, and the lines removed (`git diff --stat`).

The user writes Sentinel's code themselves. Only delete comments and write ADRs; don't change the code a comment describes. Excuses become issues for the user to fix.
