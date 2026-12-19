# Map app and web information architecture without losing features

Use when upgrading all pages, splitting Life app from Life-Agent web, moving or hiding entries, adding navigation, drawers, tabs, deep links, or auditing orphan and dead pages. Skip for styling one known screen (use `modern_ui_design`) and for assistant task routing (use `assistant_org_routing`).

## Inventory before moving anything

- List every route, panel, sheet, drawer tab, and entry point with: who reaches it, from where, login state, app or web, primary job, and exit. Screenshot or render each at phone width; a route list from code misses injected layers and conditional entries.
- Build a feature map: every existing feature gets a named new home, an explicit merge, or an explicit removal the user approved. "功能不能少" is checked row by row, not asserted.
- Mark duplicates (two entries, same job), orphans (page with no entry), dead ends (no back or escape), and placeholder rows that open nothing. Each is a defect with an owner, not decoration.

## Decide app versus web by job, not by availability

- App keeps dialogue, tools, account, and daily actions. Marketing, docs, pricing, and long-form reading belong to web unless the user needs them mid-task; hiding a web-only entry in-app must leave a route-level exit to the browser, not a dead tap.
- Never fork behaviour silently: the same feature in app and web shares data, names, and state, or the difference is labelled where the user chooses.
- Deep links and shared links land on the exact object after login, preserve the destination through auth, and fail to a recoverable page, never a blank shell.

## Navigation rules

- One primary navigation pattern per surface; secondary patterns (tabs inside a drawer) must not compete with it. Back always returns to the place the user came from, including after sheets, pickers, and in-app browser visits.
- Entry and inner page are one job: renaming, regrouping, or re-iconing an entry without checking its page, empty state, and scrolled-to-bottom state is unfinished.
- Settings and account entries are grouped by user intent (identity, model, data, devices, about), not by which team built them; search in settings beats a longer list.
- First viewport carries the primary job. Hero, slogan, and stats above the first real content are cut candidates in that order.

## Verify the map

- Walk every entry once in the logged-in render: opens, themed, titled, back works, last row reachable above fixed bars. Record pass, fail, or not-device-tested per row.
- Re-run the inventory after the change and diff it: new orphans, lost features, and renamed entries with stale deep links are regressions.
- Report the map and the diff, not only screenshots of pages that look better.
