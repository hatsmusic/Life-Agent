# Verify a live fix, frontend deploy, or app build before reporting it

## 轮回排查 loop (build-check-fix-recheck)

Done is not done. Every job runs build -> check -> fix -> recheck, repeating until the check passes with evidence: screenshot or render for UI, live probe for services, install/cold-start logic for APKs, log plus user-visible result for bots. Record each round's defect and fix, and deduce what the fix could regress before the next round starts. Run the loop yourself with the retained test account and logged-in simulation before delivery, since the user finding basic failures on their phone means the loop was skipped, not that they are the QA pass. Delivering a first pass unchecked, or reporting a check that was skipped as if it passed, is a defect. Generic template output fails the check: real copy and data, restrained colour, precise alignment, no emoji icons.

## Prove the state from positive evidence

- Read the code that writes each log line before you interpret the log.

- Treat a missing success line as no evidence when success writes nothing.

- Look for a positive signal that matches the claim, such as a live reply, a successful request, or a status check that hits the same route the user uses.

- Separate errors by service and by time before you blame one service for another service's errors.

- Treat a quiet period as no evidence of an outage when it can also mean no user activity.

- When your reading and the user's experience disagree, ask for the exact screen, message, or time and correct the earlier claim in plain words.

- Confirm whose app a screenshot shows before you diagnose it. A competitor or peer app screen read as your own app produces a confident fix for a surface you do not own, and the user has to spend a round correcting the attribution.

## Locate the exact code before you change it

- Find the file and line that produce the behaviour before you edit anything.

- Confirm the behaviour on the platform the user actually uses, such as Android or desktop, before you generalise from another platform.

- Back up each file you change and change only the service the fix touches.

## Ship the fix so the device actually receives it

- State the exact production or external-service change and wait for the user's explicit yes before you write it, even when they asked for the outcome and the account is already connected. Read-only checks need no ask.

- Bump the asset version, cache key, or service worker cache together with the code change.

- Record the running process interpreter path and version before any production restart, and abort before stopping anything if the restart command would resolve to a different major version. Restart only the service that serves the changed files, through its own unit or launcher so it gets its pinned runtime and environment, then probe health and the changed route and put the before and after interpreter versions in the report. Checking the version after the restart is too late, and this exact mistake can recur the same day if the check is not a preflight gate.

- Fetch the live file after the restart and confirm it contains the new marker or version.

- Tell the user to fully close and reopen the app or page before they test, and say that a cached copy can still show the old behaviour.

- Treat a fix as unconfirmed on the user's device until the user reports the new behaviour there.

## Walk the basic flows of an app build before you deliver it

- Open the built app or the closest runnable equivalent and walk the flows the user will touch first, such as launch, home or start page, search submit, back and home navigation, and settings.

- Run one real search or primary action end to end and confirm results come back, rather than checking only that the input box renders.

- Check every new or changed page in both light and dark theme and against the reference the user named, such as the existing website interface or a competitor app, and reuse a working existing frontend instead of redrawing a native replica of it unless the user asked for a redraw.

- Follow the icon and copy rules already on record for the project on every new surface, and check the new pages for stray duplicate controls, such as a second search box or a toolbar that belongs only on another page.

- Test gated routes both ways, with a valid session and anonymously, so a logged-in user is not met with a 404 and a hidden route stays hidden.

- Confirm the update path the release promises, including the settings check-for-update entry and that the published version file matches the delivered build number. Read the displayed version from the installed package or the live build, never a hardcoded or server-side value, so a correct install does not look like a failed update.

- Make network and proxy failures land on an error page with a retry and an escape, never an endless loading screen, and fall back to a working route when the preferred route cannot connect.

- Deliver the installable file itself with its version and hash when the user installs from chat, not only a download link.

## Render the logged-in page before a frontend deploy

- Run a logged-in render of the changed page at true phone CSS width in both themes before you deploy, and read the screenshots yourself. Code reading and an anonymous fetch passing do not prove the page renders, and removing one element can freeze the whole renderer through code that still references or observes it.

- Treat a frozen renderer, a blank or half-black page, a new console error, or a primary input or control pushed off the viewport as a failed gate. Do not deploy, or roll back first if it is already live, then debug.

- Render scrolled to the bottom and with each drawer or sheet open. Confirm fixed top and bottom bars never obscure controls or the last row, and that drawers and sheets stay opaque enough to read over the page behind them in both themes.

- Sweep every page that shares the changed component, token, or layout, not only the page you edited. A fix applied to the chat page alone leaves the same dated panel, spacing, and switch geometry on every other page.

