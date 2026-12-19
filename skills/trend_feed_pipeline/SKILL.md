# Trend feed pipeline (fetch, dedupe, rank by taste, summarize, card)

Build a personal trend feed without platform keys by default. Official
APIs are an optional enhancement only, using the user's own key through
their configured slot; never a platform key, never someone else's
account cookie, never a paywall bypass.

## Pipeline

1. **Fetch** each source on its own tier (table below), with an
   identifying user-agent, a short timeout, and a 15-minute cache.
   Store only title, heat, link back to the source, cover URL when the
   source itself provides one, and the fetch time. Never store article
   bodies from trend lists.
2. **Normalize** to one item shape: `id, kind, topic, title, url,
   heat, cover, source, sourceName, fetchedAt, stale`.
3. **Dedupe** by normalized URL, then normalized title; keep the
   higher-priority source's copy.
4. **Rank** deterministically: source priority (must-have and overseas
   sources first) + log-scaled heat + recency, then the taste profile:
   explicit interest tags (strong boost), learned topic weights from
   open / dwell / useful (small boost), "show less" (penalty), blocked
   topics (filtered out). Own deterministic events (task finished,
   usage, version) mix in with a fixed base score.
5. **Summarize** only with the user's own fast-slot model when one is
   configured. Unconfigured means original titles only; never invent
   a summary, heat number, or fetch time.
6. **Card** per item: source mark + source name, title, cover slot,
   source link preview with heat, one "why am I seeing this" line
   naming the actual ranking reason, discuss / useful actions,
   swipe-left for "show less like this", long-press to block the topic.

## Source tiers (no key unless stated)

| Source | Tier | Key? | Failure shape |
| --- | --- | --- | --- |
| X trends | Public trend mirror page (trend names only, cards link to X search) | No | Source chip shows fetch-failed; stale cache labelled stale |
| Weibo hot search | Public hot-search JSON endpoint (referer header, no cookie) | No | Same honest degrade; login wall is never bypassed |
| Hacker News | Official public Firebase API | No | Chip + stale/empty |
| GitHub trending | Public search API (recent, star-sorted) | No (rate limit applies) | Chip + stale/empty |
| Reddit popular | Public RSS | No (often rate-limited) | Chip + stale/empty |
| DEV Community | Public articles API | No | Chip + stale/empty |
| Bilibili popular | Public popular JSON | No | Chip + stale/empty |
| Zhihu hot list | Public hot-list JSON | No | Chip + stale/empty |
| Any official API (X API etc.) | Optional enhancement | User's own key via their slot | Falls back to the no-key tier |

Rules: respect robots/ToS and rate limits; cache instead of polling;
attribute every card with source and fetch time; a failed source is
shown as failed, never silently replaced with invented items; search
tools already available to the agent may substitute for a blocked
public page, with the same attribution.

## Taste profile ("cookie") discipline

- Explicit interest tags the user can edit; behaviour signals (open,
  dwell, useful, show-less, block) adjust topic weights with caps.
- The profile lives inside the user's account, is viewable, clearable,
  and can be switched off (ranking falls back to source priority +
  heat). It is never sold, never shared across accounts, and cold
  start is explicit tags plus the raw trend lists.
- Every card states why it was shown, in terms of the real signal
  (trending / matches a tag / often opened / own event).

## Verify before shipping

- Each source fetched live once (success path) and once with the
  network path broken (degrade path): chip, stale label, no fake items.
- Swipe-less removes the card and lowers that topic next load; block
  removes the topic entirely; clearing the profile restores cold start.
- No summary text appears when no fast slot is configured.
