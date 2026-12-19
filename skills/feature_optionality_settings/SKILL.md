# Make features optional without making them undiscoverable

Use when adding toggles, optional features, settings groups, per-assistant or per-bot enablement, master switches, defaults, or Agora-style feature optionality. Skip for one-off visual styling and for permission or approval tiers on dangerous actions (use `remote_device_action_safety`).

## Every feature declares its optionality

- For each feature record: default on or off and why, scope (global, per assistant, per bot, per conversation), where it is toggled, what turning it off hides versus disables, and what data it keeps.
- Optional means the user can decline it and still finish the core job. A toggle that breaks chat, login, or sending when off is not optionality; it is a trap.
- New capability that is connected should work by default unless it is intrusive, costly, or sensitive. "Connected but silently unusable until enabled somewhere else" is a defect: either enable by default with a master switch and explicit per-item disable, or say plainly at connection time what else is required.

## Defaults and scope discipline

- Master switch off beats everything; explicit per-item disable beats the default; absence of a setting means the documented default, never an accidental off from an empty table.
- Changing scope (global to per-assistant) migrates existing choices visibly and keeps the old value as the starting point. Never reset user choices during an upgrade.
- Costly or credit-consuming options state their cost at the toggle, not after the first bill. Options that send data out name the destination at the toggle.

## Settings surface

- Group by intent, show current state on the row (value, not only a chevron), and put the toggle where the feature is used as well as in settings when users look there first.
- Searchable settings with synonyms in every shipped language; a feature users cannot find is effectively unavailable, which is different from unused.
- Dangerous or irreversible options are separated, labelled with consequence, and confirmed; routine toggles apply immediately with visible feedback and no save button hunt.

## Verify

- Test the matrix: default, master off, per-item off, new assistant created after connection, and upgrade with pre-existing choices. Each cell has an expected tool or entry list before testing.
- Screenshot settings in both themes at phone width, scrolled to bottom; check the last toggle is reachable and its state readable.
- Report which features became optional, their defaults, and any feature deliberately left always-on with the reason.
