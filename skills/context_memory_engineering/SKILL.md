# Engineer context and memory for long-running assistants

Use when designing or fixing context windows, compaction, pin/exclude, memory proposals, retrieval, session instructions, or what an assistant remembers across sessions. Skip for a one-off summary with no continuation. For multi-worker handoffs, also read `assistant_org_routing`.

## Spend attention on the smallest high-signal set

- Treat context as a budget, not a warehouse. Load identifiers and pointers up front (file paths, record ids, stored queries) and fetch detail just in time, instead of pre-loading everything that might matter.
- Organise standing instructions into named sections and start minimal. Add a rule when an observed failure needs it, and remove rules that no longer change behaviour; a bloated prompt hides the rules that matter.
- Keep resident tool and skill descriptions short enough to scan. Detail belongs in the body loaded on match, not in every turn's prompt.

## Compact in layers, recall first

- Clear old tool outputs before summarising conversation. Raw outputs are usually re-fetchable; decisions, constraints, and user corrections are not.
- Compact at phase boundaries, never mid-tool-round. Preserve verbatim where wording is the fact: user directives, approvals and their scope, identifiers, file paths, versions, hashes, and open questions.
- A compaction summary keeps, in order: goal, constraints and red lines, decisions with reasons, progress by task, errors seen and their fixes, current state, next steps, and what is explicitly unverified. Write for recall first, then trim; a dropped path costs more than a kept extra line.
- After compaction, restore the working set deliberately: re-read the few files or records the next step needs instead of trusting the summary for detail it never held.
- Never let a summary upgrade certainty. "Reported deployed, device check owed" must not become "done" through compression, and a peer's claim must not become an observed fact.

## Memory is proposed, provenanced, and scoped

- Separate three stores and do not blur them: session context, durable memory about the user, and product/framework knowledge. Each has its own writer, review path, and expiry.
- New durable facts arrive as proposals the user can accept, edit, or reject, unless the user already set a standing rule. Record who said it, when, and what it replaced; a correction supersedes, it does not silently overwrite history.
- Scope memory per user, per assistant, and per tenant. One assistant's memory, inbox, or skill set is not another's, and shared packs carry methods only, never personal facts or secrets.
- Pin and exclude must be honest about reach: excluding a message from the model payload, share, or export is not deleting server history, and the UI copy must say which one it does.
- Retrieval is multilingual and meaning-based where the product supports it; do not optimise recall for one language when users write in several. Show the user what was recalled when it drives a consequential answer.

## Verify memory behaviour, do not assume it

- Test with the failures that actually happened: stale version recited as current, a rule forgotten after compaction, another assistant's fact leaking in, an excluded item resurfacing in share or export.
- Check the exact payload where possible (own-API or preview routes) instead of inferring what the model saw from what the UI showed.
- When memory and a fresh observation disagree, the observation wins for current state and the memory gets corrected with provenance, not defended.

## Available connectors

- Use `muse.connector_search` to find other connectors and `muse.skill_search` to find related skills.

- If nothing here fits, look on the web for a maintained API or MCP server and set it up with [Custom Connectors and MCPs](/opt/muse/skills/custom-connector-setup/SKILL.md), or build a custom connector.

## Alternatives for better results

- Keep a short structured note outside the context window for long jobs (ledger, decisions, next step) and re-read it after compaction or restart, instead of relying on the summary alone.
- Give subagents fresh context and take back a condensed result; their exploration should not bloat the lead conversation.
