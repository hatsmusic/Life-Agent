# Interaction and motion polish for Life-Agent

Use with `modern_ui_design` (tokens, colour budget, Muse top geometry).
This skill decides whether something moves, how far, how fast, and what the
finger feels. It never adds motion to impress; removing an animation is a
valid fix.

## Frequency decides whether it moves

- Seen 100+ times/day (keystrokes, sending, tab content swap, row hover):
  no animation, or <=150ms opacity/background only. Never animate
  keyboard-initiated actions.
- Tens of times/day (drawer, model sheet, menus the user opens constantly):
  short and interruptible; a frequently opened menu may skip its enter and
  animate only the exit. The indicator may travel; the content does not fade
  in every time.
- Occasional (first load, success, empty state, update ready): one
  orchestrated moment is allowed. Stagger semantic chunks (title, body,
  actions) ~100ms apart, once — never stagger routine lists.
- Every animated state change also leaves a static cue (colour, icon, label).
  Motion is never the only feedback channel, and never the only sign of
  success or error.

## Values, not vibes

- Duration follows size: tooltip/small popover ~150ms; dropdown/menu
  ~200-250ms; sheet/drawer/dialog 300-450ms. Exit is shorter than enter
  (open 250ms → close ~150ms) and smaller (exit to 0.99, fixed -12px drift,
  never full container height unless direction carries meaning, e.g. drawer
  sliding back to its edge).
- Enter scale shrinks as the element grows: small popup from 0.96-0.97,
  modal/panel from 0.98-0.99. Nothing enters from scale(0).
- Press feedback: Life-Agent pressed scale is .98 (icon buttons .96) over
  ~120-150ms ease-out; disabled never scales. One value per component type
  site-wide — the same detail done two ways is a finding, a consistent
  project value is a preference, not a defect.
- Travel shows origin: text swap ~4px, page/panel ~8px, dropdown 8-32px,
  sheet up to ~70% of its own size. `transform-origin` points at the trigger
  for popovers/menus; centred dialogs stay centred.
- Easing: enter/exit/state = ease-out (strong curve, e.g.
  cubic-bezier(0.2,0,0,1) as the no-library stand-in); on-screen morph =
  ease-in-out; hover/colour = ease; continuous loops (progress, spinner) =
  linear. Never ease-in for UI — it delays the first visible movement and
  feels sluggish. Springs only for physical things (sheet, drag settle,
  slider thumb), duration-based with no bounce; colour/opacity never spring.

## Implementation rules

- Animate `transform` and `opacity` only. Never `transition: all` — list
  properties. Transitions/springs for interactive state (they retarget when
  reversed mid-flight); keyframes only for one-shot sequences.
- Interruptible always: user input mid-animation wins; no animation blocks
  tapping, scrolling or typing, and layout never shifts text under the finger.
- Skip state-swap animation on first render (default state does not animate
  in on mount); intentional first-load entrances are the exception.
- Icon swaps on infrequent state change (play/pause, copy/copied,
  loading/done) cross-fade with scale+opacity; toolbar icons revealed by
  selection change instantly.
- Hover styling only behind `@media (hover:hover)` — on touch, hover latches
  and reads as a stuck selected state. Drawers/sheets/menus get
  `overscroll-behavior: contain`; drag surfaces disable text selection and
  give a tap/keyboard alternative.
- Loading: stage label + honest progress; a bare spinner with no timeout is
  unfinished (see modern_ui_design). Faster-feeling is not a substitute for
  actually finishing.

## Reduced motion and old WebView

- Under `prefers-reduced-motion`: remove movement, scale, blur, parallax and
  autoplay; keep opacity fades, instant state change and a brief press cue.
  Check the setting is honoured in the WebView, not only desktop Chrome.
- the user's WebView is Chrome-101-era: no reliance on `color-mix()`, dvh without
  fallback, or view-transition APIs for core flows. Frosted chrome needs an
  rgba fallback surface (drawer-transparency incident, 2026-12-13); motion
  code must degrade to instant state change, never to a frozen or invisible
  surface. No MutationObserver that toggles its own observed class — sync
  floating-chrome visibility by event + slow poll, class only on real change
  (black-screen freeze incident).

## game feel (with game_dev)

HUD/menu motion follows the rules above; gameplay feedback is the deliberate
exception: hit-stop, shake, knockback, flash and combo pop are information,
kept short, capped, and reduced under reduced-motion / low-power where the
game offers it. Controls answer on press-down, not release; pause/menu
transitions never eat the first input after resume.

## Review format

Table per finding: Before | After | Why, one row per issue, exact values.
Then state what was actually exercised (which surfaces, theme, width,
reduced-motion on/off) and what remains device-unverified — headless motion
proves timing values, not finger feel on a real phone.

## 轮回排查 loop

Done is not done. Every job runs build -> check -> fix -> recheck, repeating until the check passes with evidence: screenshot or render for UI, live probe for services, install/cold-start logic for APKs, log plus user-visible result for bots. Record each round's defect and fix. Delivering a first pass unchecked, or reporting a check that was skipped as if it passed, is a defect. "一看起来就是 AI 写的" generic output fails the check: real copy, real data, restrained colour, precise alignment, no gradient blobs, no emoji icons, no template cards.
