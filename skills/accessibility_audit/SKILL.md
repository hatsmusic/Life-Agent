# Audit accessibility (WCAG 2.2 AA) on Life-Agent surfaces

Use with `modern_ui_design` (visual system) and `release_qa_screenshot`
(screenshot gate). This skill owns what a screenshot cannot prove: keyboard
path, focus, names, announcements, zoom/reflow. Applies to Life-Agent web,
Life WebView, Life Browser chrome/pages we ship, Cloud Space, game menus.

## Two walks, every audit

1. Keyboard-only walk: complete the whole flow with Tab / Shift+Tab / Enter /
   Space / Escape / arrows, no pointer. Record where focus disappears, jumps
   backwards, gets trapped, or lands under the floating top / composer.
2. Screen-reader walk (or DOM/accessibility-tree read when no AT is
   available, labelled as such): every control announces name + role + state;
   headings and landmarks give a sane outline; dynamic updates announce once.

A finding cites the WCAG 2.2 A/AA criterion it breaks (e.g. 2.4.11 focus not
obscured, 1.4.10 reflow, 2.5.8 target size) plus the task the user cannot
finish. Preferences without a criterion are recommendations, never blockers.
Never report "accessible" from an automated scan alone.

## Semantics before ARIA

- Native element first: `<button>` acts, `<a href>` navigates (must survive
  Ctrl/middle-click), `<label>` labels. A clickable `<div>`/`<span>` row, tab,
  chip or icon tile is a defect even if it looks right — Life-Agent mockups and
  panels must not ship div-buttons.
- Add ARIA only where no native element expresses the pattern (custom picker
  sheet, segmented control, drawer). Then implement the full APG key map:
  Escape closes, arrows move inside composite widgets, Tab moves between
  widgets, roving tabindex (`0` on active, `-1` on siblings), never positive
  tabindex.
- Icon-only buttons (sidebar, search, send, mic, close) need an accessible
  name in the current UI language; visible text must be inside the name.
  Decorative SVG gets `aria-hidden="true"`, never on a focusable element.
- Status is never colour alone: online dot, quota warning, download state and
  error each carry text or icon plus colour (1.4.1).

## Focus is visible and never buried

- Style `:focus-visible`, not bare `:focus`; never `outline:none` without a
  replacement ring reaching 3:1 against every adjacent surface (1.4.11),
  checked on frosted chrome over scrolled content, not only on flat bg.
- Focused element must not sit fully under the three-segment floating top,
  composer, or floating button (2.4.11): scroll-padding on the scroller equal
  to chrome height + safe area, same reserve the layout already uses.
- Overlays (model sheet, picker, confirm, drawer): focus moves in on open,
  background inert, Escape closes, focus returns to the trigger. Route/panel
  change moves focus to the new heading or main and updates the title.
- Scrollable regions with no focusable child get `tabindex="0"`, a role and a
  name so keyboard users can scroll them.

## Forms, errors, announcements

- Every input has a real label (placeholder is not a label), correct
  `type`/`inputmode`, `autocomplete` for fields about the user, spellcheck off
  for codes/usernames. Never block paste — users paste passwords and codes.
- Validate on submit; do not disable submit until valid (user gets no reason).
  Mark `aria-invalid`, point `aria-describedby` at the inline error, focus the
  first invalid field. Error text says what to fix, in the user's language.
- Live regions by urgency: `role="status"` (polite, region rendered empty
  before text changes) for toasts/results/streaming completion;
  `role="alert"` only for urgent errors. A toast carrying an action or error
  stays until dismissed; auto-dismiss timers never hide needed content (2.2.2).
- Streaming chat: do not announce every token. Announce completion / error,
  and keep the composer reachable while output streams.

## Size, zoom, motion, contrast floors

- Touch targets: Life-Agent floor is 48dp (stricter than WCAG 2.5.8's 24px AA
  minimum — keep ours). Extend small glyphs with padding/pseudo-element;
  extended hit areas must not overlap neighbours.
- Reflow: usable at 320 CSS px and 200% text resize with no horizontal scroll
  and no clipped action (1.4.4 / 1.4.10). Never `user-scalable=no` or
  `maximum-scale=1`. Test the longest shipped language at 320, not only zh/en.
- Contrast, measured on rendered pairs in both themes: text 4.5:1, large text
  and UI boundaries/icons/focus 3:1. Report the failing pair and numbers;
  do not silently recolour brand/status colours.
- Reduced motion: movement/scale/blur/parallax/autoplay off under
  `prefers-reduced-motion`; opacity fades and instant state change remain.
  Every drag/swipe gesture (drawer, dismiss, reorder) has a tap/keyboard
  alternative (2.5.7).
- Images: decorative `alt=""`, informative describes meaning, functional
  describes the action. Generated-file and media cards name the file/action.

## Automated scan, honestly scoped

- Optional first pass with a pinned tool (e.g. axe-core CLI) against the
  logged-in preflight render or a local build — never against production with
  real user data, never installing unpinned `npx --yes` packages in a release
  gate without recording name+version. Triage critical/serious first; verify
  each hit in the DOM before fixing (false positives exist).
- The scan cannot prove keyboard order, focus visibility under frosted
  chrome, announcement timing, or WebView/TalkBack behaviour on a real phone.
  State which of those were walked, which were DOM-read only, and which need
  device confirmation.

## Report format

One line per finding: `severity · WCAG x.x.x · surface/state — what the user
cannot do. Fix as an action.` Then: walks performed, widths/themes/languages
covered, and an explicit "not verified" list. Zero findings is one line plus
the coverage, not invented findings.

## 轮回排查 loop

Done is not done. Every job runs build -> check -> fix -> recheck, repeating until the check passes with evidence: screenshot or render for UI, live probe for services, install/cold-start logic for APKs, log plus user-visible result for bots. Record each round's defect and fix. Delivering a first pass unchecked, or reporting a check that was skipped as if it passed, is a defect. "一看起来就是 AI 写的" generic output fails the check: real copy, real data, restrained colour, precise alignment, no gradient blobs, no emoji icons, no template cards.

## Canvas and game surfaces (added 2026-12-14, round4 evidence)

Canvas text ignores system font scale and is invisible to AT; scale
arithmetic is the audit. game portrait: 960-wide canvas in a 342px
stage = 0.356 scale, so 14px HUD text renders at 5 CSS px and a
240x58 canvas button at 86x21 — both fail floors a DOM audit passes.

- Compute effective CSS px = canvas px x (stage CSS width / canvas
  width) at 320/360 portrait and landscape. Essential text >=12 CSS
  px, targets >=48 CSS px, or the element moves to DOM.
- Pause/game-over/upgrade/tutorial overlays are DOM (focusable,
  aria-modal, Esc, focus restore), never canvas-drawn buttons.
- Status never colour alone: low HP = striped bar + number + label;
  red-green player/enemy/HUD axes need shape or text redundancy.
- Flashing: invulnerability blink, hit flash and shake need a
  reduced-motion path (system query + in-game toggle): no shake, no
  blink (steady alpha + ring), flash replaced by outline. Measure
  blink Hz; >3 flashes/sec full-element is a finding.
- Announce score/game-over/boss via a polite live region; per-frame
  state stays out of the accessibility tree.
