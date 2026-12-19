# Status vocabulary and badge consistency

Use when adding or reviewing Life-Agent state words, pills, badges, dots, and status rows. Skip for general copy voice (`product_copy_voice`) and provider routing behaviour (`byok_provider_routing`).

## One state, one word, everywhere

- Keep a short state dictionary: each state has exactly one user word （当前， 已连接， 未配置， 待确认）, used identically in drawer, detail, settings, and toasts. Synonyms for the same state read as different states.
- State words describe the user's world, not the roadmap or the code: 下一片， 待接线， needs_probe, experimental are internal words and never render. If the honest user word is "还不能用", write that or omit the row.
- Verbs and states do not mix in one pill row: 置顶 as an action and 当前 as a state need different treatments, or users tap states expecting actions.

## Badge and dot budget

- A pill is emphasis; most rows earn none. Reserve pills for the one state that changes what the user does next, and let quiet text carry the rest.
- Dots always pair with a word. A lone coloured dot is a riddle, and a green dot that means "configured" on one screen and "online" on another is a lie by reuse.
- Colour means the same thing product-wide: green connected/ready, amber needs attention, red failed/blocked, grey inactive. Decorative colour on states spends the budget that failure needs.

## Counts and qualifiers

- A count beside a state must be countable by the user on that screen or one tap away; 待确认 87 with no way to see the 87 is noise wearing a number.
- Qualifiers that change meaning （只关显示， 仅本助手， 这台设备） sit with the state, not in a paragraph above the group.
- Unknown renders as unknown with a next action, never as a default state word borrowed from the happy path.

## Verify

- Grep the shipped strings for the state dictionary and its synonyms; report hits per word before/after.
- Screenshot every state of one object （助手 or 连接） across its surfaces side by side; the words must match without explanation.
- Cover the colours: states must still read correctly in greyscale from words alone.
