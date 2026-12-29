v1.1.3

**Changes**
- Facehuggers now climb over the edge of the ovomorph and crawl down its side when hatching
- Acid now leaves a pixel splatter on floors and walls (set Acid Style to PARTICLES in the config for the old look)

**Fixes**
- Prevented entity and block interactions from interfering with the Infection Scanner, allowing players to scan villagers and other interactable entities without triggering their normal right-click actions.
- Fixed xenomorphs and runners endlessly jumping in and out of the same resin vents while moving around the hive
- Fixed missing lang entry for acid blood.
- Fixed chestbursting and eggmorphing failing to kill hosts with custom damage resistance, immunity, or deflection mechanics, improving compatibility with mods such as AVP: Predator Resurrection.
- Fixed chestbursters and ovomorphs spawning while their hosts were still alive.
- Fixed infections being prematurely cleared when fatal chestburst damage is unsuccessful.
- Separated fatal chestburst damage from periodic infection damage to preserve existing infection progression and balance.
- Fixed acid restarting its full duration when the world is reloaded
- Fixed facehuggers still hatching from ovomorphs that had already been killed