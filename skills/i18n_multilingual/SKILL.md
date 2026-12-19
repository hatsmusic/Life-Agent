# Ship multilingual features

## Cover every language

- Add new user visible copy to all existing Life-Agent languages in the same change and report missing keys as zero.
- Never optimise for Chinese only and never leave other language shop or panel copy with old wording.
- Keep product names, commands, and error codes stable across languages.

## Layout and scripts

- Test long translations, right to left scripts, and Indic and Arabic tokenisation in search and knowledge retrieval.
- Let panels wrap and scroll instead of truncating buttons or covering content with fixed bars.
- Use the non free network wording in every language and never write the forbidden VPN wording in user copy.

## Behaviour

- Reply in the language the user wrote in and keep the UI language switchable.
- Make knowledge base retrieval work across languages instead of matching one script only.
- Add eval cases in at least Chinese and English for new bot knowledge and tone rules.

## 轮回排查 loop

Done is not done. Every job runs build -> check -> fix -> recheck, repeating until the check passes with evidence: screenshot or render for UI, live probe for services, install/cold-start logic for APKs, log plus user-visible result for bots. Record each round's defect and fix. Delivering a first pass unchecked, or reporting a check that was skipped as if it passed, is a defect. "一看起来就是 AI 写的" generic output fails the check: real copy, real data, restrained colour, precise alignment, no gradient blobs, no emoji icons, no template cards.
