# De-AI visual critique for human-feeling sketches

Use when reviewing Life-Agent sketches or screenshots that feel AI-generated, templated, or 不要AI感, and in multi-round design sweeps. Skip for token values and build standards (`modern_ui_design`), pixel-diff regression (`visual_regression_viewport`), and copy wording alone (`product_copy_voice`).

## Name the tell before fixing it

- List concrete tells with locations, never "feels AI": uniform equal-weight card grid, every setting a toggle, every row a chevron, identical tinted icon tiles, gradient hero, chip wall, slogan above the real content, rationale subtitle under every title.
- Count repetition: if one component pattern repeats unchanged more than about five times on a screen, ask what differs in importance between its instances; sameness where importance differs is the tell.
- Squint test at 360 CSS px: one thing should win. If six cards, three chips and two badges compete equally, hierarchy failed before styling began.
- Swap test: if the screen could belong to any AI app by changing only the logo and nouns, it has no product point of view yet; find the one element only Life would have.

## Subtract in passes, one axis per round

- Pass 1, elements: delete decoration, duplicate entry points and stats nobody acts on; a screen usually loses 20-30% of elements before it loses any function.
- Pass 2, containers: un-card things. Not every group needs a rounded box; whitespace, a section label, or plain rows often read more human than card-in-card nesting.
- Pass 3, controls: a toggle only for an immediate on/off the user owns; choices become a value row, rare options move one level down, chevrons only where tapping truly navigates.
- Pass 4, emphasis: demote all but one primary action; badges, dots and accent colour each get a budget and most instances lose them.
- Re-render after each pass and diff screenshots; fixing five axes at once hides which change removed the AI feel and which removed function.

## Judge like a person, record like an auditor

- Compare beside the product's own best existing screen and one named benchmark at the same width; busier, smaller-typed or more colourful than both means revise.
- Score tells present/absent per screen and track the count across sweep rounds; "looks better" without a falling tell count is not evidence.
- Keep deliberate imperfection that serves use: uneven card heights from real content, one larger feature row, quiet empty space. Forced symmetry is a generator habit, not polish.
- Never fix AI feel by adding: more illustration, more colour, more motion and more copy all deepen it. The human-feeling move is almost always removal or unequal weight.
- Report per screen: tells found, what was removed or demoted, tell count before/after, and what still needs the user's eye on a real device.
