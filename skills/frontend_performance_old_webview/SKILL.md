# Keep the frontend fast and unfrozen on old WebViews

Use when a page is slow, freezes, flashes, or breaks on an old Android WebView, when adding heavy lists or panels, or when setting asset, cache, and bundle budgets. Skip for server outages (use `debugging_root_cause`) and for motion values (use `interaction_motion`).

## Know the floor you ship to

- Record the oldest supported WebView engine and test against its feature floor: viewport units, colour functions, container queries, and backdrop filters may be absent. Every modern CSS feature ships with a fallback that was actually rendered, not assumed.
- A fallback that overrides the modern value on new engines, or a modern value that collapses layout on old ones, is the classic fixed-bar drift bug. Order declarations so each engine ends on a value it understands, and measure geometry in the render.
- First paint matches the final theme from the same token; no white flash in dark mode, no black flash in light mode, including splash and loading shells.

## Budgets, measured not vibes

- Set and check budgets per surface: initial JS and CSS size, time to interactive composer, long-list row count before virtualisation, and image weight. A new panel that doubles initial payload needs lazy loading, not hope.
- Long lists (chats, skills, store, memory) paginate or virtualise; rendering thousands of rows to show twenty freezes low-end phones. Search and filter run against the full set server-side or indexed, not only loaded rows.
- Animations transform and opacity only, respect reduced motion, and never animate layout under the finger. Blur is rationed on old GPUs; a frosted bar that drops frames is replaced with a translucent surface.

## Cache and version discipline

- Asset, CSS, and service-worker versions move together in one batch; mixed old and new geometry in WebView cache is a release defect. Cache-busting is verified in the logged-in render, not by reading headers alone.
- Stale-cache symptoms (fixed on server, broken on phone) get a version readout the user can screenshot, so support argues from numbers.
- Restart warm-up and slow first loads show a stage label with progress, never a bare spinner with no timeout.

## Verify

- Render logged-in at phone width in both themes on the oldest available engine or an emulated floor, walk basic flows, and watch for console errors and frozen frames.
- Measure before and after for any performance claim: payload, interactive time, row count. Report numbers or say unmeasured.
- Never call performance device-confirmed from headless evidence; the owner's phone on a real network is the final observation.
