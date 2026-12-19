# Brand identity consistency across product surfaces

Use when a new Life-Agent surface, rename, app icon, avatar default or touchpoint (splash, drawer, store, Telegram, web, download page) must read as one product family. Skip for own-API provider identity following the route (`byok_provider_routing`) and for drawing UI glyphs (`icon_system_craft`).

## One family, recognisable without the logo

- Audit touchpoints as a set, side by side at phone width: app icon, splash, top bar, drawer header, settings about row, store header, Telegram avatar, web favicon and download page. Any one looking like a different product is the finding.
- Names are exact and current everywhere: the platform name and each sibling app's current name, in every language the name ships in. Old names surviving in a title, share text or update prompt read as abandonment.
- The neutral monochrome system with at most one restrained accent is the identity; a new surface introducing its own palette, gradient or icon-tile colours breaks the family even if it looks good alone.
- Type, radius and spacing come from the shared tokens; identity drift usually starts as one-off values on a new page, not as a logo change.

## Defaults carry the brand

- Default robot avatar, empty-state glyphs, placeholder initials and generated thumbnails follow one visual language; a user who never customises anything should still see a coherent product.
- User or provider customisation wins over brand defaults where the product promises it, and brand chrome recedes rather than competing with the user's own assistant identity.
- Never bundle or imitate third-party logos to signal compatibility; name providers in text, use a provider's own mark only where its terms clearly allow, and keep platform versus own-API identity unambiguous.
- App icons stay legible at launcher size and distinct from sibling apps at a glance; test the sibling family icons together, small, on light and dark wallpapers.

## Change discipline

- A rename or icon change ships with a sweep list: every surface string, store listing, deep-link label, update prompt and framework knowledge entry, checked off with evidence, not memory.
- Sketch identity changes beside the current family before approving; judging a new icon or splash alone invites a prettier stranger.
- Report per touchpoint: matches, drifted (with screenshot), or not yet checked. "Brand updated" from one surface's evidence is not a family claim.
- Keep a one-page family sheet (icons, names, accent, avatar default, splash) as the comparison reference; update it in the same change as any identity decision.
- Sibling apps differ by one clear signal each (name, glyph, or accent placement), never by a whole second design system.
