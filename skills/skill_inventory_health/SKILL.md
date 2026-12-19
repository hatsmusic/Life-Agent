# Inventory installed skills and flag health issues

Adapted in original wording from the read-only inventory idea in
zhenbai123/muse-skill-manager (MIT, inspected 2026-12-18); no upstream code,
panel, or reference data is included.

## Run the inventory

```bash
python3 scripts/inventory.py
python3 scripts/inventory.py --json /tmp/skills.json --md /tmp/skills.md
```

The script only reads skill directories (the system and custom skill
directories by default, `--dir` adds more) and writes only
the output paths explicitly given. It does not scan the wider workspace,
projects, schedules, or rule files, and it makes no network calls.

## Report honestly

- Lead with totals by source and the flagged items; do not dump the full
  list into chat when a file or panel carries it.
- Usage is `unknown` unless a real call record exists. File size and
  modification time are not usage and not token cost; label them as size
  only.
- Every flag carries its evidence: same name in two folders, missing
  description, body over the size threshold, bundled executable files.
  Same-topic skills are overlap candidates for a human decision, never an
  automatic duplicate verdict.
- Show at most a boolean for key-or-payment mentions; never print a key,
  token, account, or internal path that the user did not ask to see.
- Cleanup is a proposal list first. Archive recoverably with the user's
  confirmation; never delete, move, or disable a skill during inventory.
- After installing or removing skills, rerun and report added, removed,
  and newly flagged entries against the previous inventory.

## Verify

A skill counts as installed only when a catalog search with its trigger
phrasing surfaces it. Inventory presence without findability is a flag,
not a success.
