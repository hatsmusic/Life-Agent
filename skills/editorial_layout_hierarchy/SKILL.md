# Editorial layout hierarchy and whitespace rhythm

Use when a Life-Agent screen feels flat, evenly weighted, or like a uniform card grid, and when pacing sections on settings, home, store or detail pages. Skip for token values (`design_tokens_typography`), navigation structure (`app_web_information_architecture`), and component states (`modern_ui_design`).

## One focal point, then a reading order

- Decide what the eye lands on first, second, third before placing anything; if the answer is "everything", the screen has no editor yet. The first thing is the user's main task or status, not a greeting or hero.
- Unequal weight is the tool: one larger element, a few medium, the rest quiet. A grid of identical cards asserts everything matters equally, which is rarely true and always looks generated.
- Size, weight, colour and space are one budget: spend emphasis in one currency per element. Large plus bold plus accent plus badge on the same item shouts; pick one.

## Whitespace does the grouping

- Proximity before containers: related items sit close, groups separate by a clearly larger gap. If spacing alone does not show the groups, fix spacing before adding cards, borders or dividers.
- Rhythm means varied but systematic gaps: tight inside a group, generous between sections, extra air before the primary action. Uniform gaps everywhere read as machine-set; random gaps read as sloppy.
- Let content set height: rows and cards size to their real content instead of forcing equal heights; ragged-but-aligned beats padded-to-match.
- Align to a small set of left edges (screen margin, icon column, text column) and hold them down the whole scroll; drifting indents are a quiet AI tell.

## Density matched to the task

- Browsing surfaces (store, gallery) can be dense and scannable; decision surfaces (payment, permissions, model choice) get air, fewer items per viewport, and the consequence next to the choice.
- First viewport carries the primary content starting in the top half at phone width; measure where it starts, and cut hero, stats and slogans above it in that order.
- Long screens need pacing landmarks: a section label, a change of density, or a quiet summary row every screenful, so scrolling feels like chapters rather than one extruded list.
- Check at 360 CSS px and scrolled to bottom: hierarchy that only works in the first viewport, or a last section crushed under a fixed bar, fails the layout even if the top looks designed.
- Report the reading order you intended and the gap scale you used; a reviewer should be able to verify both from the screenshot without asking.
- When two sections compete, demote one by space and weight before shrinking type; tiny text is not hierarchy, it is just hard to read.
