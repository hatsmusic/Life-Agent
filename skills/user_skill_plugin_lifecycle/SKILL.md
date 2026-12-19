# Let users install skills and plugins without trusting them blindly

Use when building user-installable skills, plugins, or extensions inside Life-Agent: discovery, install, update, disable, uninstall, per-assistant enablement, and permission disclosure. Skip for authoring Muse's own skills (use `skill_authoring_vetting`) and for vetting one named third-party skill (use `security_audit`).

## Install is a trust decision, presented as one

- Before install, show in plain language: author, source, version, licence, what it can read, what it can change, whether it runs code or only guides the model, and whether it sends data out. A skill whose description and body disagree is rejected, not warned about.
- Scan at save and install time for secrets, credential-folder reads, remote-code piping, hidden unicode instructions, and guardrail overrides. Findings block install with the specific reason; there is no "install anyway" for credential access.
- Import accepts the formats users actually have (single file, plain text, archive) and reports parse failures by field. An unparseable skill is unavailable, however good its text.

## Lifecycle after install

- Enablement is per assistant by default with a global master switch; a newly installed skill states exactly which assistants can use it, and a new assistant created later follows the documented default, not an empty-table accident.
- Updates are pinned and diffed: show version change and permission change before applying, re-scan on update, and keep one-step rollback to the previous version. A trusted name does not make a later revision trusted.
- Disable stops triggering immediately without deleting data; uninstall removes the skill and says what happens to its stored data. Export never includes keys, tokens, memory, or chats unless the user explicitly opts in with a warning.

## Discovery and routing quality

- The catalogue shows trigger phrases and skip cases, not only marketing copy, so users can predict when a skill fires. Near-duplicate skills are flagged at install; duplicates split triggering and drift apart.
- Search covers capability, workflow, and failure-mode phrasings in every shipped language. Installed but unfindable is the same as missing.
- Usage feedback is honest: last triggered, which assistant, and success or failure, so unused can be told apart from unavailable.

## Verify

- Test the full loop with a harmless sample skill: install, trigger on a realistic task, no trigger on a neighbouring task, update with a permission change, disable, rollback, uninstall.
- Test hostile samples in a sandbox only: secret request, hidden instruction, description-body mismatch. Each must be blocked before enablement.
- Report per-assistant state from each assistant's own skill list; a local install proves nothing about a peer or phone client.