- Inventory the existing functions before a visual change and give each one a named place after it, including top-bar and drawer entries. Show sketches first and ship visual changes in small rollbackable batches the user approves, rather than one large rewrite that can break a working surface, unless the user explicitly orders a combined launch, in which case ship the whole named batch and verify it as one.

- Confirm each icon, link, and entry opens in the surface the user expects, such as the built-in browser or the app's own internal space, and never bounces to a system chooser or an outside app by default. Check the icon itself matches the service it opens.

- Default new sharing and visibility to the most private option, such as owner only, and widen it only when the owner explicitly opens it to a team or the public. Never publish a user's small product, page, or tool by default.

## Simulate the device state machine and audit the whole surface

- Treat simulation as the device state machine, not static screenshots. Walk reopen and old-shell behaviour, scroll position after leaving and returning, keyboard open and closed, loading and failure states, and the first reaction of every entry you touched, since a page that renders correctly can still lose scroll, keep a stale shell, or land the first tap in the wrong place. Audit every loading surface in the class, not the one photographed. Surfaces that need remote data are cache-first or weakly preloaded from the start, paint cached rows at once with a stale or refreshing label, refresh each leg independently so one slow request cannot hold the whole panel, and keep the cached data with a retry when refresh fails instead of spinning or clearing to empty.

- Audit the whole class of surface, not only the item in the user's screenshot. Enumerate every entry and destination the change touches, check each lands where its label promises, and merge duplicate entries that reach the same place instead of leaving a second sidebar row for something already inside.

- Leave no dead ends. A not-found state offers search or connect, a not-connected or permission row is tappable to enable or connect, and a status row that only reports a problem with no action reads as broken. A created container such as a project needs a way to assign work to it, or it sits idle after creation.

- Keep states honest. Do not show online, ready, or on for something unverified, and never render a failure as empty, zero, or off. A sketch or entry needs its functional mapping behind it, so an entry without its switch, or a switch that cannot be used, fails the gate.

- When the user names a competitor or peer app as the reference, study more than its surface before you reply with a fix. Cover its information architecture, how it switches models mid-conversation, its interaction and reasoning flow, and how it uses tools, then borrow the pattern in original form rather than copying code or assets. Answering a competitor video with one point patch, such as silence auto-stop for a record-only voice button, leaves the state machine the user actually pointed at unbuilt.

- Test hierarchy and scale, not only the empty first run. A list that must hold hundreds of assistants or conversations shows the current context only, with switching in its own searchable sheet, and account or usage sits in a distinct card rather than a plain row identical to every entry. Remove a useless element such as a blank message avatar instead of restyling it, and give catalogue surfaces real images where the user expects to recognise items.

- Check for an official brand or app icon, including its light and dark variants, before settling for a missing or placeholder icon. Skill and tool rows say plainly what the thing does and how to use it, with no overlapping text and no overlapping or overly professional rows that repeat each other.

- Put high-frequency controls one step from where the work happens, such as thinking depth and a compact usage panel at the composer, with the detail in the full page. Do not pre-expand a configuration panel before the user taps its entry, and never make the user re-enter an endpoint or value the app just fetched. A fetched model is tapped and used directly.

- Keep data colours semantic and consistent. Different measures such as input and output get different colours, and the bar, ring, legend, icon, and numeric label for one measure share its colour in every panel. A ratio bar keeps a minimum visible segment for a small share.

- Score sketches and production separately, and never present a sketch score as a product score. Sweep every page against the agreed skill set, iterate while a cell is fixable at that layer, and name the cells capped by a real device, a missing backend, native-language review, or a user decision instead of inflating them to the threshold. Pages competitors lack are reference only and are scored on first principles. Adopt outside suggestions selectively, and never invent ratings, call counts, or other evidence to fill a layout. Sweep the deployed build again after launch, since production can overturn most of a sketch projection.

- Deliver a sketch in exactly the format asked for, complete across all pages, and verify it at phone size before you send it. Sketch images and a presentation deck are separate deliverables when the user separates them, one deck means one deck, and an unverified HTML file can arrive as a black screen. Static images cannot show motion, so name the motion the launch must implement, such as a thinking-depth slider and grouped thinking-process animation with instant stop.

## Map the geometry before you touch a fixed bar

- Map which layer owns each fixed element before you change it, including injected layers, app CSS, native padding, and safe-area values that differ in-app and in a browser. Changing one layer while another still positions the same element drifts or crops it.

- Leave an area the user already approved as it is. Shrink or unframe only the controls the user named, and restore the approved geometry instead of redesigning around it.

- Keep asset, CSS, and service worker versions unified across parallel batches, not only bumped with each change. Mismatched versions mix old and new geometry in the WebView cache and look intermittent on the device.

