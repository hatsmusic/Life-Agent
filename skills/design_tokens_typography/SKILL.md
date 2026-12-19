# Design tokens and typography audit for Life-Agent

Use with `modern_ui_design`, which owns the Life-Agent token values
(`--bw-sp-*`, `--bw-r-*`, `--bw-t-*`, heights, top/bottom reserves). This
skill audits whether a surface actually uses that system, and how its text
renders across 15 languages, both themes, and an old WebView.

## Token tiers, named by role

- Three tiers: primitive (raw palette/scale), semantic (role: surface,
  on-surface, muted, outline, accent, error, spacing/radius/type roles),
  component (button height, row height, sheet radius). Components read
  semantic or component tokens, never primitives and never raw literals.
- A raw hex, px length, radius, shadow, duration or z-index inside a
  component rule is a missing token: name the tier and role it belongs to,
  not just "use a variable". Allowed literals: 0, 1px hairlines, 100%/50%.
- Token names state role, not value (`--bw-danger`, not `--bw-red`), so a
  theme or brand change never makes the name lie.
- Stacking from a small named scale (chrome, drawer, sheet, dialog, toast);
  ad-hoc `z-index: 9999` and near-duplicate values (4/5/6/7 scattered per
  panel) are findings. One geometry per component site-wide: same switch,
  chip, input, picker and dialog everywhere, no per-page variants.

## Theming by redefinition only

- A theme changes token values on a scope (`[data-theme]`,
  `prefers-color-scheme`); component rules never branch on theme. If a
  component needs a dark-only rule, a semantic token is missing.
- Declare `color-scheme` per theme scope so scrollbars, inputs and form
  controls match; `theme-color` meta matches the page background; first
  paint uses the final theme (no white flash in dark, no black in light).
- Both an automatic path (system) and a persisted user override exist, and
  the override wins in both directions. Every inner panel/sheet/dialog
  follows; an unthemed panel behind a themed shell is a defect.
- Old-WebView fallbacks are part of the token: translucent/frosted surfaces
  ship an rgba fallback beside any `color-mix()`/blur value, dvh ships a vh
  fallback. A token that resolves to transparent on Chrome 101 is broken,
  however correct it looks in desktop Chrome.
- Specificity stays flat and predictable: one class per rule where possible,
  no id styling, no deep descendant chains, `!important` only as a commented
  third-party override. Injected phase/space styles must not drift the system
  (body-prefixed token layer in app.css is the existing guard — keep it).

## Type scale and rendering

- Short semantic scale, each role pairing size + line-height + weight as one
  decision (Life-Agent: title 24/700, section 13/700, card title 16/650, body
  15, sub 13, caption 12). Nothing essential below 12 CSS px; 10-11px text in
  a mockup or panel is a finding, not a style.
- Line-height unitless: display ~1.1, headings 1.2-1.3, body 1.5-1.6; text
  wrapping to 3+ lines gets at least 1.4 even in tight rows. Letter-spacing
  in em: slight negative on large headings, positive only on small uppercase
  labels, body at 0. Weight below 18px is 400 or heavier; light weights are
  display-only.
- Measure: long-form capped near 60-75 characters; interface text left/start
  aligned, never justified. `text-wrap: balance` for headings/short lines,
  `pretty` for paragraphs; long words, ids and URLs wrap
  (`overflow-wrap: break-word`) instead of escaping the card. Flex children
  that truncate need `min-w-0`.
- Changing numbers (quota, price, timer, counter, download %) use
  `font-variant-numeric: tabular-nums` so digits do not shift layout;
  prose figures stay proportional. Dates/numbers/currency format through
  `Intl.*` per locale, never hardcoded patterns.
- Truncation always has a way back (tap/expand/tooltip with full text);
  single-line ellipsis and multi-line clamp are deliberate per component,
  and the longest shipped language is the test case, not zh/en.
- Inputs at least 16px effective on mobile or an explicit anti-zoom recipe;
  never fix iOS zoom by disabling user zoom. Font smoothing set once on the
  root. Useful text stays selectable; `user-select:none` only on drag/game
  surfaces. Set `lang` (and `dir` where it changes) so quotes, hyphenation
  and screen-reader pronunciation follow the UI language; wrap mixed-direction
  values (names, ids, URLs) so digits do not reorder.
- Punctuation in rendered copy: ellipsis character, curly quotes where the
  language uses them, non-breaking space between number and unit. Code,
  ids and copyable strings keep straight ASCII. Life-Agent wording rules still
  win over typographic preference (non-free-network wording, no banned copy).

## Audit method

1. Inventory: list tokens defined, var() usage, raw literals by type,
   z-index values, font sizes/weights actually used. Numbers first, opinion
   after.
2. Pair check: every surface token has a paired text token; measure contrast
   of the rendered pairs in both themes (floors in accessibility_audit).
3. Drift check: same component on two pages must resolve to the same token
   values; screenshot both at 360 CSS px, dark and light, and diff geometry
   (heights, radii, padding) numerically, not by eye.
4. Language stress: longest language + longest real content at 320/360;
   check wrapping, truncation way-back, and tabular numbers under change.

## Report format

One line per finding: `severity · tokens|theming|type · file:line — what is
wrong. Fix as an action naming the token/role.` Must-fix = breaks the system
or a floor; consider = safe but off-system. State coverage (surfaces, themes,
languages, widths) and what was not rendered.

Method note: token-tier/theming structure adapted in our own words from
public skill collections vetted 2026-12-14 (see
the project notes); values are the project's.

## 轮回排查 loop

Done is not done. Every job runs build -> check -> fix -> recheck, repeating until the check passes with evidence: screenshot or render for UI, live probe for services, install/cold-start logic for APKs, log plus user-visible result for bots. Record each round's defect and fix. Delivering a first pass unchecked, or reporting a check that was skipped as if it passed, is a defect. "一看起来就是 AI 写的" generic output fails the check: real copy, real data, restrained colour, precise alignment, no gradient blobs, no emoji icons, no template cards.

## Token-conservation machine guard (added 2026-12-14, round4 evidence)

Inventory by eye does not stop drift: game app.js measured 467 hex
literals / 129 unique / 0 var(), Life-Agent web 179 hex — both grew while
token skills existed. Add a counted ratchet to the preflight gate:

- Count per shipped file: raw hex, unique hex, var() refs, distinct
  font sizes, distinct radii, distinct z-index. Record the baseline in
  the repo (one JSON line per surface), not in chat.
- Gate rule: a change may not increase raw-hex or unique-hex count, nor
  add a font size/radius/z tier, unless the same change deletes at
  least as many elsewhere. Decreases update the baseline in the same
  commit. Canvas palettes count too — one semantic palette object is
  the allowlist, literals outside it fail.
- Report the six numbers before/after in the delivery note. "Used
  tokens" without counts is not evidence.
