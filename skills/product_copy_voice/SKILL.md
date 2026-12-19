# Product copy voice and Chinese microcopy

Use when writing or reviewing Life-Agent UI text: labels, buttons, subtitles, hints, toasts, dialogs, empty and error lines, Chinese first. Skip for language coverage and key plumbing (`i18n_multilingual`), marketing/social copy, and layout volume budgets (`modern_ui_design` copy-density).

## Every string serves the user, not the designer

- Delete design-rationale subtitles: text explaining why the feature exists, how clever the grouping is, or what the screen is for. If removing a subtitle loses no decision, it was narration.
- A subtitle earns its place only by carrying state or consequence: current value, what changes, cost, limit, or risk. "管理你的模型与供应商" narrates; "已连接 2 个 · 默认供应商" informs.
- Titles name the thing in the user's words, not the system concept: prefer the noun users say aloud over internal terms like slot, route, tenant, provider pool in visible copy.
- One term per concept product-wide; keep a short word list (助手/机器人， 空间， 供应商） and grep new copy against synonyms before shipping.

## Chinese voice that sounds written by a person

- Short, plain, spoken-register Chinese: verbs first on buttons （保存， 换一个模型， 删除这个助手）, no four-character slogan stacking, no "赋能/打造/开启智能之旅" marketing filler in product surfaces.
- No translated-English skeleton: avoid "你确定要…吗？" chains, passive "已被…", and pronoun-heavy sentences where Chinese drops the subject naturally.
- Punctuation restraint: exclamation marks almost never, ellipses only for real truncation, no emoji in copy, numbers with units and spaces as users read them.
- Warmth comes from specificity, not adjectives: name the actual model, count, or next step instead of "贴心地为你准备".

## Buttons, dialogs, errors

- Button labels state the result and survive alone: cover the rest of the dialog and the two buttons must still say what each choice does; 确定/取消 alone fails when the action is destructive or costly.
- Errors: what happened in user words, whether their work is safe, one next action. No error codes, no apology paragraph, no blaming phrasing, never expose raw provider strings.
- Confirmations name object and consequence ("删除「运营」？它的对话会一起删掉") and put the safe choice where the thumb is not already resting.
- Hints match the input in hand and the moment: touch wording on touch, no keyboard shortcuts promised on a phone, no hint repeating the placeholder.

## Review pass

- Read the screen's strings top to bottom as one script; repeated sentence shapes （管理…、查看…、设置… subtitles) are the AI tell even when each line is fine alone.
- Cut first, then polish: report strings before/after per screen; fewer strings at the same function wins, then check the survivors against the word list and banned wording on record.
