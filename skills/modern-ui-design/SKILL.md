# Design modern mobile and web interfaces

## Start from a benchmark, not from a blank list

- Read this skill before any interface work on Life-Agent or a new page or app, and name the benchmark you are matching before you write layout code.

- Match the surface to its benchmark family. Use Chrome and Safari for browser chrome, start pages, tabs, and address bars. Use the current Muse, ChatGPT, Claude, and Grok apps for chat, drawers, composers, and settings. Use Material 3 for Android structure and the Apple Human Interface Guidelines for safe areas, hierarchy, and restraint. Use current game launchers and fighting games for game menus, cards, and heads-up displays.

- Borrow structure, spacing, and interaction patterns only. Draw your own vector icons and artwork, write your own copy, and never copy a benchmark product's assets, logos, or exact screens.

- Reuse a working existing frontend instead of redrawing a native replica of it: a mobile shell can reuse the website frontend in its WebView while the native layer owns login, proxy, links, and updates.

- Treat a new entry point and its inner page as one design job. A modern bottom bar that opens a dated panel is unfinished work, so design the bar, the panel, its empty state, and its scrolled-to-bottom state together.

- Refuse unvetted marketplace skills and copied design kits as a source of truth. Take rules from the official Material 3 and Apple guidelines and from inspected benchmark screens, then encode them as tokens in the project.

## Set design tokens before components

- Define tokens once per project and use them everywhere, covering color roles, spacing, radius, type, elevation, and motion. Hardcoded one-off values scattered through a page are how a screen drifts back to a dated look.

- Use semantic color roles instead of fixed colors. Give every surface a paired text color, keep one accent for primary actions, and reserve a separate role for destructive actions and errors.

- Ship light and dark values for every color role together, following the system theme by default. Check that dark mode reads as layered surfaces with lighter elevated cards, not as a simple inversion or an all-white page with dark text swapped in.

- Hold body text to a contrast ratio of at least 4.5 to 1 and large text, icons, and control outlines to at least 3 to 1 in both themes. Grey text on a grey card fails this test and is a common dated tell.

- Space on a 4 point grid with 8 point steps for most gaps. Use 16 for screen margins and card padding, 12 to 16 between related items, and 24 to 32 between sections, so hierarchy comes from whitespace before it comes from divider lines.

- Round generously and consistently. Use about 12 for small controls, 16 to 20 for cards and inputs, 24 to 28 for sheets and large panels, and full pill radius for chips, segmented controls, and floating bars. Square corners on cards and buttons read as old Android.

- Set type on a short scale with clear steps, such as 28 to 32 for a screen title, 20 to 22 for section titles, 16 to 17 for body and row titles, 14 to 15 for secondary text, and 12 to 13 for captions. Carry hierarchy with size, weight, and color together, and never set essential text below 12.

- Give body text a line height near 1.4 to 1.5 times its size, left align it, and let long words and other languages wrap instead of clipping. Test the longest language the product ships, not only Chinese or English.

- Use soft, low elevation or a one pixel border in a muted outline role to separate cards from the background. Heavy drop shadows, bevels, and glossy gradients read as dated.

- Keep motion short and purposeful, roughly 150 to 300 milliseconds with an ease-out curve for panels, drawers, and state changes. Respect reduced-motion settings and never animate layout in a way that shifts text under the user's finger.

## Build components to current standards

- Give every tappable element a touch target of at least 48 by 48 dp on Android and 44 by 44 points elsewhere, with about 8 between neighbouring targets. A 24 point icon still needs the full target around it, and small text links need padding that makes them tappable.

- Make primary actions obvious and singular per screen, as a filled pill or large rounded button at least 48 tall. Secondary actions use a tonal or outlined style, and destructive actions use the error role with a confirmation where the action cannot be undone.

- Group related rows into rounded cards with a section title above the card, a leading self-drawn vector icon in a tinted rounded tile, a title, a one-line summary, and a trailing value or chevron. This grouped-card pattern replaces the flat full-width list with hairlines that makes settings look a decade old.

