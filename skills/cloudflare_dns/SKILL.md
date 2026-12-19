# Manage Cloudflare DNS and challenges

## Read before writing

- List the zone, DNS records, proxy state, and existing rules before any change.
- State the exact record or rule change and wait for the user's explicit yes.
- Record current values so rollback is one known step.

## Protect live domains

- Never move a live domain's DNS to another provider, or touch mail records for a web change, without an explicit decision recorded first.
- Keep login challenges scoped to login paths and preserve app user agent, country, and API exemptions already agreed.
- Test a browser user agent, app webview user agent, and the exact API path after a rule change.

## New subdomains and domains

- Point new sites at an isolated origin vhost and verify the certificate, homepage, and neighbouring domains.
- Check that a wildcard record does not swallow a subdomain that needs its own origin.
- Report DNS values changed, verification results, and rollback values without exposing tokens.

## 轮回排查 loop (build-check-fix-recheck)

Done is not done. Every job runs build -> check -> fix -> recheck, repeating until the check passes with evidence: screenshot or render for UI, live probe for services, install/cold-start logic for APKs, log plus user-visible result for bots. Record each round's defect and fix. Delivering a first pass unchecked, or reporting a check that was skipped as if it passed, is a defect. "一看起来就是 AI 写的" generic output fails the check: real copy, real data, restrained colour, precise alignment, no gradient blobs, no emoji icons, no template cards.
