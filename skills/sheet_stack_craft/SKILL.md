# Bottom sheet and modal stack craft

Use when adding or reviewing Life-Agent bottom sheets and modals: drawer, assistant list/detail, tool centre, settings, pickers. Skip for chat state (`chat_conversation_state_ux`) and token values (`design_tokens_typography`).

## A sheet is a place, not a page in a costume

- Choose sheet for a bounded task the user returns from （选一个， 看一眼， 改一项）; choose a page for browsing, long lists, or anything with its own navigation. A sheet containing search plus filters plus 90 rows is a page pretending.
- Height follows content with a cap: short sheets hug content, long sheets stop below the top reserve so the user still sees where they came from. Full-height sheets need a visible close, not only a grabber.
- The grabber is an affordance, not decoration: if it renders, dragging it must work, including drag-to-dismiss with a forgiving threshold.

## Stacking discipline

- At most two sheets deep. Opening a third replaces or closes an earlier one; the back path must be describable in one sentence.
- Each layer dims the one below exactly once; stacked translucent scrims that go near-black hide context and look broken in light theme.
- Z-order comes from the shared token scale, never a local bigger number. A sheet opened from inside the drawer must not render under it — test that exact path.

## Dismiss, keyboard, and the bottom edge

- Every sheet has three honest exits where safe: close control, scrim tap, and system back / swipe. Destructive or unsaved states intercept exactly once with named choices.
- Keyboard open inside a sheet: the focused field and its primary action stay visible above the keyboard; the sheet does not jump, resize the chat behind it, or trap scroll.
- Scrolled to bottom, the last row clears the home indicator and any fixed footer by the safe-area inset plus breathing room. Screenshot this state; it is where sheets fail.

## Verify

- Walk open, stack, dismiss, back, keyboard, and scrolled-bottom at 360px in both themes and once at 320px.
- Check press feedback and scroll chaining: scrolling the sheet must not scroll the chat behind it.
- Report sheet depth, height rule, and exit paths per new sheet; "it is a modal" is not a specification.