- Draw every icon as your own vector or SVG in one consistent stroke width and corner style, sized near 20 to 24 inside its target. Never use emoji as interface icons, and never mix filled, outlined, and multicolour icon styles on one screen.

- Keep one search box, one top bar, and one navigation pattern per screen. Duplicate search fields, a leftover toolbar from another page, or two competing bottom bars are defects to remove, not decoration.

- Design every state before delivery, covering loading with a centred indicator and a stage label, empty with an explanation and one action, error with a retry and an escape, and success with a visible confirmation. A bare spinner with no label and no timeout is unfinished.

- Make the first paint match the final theme. Set the window, splash, and page background from the same token before content loads, so there is no white flash in dark mode and no black flash in light mode.

- Keep inputs large and labelled, with a visible label above or inside a rounded field, helper or error text below, and the keyboard type matched to the content. Placeholder text alone is not a label.

- Show progress and status with labelled bars, chips, and counts rather than bare numbers. Quota, storage, download, and health surfaces each state what the number means and what happens next.

## Respect safe areas and fixed bars

- Extend backgrounds edge to edge while keeping text and controls inside the safe area. Account for the status bar, display cutout, gesture bar, home indicator, and rounded corners on every screen, in portrait and landscape.

- Reserve space for every fixed element. Content that scrolls under a bottom bar, composer, or floating button needs bottom padding equal to the bar height plus the safe-area inset plus at least 16, so the last row can scroll fully clear of the bar.

- Verify the scrolled-to-bottom position explicitly, because content hidden under a bar is invisible in a top-of-page screenshot. Scroll to the end, confirm the final row and its action are fully visible and tappable, and only then call the layout done.

- Keep the keyboard from covering the composer or the field being edited. Resize or translate the layout so the input and its send or save action stay visible, and confirm the page does not reload or flash when the keyboard opens.

- Anchor primary actions where the thumb rests, usually a bottom bar or a floating pill above the safe area. Keep destructive and rarely used actions out of the thumb path and behind a menu or confirmation.

- Test at the user's real viewport before delivery. For a typical test phone that is 720 by 1612 physical pixels at roughly 320 dpi, so check layouts near 360 CSS pixels wide as well as at 720, and confirm nothing overflows, clips, or shrinks below the touch target floor.

## Avoid the dated Android anti-patterns

- Reject flat grey full-width lists with hairline dividers, tiny grey text, and no grouping. Replace them with section titles, grouped rounded cards, tinted icon tiles, and whitespace.

- Reject small square buttons, cramped rows under 48 tall, and tappable text with no padding. Enlarge the target even when the visible glyph stays small.

- Reject screens with no hierarchy, where the title, body, and metadata share one size and weight. Add a clear title step, a secondary text role, and section spacing.

- Reject hardcoded light-only colors, white loading pages, and unthemed inner pages behind a themed shell. Every panel, sheet, dialog, and web page follows the system theme and the site theme.

- Reject emoji icons, clip-art, mismatched icon sets, and stretched images. Draw vector icons, keep one style, and give artwork a fixed aspect ratio with a themed placeholder.

- Reject content sliding under fixed bars, composers covering the last message, and panels whose final rows cannot be reached. Add the reserved padding and prove it with a scrolled-to-bottom screenshot.

- Reject duplicate controls, dead entries that do nothing when tapped, and placeholder rows shipped as features. Every visible entry opens a finished surface or is removed.

- Reject dense walls of text where a card, chip, or short summary belongs. Lead with the answer or status, then offer detail on tap.

- Reject copy that blames the user or uses banned project wording. Write the agreed non-free-network wording (非自由网络) instead of naming a circumvention tool, and cover every shipped language for new copy.

## Review screenshots before delivery

- Screenshot every new or changed screen before delivery, in light and dark theme, at a 720 pixel wide capture and at a narrow phone width near 360 CSS pixels. Read the screenshots yourself instead of trusting the code.

- Check the capture against this list in order. The theme matches the system with no white or black flash. The title hierarchy is obvious at a glance. Cards are rounded and grouped with whitespace. Icons are vector, consistent, and not emoji. Every target looks at least 48 tall with clear gaps. Nothing is clipped, overlapped, or hidden under a bar. There is exactly one search box and one navigation pattern. The primary action is obvious.

