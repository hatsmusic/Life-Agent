# Debug to root cause from evidence

## Reproduce first

- Restate the exact screen, action, time, and expected result from the user screenshot or words.
- Reproduce on the closest runnable equivalent before you edit and record the failing signal.
- Treat the user screenshot as stronger evidence than a log reading that disagrees with it.

## Read evidence correctly

- Read the code that writes a log line before you interpret missing or repeated lines.
- Separate errors by service, route, and time window before you assign a cause.
- Look for a positive success signal and never treat silence as proof of death or health.
- Check cache, asset version, stale package, wrong variant, and network exit region as common false causes.

## Isolate the cause

- Change one variable at a time and keep a written list of ruled out causes.
- Find the file and line that produce the behaviour and explain the mechanism in one plain sentence.
- Prefer a hard cap, watchdog, or fallback when a hang can block its own timeout.

## Prove the fix

- Rerun the original failing flow and one neighbouring flow that must not regress.
- Add a regression test or eval case for the exact failure when the codebase has a test path.
- Report root cause, fix, evidence, and what remains unconfirmed on device.

## 轮回排查 loop

Done is not done. Every job runs build -> check -> fix -> recheck, repeating until the check passes with evidence: screenshot or render for UI, live probe for services, install/cold-start logic for APKs, log plus user-visible result for bots. Record each round's defect and fix. Delivering a first pass unchecked, or reporting a check that was skipped as if it passed, is a defect. "一看起来就是 AI 写的" generic output fails the check: real copy, real data, restrained colour, precise alignment, no gradient blobs, no emoji icons, no template cards.
