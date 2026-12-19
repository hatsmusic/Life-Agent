# Open-source scope

This repository contains only self-developed open-source code and
documentation, opened in audited batches.

## In scope

- Generic agent/UI skills (Markdown playbooks) after removing
  production endpoints, personal paths, and internal process detail.
- Small self-developed tools after a secret and license audit.
- Client application source, batch by batch, after each codebase
  passes the same audit and its signing/endpoint configuration is
  removed.
- Third-party components are referenced as external dependencies
  with upstream URL, license, and pinned version — never vendored.
  GPL/AGPL code is not mixed into this MIT tree.

## Never in scope

- Production server code or configuration, infrastructure addresses,
  or deployment credentials.
- The store, payment, and supply integrations.
- Telegram bot operations and collaboration-bridge infrastructure
  or tokens.
- User data of any kind.
- Signing keys or keystores. Release signing material is not
  published, and builds from this repo must use your own keys.

## Audit before publishing

Every batch is scanned for secrets and internal identifiers
(`tools/secret-scan/`), reviewed file by file, and only then pushed.
If something was published by mistake, it is treated as compromised
and rotated, not merely deleted.
