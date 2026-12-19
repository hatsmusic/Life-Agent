# Entry discoverability and depth audit

Use when a Life-Agent feature exists but users do not find it: entries buried in the drawer, the + panel, stacked sheets, or settings groups. Skip for full route inventory (`app_web_information_architecture`) and toggle semantics (`feature_optionality_settings`).

## Count taps from the chat first screen

- For every feature, record taps from chat idle to the feature's first useful state, naming each intermediate surface. Three taps through two sheets is a finding, not a preference.
- Daily features earn one tap; weekly features two; setup and recovery may take three if the entry wording is unmistakable. Anything deeper needs a shortcut from where the need arises.
- Depth is also visual: an entry below the fold of a sheet, under a search box, or after a rationale paragraph counts as one extra tap.

## Entry scent: the label must promise the destination

- Entry labels use the noun users say aloud and match the destination title word for word. An entry called 工具中心 opening a page titled 能力目录 breaks scent twice.
- A count or state on the entry （已开 5 项， 2 个连接） is scent; a subtitle explaining the design is not. State beats narration on entries too.
- Icons support scent only when neighbours differ; a column of identical tiles makes every entry equally invisible.

## Surface new things without banner spam

- New or moved entries get one temporary trace: a small 新 marker or a one-time notice pointing at the entry, removed after first use or a fixed window. Permanent badges are wallpaper.
- Dot and badge budget: at most one attention marker visible per surface, and it must mean "something waits for you", never "we shipped something" forever.
- When an entry moves, leave a ghost for one release: the old place says where it went, tappable, then disappears.

## Verify

- Hand the phone-width screenshot to someone who did not build it: can they point at where 助手， 工具， and 功能开关 live within five seconds each?
- Re-count taps after every regrouping; report the table before/after, not a claim that navigation "feels clearer".
- Check the entry in both themes and at 320px: scent that depends on a truncated subtitle is already lost.
