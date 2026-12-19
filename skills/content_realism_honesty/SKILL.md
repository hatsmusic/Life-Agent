# Content realism and data honesty in sketches

Use when making or reviewing Life-Agent sketches, mockups, demos, and any usage, quota, count or status surface. Skip for loading/error state logic (`data_list_state_resilience`) and for visual styling (`modern_ui_design`).

## Invented precision is a defect, not filler

- Never invent precise-looking data: token counts, percentages, balances, streaks, member counts or timestamps that no source produced. A sketch number like 38k/128k will be read as a claim and screenshotted as one.
- Every number on a sketch is one of three kinds, and the sketch says which: real (traced to a source), sample (labelled 示例数据 once, visibly), or absent (shown as — or omitted until data exists).
- Round sample numbers to obviously illustrative values or use the user's real magnitudes; fake precision in the last digits is exactly what makes generated mockups recognisable.
- Percentages need a denominator the user can verify; a ring at 73% with no total, period or source is decoration pretending to be information.

## Real content, awkward cases included

- Use real names, model names, group names and message lengths from the product, not Provider A, model-x, User 1, or lorem-style filler; generic placeholders hide overflow and fake hierarchy.
- Include the awkward rows on purpose: longest shipped-language label, a name that truncates, zero, one item, a very large count, an offline or expired state. A sketch with only tidy mid-size data proves nothing.
- Timestamps, versions, limits and timeouts in copy come from the same constant the code uses; when sketching ahead of code, mark the value as proposed instead of presenting it as current.
- Avatars and images: use the product's real defaults or neutral initials, never stock faces or generated people implying users who do not exist.

## Honesty in the shipped surface too

- Unknown is a state, not a zero: unloaded, unconnected and failed data render as unknown with a next action, never as 0, empty, or last session's number silently kept.
- Derived numbers show their basis on tap or in a caption: period, source, and what is excluded. If the basis cannot be stated in one line, the number is not ready to show.
- Stale data says when it was true; a cached count without its age reads as live and erodes trust when it disagrees with reality.
- Review check: for each number and name on the sketch, answer "where did this come from?" in the report; any answer of "made it up for the layout" gets labelled, rounded, or removed before delivery.
- In sweep rounds, re-check numbers after every layout change; a value copied from an earlier sketch draft is still invented until traced.
