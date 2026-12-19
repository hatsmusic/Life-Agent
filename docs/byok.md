# BYOK rules

Life is bring-your-own-key only. Hosted model tiers and subscriptions
were discontinued; there is no platform model to fall back to.

## Identity follows the route

When the user's own API answers, the assistant presents as that
provider and model: avatar, name, model chip, effort control, and
usage surfaces all follow the active route. A custom user avatar wins
over defaults. The assistant never self-identifies as a platform
assistant while running on a user's key.

## Slots and dialects

- Up to 8 named provider slots; each slot has its own endpoint, key
  reference, model list, and detected dialect.
- Dialect (chat-completions vs responses-style) is detected by a
  bounded probe and cached per endpoint + model; a responses-only
  endpoint switches automatically. Re-probe on failure, never loop.
- A fetched model is tapped and used directly; users are not asked to
  re-type configuration the app already knows.
- Tool capability is probed with enough token budget for reasoning
  endpoints, and re-probed before declaring an endpoint chat-only.
  Tools must never silently drop to zero.

## Keys

- Keys are stored encrypted at rest, sent only to the user's chosen
  endpoint, never logged, and excluded from exports by default
  (opt-in export carries a warning).
- Failure states are distinct and honest: no key configured (first
  run), bad key (hard block with the provider's reason), and endpoint
  unreachable on a non-free network. None of them silently falls back
  to another account or credit balance.

## Limits

No platform hard limits on replies: output length, context, tool
rounds, and thinking follow the provider and the user's settings.
Provider limits are stated honestly. The only remaining caps are
genuine safety or server-protection limits, and they are never
disguised as reply limits.
