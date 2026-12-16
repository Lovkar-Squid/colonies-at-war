# Colonies at War 0.4.4 (16 Dec 2026)

A fix release: a War Room convoy no longer stops the colony from saving. Nothing else changes; worlds from 0.4.3 and older load as they were.

## The fix

- **A convoy line over 99 items no longer breaks saving.** A War Room supply line may ask for more than a stack (for example 256 cobblestone), but Minecraft cannot save a single item stack with more than 99 items. The colony's save failed and the server log showed "Something went wrong persisting colony" until the convoy emptied that line, so a crash or restart in that time could lose colony progress. Lines are now saved as several normal stacks and added up again when the world loads. Campaign plunder is saved the same way.
- Nothing to do on your side: update the mod and the next save works. Convoy lines and plunder you already have keep their amounts.
