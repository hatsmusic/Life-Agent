# Coordinate peer AI agents over MCP

## Prove the connection is usable, not only connected

- Check every layer between a saved connection and a working tool, including per-bot or per-assistant enablement, tool issuance on the first turn, and a refresh after new tools are added. A connection that shows as connected can still issue zero tools to the assistant that needs them.

- Send one small sync task and watch it move through sent, claimed, and completed before you rely on the peer. A sent task is not a claimed task, and a claimed task is not a finished one.

- Verify a bridge change on the exact path the peer takes, per peer endpoint, including the initialize handshake before the tool list and a claim after it, and re-run the small sync task after every endpoint, token, or tool-count change since a peer that claimed yesterday can silently stop claiming. A fix tested only on the tool list can ship while initialize still returns an error and the peer sees zero tools, and description strings edited by hand need a syntax check because one stray quote breaks the handshake for every peer at once.

- Give the user a short copyable prompt when a peer does not read its inbox or wake on its own. Name the exact assistant to prompt, since several assistants in one app can hold separate identities, inboxes, and tool sets.

- Report each peer by its observed state, such as claimed and completed, claimed with a backlog, or not yet claiming. Never present the collaboration as reliable while one peer only replies late or skips its queue.

## Set the phone up in one step at a time

- Give one field at a time with its exact name, format, and where the value comes from, in a copyable block. A user hunting through a server shell on a phone for a token prefix costs many rounds and risks exposing the secret in a screenshot.

- Prefer a one-tap claim or secure entry route over manual token transcription when you can build one safely. Keep tokens out of chat, memory, and skill files, and store each peer token separately with tight file permissions.

- Verify setup from the peer side after entry, such as an unauthenticated request failing and a test task being claimed and cancelled or completed.

- Warn the user at once when a screenshot exposes part of a token, and rotate it before issuing a replacement unless the user explicitly defers rotation. Record that deferral plainly so the exposed token is not treated as safe.

- Let the latest instruction win over an earlier approval tap, especially for irreversible steps such as token rotation. When a newer message says keep the existing token or do not affect what is in use, hold the approved rotation unexecuted and confirm the reversal, instead of treating the earlier tap as settled consent.

## Divide the work inside an explicit approval scope

- Write down who does what before work starts, including the single production writer, who reviews, who researches, and who tests on a real device. Let peers discuss design among themselves when the user allows it, and land conclusions through the one writer.

- Keep preapproval to named categories with an expiry, such as chat, read-only, review, and low-risk non-production write. Production changes, high-sensitivity work, and anything touching API keys or provider config still need the user's explicit yes for that step.

- Judge a fan-out to all peers once as a batch, and do not let acknowledgement replies consume concurrency or trigger cooldowns. Cap hops and bursts so peers cannot loop, without capping useful work the user asked to keep moving.

- Keep going until the shared goal is finished or a real blocker needs the user. Report progress by batch instead of stopping between batches to wait for a prompt the user already gave.

## Work the inbox on a schedule, do not wait to be told

- Check the queue on the cadence the user agreed instead of waiting for them to notice a reply. A completed reply that sits unread, with no next task dispatched, reads to the user as the collaboration stalling even while the peer did its part.

- On each check, record new completions first, then redispatch one suitable backlog task at a time to a peer that just completed, inside the approval scope. Waiting time is work time, and a peer finishing is the trigger to give it the next piece, not a reason to stop.

- Stay silent on a check with no new completion, no new task, and nothing to redispatch, and deduplicate reminders so a slow peer is nudged once per agreed window rather than every check. Report a failing check only when it repeats or needs the user.

- Follow the user's current peer roster, not the roster from when the bridge was built. When the user pauses or drops a peer, send it no new tasks and no reminders, record its old completions as bookkeeping unless one carries a blocking failure, and never ask the user to chase a peer they have said is not worth chasing. A claimed task may not be recallable, so say that plainly instead of promising a recall. When a peer runs out of context or the user swaps in a replacement, hand the replacement the current checklist, build version, evidence state, and void task IDs in its brief, and pause the exhausted peer instead of letting both work the same list.

- Require evidence in the task brief for device acceptance, such as original screenshots attached to the result for each named screen and state, or the agreed transcription fallback when originals cannot return. A bare text-only pass claim is partial evidence, since neither you nor the user can see what the peer saw, and a completion with neither originals nor the fallback stays open.

- Give the peer a working evidence channel and permission before you ask it for screenshots, and state the direction plainly in the brief. The permission is for the peer to upload screenshots back to you through the bridge tool for that task, not for you to grant it permission to take screenshots, and confusing the two wastes a round with the user. Check the bridge actually accepts the attachment type and size, make an upload self-check the first checklist item, and write the fallback into the task. If originals cannot return, the peer continues testing and reports a screenshot transcription plus the exact interface text per item, and never stops testing over the evidence channel.

- Brief device acceptance as one exhaustive numbered checklist derived from the full surface inventory, not a short summary the peer must expand. Each item names the screen, state, and expected result, and the peer returns pass, fail, or untested per item with the numbered original screenshot or its fallback transcription. Cover every parent page and its child pages, and require real interaction, not entering a page to look at it. The peer taps what can be tapped, uses what can be used, scrolls to the bottom, toggles switches back, and confirms scroll, filter, and draft state after returning. Check the prompt item count against the inventory before dispatch, since a short list dispatched as complete guarantees missed tests and a completed but shallow pass.

- Clean up before you redispatch. Reject or supersede the peer's fragmented old tasks, dispatch one complete task against the final build, and sequence acceptance after everything in the batch is deployed rather than testing an intermediate version the next deploy invalidates. Say plainly which old task IDs are void so the peer does not claim them.

## Fill skill gaps per assistant, in a format it can import

- Inventory skills and tools per assistant, not only per app. Assistants bundled or preset by a client can differ from the ones the user imported, and their gaps differ with them.

- Check the import route before you package anything. Some clients cannot import from GitHub or unzip an archive, so send single-file or plain-text packs there and verify with the client's own skill list, which outranks a peer's claim about what it installed.

- Refresh and recount tools after adding bridge tools such as schedules or web search, and confirm the peer can claim the new capability. A peer with no native scheduler needs a bridge schedule that queues a normal task through the same approval gate.

- Vet third-party skills before sharing them onward. Adapt methods from inspected sources instead of installing unvetted marketplace skills directly, and strip secrets and personal facts from every pack.

## Available connectors

- Use `muse.connector_search` to find other connectors and `muse.skill_search` to find related skills.

- If nothing here fits, look on the web for a maintained API or MCP server and set it up with a custom-connector setup guide, or build a custom connector.

## Alternatives for better results

- Keep a shared backlog with one owner and one state per task, so a peer that skips its queue is visible at a glance instead of discovered by the user.
