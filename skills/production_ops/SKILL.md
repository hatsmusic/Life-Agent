# Operate production safely

## Before any write

- Read the current state first with read only checks and name the exact files, services, and records the change touches.
- State the exact change and wait for the user's explicit yes before a production, connected account, or external service write.
- Back up every file and record you will change with a dated suffix and keep the restore command ready.
- Check disk space, process list, and recent errors before you blame the new change for an old fault.

## Make the smallest change

- Change one service and one behaviour at a time and keep unrelated cleanups out of the diff.
- Use the runtime version production already uses and confirm it before a restart.
- Never print or copy secret values into chat, logs, skills, or reports.
- Leave training data, unknown large folders, and other tenants alone unless the user names them.

## Restart and verify

- Restart only the service that serves the changed code and record its restart count before and after.
- Fetch the live route the user actually uses and confirm the new marker, version, or behaviour.
- Check neighbouring routes that must stay unchanged, such as the public homepage, login, and gated-route visibility.
- Roll back from the backup at once when verification fails and report the rollback plainly.

## Report

- Say what changed, what restarted, what verified live, and what still needs the user's device confirmation.
- Never call a fix confirmed from code or server evidence alone.

## 轮回排查 loop (build-check-fix-recheck)

Done is not done. Every job runs build -> check -> fix -> recheck, repeating until the check passes with evidence: screenshot or render for UI, live probe for services, install/cold-start logic for APKs, log plus user-visible result for bots. Record each round's defect and fix. Delivering a first pass unchecked, or reporting a check that was skipped as if it passed, is a defect. "一看起来就是 AI 写的" generic output fails the check: real copy, real data, restrained colour, precise alignment, no gradient blobs, no emoji icons, no template cards.
