# Make lists and data surfaces survive empty, stale, and failed states

Use when building or fixing lists, search, filter, sort, pagination, store or catalogue grids, usage panels, or any surface backed by remote data. Skip for chat message state (use `chat_conversation_state_ux`) and for visual styling alone (use `modern_ui_design`).

## Every data surface designs its states

- Loading, empty, filtered-empty, error, stale, and offline are distinct states with distinct copy and one action each. Filtered-empty offers clearing filters; true empty offers creating or importing; error offers retry and an escape.
- Numbers in copy are claims read from the same constant the code uses: counts, timeouts, limits, and versions in text must match behaviour, verified in the sweep.
- Skeletons match final geometry so content does not jump; a spinner with no stage label and no timeout is unfinished.

## Search, filter, sort, paginate as one contract

- Search covers the full set, not only loaded rows, in every shipped language, and says when results are partial. Filters combine visibly as removable chips with a result count.
- Sort order is stable, named in the UI, and survives reopening; ties break deterministically so rows do not shuffle between visits. Mixed sources are interleaved by the stated rule, not grouped by supplier by accident.
- Pagination or infinite scroll preserves scroll position and filter state on back navigation, and the last row clears fixed bars at phone width.

## Stale, optimistic, and retry discipline

- Cached data is labelled with its age when freshness matters; reopening a surface restores its segments and breakdowns, not only a total. Memory-only state that vanishes on reopen is a persistence bug.
- Optimistic actions roll back visibly on failure with the reason; retries are idempotent so a double tap or reconnect cannot duplicate an order, message, or charge.
- Writes that fail offline queue visibly with their state, or fail immediately with a plain reason. Silent loss is the one unacceptable outcome.

## Verify

- Force each state in a logged-in render: empty account, filter with no matches, server error, slow response, reopen after kill. Screenshot both themes at phone width, scrolled to bottom.
- Check counts against the backend for one search, one filter, and one sort; UI counts that disagree with data are bugs, not rounding.
- Report which states were forced and which remain untested on a real device and network.
