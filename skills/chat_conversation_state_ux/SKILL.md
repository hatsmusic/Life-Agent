# Design chat conversation states: streaming, tools, stop, queue, branch

Use when changing the composer, message list, streaming replies, tool-call status, stop or queue behaviour, edit, retry, branch, context or usage indicators, or duplicate and incomplete replies. Skip for pure top-bar geometry (use `modern_ui_design`) and for model or provider routing (use `byok_provider_routing`).

## One conversation, one state machine

- Name the states explicitly: idle, sending, thinking, tool-running, streaming, stopping, queued, incomplete, error, done. Every visible control maps to a state; a button that does nothing in the current state is hidden or disabled with a reason.
- Stop really stops: it cancels the run and any browser or tool work it spawned, settles the partial message as incomplete with a retry, and never lets a late stream resurrect a second reply.
- Sending while thinking is allowed: follow-ups queue or merge visibly, show their queued state, and can be edited or removed before they run. The composer stays usable and fixed; only the message area scrolls.

## Messages are objects, not text blobs

- Each assistant turn is exactly one message. Finalize is idempotent and stream events are sequence-checked, so reconnects and retries cannot duplicate a reply.
- Edit, retry, and branch keep lineage visible: the user can tell which version they are on and return to the parent. Regenerating never silently destroys the previous answer.
- Tool status shows what is running, on what, and for how long, in plain words; long tools get a progress or elapsed cue, finished tools collapse to a summary, failed tools state the failure and the next action.

## Context and usage honesty

- Context and usage indicators are always reachable from the composer area, labelled with numbers, and use restrained semantic colour consistently across bar, ring, and legend. A total with no segments after reopening is a persistence bug, not a design choice.
- Pin, exclude, and preview state exactly what will be sent. If the platform cannot rewrite server history, say so instead of implying exclusion erased it.
- Incomplete, truncated, or provider-failed replies say so on the message with one retry action. Never present a partial answer as complete.

## Verify

- Drive the unhappy paths in a logged-in render: stop mid-tool, send while thinking, disconnect mid-stream, retry an incomplete reply, branch then return. Record message count before and after each.
- Check keyboard open, scrolled-to-bottom, and jump-to-latest at phone width in both themes; the composer and last message must both be fully visible.
- State what was not device-tested; stream timing on a real phone network is not proven by a headless render.
