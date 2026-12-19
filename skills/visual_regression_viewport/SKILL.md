# Visual regression and viewport sweep for Life-Agent

Use with `release_qa_screenshot` (mandatory logged-in preflight gate) and
`modern_ui_design` (rubric). This skill adds determinism, width sweeps and
diff triage so "looks fine in one screenshot" stops shipping regressions.

## Determinism before baselines

A diff is meaningless until two captures of the same state match. Before any
baseline: fixed viewport + deviceScaleFactor (Life-Agent phone evidence is
360 CSS px at scale 2 = 720px image; a 360px-wide capture is not that
evidence), frozen clock and seeded data, animations/transitions disabled or
settled, caret hidden, fonts loaded (`document.fonts.ready` equivalent),
network idle, same theme/language/account state. Mask or freeze dynamic
regions: clocks, relative times, quota numbers, avatars, streaming text,
random ids. Record the exact capture recipe beside the baseline.

## Sweep widths, look at bands

- Width list: 320 (reflow floor), 360 (a real phone CSS width), 390, both
  sides of every breakpoint the project actually uses (breakpoint and
  breakpoint-1, where layouts are most squeezed/stretched), one landscape
  phone (844x390), desktop 1280, and 1920 for PC/web surfaces. A breakpoint
  defined but unused changes nothing — leave it out.
- Load fresh at each width; never resize a desktop window down and call it a
  phone (mount-time width reads, WebView insets and dvh behave differently).
- Automated overflow pass per width: any element extending past the viewport
  edge, clipped, or under fixed chrome is named by selector. Overflow caused
  by a clipped ancestor is not a finding; the innermost offender is.
- Then look: both ends of every band, every route/template once with its
  longest real content, plus states behind a click (drawer, model sheet,
  picker, dialog, keyboard open, scrolled-to-bottom, loading/empty/error).
  A clean overflow pass never replaces looking — wrapped labels, lone cards
  and half-empty wide windows are "awkward" findings a person would notice.

## Broken vs awkward, repair vs redesign

- Broken: cannot read or reach it — off-edge, clipped, covered by the
  floating top/composer, vanished between breakpoints. Fix in the round.
- Awkward: works, but visibly off — label wraps, one-word column, last card
  alone, dead half-window. Name what a person sees; "feels tight" names
  nothing.
- Repair without redesign: let text wrap, cap a width, let a track shrink,
  give a table its own scroll container, stack what squeezed, reuse a pattern
  the project has at another width. A fix that needs a new composition
  (table becomes cards, new nav pattern) is the user's decision: capture before,
  explain, do not improvise it in a sweep.
- Forbidden hiding fixes: `overflow-x:hidden` on root/wrapper,
  `display:none` on content that does not fit, smaller text / `zoom` /
  `transform:scale()` to fit, disabling user zoom, new breakpoint at a device
  width. Each hides the finding and repairs nothing.

## Before / after evidence

- Capture the before shot while it is still broken, at the worst width, with
  offending elements outlined; repeat viewport/state/outline for after.
  Scroll position may differ after a fix; the outline follows the element.
- After fixing, re-sweep every route the changed file renders at every width:
  a 360 fix that breaks 1280 is a regression, repair or revert. Compare
  against the first pass side by side at equal width.
- Leave an overflow/regression check for fixed routes where the project has a
  test home, so the bug cannot silently return.

## Pixel diff triage

- Diff percentage alone is not a verdict: animation, blur and streaming can
  diff 40% with no functional change; a 0.2% diff can be a missing button.
  Always read the diff image.
- Triage: intended design change → update baseline in the same change, both
  reviewed together; unintended shift/overlap → bug, never update baseline
  to bless it; anti-aliasing/1px noise → mask the region or nudge threshold
  slightly, never disable the check. Baseline updates are deliberate and
  named in the report, never a blanket `--update-snapshots`.
- Baseline components and key states (chat, drawer, sheet, settings groups,
  store card, game launcher/HUD/pause), not every page in every language;
  add longest-language and dark variants for the surfaces that ship them.

## game / HUD captures

Capture launcher, in-game HUD portrait + landscape, pause, game-over and
upgrade states at phone widths. HUD elements must not cover fighters,
controls or safe areas; freeze or seed gameplay so frames are comparable,
and say so when a frame is illustrative rather than deterministic.

## Report format

Evidence folder + recipe; fixed (one line each: what a person saw, widths,
file changed); left unfixed with reason; not looked at (routes/states/themes/
languages skipped and why); baseline changes approved; checks that could not
run. No browser/render available means no screenshots and no visual verdict —
source-only leads are labelled leads, never findings.

## 轮回排查 loop

Done is not done. Every job runs build -> check -> fix -> recheck, repeating until the check passes with evidence: screenshot or render for UI, live probe for services, install/cold-start logic for APKs, log plus user-visible result for bots. Record each round's defect and fix. Delivering a first pass unchecked, or reporting a check that was skipped as if it passed, is a defect. "一看起来就是 AI 写的" generic output fails the check: real copy, real data, restrained colour, precise alignment, no gradient blobs, no emoji icons, no template cards.