- Capture the scrolled-to-bottom state, the keyboard-open state, the loading state, the empty state, and the error state for each changed flow. Most dated and broken impressions come from these states, not from the resting screen.

- Compare the capture side by side with the named benchmark and with the product's own best existing screen. If the new screen looks older than either, revise tokens and components before delivery rather than explaining the difference away.

- Walk the basic flows on the built app or closest runnable equivalent, tapping every new entry and confirming each opens a finished, themed surface. Pair this with the live verification skill for cache versions, restarts, and device confirmation.

- Take a before screenshot when replacing an existing screen, keep it beside the after screenshot, and report what visibly changed. Claim improvement from the pair, not from the diff alone.

- State plainly what was not device-tested. A headless screenshot proves layout and theme, not touch feel, keyboard behaviour on the user's phone, or performance on their network.

## Apply the standard per product

- For the web app and its mobile shell, keep one visual system across chat, drawer, composer, bottom bar, and every inner panel such as projects, Telegram groups and channels, team, devices, artifacts, activity, approvals, memory, and quota. New panels reuse the main tokens and grouped cards, and new copy ships in all existing languages with the language switcher intact.

- For a browser app, benchmark chrome against Chrome and Safari, keep the start page free of duplicate search boxes, dye chrome from the site theme color per tab, and keep the webpage dark-mode setting and engine switch visible in settings in both editions.

- For a sandboxed-space app, make first-run, safe mode, import, and storage surfaces as finished as the main screen, with stage labels, progress, and a share-log action that is reachable without scrolling under a bar.

- For a game, benchmark the launcher against current game libraries and the fighting games against current touch fighters, with large cards, clear category chips, big touch controls clear of the safe area, and heads-up displays that never cover the fighters or the last row of a menu.

- For every app, keep links opening in the built-in browser first with an external option, keep auto-update plus a settings check-for-update entry, and keep the update and error surfaces themed like the rest of the app.

## Available connectors

- Use `muse.connector_search` to find other connectors and `muse.skill_search` to find related skills.

- If nothing here fits, look on the web for a maintained API or MCP server and set it up with a custom-connector setup guide, or build a custom connector.

## Websites

