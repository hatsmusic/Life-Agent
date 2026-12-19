# Architecture

Life is a BYOK AI assistant with several client surfaces sharing one
assistant service. This document describes the design as built; it is
not a promise that every part is open source (see
[open-source-scope.md](open-source-scope.md)).

## Clients

- **Life (Android)** is the main assistant app. It reuses the web
  frontend inside a WebView; the native layer owns login cookies,
  proxy configuration, link handling, downloads, deep links, and
  auto-update. Rebuilding the whole UI natively was tried and
  rejected: one frontend, many shells, keeps behaviour identical.
- **Life Explore (Android)** is a dual-engine browser companion
  (system WebView plus an embedded Gecko engine as an external
  dependency).
- **Cloud Space (Android)** provides a virtual-space container so
  apps that need a different environment can run isolated.
- **Windows** is an Electron shell around the same frontend.
- **Web and Telegram** reach the same assistant service; Telegram
  also supports unbound use for non-account features such as link
  parsing (binding is only required where account data or the user's
  own API key is truly needed).

## Assistant service

The service owns sessions, tool execution (including MCP tools the
user has connected), memory, skills, and multilingual copy. Key
design rules:

- **Per-assistant isolation with real concurrency.** Each assistant
  runs on its own configured route; one stuck assistant must not
  block the others.
- **Connected tools are usable by default.** If the user connected a
  tool, their assistants can use it unless the user disabled it for
  that assistant. Sensitive operations still stop at approval cards.
- **Honest state.** Loading surfaces are cache-first where possible;
  failures say what failed and offer a recovery action; the UI never
  invents a busy/offline reply while the real one is still coming.
- **Fluid layout.** Layout adapts to available width, not to device
  model tiers; columns collapse by minimum readable width without
  deleting function.

## Provider layer (BYOK)

See [byok.md](byok.md). In short: named provider slots, dialect
probing (chat-completions vs responses-style), identity follows the
active route, no silent fallback, no artificial reply limits.

## What is not here

Production deployment details, store/payment/supply integrations,
bot operations, and collaboration infrastructure are closed and are
not described beyond this paragraph.
