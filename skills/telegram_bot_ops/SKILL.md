# Operate Telegram bots

## Polling evidence

- Read the polling code before interpreting failure logs and remember success may write nothing.
- Confirm liveness with a real reply or a positive update signal and never call a bot dead from failures alone.
- Separate bot, network, and provider errors by time and service.

## Orders and payments (generic safety)

- Show payment minimums and reasons on the order card instead of silently hiding a channel.
- Never repeat lookup passwords, order secrets, or payment credentials in chat or logs.

## Groups, channels, Mini App

- Gate group agent use behind admin switches, quota ownership, and daily limits.
- Require approval for channel drafts and scheduled sends and keep an audit trail.
- Test Mini App search, category, cart, favourites, and receipt with a logged in session.

## Report

- State which bot changed, what restarted, and which full chain still needs the user's device test.

## 轮回排查 loop (build-check-fix-recheck)

Done is not done. Every job runs build -> check -> fix -> recheck, repeating until the check passes with evidence: screenshot or render for UI, live probe for services, install/cold-start logic for APKs, log plus user-visible result for bots. Record each round's defect and fix. Delivering a first pass unchecked, or reporting a check that was skipped as if it passed, is a defect. "一看起来就是 AI 写的" generic output fails the check: real copy, real data, restrained colour, precise alignment, no gradient blobs, no emoji icons, no template cards.
