# Changelog

All notable changes to this repository are documented here.
Format follows Keep a Changelog; versions are repository batches,
not product releases.

## [Unreleased]

### Added
- Client source for Life, Life Explore, the Cloud Space shell, and
  Windows under `apps/`, plus the remaining skills (46 total), after
  per-codebase secret and license audits. Third-party engines are
  referenced, never vendored; signing material and internal endpoints
  removed.
- Batch 1 open-source tree: project documentation (architecture,
  BYOK rules, i18n, skills index, open-source scope), a curated set
  of generic agent/UI skills, and two self-developed tools
  (CSS token ratchet, secret scan).
- Contributing guide, code of conduct, security policy, and
  GitHub issue/pull-request templates.

### Notes
- Production server, store/payment, Telegram operations, and signing
  material remain closed; see NOTICE.md.
