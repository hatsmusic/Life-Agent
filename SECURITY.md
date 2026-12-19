# Security Policy

## Reporting a vulnerability

Please report security issues privately through GitHub's private
vulnerability reporting for this repository (Security tab), rather
than opening a public issue. Include what you found, how to reproduce
it, and what you think the impact is. Do not include real user data
or anyone's API keys in a report; use your own test key and redact it.

We will acknowledge reports, investigate, and credit reporters who
want credit once a fix is out.

## Scope

In scope: code and documentation in this repository, and design flaws
in the BYOK handling described here (for example, a flow that could
leak a user's provider key to the wrong endpoint).

Out of scope for this repo: the hosted production service's
infrastructure. Reports about it are still welcome through the same
private channel and will be routed internally.

## Rules that protect users

- A user's provider API key is sent only to the endpoint the user
  configured. It is never logged, never exported by default, and
  never used as a fallback for other accounts.
- Secrets never belong in this repository. CI and reviewers treat a
  committed secret as compromised: it must be rotated, not just deleted.
