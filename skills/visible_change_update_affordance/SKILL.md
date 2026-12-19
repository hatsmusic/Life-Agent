# Visible change and update affordance

Use when a Life-Agent batch has deployed and the user cannot see it, or when planning a batch whose changes live in secondary entries. Skip for cache/version plumbing (`frontend_performance_old_webview`) and marketing release notes.

## A deploy the user cannot see did not land

- Before shipping, name the first surface where the change is visible with zero taps, one tap, and two taps. If the honest answer is "two taps into a sheet", plan a visible trace; do not rely on the user exploring.
- Approved frozen zones (top bar, composer dock) stay frozen. Visible delta goes in the message area, empty state, drawer head, or a transient notice — never by redesigning what was already approved.
- The trace must be honest: it points at a real change the user can open, not a decorative badge. A red dot with nothing new behind it trains users to ignore all dots.

## One-time update notice, done once

- After a user-visible batch, show one dismissible notice on first open: one line naming the change in user words, one action that opens the changed surface, one dismiss. Never a modal, never a feature tour, never repeated after dismiss.
- Store the shown version per device; a newer batch may show a new notice, the same batch never shows twice. Notices queue: at most one per open, oldest dropped.
- Copy names the benefit, not the batch: "助手列表在抽屉顶部了" not "内部批次号已上线". Internal batch codes never reach the screen.

## Version the user can screenshot

- Settings carries one quiet row: app version, frontend asset version, and 检查更新. When support argues about stale cache, this row is the evidence both sides read.
- The row is plain text, not a card; tapping 检查更新 reports one of three states in user words: 已是最新 / 有新版 / 连不上检查服务.
- A what-changed entry lives beside the version row, listing the last few user-visible changes in one line each. It is a record, not a changelog of internal fixes.

## Verify

- Cold-open the app as a returning user: is anything visibly different or honestly announced within five seconds, without touching frozen zones?
- Dismiss the notice, kill and reopen: it stays gone. Ship a second batch in test: exactly one new notice appears.
- Report per batch: zero-tap visible change, notice copy, version row values, and what remains invisible by design.
