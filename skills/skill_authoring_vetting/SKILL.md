# Author, vet, and sweep agent skills

Use when creating, importing, sharing, or auditing skills, running a multi-round skill sweep, or filling a peer assistant's skill gaps. Skip for merely following an already-trusted skill. For the security checklist itself, also read `security_audit`; for competitor evidence, also read `web_research_competitor`.

## Sweep in rounds, inventory first

- Round one inventories what exists per assistant, not only per app, and searches the local catalog with several phrasings (capability, workflow, failure mode). Record what each existing skill already covers so new skills fill gaps instead of duplicating.
- Round two searches reputable public sources: official vendor repositories and specifications first, maintained open-source projects second, aggregators and marketplaces only as discovery leads. Note licence per folder or file, not only per repository.
- Round three vets candidates and decides: adapt the method in original wording, reject with a reason, or defer. Unused is not unavailable, and available is not trustworthy; both errors waste a sweep.
- Report every round: candidates seen, rejected and why, adapted, and installed with paths. A sweep that only lists installs hides the judgement the user asked for.

## Vet before anything is installed or shared

- Read the whole skill body and every bundled script or reference. Reject skills that pipe remote code to a shell, read credential folders, send data out, hide instructions in unicode or comments, override guardrails, or whose body does not match the description.
- Check the licence that actually governs the part being used. Example skills under a permissive licence do not license the source-available document skills beside them, and a missing licence means adapt the idea only, copy nothing.
- Pin the inspected revision when referencing upstream work, and re-vet on update; a trusted name does not make a later revision trusted.
- Strip secrets, tokens, personal facts, and production identifiers from every pack before sharing. Send the format the receiving client can import (single file or plain text where archives and GitHub import fail) and verify against its own skill list.

## Write descriptions that trigger, bodies that fit

- The name and description are the discovery surface; the body loads only on a match. Write the description as capability plus concrete triggers plus explicit skip cases, in the words users actually type, a little pushy against under-triggering but never claiming neighbouring skills' jobs.
- Keep the body procedural and bounded: when to use, steps, edge cases, verification, and what not to do. Move long reference material out of the body and say when to load it, so activation stays cheap.
- Match the local format exactly (folder name, metadata file, title, category) by inspecting an existing skill first. A skill the catalog cannot parse is unavailable no matter how good the text is.
- Ground every rule in an observed failure or a vetted source method, in original wording. Generic advice that could belong to any product fails review; name the surface, the state, and the check.

## Prove the skill works after installing

- Verify the files exist, metadata parses, the name matches the folder, and a catalog search with trigger phrasing actually surfaces the new skill. Installed but unfindable is the same as missing.
- Test one realistic task against the skill and one neighbouring task that should not trigger it. Fix the description, not only the body, when routing is wrong.
- Do not claim peer or device confirmation from a local install. Each assistant's import, refresh, and first real use are separate observations.

## Available connectors

- Use `muse.connector_search` to find other connectors and `muse.skill_search` to find related skills.

- If nothing here fits, look on the web for a maintained API or MCP server and set it up with [Custom Connectors and MCPs](/opt/muse/skills/custom-connector-setup/SKILL.md), or build a custom connector.

## Alternatives for better results

- Keep a short rejected-candidates note with reasons, so the next sweep does not re-vet the same unvetted marketplace skill from scratch.
- Prefer improving a near-miss existing skill's description over adding a near-duplicate; duplicates split triggering and drift apart.
