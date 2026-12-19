# Contributing to Life-Agent

Thanks for helping. This project is opened in audited batches, so the
rules below are strict about secrets and scope.

## Ground rules

1. **No secrets, ever.** No API keys, tokens, passwords, private keys,
   keystores, production addresses, or user data — in code, commits,
   issues, pull requests, or screenshots. If you think you committed
   one, say so immediately in the PR so it can be rotated; do not just
   force-push over it.
2. **Scope.** This repository holds self-developed open-source code and
   documentation. Production server code, store/payment integrations,
   and bot operations are closed and will not be accepted here.
3. **Third-party code.** Do not vendor third-party source. Reference it
   as a dependency with its upstream URL, license, and pinned version.
   GPL/AGPL code must not be mixed into this MIT tree.
4. **Honesty.** Do not document unimplemented features as shipped.
   Mark planned work as planned.

## Making a change

- Open an issue first for anything larger than a typo or a small fix.
- Keep diffs minimal and reviewable; one concern per pull request.
- New user-facing copy must cover all supported languages in the same
  change (see [docs/i18n.md](docs/i18n.md)).
- UI changes: attach before/after screenshots in light and dark themes
  at a narrow phone width, including scrolled-to-bottom, keyboard,
  loading, empty, and error states where relevant.
- Skills: follow the format in [docs/skills.md](docs/skills.md) and
  keep them generic — no production endpoints, personal paths, or
  internal process details.
- Run the secret scan before pushing:

  ```bash
  sh tools/secret-scan/scan.sh .
  ```

## Commit messages

Short imperative subject, body explaining why. Example:
`skills: add empty-state checklist for filtered lists`.

## Review

Maintainers may ask for a smaller batch, more evidence (screenshots,
test output), or a license check. That is the audit culture of this
project, not a rejection of you.
