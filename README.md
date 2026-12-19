<div align="center">

<img src="docs/assets/logo.svg" alt="Life logo" width="128" height="128">

# Life-Agent

**Life is a bring-your-own-key (BYOK) AI assistant — your key, your model,
with tools, memory, and skills, on Android, Windows, Web, and Telegram.**

[![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)
[![Platform](https://img.shields.io/badge/platform-Android%20%7C%20Web%20%7C%20Windows-informational.svg)](#product-family)
[![i18n](https://img.shields.io/badge/i18n-15%20languages-success.svg)](docs/i18n.md)
[![Status](https://img.shields.io/badge/status-open--core-orange.svg)](NOTICE.md)
[![Releases](https://img.shields.io/badge/releases-GitHub-black.svg)](https://github.com/hatsmusic/Life-Agent/releases)


</div>

> **Status:** Life-Agent is the open-source home of Life. This tree
> contains the client application source (Life, Life Explore, Cloud
> Space shell, Windows), the full skills set, project documentation,
> and small self-developed tools — everything that can be opened,
> after a full secret-and-license audit. Nothing here contains production
> configuration, user data, signing material, or third-party
> closed-source components. The boundary is spelled out in
> [NOTICE.md](NOTICE.md).

## Screenshots

<div align="center">

<img src="docs/assets/screenshots.svg" alt="Life screenshots: dark and light conversation with an interactive preview card, BYOK onboarding, and the model panel" width="100%">

</div>

*Left to right: conversation with a generated interactive preview card
(dark), the same card with preview/code tabs (light), first-run BYOK
onboarding (dark), and the model panel (light). Captured from our
logged-in UI simulation harness with test assistants — no real account,
key, or personal content. On-device rendering may differ slightly.*

## Why BYOK

- **Your key, your model.** Life does not resell hosted model tiers
  (hosted subscriptions were discontinued in December 2026). Replies
  come from the endpoint and model you configured, and the UI shows
  that provider's identity — never a platform persona in disguise.
- **No silent fallback.** If your endpoint fails, Life says so plainly
  with the provider's reason. It never quietly switches to another
  account, tier, or credit balance.
- **Tools must actually work.** A BYOK assistant that silently drops
  to zero tools is just a chat window. Tool capability is probed per
  endpoint and model, and degraded capability is labelled, not hidden.
- **No artificial reply limits.** Output, context, and tool-round
  limits follow your provider and your settings, not a hosted-plan
  quota.

## Core features

| Feature | What it does | Source |
| --- | --- | --- |
| Conversation | Streaming chat, stop/queue follow-ups, suggestion chips, file & image attachments, interactive HTML preview cards in-conversation | Client source open in [`apps/`](apps/); service closed |
| Thinking process | Visible reasoning panel anchored above the composer, per-model thinking-depth control, humanised tool names (no raw markdown/internal names) | Client source open in [`apps/`](apps/); service closed |
| Tools (90+) | Web search/fetch, files, browser, scheduling, media, device and MCP tools; capability probed per endpoint+model, approval cards for sensitive actions | Service closed; tool-design skills open in [`skills/`](skills/README.md) |
| Skills | Reusable Markdown playbooks the assistant (and our own build process) follows | ✅ Open here: [`skills/`](skills/README.md) |
| BYOK multi-slot | Up to 8 named provider slots, chat-completions or responses dialect auto-detected, model list fetched and tapped to use, vendor-logo avatar | Rules open in [docs/byok.md](docs/byok.md); client open in [`apps/life-android/`](apps/life-android/) |
| Memory | Per-assistant memory and context management, honest context-usage display | Service closed |
| Store | Paid digital-goods store (login-visible), guest purchase via Telegram | Closed (hosted service, not open source) |
| Telegram link parsing | Send a platform link, get the image/video back — works without account binding | Bot operations closed |
| 15 languages | Switchable UI, multilingual retrieval, bot replies in the user's language | Rules open in [docs/i18n.md](docs/i18n.md) |

## Product family

| Surface | What it is | Status |
| --- | --- | --- |
| Life (Android) | Main assistant app: conversation, tools, skills, BYOK model slots | In production (2.0.23); source open in [`apps/life-android/`](apps/life-android/) |
| Life Explore (Android) | Dual-engine browser companion | In production; source open in [`apps/life-explore/`](apps/life-explore/) |
| Cloud Space (Android) | Virtual-space app container | In production; shell source open in [`apps/cloud-space/`](apps/cloud-space/), engine external |
| Life for Windows | Desktop companion | In production; source open in [`apps/windows/`](apps/windows/) |
| Web | Browser access to the same assistant | In production; not part of this repo yet |
| Telegram bots | Chat entry points, including unbound link parsing | In production; bot operations stay closed |

## Architecture

```mermaid
flowchart LR
    subgraph Clients
        A[Life Android]
        B[Life Explore / Cloud Space]
        C[Windows / Web]
        D[Telegram bots]
    end
    A --> G
    B --> G
    C --> G
    D -.-> G
    G[Assistant service<br/>sessions · tools/MCP · memory · skills · i18n]
    G --> P[Your provider endpoint<br/>BYOK: chat-completions or responses]
    G --> T[Tools & MCP servers]
    G -.-> S[Store & payments<br/>closed]
    classDef closed stroke-dasharray: 5 5;
    class D,S closed;
```

Dashed nodes are closed parts of the hosted service (see
[NOTICE.md](NOTICE.md)); client source is open under [`apps/`](apps/).
Details: [docs/architecture.md](docs/architecture.md),
[docs/byok.md](docs/byok.md), [docs/i18n.md](docs/i18n.md),
[docs/skills.md](docs/skills.md),
[docs/open-source-scope.md](docs/open-source-scope.md).

## Quick start

**Use Life today** — download the release builds (Android / Windows)
from the download page:

<div align="center">

**[⬇ app.botswork.me](https://app.botswork.me/)**

</div>

Then connect your own provider API key in the app — that is the whole
setup. No hosted plan, no platform credits.

**Build from source** — each app under [`apps/`](apps/) carries its own
README with prerequisites and build commands (bring your own signing
key; third-party engines are fetched from upstream, never vendored).
The skills and tools run as-is:

```bash
git clone https://github.com/hatsmusic/Life-Agent.git
cd Life-Agent

# read the skills index
cat docs/skills.md

# try the tools (Node.js 18+ for the ratchet, POSIX shell for the scan)
node tools/css-token-ratchet/check.mjs path/to/app.css
sh tools/secret-scan/scan.sh .
```

Client source was published after a per-codebase secret-and-license
audit, with signing material and internal endpoint configuration
removed; public product endpoints remain as configurable defaults.

## What is in this repository

```
life-agent/
|-- apps/        Client source: life-android, life-explore, cloud-space, windows
|-- docs/        Architecture, BYOK rules, i18n, skills, scope, releases
|   `-- assets/  Logo and screenshots used by this README
|-- skills/      Generic, reusable agent/UI skills (Markdown playbooks)
|-- tools/       Small self-developed utilities (CSS token ratchet, secret scan)
|-- .github/     Issue and pull-request templates
`-- LICENSE      MIT
```

### Skills

`skills/` contains playbooks we actually use to build and review the
product: accessibility audits, design-token discipline, motion,
empty/error states, BYOK provider routing, multilingual shipping,
debugging by root cause, and more. Each skill is a `SKILL.md` (the
playbook) plus a `skill.yaml` (name and description). They are written
for AI coding agents but read fine as human checklists. See
[docs/skills.md](docs/skills.md) for the index.

### Tools

- `tools/css-token-ratchet/` — counts design-token debt in a stylesheet
  (hard-coded hex colours, tiny font sizes, radius tiers, unguarded
  hover rules) and fails when counts grow past a baseline. Born from a
  real incident where unreviewed CSS shipped a broken chat layout.
- `tools/secret-scan/` — a dependency-free grep-based scan used to
  audit this repository before publishing. Run it on any tree you are
  about to open-source.

## Roadmap

1. **Done:** documentation, the full skills set, small tools, and all
   client source that can be opened — Life, Life Explore, the Cloud
   Space shell, and the Windows shell — after secret/license audits.
   Third-party engines (Gecko, Xray, virtual-space engine) are
   referenced as external dependencies, never vendored.
2. **Ongoing:** keep client source in sync with releases; more skills
   and self-developed tools as they pass audit.

Explicitly **not** planned for open source: production server code and
configuration, the store and payment/supply integrations, Telegram bot
operations, collaboration-bridge tokens and infrastructure, user data,
and any signing keys.

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md). In short: small, auditable
changes; no secrets ever; new user-facing copy must cover all supported
languages; UI changes need before/after screenshots in light and dark
themes.

## Security

See [SECURITY.md](SECURITY.md). Never paste an API key into an issue,
a pull request, or a commit — including in screenshots.

## Open-core and releases

This repository is the open-source part of an open-core product.
Source here is MIT-licensed; production services, the store/payment
integrations, and bot operations stay closed and are provided as a
service or as binary release artifacts. The boundary, third-party
licenses, and the release checklist (secret scan, SHA-256, signing
identity) are written down in [NOTICE.md](NOTICE.md) and
[docs/releases.md](docs/releases.md). Closed parts are never presented
as open source.

## License

MIT © hatsmusic. See [LICENSE](LICENSE) and [NOTICE.md](NOTICE.md).
