# Build fighting and action games

## Core loop first

- Make one short run fun before adding modes, with clear win, lose, score, and restart.
- Favour the fighting and action genres the user asked for, such as wave brawlers, one versus one duels, beat em ups, and boss rush.
- Imitate mechanics only and draw original characters, stages, and sounds with no copied assets.

## Hit feel

- Add hit stop, screen shake, knockback, flash, particles, combo counter, and sound on every landed hit.
- Give light, heavy, special, block, dash, and jump distinct timing, range, and recovery.
- Make enemy telegraphs readable and give the player invulnerability frames on dash or recovery.

## Controls and AI

- Support touch joystick plus large attack buttons and keyboard at the same time.
- Keep buttons at least 48dp, clear of safe areas, and usable in landscape and portrait where the mode allows.
- Tune AI by reaction time, aggression, and mistake rate per difficulty instead of raw damage only.

## Ship checks

- Test start, pause, restart, game over, upgrade choice, boss, mute, and high score saving.
- Hold a steady frame rate on a mid phone and cap particles and enemies before adding effects.
- Read the modern_ui_design skill for menus and HUD.

## 轮回排查 loop (build-check-fix-recheck)

Done is not done. Every job runs build -> check -> fix -> recheck, repeating until the check passes with evidence: screenshot or render for UI, live probe for services, install/cold-start logic for APKs, log plus user-visible result for bots. Record each round's defect and fix. Delivering a first pass unchecked, or reporting a check that was skipped as if it passed, is a defect. "一看起来就是 AI 写的" generic output fails the check: real copy, real data, restrained colour, precise alignment, no gradient blobs, no emoji icons, no template cards.

## Game shell geometry (measured example)

- Touch-row arithmetic gate: joystick + buttons + gaps + padding must be
  <= stage width at 360 CSS px, measured in-page, or use a corner cluster
  (A72/B56/C56/DASH>=64x48, gaps >=8). A row wider than the stage clips the
  primary button entirely (measured portrait case: row ~428px in a 342px stage, A
  at x353-425, stage ends x351 — main attack unreachable).
- Portrait: controls in a dedicated thumb zone below the 16:9 stage, never
  overlaying the arena; touch hint text only on touch, keyboard hint only
  with keyboard. Landscape: stage fills height, shell bar overlays or
  collapses, stage >=85% of width (one measured case: 508/740 = 69%).
- Canvas is 960x540 scaled down: at 360 portrait scale is 0.356, so HUD
  text needs >=34 canvas px to reach 12 CSS px; overlay buttons drawn in
  canvas (240x58 = 86x21 CSS px) fail touch floors — pause/game-over/
  upgrade overlays belong in DOM above the touch UI, >=48px buttons.
- Hit-stop 40-70ms on heavy hits (shake alone is not hit feel); cap shake
  amplitude/duration and honour prefers-reduced-motion (no shake/flash,
  keep static cues). Status never colour alone: low HP = bar + number +
  label/pattern, enemy telegraphs = shape/dash + colour.
- Covers are mid-action canvas captures (enemies visible), centre-cropped,
  no HUD text; spawn frames are not covers.