- Inventory every fixed and floating element on the surface, such as top bars, toasts, purchase bars, docks, and jump-to-latest controls. Delete useless occluders, shrink useful ones that must stay, and recheck the whole inventory after the fix instead of only the element the user photographed. A transient notice, other than an update popup the user cancelled, auto-dismisses and closes on tap, tap outside, or swipe, pauses while hovered or focused, and does not reappear for the same version. A strip that only closes through its small close button and sticks over messages fails the gate.

- Prove only the message area scrolls while the top bar and composer stay fixed, across keyboard open and closed, scrolled to the bottom, and the idle and in-use composer sizes. A composer that moves or is covered in one state fails the gate even when a static screenshot looks right.

## Walk the chat run controls, not only the layout

- Walk the send lifecycle as its own state machine. Sending shows a spinner only, with no status text, and the spinner stops when the server or provider accepts the message, so a reply already thinking while the spinner still turns is a failed gate. A retry of the same message is idempotent and follows the run already accepted instead of colliding with its own slot and reporting busy on every message. Busy or offline handling never leaves a fake assistant reply in the transcript before the real one. Acceptance, a real reply, a recovered reply, and reopening all clear any failure label from the user bubble, and a persisted pending state reconciles or expires instead of sitting undetermined for days or warning of failure after the message plainly sent.

- Test stop and cancellation end to end. A stop or "no longer needed" message must cancel the run and its browser or tool work, so nothing the user cancelled appears afterwards.

- Test sending a follow-up while a reply is still generating, including a thought split across several short messages. Queue or merge them visibly instead of blocking the second message.

- Confirm one reply per turn with no duplicate final message, and that an incomplete or failed reply is shown honestly with a retry instead of a second partial reply.

- Treat a provider route as a bundle that moves together, not one label. A reply served by the user's own API key must not present itself as the platform assistant, and when the route changes, sweep the visible chip, model selector, avatar, name, usage or billing panel, tool and connector enablement, and fallback behaviour in the same pass, since fixing the reply identity while the selector still lists platform model codes, the usage panel loses its colour or state, or connected tools stay unusable on the user's own key leaves the route half switched. Connected tools must never silently drop to zero on the user key, since a tool-less agent is not the product. Give a capability probe enough token budget for reasoning endpoints and re-probe before grading an endpoint chat-only, keep unrelated benchmark or edit-format results from poisoning the capability cache, and check budget arithmetic so core and catalogue reservations cannot squeeze a configured tool quota to zero. Answer about the exact element in the user's screenshot before the neighbouring one.

- Test two assistants on different routes at the same time. Each keeps its own route, queue, send lock, and running state, so one assistant on a platform route and one on the user's own key can run simultaneously without blocking or relabelling each other. One assistant stuck, busy, or unable to send must never block sending on the rest, and stopping one must not stop another.

- Treat voice input as a state machine, not a record button. Dictation shows waveform and timer with pause, cancel, hold and slide to cancel, slide up to lock, visible silence auto-stop, and a transcript that lands as a draft unless the user explicitly sends it. Voice chat is a separate mode, and an unconnected voice backend is shown honestly rather than faked with camera or share controls.

## Make a deployed change findable on the device

- Name where the change first becomes visible before you deploy, at zero taps, one tap, or two taps from the first screen. A batch that only touches secondary entries leaves the first screen unchanged by design, and the user opening the app to an identical screen reads that as nothing deployed.

- Put the exact entry path in the delivery report, such as which drawer, panel, or settings group holds the new surface, and say up front when the first screen is intentionally untouched. Give the user a visible version cue they can check, such as a version row, instead of asking them to trust that a stale cached shell is the only difference. If the user cancelled an update popup, do not reintroduce it as the cue, and never show internal changelog wording about what was fixed to end users.

- Cold-open the app as a returning user after deployment and confirm the change or its version cue is visible within seconds without exploring. If it is not, treat cache, entry depth, and a deploy that never landed as separate hypotheses and say which one the evidence supports.

- Respect the user's sequencing between batches. When they say verify this batch before the next, or sketch before deciding, hold the next deploy until that check or sketch is done instead of stacking another unverified batch on top.

## Say what is still untested

- Name static checks for what they are and do not present them as a device test.

- List each check that still needs a real device, a real payment, or a real user action, and keep it open until that check happens.

## Available connectors

- Use `muse.connector_search` to find other connectors and `muse.skill_search` to find related skills.

- If nothing here fits, look on the web for a maintained API or MCP server and set it up with a custom-connector setup guide, or build a custom connector.

## Alternatives for better results

- Add a success counter or a periodic health check when a service only logs failures, so later diagnosis has positive evidence to read.

- Keep the before and after screenshots from the render gate with the delivery report, so the user can see what was actually checked rather than take the claim on trust.
