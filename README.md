# Life-Agent

**Life-Agent** is the open-source home of Life, a bring-your-own-key (BYOK)
AI assistant. You connect your own model provider API key, and the assistant
answers as that provider and model — with tools, memory, skills, and a
multilingual interface — instead of locking you into a hosted plan.

> Status: this repository is being opened in batches. The first batch
> (this tree) contains the project documentation, a curated set of generic
> agent/UI skills, and small self-developed tools. Client application
> source code will be added in later batches after a full
> secret-and-license audit of each codebase. See the roadmap below.
> Nothing in this repository contains production configuration, user data,
> signing material, or third-party closed-source components.

## Why BYOK

- **Your key, your model.** Life does not resell hosted model tiers.
  Replies come from the endpoint and model you configured, and the UI
  shows that provider's identity — never a platform persona in disguise.
- **No silent fallback.** If your endpoint fails, Life says so plainly
  with the provider's reason. It never quietly switches to another
  account, tier, or credit balance.
- **Tools must actually work.** A BYOK assistant that silently drops to
  zero tools is just a chat window. Tool capability is probed per
  endpoint and model, and degraded capability is labelled, not hidden.
- **No artificial reply limits.** Output, context, and tool-round limits
  follow your provider and your settings, not a hosted-plan quota.

## Product family

| Surface | What it is | Status |
| --- | --- | --- |
| Life (Android) | Main assistant app: conversation, tools, skills, BYOK model slots | In production; source in a later batch |
| Life Explore (Android) | Dual-engine browser companion | In production; source in a later batch |
| Cloud Space (Android) | Virtual-space app container | In production; source in a later batch |
| Life for Windows | Desktop companion | In production; source in a later batch |
| Web | Browser access to the same assistant | In production; not part of this repo yet |
| Telegram bots | Chat entry points, including unbound link parsing | In production; bot operations stay closed |

Hosted model subscriptions were discontinued in December 2026; the
product is BYOK-only. A paid store for digital goods remains part of the
hosted service and is **not** open source.

## Architecture at a glance

```
+-------------------+      +--------------------+
|  Life Android     |      |  Life Explore /    |
|  (WebView shell + |      |  Cloud Space /     |
|   native bridges) |      |  Windows / Web /   |
+---------+---------+      |  Telegram          |
          |                +---------+----------+
          v                          v
+------------------------------------------------+
|              Assistant service                  |
|  sessions - tools/MCP - memory - skills - i18n  |
+-----------------------+------------------------+
                        |
                        v
+------------------------------------------------+
|  Your provider endpoint (BYOK)                  |
|  chat-completions or responses-style dialect,   |
|  probed per endpoint + model                    |
+------------------------------------------------+
```

Details: [docs/architecture.md](docs/architecture.md),
[docs/byok.md](docs/byok.md), [docs/i18n.md](docs/i18n.md),
[docs/skills.md](docs/skills.md), [docs/open-source-scope.md](docs/open-source-scope.md).

## What is in this repository

```
life-agent/
|-- docs/        Architecture, BYOK rules, i18n, skills, open-source scope
|-- skills/      Generic, reusable agent/UI skills (Markdown playbooks)
|-- tools/       Small self-developed utilities (CSS token ratchet, secret scan)
|-- .github/     Issue and pull-request templates
|-- README.md / CONTRIBUTING.md / SECURITY.md / CHANGELOG.md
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

## Quick start

There is no application to build in this batch yet. To explore:

```bash
git clone https://github.com/hatsmusic/Life-Agent.git
cd Life-Agent
# read the skills index
cat docs/skills.md
# try the tools (Node.js 18+ for the ratchet, POSIX shell for the scan)
node tools/css-token-ratchet/check.mjs path/to/app.css
sh tools/secret-scan/scan.sh .
```

## Roadmap

1. **Batch 1 (this tree):** documentation, generic skills, small tools.
2. **Batch 2:** Android client source (Life) after secret/license audit
   and removal of signing and endpoint configuration.
3. **Batch 3:** Life Explore and Cloud Space shells, with third-party
   engines (for example Gecko and virtual-space engines) referenced as
   external dependencies, never vendored.
4. **Batch 4:** Windows desktop shell.
5. **Ongoing:** more skills and self-developed tools as they pass audit.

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
[docs/releases.md](docs/releases.md). Closed parts are never
presented as open source.

## License

MIT © hatsmusic. See [LICENSE](LICENSE) and [NOTICE.md](NOTICE.md).

---

## 中文简介

Life-Agent 是 Life 的开源仓库。Life 是一个「自带 API 密钥」(BYOK) 的
AI 助手：你接入自己的模型服务商密钥，助手就以该服务商和模型的身份
回答，带工具、记忆、技能与多语言界面，不锁定托管套餐。

- 你的密钥、你的模型；界面显示真实服务商身份，不冒充平台助手。
- 失败就明说，不会悄悄切换到别的账号、套餐或余额。
- 工具能力按端点与模型实测，降级会标注，不会静默变成零工具。
- 回复不受托管时代的人为硬限制，遵循你的服务商与设置。

本仓库分批开源：第一批为文档、通用技能与自研小工具；Android 等
客户端源码将在逐个完成密钥与许可审计后陆续加入。生产服务器配置、
商店与支付/供货、机器人运营、用户数据与签名材料永不开源。
