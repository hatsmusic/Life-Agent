# CSS token ratchet

Counts design-token debt in a stylesheet — hard-coded hex colours,
sub-12px font sizes, distinct border-radius tiers, `:hover` rules,
and `var(--…)` token usage — and fails (exit 3) when debt grows past
a recorded baseline. Debt may only decrease.

```bash
node check.mjs app.css                      # print today's counts
node check.mjs app.css --baseline base.json # gate against a baseline
```

Baseline example:

```json
{ "hex": 170, "lt12": 43, "radius": 21, "hover": 104, "varMin": 129 }
```

Why: a chat layout once shipped broken because checks were code
reading plus external requests only; no logged-in render ever ran,
and stylesheet debt had grown unreviewed. A ratchet does not fix
design, but it stops silent regression between reviews. Pair it with
real rendered screenshots in light and dark themes.
