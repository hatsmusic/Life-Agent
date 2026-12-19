# Empty and error state design without filler

Use when designing what a Life-Agent surface looks like with no content or with a failure: first run, cleared lists, filtered-empty search, offline and load errors. Skip for fetching, retry, pagination and stale-data logic (`data_list_state_resilience`) and error wording rules (`product_copy_voice`).

## Name which nothing it is

- First-use empty invites creation: say what will live here and offer the one action that creates it. It is a starting line, not an apology.
- User-cleared empty confirms completion quietly ("都处理完了") with no pushy call to action; refilling is optional and the calm is the reward.
- Filtered-empty blames the filter, not the user or the data: name the active filter or keyword and offer to clear it; never show the first-use illustration for a search that matched nothing.
- Error is not empty: it says what failed, whether existing content is safe, and gives retry plus an escape. Rendering a failure as an empty list hides data loss and breaks trust.

## Scale to the container, restrain the art

- Full page empty: one simple glyph or restrained illustration, one title line, at most one supporting line, one primary action. More than that is a feature tour wearing an empty state.
- Card or panel empty: shrink to icon plus one line plus a text action; a full-page composition squeezed into a card flattens hierarchy and looks generated.
- Row, menu or dropdown empty: plain muted text at row height, no illustration, no button; layout must not jump when content arrives.
- Illustration style matches the product: monochrome line work in the icon language, no stock characters, no gradient blobs, no cute mascot unless the brand already owns one. Dark theme gets its own values, not an inverted image.

## Placement and persistence

- Empty content starts below fixed chrome with the same reserves as loaded content; flex-centring taller than the viewport pushes the action under bars.
- Nothing the user must remember lives only in an empty state, because it vanishes once content exists; move durable guidance to settings or help.
- Loading, empty and error are visually distinct at a glance: skeleton or labelled progress for loading, quiet stillness for empty, clear failure signal for error. A spinner that becomes "empty" after a timeout is a bug.
- Screenshot each state in both themes at phone width, including scrolled and keyboard-open where relevant, and report which of the four nothings each capture shows.
- Revisit empty states after launch with real usage: the most-seen nothing deserves the most care, and a never-seen one can stay plain text.
