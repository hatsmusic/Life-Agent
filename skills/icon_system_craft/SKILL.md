# Icon system craft and metaphor audit

Use when adding, replacing or auditing icons, icon tiles and affordance glyphs on Life-Agent surfaces. Skip for logo/app-icon identity (`brand_identity_consistency`), token values (`design_tokens_typography`), and accessibility naming mechanics (`accessibility_audit`).

## Metaphor before drawing

- An icon must be guessable from the label it sits with and distinguishable from its neighbours at 20px; if two rows' icons could swap without anyone noticing, at least one metaphor is wrong.
- Prefer concrete objects users already know (folder, bell, key, globe) over abstract sparkles, nodes and gradients that mean "AI" and nothing else; sparkle-everywhere is a generated-design tell.
- One concept, one glyph, everywhere: the same action keeps the same icon across drawer, settings, chat and web; a new surface reuses before it invents.
- Never borrow a benchmark's exact glyphs or a third-party set wholesale; draw original vectors in the product's stroke language and note the licence of any reference consulted.

## Consistency you can measure

- One stroke width, corner radius, terminal style and optical size across a set; match icon weight to the adjacent text weight so neither looks pasted on.
- Optically align, not just geometrically: asymmetric glyphs (play, send, chevron) get padding adjustments so the column of icons reads straight.
- Filled means selected/active, outline means resting; colour is state, not decoration. Rainbow or per-row tinted tiles fail the neutral colour budget.
- Tiles are optional: a tile behind every icon makes rows identical and heavy. Use tiles for a scannable settings column or app grid, plain glyphs in dense lists and toolbars, and never mix both in one group.

## Affordance glyphs tell the truth

- Chevron means "tapping navigates deeper"; rows that toggle, open a sheet, or do nothing get their real affordance (switch, value text, no glyph). Chevron-on-every-row trains users to ignore it.
- External, download, expand and more glyphs each have one meaning; do not use an arrow-out for internal navigation or an ellipsis where a labelled button fits.
- Icon-only controls need a label for assistive tech and a tooltip or long-press hint where the metaphor is new; mystery icons are not minimalism.
- Audit pass: screenshot the full icon column at phone width, cover the labels, and check each glyph is still identifiable and distinct; then cover the icons and confirm labels alone still work. Both must pass.
- Keep a contact sheet of the full set at 20, 24 and 36px in both themes; new glyphs join the sheet and pass neighbour-distinctness before entering a screen.
