# Keep phone, SSH, terminal, and remote actions safe and revocable

Use when an assistant can act on a phone, computer, SSH host, terminal, browser, or external app, or when designing approval cards, pairing, claim codes, and remote execution. Skip for ordinary in-app features with no device or host reach. For general secret and permission auditing, also read `security_audit`.

## Tier by consequence, approve the exact action

- Separate read, low-risk write, production, and high-sensitivity into distinct tiers with distinct approvals. A yes to the outcome is not a yes to every step, and broad access is not blanket consent.
- An approval card names the exact action, target device or host, data it will touch, and expiry. "Always allow" covers that exact tool and scope only; it never promotes to neighbouring tools, other devices, or higher tiers.
- API keys, provider config, and credentials are never read, moved, rotated, or requested through a remote action. If a task seems to need one, stop and use the approved secure route.

## Pairing and claim without transcription pain

- Pairing binds to one authenticated owner and one device; claim codes are single-use, short-lived, and device-bound. A caller-claimed owner field is never trusted; identity comes from the authenticated ticket.
- Give the user one field or tap at a time with exact format in a copyable block. Never send a phone user hunting through a shell for a token prefix; prefer a one-tap claim or secure entry page.
- Every pairing and grant is listable and revocable by the owner, and revocation takes effect before the next action, not after a cache delay.

## Execution discipline

- Actions expire, are idempotent where repeatable, and report observed state (queued, claimed, running, done, failed) without upgrading a state on hope. A sent action is not an executed action.
- Screenshots and screen reads are the owner's data: show them to the owner, keep them out of shared packs and logs, and warn at once if a screenshot exposes a secret.
- Stop means stop on the device too: cancelling a run cancels its queued device actions, and a visible indicator shows while remote control is active.

## Verify

- Test denial paths first: expired code, wrong device, revoked grant, master switch off, and approval for a neighbouring tool. Each must fail closed with a plain reason.
- Keep an audit trail the owner can read: who requested, who approved, what ran, when, and result. No secrets in the trail.
- Never claim device-confirmed behaviour from server evidence; the owner's phone observation outranks logs.
