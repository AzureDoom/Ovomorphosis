v1.1.5

**Changes**
- Hives now respect the mobGriefing gamerule fully: with it off, aliens no longer start, dig, line or repair nests
- Xenomorphs now start their nest before picking fights with hostile mobs, while still hunting players and nearby prey and defending themselves (toggle with Xenomorphs Found Their Nest Before Fighting Hostile Mobs in the config)
- Xenomorphs and runners can now spot targets through glass and smash their way in (toggle with Xenomorphs and Runners See and Smash Through Glass in the config, or edit the ovomorphosis:see_through block tag)
- Added all Ovomorphosis mobs to the AVP Predator hated enemies tag, so Predators attack them on sight
- Added a config option for how many chunks per dimension infected hosts can keep loaded
- Added an optional hive and infection diagnostics log, off by default
- Xenomorphs and runners can now spot targets through glass and smash their way in (toggle with Xenomorphs and Runners See and Smash Through Glass in the config, or edit the ovomorphosis:see_through block tag)

**Fixes**
- Fixed xenomorphs endlessly fighting at pillager outposts instead of starting their nest
- Fixed xenomorphs abandoning a half-dug nest to put out lights, chase noises or wait for nightfall
- Fixed xenomorphs standing next to a target without attacking when they had nowhere to carry it
- Fixed xenomorphs getting stuck holding a host when they could not reach their eggs or webs
- Fixed hives never counting their own population, eggs and restrained hosts, so hive population and egg limits were ignored
- Fixed facehuggers not lining up with the faces of Minecraft Comes Alive villagers
- Fixed aliens not turning to face their target when swiping, tail attacking, lunging, grabbing and facehugging
- Fixed xenomorphs grabbing targets through walls
- Fixed xenomorphs and runners walking past targets in plain view when the head was hidden, such as through a doorway
- Fixed new hives deleting the block at their center, even with mobGriefing off
- Fixed the last cured infection or freed resin web host coming back after a restart
- Fixed infected hosts that no longer exist keeping chunks loaded forever
- Fixed aliens loading extra chunks while looking for vents and resin webs, and made the vent search much cheaper
- Fixed hosts held in resin webs losing their web position after a restart
- Fixed xenomorphs grabbing targets through walls