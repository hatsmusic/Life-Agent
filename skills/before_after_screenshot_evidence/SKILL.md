# Before-after screenshot evidence

Use when presenting Life-Agent UI changes for approval or proving a sweep round. Skip for pixel-diff automation (`visual_regression_viewport`) and basic-flow QA walks (`release_qa_screenshot`).

## Pairs must be the same moment

- Before and after captures share width, theme, account state, scroll position, and content as far as possible. A before in dark with data against an after in light empty proves nothing except staging.
- Capture the states users actually hit: first viewport, scrolled to bottom, keyboard open, empty, error, and 320px narrow. The flattering state alone is advertising.
- Label every capture with surface, theme, width, and build or asset version. An unlabelled screenshot in a report is an anecdote.

## Contact sheets that argue honestly

- Arrange pairs adjacently with the change named in one line under each pair: what moved, what was deleted, what deliberately did not change.
- Include at least one unchanged neighbouring surface per batch, so reviewers can judge family consistency and catch accidental drift.
- Annotation points at evidence, never covers it: arrows and outlines outside the changed element, no red boxes hiding the pixels being judged.

## Look like a sceptic

- Squint test: shrink the sheet until text is unreadable; hierarchy and grouping must still read. Greyscale test: states and emphasis must survive without colour.
- Flip before/after quickly or side by side at phone width; if the difference needs a paragraph to perceive, say so plainly instead of enlarging the claim.
- Count tells, strings, or targets in the captures themselves and print the counts on the sheet; numbers beside images keep both honest.

## Honest limits

- Headless or sketch captures are labelled as such, never presented as device evidence. What was not captured — real phone, keyboard, long language, RTL — is listed on the sheet, not buried in prose.
- Keep the raw captures beside the sheet so a reviewer can zoom the exact pixels the claim rests on.
