# Copy density budget and brevity metrics

Use when a Life-Agent screen feels wordy, or a batch claims copy slimming and needs numbers. Skip for voice and wording choice (`product_copy_voice`) and translation coverage (`i18n_multilingual`).

## Count before judging

- Per screen, count visible strings, total Chinese characters, and characters in the first viewport. Report all three before and after; "文案更简洁了" without counts is not a result.
- A copy batch must net-reduce characters at equal function. A feature batch may add strings, but each added string is listed with the decision it serves.
- Rationale text is counted separately: any string explaining why the design is this way is a deletion candidate regardless of length.

## Budgets that fit a phone

- Row title: a noun phrase the user would say, ideally under 8 Chinese characters. Row subtitle: one state or one consequence, one line at 360px, under about 18 characters; two-line subtitles mean the row is carrying a paragraph.
- Group headers are labels, not sentences. Screen titles never need a subtitle; if the title needs explaining, rename the title.
- First viewport text share: if explanatory text occupies more height than the first real content, cut explanation until content wins. The user came for the content.
- Buttons: verb plus object, under 6 characters where Chinese allows. Dialog body: two short sentences maximum before the choices.

## Chinese brevity without telegraphese

- Cut subjects Chinese drops naturally, cut 的-chains, cut 管理/查看/设置 prefixes that repeat the screen's job. Keep the word that carries the consequence.
- Numbers and states compress better than adjectives: 已开 5 项 beats 灵活可控的功能开关. Specificity is brevity.
- Long-language check is part of the budget: a subtitle at the Chinese cap will grow about 40% in German; if it cannot wrap to two lines gracefully, shorten the Chinese now.

## Verify

- Screenshot at 360px and count lines actually rendered, including wraps; budgets are measured on pixels, not source strings.
- Re-count after layout changes: a string moved above the fold is new density even if the total is unchanged.
- Report the three counts, rationale strings found and deleted, and any row still over budget with its reason.
