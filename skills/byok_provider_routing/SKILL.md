# Route BYOK providers honestly: identity, protocol, billing, failure

Use when adding own-API-key models, provider slots, model pickers, protocol detection, or fixing a BYOK reply, avatar, chip, or billing mix-up. Skip for platform tiers with no user key and for credential storage mechanics, which belong to the secure connection flow.

## Identity follows the active route

- When the user's own API answers, the assistant presents as that provider and model, never as the platform assistant. Avatar, name, chip, picker, effort, and usage surfaces all follow the active route; a custom upload wins over defaults.
- Avoid bundling third-party brand logos as avatars; use a neutral provider initial or the user's own image.
- Switching route mid-conversation is labelled on the next message, and history keeps which route produced each reply.

## Protocol detection without guessing

- Detect the endpoint dialect (for example chat-completions versus responses-style) by a bounded probe, cache the result per endpoint plus model, and re-probe on failure rather than looping. Streaming, tools, and images are capabilities to verify per dialect, not assume.
- Named slots are independent: endpoint, key reference, model list, and detected dialect per slot, with a clear cap and a way to test one slot without disturbing others.
- Keys stay in secure storage or memory only as the design states, are never exported by default, never logged, and never sent anywhere except the user's chosen endpoint.

## Billing and failure honesty

- A broken BYOK route never falls back silently to platform tiers or credits. It fails on the message with the provider's reason in plain words and one retry or fix action.
- Usage shown for BYOK is labelled as provider-side or estimated; platform credit balance does not move for BYOK turns, and the UI can prove it.
- Rate limits and provider errors keep their identity (which provider, which limit) instead of collapsing into a generic failure that sends users debugging the wrong account.

## Verify

- Test with a responses-only endpoint and a chat-style endpoint: first reply, streaming, tool call, image input, wrong key, rate limit. Record which dialect was detected and cached.
- Check every identity surface in both themes at phone width after switching routes, including reopening the app.
- State plainly when the user's own key has not been tested; a test key proving the path is not the user's account working.
