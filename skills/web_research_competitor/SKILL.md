# Research competitors with evidence

## Gather primary evidence

- Prefer the project repository, licence file, release notes, and official docs over listicles and summaries.
- Record last commit or release, licence, maintenance state, and whether the project is archived.
- Separate what a product claims from what its code, docs, or live behaviour prove.

## Judge borrowability

- Check licence fit for multi tenant and commercial use before recommending adoption.
- Rate integration cost, security surface, data migration, and lock in beside feature value.
- Borrow patterns and interfaces when copying code or assets would break licence or safety rules.

## Recommend

- Give a short ranked list with evidence, cost, risk, and the exact product gap each item fills.
- Name what not to adopt and why, such as archived frameworks or unsafe skill marketplaces.
- Keep model training and GPU out of scope unless the user reopens them.
- Deduplicate against the seen list in weekly rescans and report only genuinely new borrowable changes.

## 轮回排查 loop (build-check-fix-recheck)

Done is not done. Every job runs build -> check -> fix -> recheck, repeating until the check passes with evidence: screenshot or render for UI, live probe for services, install/cold-start logic for APKs, log plus user-visible result for bots. Record each round's defect and fix. Delivering a first pass unchecked, or reporting a check that was skipped as if it passed, is a defect. "一看起来就是 AI 写的" generic output fails the check: real copy, real data, restrained colour, precise alignment, no gradient blobs, no emoji icons, no template cards.
