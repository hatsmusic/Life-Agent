# Release QA with screenshots

## Walk what the user touches first

- Open the release and walk launch, home, main action, back, settings, and every new entry in order.
- Tap every new button and confirm a visible result, since a dead entry reads as broken.
- Run one real end to end action instead of checking only that a page renders.

## Screenshot review

- Screenshot new and changed screens in light and dark at 720px and narrow phone width.
- Include scrolled to bottom, keyboard open, loading, empty, error, and success states.
- Compare against the named benchmark and the best existing page and fix dated panels before delivery.
- Read the modern_ui_design skill and apply its anti pattern list to every screenshot.

## Mandatory logged-in preflight (web frontend)

- Before every frontend deploy, run a logged-in headless render gate: the real app on a temporary database with stubbed backends and a test session, at 360 CSS px wide, dark and light. Production data is never touched; "screenshot QA blocked" is not an acceptable skip — this gate is the workaround that exists because of that.
- Gate assertions, all required: renderer not frozen (geometry script returns, not timed out), composer bottom equals viewport height, main shell full height with --app-h set, model selector populated, every panel scrolled to bottom shows its last rows fully visible with floating buttons not covering them, no resident bottom bar, no new console errors. Read both screenshots yourself.
- If any assertion fails, do not deploy; if already deployed, roll back from backup first, then debug. After deploy, re-pull the shipped files and re-run the gate on exactly what is live.
- Why: a bottom-bar removal once shipped a subtree MutationObserver that self-triggered on its own class toggle and froze the chat renderer (black page). Code reading and external curl both passed; only a logged-in render catches a frozen page.

## Simulation gate (frontend)

- The render preflight loads fresh code, so it cannot catch old-shell, dvh-drop, theme-asset, or entry-discoverability failures. Every frontend batch also fills a batch checklist (state matrix 首态/滚到底/重开/键盘/失败态/320/de长词/ar RTL/双主题， 入口第一反应路径， 资产对账， 版本行， old-shell, score, device-test status) and runs the project's gate-check script against the scratch tree with the score and checklist. A failing exit code or score <85 = do not deploy.
- Device verification counts only with original screenshot attachments; text transcription does not close it.

## Gate the release

- Check gated routes logged in and anonymous and confirm update entries show the delivered version.
- Confirm fixed bars never cover content and safe area padding holds at the bottom.
- Deliver with version, hash where relevant, what was verified, and what still needs device confirmation.

## Visual quality gate

- Screenshots are scored with the modern-ui-design rubric (pass >=85, no category under 60%). Unscored screenshots do not ship; a failing score means revise and re-render, not deliver with caveats.
- Render mockups and QA captures at true CSS width (360 for a typical test phone) with device scale factor 2. A 720-CSS-wide capture is invalid evidence for a phone layout.
- Always include the reference screenshot beside the candidate at equal width in the review, plus dark and light, scrolled-under-chrome, and bottom-sheet/drawer open states.

## 轮回排查 loop (build-check-fix-recheck)

Done is not done. Every job runs build -> check -> fix -> recheck, repeating until the check passes with evidence: screenshot or render for UI, live probe for services, install/cold-start logic for APKs, log plus user-visible result for bots. Record each round's defect and fix. Delivering a first pass unchecked, or reporting a check that was skipped as if it passed, is a defect. "一看起来就是 AI 写的" generic output fails the check: real copy, real data, restrained colour, precise alignment, no gradient blobs, no emoji icons, no template cards.

## Game matrix

- Add pause, game-over, boss intro, low HP, combo, upgrade choice,
  landscape, touch-overlay, favourites-empty, search-no-result, offline
  and keyboard-focus states; assert numbers, not vibes: first card above
  fold, grid column count at 360 with AND without classic scrollbar
  (overlay-scrollbar phones differ — a game grid can be 2-col at 360 on phone,
  1-col under a 15px classic scrollbar), control-row width <= stage
  width, every pad button fully inside the stage, stage width % in
  landscape, focus outline != none, HUD effective CSS px after canvas
  scaling.
- Canvas frames are nondeterministic (Math.random spawns/particles/shake):
  seed or freeze before baselining, or label the frame illustrative.