- [Material Design 3](https://m3.material.io/) for Android color roles, type scale, shape, and component guidance. Carry the token values into the project theme and verify contrast and touch targets against them.

- [Apple Human Interface Guidelines](https://developer.apple.com/design/human-interface-guidelines) for safe areas, hierarchy, semantic color, and touch target guidance. Carry the safe-area and target rules into layout code and verify with scrolled-to-bottom screenshots.

## Alternatives for better results

- Screenshot a competitor or benchmark screen at the same width and diff the two captures for spacing, radius, and hierarchy before writing more code, since one comparison usually finds the dated element faster than rereading guidelines.

- Extract tokens from the product's best existing screen and apply them to the new surface, so the new page matches the shell the user already praised instead of inventing a second style.

## Mandatory design process

A list of principles is not a design process. Every interface job runs these steps in order and records the artefacts; skipping a step is how generic, dated output ships.

### 1. Teardown the reference before drawing

- Open the actual reference screenshots (user-supplied first, e.g. Muse three-segment top, Claude sidebar icon and model sheet) and measure them: element heights, gaps, corner radii, type sizes, where the eye lands first, what is *absent*. Write the measurements down; "looks modern" is not a measurement.
- Name what to borrow (structure, proportion, restraint) and what not to copy (assets, logos, exact screens, brand colour).
- Note the reference's restraint budget: Muse/Claude screens carry 3-5 visual elements above the fold. If your draft has more competing elements than the reference, remove before adding.

### 2. Inventory the existing UI; incremental beats rebuild

- Screenshot or list the current screen's real elements, copy, colours, and features before designing. Extract tokens from the product's own best screen (for example: near-black background, neutral surfaces, one restrained accent, pill composer) instead of inventing a palette.
- Default to incremental optimisation of the current UI. A redesign that discards working layout, muscle memory, or any feature needs explicit user approval. Every existing feature gets a named new home in a feature map; "功能不能少" is a gate, not a preference.
- Use realistic content: real names, real counts, real message lengths, the longest shipped language. Lorem-style filler and invented stats hide overflow and hierarchy problems.

### 3. Viewport truth

- Design at CSS pixels, render at device pixels. a typical test phone is 720x1612 physical at ~320dpi = ~360x806 CSS. A mockup laid out at 720 CSS wide is a tablet layout shrunk into a phone frame: type reads half-size and everything looks cramped and generic. Set the window to 360 CSS and capture at scale factor 2 for a 720px image.
- Check thumb zones: primary actions in the bottom third, destructive/rare actions out of the thumb path, top corners for navigation only. Floating elements must not sit where the thumb scrolls.

### 4. Material and blur specifics

- Frosted floating chrome: translucent surface (dark: rgba(28,28,30,.72); light: rgba(255,255,255,.75)), backdrop blur 20-28px with saturate(1.4), 1px hairline border at 8-12% white/black, soft shadow only downward. Content must visibly soften under it, not be hard-cut or fully hidden; add a gradient fade at the chrome edge.
- One accent colour, used for at most: primary action, active state, and one highlight. Gradient hero cards, rainbow icon tiles, and coloured chat bubbles are anti-generic failures unless the existing product already uses them.
- Assistant messages are plain text on background (Claude/Muse pattern); user messages are a neutral surface bubble. Coloured full-width bubbles read as a template.

### 5. Critique rubric — score, iterate, then deliver

Score every screenshot 0-100 before delivery. Pass is >=85 total with no category below 60% of its points. Below pass: revise and re-render; do not explain away.

| Category | Points | What earns them |
|---|---|---|
| Hierarchy | 20 | One obvious focal point; title/body/meta clearly stepped |
| Spacing rhythm | 20 | Consistent 4/8 grid, margins equal, no cramped or drifting gaps |
| Type | 15 | Short scale, weights carry hierarchy, nothing essential under 12 CSS px |
| Colour/material | 15 | Tokens from existing UI, one accent, blur/borders/shadows restrained |
| Components | 15 | 48dp targets, consistent radius/icon stroke, states designed |
| Realism | 15 | Real content, feature map complete, scrolled/keyboard states shown |

- Compare side by side with the reference screenshot at the same width. If yours looks busier, smaller-typed, or more colourful than the reference, it fails regardless of score.
- Anti-generic checklist: no gradient hero, no chip wall as a feature dump, no invented palette, no emoji, no equal-weight card grid where a list belongs, no decorative stats. Each present item is -5.
- Record the score and the top three defects fixed between iterations in the delivery report. First drafts are expected to fail; delivering one unscored is the defect.

## 轮回排查 loop (build-check-fix-recheck)

Done is not done. Every job runs build -> check -> fix -> recheck, repeating until the check passes with evidence: screenshot or render for UI, live probe for services, install/cold-start logic for APKs, log plus user-visible result for bots. Record each round's defect and fix. Delivering a first pass unchecked, or reporting a check that was skipped as if it passed, is a defect. "一看起来就是 AI 写的" generic output fails the check: real copy, real data, restrained colour, precise alignment, no gradient blobs, no emoji icons, no template cards.

## Floating top geometry + colour budget

A horizontal centre pill (avatar left, name/status right) joined to side
buttons reads as a bar, not as floating segments. The geometry to match:

- Three separated floating elements, never a joined bar: left round
  button (48px circle, frosted), centre vertical stack, right round
  button or a small separated round-button cluster. Visible gaps of
  background between segments; content scrolls under all three.
- Centre is a VERTICAL stack, centred: round avatar on top (40-44px),
  bot name directly below the avatar (15-16px, semibold, one line),
  small status pill below the name (11-12px, e.g. online dot + model).
  No horizontal avatar-name pill. The stack is the tap target that
  expands (bot/model/quota); keep its total height compact so it does
  not eat the conversation, and give it a subtle frosted backdrop only
  when content scrolls under it.
- Left button carries a sidebar/panel icon in a plain circle. Right side: files/search/settings as round buttons, same
  diameter and frosted material as the left, separated from the centre
  stack by clear space.

### Colour budget (hard rule)

- Neutral monochrome palette: black/white/greys carry the whole UI.
  Surfaces, icon tiles, cards, chips, bubbles and buttons are neutral.
- At most ONE restrained accent, used sparingly (primary send action
  may simply invert black/white; a tiny online-status dot is allowed).
- No colourful purple/blue (or rainbow) icons, icon tiles, or buttons.
  Coloured icon tiles per row/card are an anti-pattern: every icon is
  a monochrome line icon on a neutral tile. Gradient/colourful hero
  cards, coloured chat bubbles and multicolour chip walls fail review.
- Before delivery, count non-neutral colours in the screenshot: more
  than the single accent (plus status dot and user content such as
  avatars/photos) means revise, not explain.

## Unified design system tokens

One system for every page/panel/component; the token layer lives in the shared stylesheet (body-prefixed selectors so injected layer styles cannot drift). New surfaces use these tokens, never one-off values:

- Spacing 4/8/12/16/20/24/32 (`--app-sp-*`); page pad 16, card pad 16, card gap 12, section gap 28.
- Radius: small 12, medium 16, card 20, sheet/dialog 28, pill 999 (`--app-r-*`).
- Heights: row 56 / row-sm 48, button 48 / button-sm 40, input 52, chip 36, tab 40, icon button 44 (top cluster 40 at phone width, left sidebar button 48).
- Type: title 24/700, section label 13/700 uppercase, card title 16/650, body 15, sub 13, caption 12 (`--app-t-*`).
- Floating top reserve `--app-top-reserve:118px`: content (incl. empty states, which must not flex-centre taller than the viewport) starts below the three segments; bottom reserve `40px + safe-area`.
- Three-segment geometry at 360 CSS px: left 48 circle; centre vertical stack capped 118px, name truncates at 104px, status pill at 96px; right cluster reserved width (3x40 + 5px gaps). No segment may reach another; measure with getBoundingClientRect, not by eye.
- Components, one geometry each: switch 51x31 (knob 25, on = ink fill), checkbox/radio 20 neutral accent, segmented control = chip track + ink selected pill (never white-on-white in dark), custom picker sheet (no native select), confirm/prompt = the shared confirm/prompt card component (no window.confirm/prompt), toast pill, progress 6px ink bar, dialog/sheet radius 28 with safe-area bottom pad.
- States everywhere: pressed scale .98 (icon .96), focus 2px ink outline or 3px accent-soft ring, disabled opacity .45, reduced-motion removes transforms.
- Sidebar/panel icon is one consistent panel glyph on every page, sidebar rows always show monochrome icon tiles (36px, chip bg, radius 11).
- Drawers width `min(480px,100%)` (not 100vw, so a classic scrollbar cannot push them off-edge), title 24, tabs 40 pill, cards radius 20 pad 16, buttons 40 pill, inputs 52 radius 16.

## Copy-density budget

AI-feel is usually copy volume, not colour: a game launcher hero +
stats + slogan once pushed the first game card to y692 at 360px; a
browser start page stacked greeting + engine line + two search boxes;
settings copy claimed an 8s fallback the code did at 3.5s. Audit
copy like geometry:

- First viewport budget at 360x740: the primary content (first card,
  composer, game stage) must start in the top half. Measure its y;
  hero/slogan/stats above it are cut candidates, in that order.
- One line, one job: every visible string either names, states, or
  acts. A string that only decorates (slogan, greeting, feature
  recap) is deleted, not shrunk. Hint text must match the input
  modality in hand (touch hint on touch, keyboard hint with keys).
- Numbers in copy are claims: timeouts, counts, versions and limits
  in UI text must be read from the same constant the code uses, or
  verified against it in the sweep. Stale-number copy is a bug.
- Empty/error/loading copy: one line saying what happened in the
  user's words + one action. No apology paragraphs, no feature tour.
- Count before/after: visible strings and first-content y at 360.
  Fewer strings at the same function is the win condition.
