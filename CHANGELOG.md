# Changelog

All notable changes to BSP Region Guard. Format follows Keep a Changelog; versions follow SemVer.

## [Unreleased]

## [0.11.4] - 2026-12-28

Server side only: no api, network or config change, so 0.11.4 works alongside 0.11.3 and players need nothing new.

### Fixed (B53: desert pyramids and jungle temples in arenas)
- An arena's desert pyramid or jungle temple, pinned or random, is no longer refused with "can't be made here" because the natural land there is below sea level. Vanilla makes neither over such land, whatever the arena's own ground is like. They now only have to fit the arena, as every other structure does. Temples that already worked keep the same boxes and heights, and no other structure changes. Woodland mansions and end cities still need natural land at y 60 or higher.

### Tests
- Two GameTests that could fail in a new world on a busy machine (`the_burning_shots_switch_turns_the_rule_off`, `dispenser_does_not_fire_into_a_denying_region`) now wait until their chunks tick. What they check is unchanged.

## [0.11.3] - 2026-12-28

BSP-Weapons' requests WP-R6 and WP-R8. Server side only: no api or network change, so 0.11.3 works alongside 0.11.2 and players need nothing new.

### Changed (WP-R6: the Shatter Totem rule and other mods' flags)
- Near another player's placed totem, a flag another mod registered now counts as the built-in flag it falls back to. BSP-Weapons' `emp` falls back to `build`, so a raider's EMP works on the machines there wherever they may build, while `totem.exemptBuild` is on. Before, such a flag was always refused there. Region Guard's own flags answer as before: `ride`, `sleep` and the others that fall back to `build` stay refused.

### Fixed (WP-R8: burning projectiles)
- A burning projectile (a Flame arrow, an arrow shot through lava, a small fireball) that hits TNT, a campfire or a candle now asks the `lighter` flag there first, as flint and steel does: of the player behind it, who is told when it's refused, or of the world when there is none (a skeleton, a dispenser). Before, it lit them in any region. A refused block stays as it is; the arrow still hurts and lands as usual. The new config switch `mixins.burningShots` turns this off.

## [0.11.2] - 2026-12-17

Server Utilities' requests SU-RG2 and SU-RG6. Client side and docs only: no api or network change, so 0.11.2 works alongside 0.11.1. Players need 0.11.2 for the new key order.

### Changed (2026-12-17, Server Utilities' SU-RG2: BANNED after MESSAGE STAFF)
- The BANNED key in the inventory now stands after all of Server Utilities' keys: TEAM, KITS, SUPPORT BSP, PERKS, MESSAGE STAFF, BANNED (its D652 and D1014). Before, it only counted SUPPORT BSP, so on narrow windows it could stand before PERKS or MESSAGE STAFF when they dropped a row. The keys are found by class name; Server Utilities stays optional. Client side only; no api or network change.

### Docs (2026-12-17, Server Utilities' SU-RG6)
- `docs/API.md`: the Arenas section no longer reads "API 12 (unreleased)". Each part names its version: reading, the controls and the actions came with API 12 (0.10.0), schedules and announcements with API 13 (0.11.0).

## [0.11.1] - 2026-12-09

BSP Core's request CR-5. No api or network change: 0.11.1 works alongside 0.11.0, and players need 0.11.1 to see the card. Audited (two small findings, fixed).

### Added (2026-12-09, BSP Core's request CR-5; D485)
- On a server that BSP Core lists in `restrictions.noTotemServers`, the world default's BORDER tab shows a red **SERVER RULE** card: "No Shatter Totem placement anywhere on this server", set in BSP Core's config. It's read only; nothing is saved. If BSP Core can't answer, there's no card.
- `docs/FLAGS.md`: on a no-totem server no world counts as a PvP world, and admins who list `claims.pvpWorlds` by hand should leave that server's worlds out.

## [0.11.0] - 2026-12-09

Arena schedules and network announcements (decisions D470 to D483). **API version 13. Network protocol 15:** every server and player needs this version together (the toasts are a new packet). Still needs BSP-Core 1.30.0 or newer.

### Fixed (2026-12-09, audit of schedules and announcements; B46 to B52)
- **B46:** after a few days of many starts, a start could fire a second time. The schedule now forgets only starts that are over.
- **B47:** a start with its own length became the arena's length for every later start. The arena's length now comes back when that battle ends.
- **B48:** a start added close to its time announced "in 5 minutes" when it was 3 away. Warnings now say the real minutes left.
- **B49:** starts off the quarter hour (19:47, set by command) didn't show on the SCHEDULE grid. They show in their quarter's row with their minute.
- **B50:** in single player, reopening a world after a start time could start it late. The schedule's memory now resets when the server stops.
- **B51:** after REACH OFF, a rename or a removal, other servers' `/arenas` could list the arena for 5 more minutes. Now it's under 10 seconds.
- **B52:** on ARENA SETTINGS a right-click pressed any button (START, STOP, DEL...). Right-click now only picks a SCHEDULE grid cell.

### Added (2026-12-09, arena schedules and announcements; D470 to D483)
- **Scheduled starts:** each arena can have up to 200 weekly start times, so an event can start every 15 minutes (a time, its days, and a length or the arena's own) in the network's time zone (server config `arenas.timeZone`, Europe/London at first).
  - `/rg arena schedule <arena>` lists them, with the next start.
  - `... add <HH:MM> [every|weekdays|weekends|mon,wed] [length]` and `... del <n>` set them.
  - A raid's AUTO START stays as well.
- **A minimum per arena** (`... min <n>`): a scheduled PvP battle needs that many players inside, and a scheduled raid that many signed up (its raid minimum). Otherwise the start is skipped and announced. A busy arena waits up to 5 minutes, then skips. Times missed while the server was down are skipped.
- **Announcements:**
  - Warnings at 30, 10, 5 and 1 minute before, and "starting now"; switch them with `... warn 30,10,5,1,now` or `none`.
  - The reach is OFF, THIS SERVER or the WHOLE NETWORK (`... reach off|server|network`), sent through the shared storage like the winners' line.
  - Each one is a **toast** in the top right and one chat line, in the form "Crimson Pit extraction raid, starting on Frostwarf in 5 minutes" ("PvP battle" for battles). Raids add "Sign up at a Raid Gate", or how many have signed up in the last 5 minutes (D481, D482).
  - Manual START and AUTO START say "starting now" too.
- **`/arenas`** (everyone): the next events on the network. Servers tell each other theirs every 5 minutes and when a schedule changes.
- **API 13:** `ArenaInfo.schedule`; `arenas().addScheduleTime`, `editScheduleTime`, `deleteScheduleTime`, `setWarnings`, `setReach`, `setMinPlayers` and `upcoming`; and `ArenaEvent.Announced`.
- **SCHEDULE page** on ARENA SETTINGS (20B, D480), third in the page list:
  - The week as a grid, a row every 15 minutes, scrolled with the wheel. Click a cell to add or remove a start, and right-click one to set its length (Enter saves).
  - Under it: the next start, the warnings, REACH and MINIMUM.

## [0.10.0] - 2026-12-09

PvP arenas and their extraction mode (decisions D209 to D469). **Network protocol 14:** every server and player needs this version together. **Needs BSP-Core 1.30.0 or newer** (raid kits) on every server and in the modpack. **API version 12:** the regions api shows arenas (`RegionView.shape`, `RegionView.Arena`, read only; the API 11 `RegionView` constructor is kept), `regions().gravesOpen` for BSP-InventorySync 0.9.0's graves, and `arenas()` with `event.ArenaEvent` for Server Utilities' staff panel.

### Added (2026-12-06, PvP arenas step A)
- **New region type `arena` (PvP Arena).** `/rg arena define <id> [priority]` makes one from the wand selection; `/rg type <id> arena` turns a region into one. A new arena denies PvP, breaking and placing (its state between battles; battles come in step B).
- **Circle and hexagon shapes, for arenas only.** With the Region Wand in the main hand, admins press Shift and scroll to switch the wand between BOX, CIRCLE and HEXAGON; the action bar shows the choice. For a circle or hexagon, left-click the centre and right-click the edge: the radius is the flat distance between the clicks, and the arena runs from the lower click up 64 blocks. Hexagons have flat sides to the north and south. Players using the wand as the plot tool always draw boxes.
- A circle or hexagon selection makes an arena with `/rg define` or + NEW too. A protected region, plot or mine refuses one.
- `/rg arena shape <id> box|circle|hexagon` draws the same box as another shape; `/rg arena height <id> <bottom> <top>` sets the height and keeps the sides. A circle or hexagon can't change to another type until it is a box again.
- Circles and hexagons are drawn in the world as rings at the bottom and top with upright lines, in red for arenas; the wand selection in gold. The region list marks arenas with "A".

### Added (2026-12-06, PvP arenas step B: battles, server side)
- **Battles:** `/rg arena start <id> [time]` (`10m`, `90s`, `1h`, `5:30`, or minutes; without a time, the arena's last one) and `/rg arena stop <id>`. A battle turns PvP, breaking and placing on and BSP Teleport's teleports in and out off; at the end the arena's own values come back, so PvP is off again. Players inside get a title at the start and the end, and a count on the action bar at 60, 30, 10 and 5 to 1 seconds.
- **PvP by hand:** `/rg arena pvp <id> on|off`, also during a battle; the timer keeps running.
- **Fighters** are the players inside when a battle starts. While it runs nobody walks in or out, and ender pearls, chorus fruit and other mods' teleports across the arena's edge are refused. Admins with bypass on pass.
- **Exit spot:** `/rg arena exit <id>` (where you stand) and `/rg arena exit <id> clear`. A player who dies inside during a battle respawns there instead of at their bed. Without one, the respawn is normal.
- **Logins during a battle:** a fighter still in the fight logs back in where they left; anyone else inside is moved to the exit spot, or just outside the arena without one.
- `/rg arena info <id>`: shape, size, exit spot, PvP and the running battle with each fighter's state.
- A battle running when the server stops or crashes is over: the arena gets its between-battle values back on the next start. A renamed arena keeps its battle; an arena can't change type while one runs.
- **ARENA tab** in the admin screen (after MINE), layout A: a BATTLE card (the clock counting down, battle time, START, STOP, PVP ON/OFF, OPEN BATTLE PANEL), a FIGHTERS card (in the fight, died, logged out), SHAPE and HEIGHT, EXIT SPOT (SET HERE, GO THERE, CLEAR), and COMBAT LOG and TERRAIN cards shown dim until steps B2 and C. A region that isn't an arena shows MAKE ARENA. The tab asks the server again every two seconds while a battle runs.
- **Battle panel:** a small card on the right of the game view for one arena, with the clock, a time field (Enter starts), START, STOP, PVP and the fighters. It opens with a key (none set at first: Controls, "Open battle panel"), `/rg arena panel [id]`, or OPEN BATTLE PANEL. It shows the arena you stand in, else the nearest; the name at the top switches to the next arena. FULL SETTINGS opens the ARENA tab.
- The region list and the screen's header now name the type "PvP arena".

### Added (2026-12-06, PvP arenas step B2: combat logging)
- **Combat-log penalty:** a fighter who logs out during a battle and doesn't come back within the arena's **login time** (3 minutes at first) dies where they logged out, 2 seconds after logging back in. Their items drop there and they come back at the exit spot. This holds even if the battle ended meanwhile. No penalty is due when the battle had less time left at the log-out than the login time.
- **Crashes:** `/rg arena crashed <player>` (and CRASHED beside a late fighter on the ARENA tab and the battle panel) cancels the waiting penalty. A server stop or restart clears every waiting penalty.
- **Settings per arena:** `/rg arena combatlog <id> on|off` and `/rg arena logintime <id> <time>`, also on the ARENA tab's COMBAT LOG card. `/rg arena info` shows both and each logged-out fighter's time to come back.
- Fighters' states on the tab and the panel: in the fight, died, logged out, logged out with the time left to return, or crashed.

### Added (2026-12-06, PvP arenas step C: terrain, server side)
- **Terrain profiles**, one list per server, saved as files in `config/bsp_region_guard/arena_profiles/`: biomes (any loaded biome, Terralith and Biomes O' Plenty included) laid out as patches or one at random, hills (flat, gentle, rolling, hilly, extreme, plateaus, canyons), ground depth from the arena's floor, a deepslate layer, caves and plants. `/rg arena profile list|create|copy|delete|set <profile> <setting>`; setting the depth gives the cave tip ("Terrain 30 deep: caves possible.").
- **Regrowing an arena:** `/rg arena regen <arena> [profile]` and REGENERATE on the ARENA tab. Each arena ticks the profiles it uses (`/rg arena use <arena> <profile> on|off`) and grows them in turn or at random (`/rg arena pick <arena> rotate|random`, ROTATE and RANDOM on the tab). The ground gets the world's own top blocks for each biome, stone under it, deepslate at the bottom, caves when it is at least 24 deep, then the biomes' grass, flowers, trees and snow; air above. Nothing grows past the arena's edge or top.
- Refused while anyone is inside or a battle runs. While it regrows, nobody can walk in and no battle can start; items, arrows and mobs inside are cleared first. It runs over several ticks; the TERRAIN card shows the progress, the last profile grown, the next one and the rotation.
- `/rg arena height` now says whether the arena is high enough for caves.
- **Winners and podium (2026-12-07, E1):** a battle also ends when only one fighter is left alive. Places: fighters still alive by PvP kills in the battle, then health; then the dead, the last to die first. The top three are teleported to the arena's podium spots (`/rg arena podium <arena> <1|2|3> [clear]`; a spot not set is skipped) and get a "1ST PLACE" title. The winners' line goes to this server, the whole network (through shared storage) or nowhere (`/rg arena announce <arena> off|server|network`). STOP cancels a battle without places.
- **Arena chunks kept loaded (2026-12-07):** while a battle runs, and while an arena's terrain regrows, every chunk its box touches and one around it stay loaded and ticking, so fighters get no lag from chunks loading. Region Guard's own chunk tickets: an admin's `/forceload` is never touched and leftovers from a crash are dropped at start. At most 1,024 chunks per arena; a bigger arena keeps its middle and START says so. `/rg arena info` shows the count.
- **Sky timer, settings (2026-12-07, E2 part 1):** each arena's sky timer can be switched on or off and given a style (blocky, neon, scoreboard, minimal), a height above the arena's top (8 at first), an offset east and south of the centre and a size (`/rg arena sky <arena> ...`, the SKY TIMER card on ARENA SETTINGS > PODIUM & SKY). Every player in the arena's world is sent the timers while a battle runs and for 5 seconds after it ends. **Drawn in the sky in all four styles** (E2 part 2): BLOCKY (the game's pixel font in red with a dark red drop shadow), NEON (white with a red glow that pulses in the last 10 seconds), SCOREBOARD (a dark panel with the arena's name, the clock and "N OF M LEFT", turning red in the last 10 seconds) and MINIMAL (plain light text). BLOCKY and MINIMAL blink in the last 10 seconds; "BATTLE OVER" shows for 5 seconds after. Seen by everyone in the world within 512 blocks, facing them; one beyond the render distance is drawn nearer at the size it would look. Each player can hide them with the client setting `arena.skyTimers`.
- **ARENA SETTINGS (2026-12-07):** the arena's settings have a screen of their own with pages BATTLE (battle, fighters, shape and height, exit spot, combat log), PODIUM & SKY (podium spots, ANNOUNCE; the sky timer comes next), CAMERAS and INSURANCE (shown as coming), and TERRAIN (REGENERATE, ROTATE / RANDOM, TERRAIN PROFILES). The ARENA tab keeps the battle, the fighters, OPEN BATTLE PANEL, ARENA SETTINGS and an at-a-glance card.
- **After the audit (2026-12-06):** a regrowth can't get stuck redoing one slow chunk; an exit spot inside the arena brings a fighter who died back into the fight instead of pushing them out; profile names are at most 64 characters; nobody (admins included) walks or teleports into an arena while it regrows; claims always read the wand's clicks as corners; a selected circle or hexagon arena carries on from its centre on the next click; the battle countdown never skips a line on a lagging server; another server's arena shows no battle of this server's; a new arena under an old arena's id doesn't inherit its battle.
- **Terrain profile screen** (PROFILES on the TERRAIN card), layout A: the server's profiles on the left marked "in rotation" for this arena, + NEW, COPY, DELETE and this arena's ROTATE or RANDOM with the next profile; on the right the open profile's NAME, IN ROTATION, BIOMES (+ ADD opens a searchable list of every loaded biome, grouped by mod), LAYOUT, HILLS, DEPTH, DEEPSLATE, CAVES, PLANTS, the cave tip, and a side view of the layers at the arena's real height. REGENERATE with no profile ticked opens it.

- **After the arena audit (2026-12-07):** four reviews of the arena code found these, all fixed:
  - **Watching:**
    - The server now accepts WATCH only from that arena's map (or from an admin), so a modified client can no longer use it for invulnerability or to cancel a fall. Leaving keeps the fall in progress.
    - Leaving never drops a watcher inside a running battle or a regrowing arena.
    - A watcher who dies dies where they were watching from, not at the camera.
    - Watchers can't hit, use blocks or entities, or see fighters outlined through walls.
    - Alt-tab no longer ends watching, and a proxy server switch no longer leaves the keys held.
    - Viewers, viewing signs and Insurance Stands work with any item in hand, even where building is denied.
  - **Insurance:**
    - Breaking one part of a stand dropped three stands; now one.
    - A bank answer that came after the battle started could replace cover in use; now it is refunded.
    - Copies are worked out from what really drops, so items a mod keeps on death are never copied.
    - Shatter Coins are never copied.
    - A patterned shield isn't the plain one bought with.
    - The price shown is checked when buying.
    - A coin refund to a dead player waits for their next login.
    - Removing an arena, or changing its type, pays back all its cover.
    - With BSP-InventorySync, coins owed and copies are given after its restore, not at login, where the restore wiped them.
    - Another server's arena no longer sends its cover data to the admin screen.
  - **Structures and guards:**
    - Removing a spawner while scanning a structure stopped the growth part-way; fixed.
    - A plan has a fixed limit on generation attempts (64 for random structures, 8 per pin), so a long list can't freeze the server.
    - Ruined portals and other structures that don't find the ground themselves are moved onto the arena's ground.
    - Guard spots follow their pins when a pin is removed or moved, and pins that didn't grow get no guards.
    - Guards can't escape by turning into another mob (piglin brutes, husks, zombies), and an Apotheosis boss on a mount is scaled.
    - One bad entry in the loot tier file no longer wipes the file (a `.bak` is kept).
    - Long answers no longer break the planner.
  - **Battles and terrain:**
    - A fighter could avoid the combat-log penalty by logging in and out quickly; the first log-out now counts.
    - A rename keeps a late fighter's penalty, and a rename while terrain regrows is refused.
    - A player logging in inside a regrowing arena is moved out.
    - Plants now grow in every column of an edge chunk.
    - Trees and fluids from just outside the arena no longer spill in.
- **Arena guards (2026-12-07, E6 part 2):** a pin's card in the planner now has GUARDS (D348, D359).
  - **Picking guards:** + BOSS picks an Apotheosis boss, a chosen kind or a random one. + MOB picks any monster, vanilla or modded. Each entry has − and + (1 to 16) and ×.
  - **During a battle:** when it starts, each pin's guards appear beside the chest nearest the middle of the structure the last growth built (or at the pin when it hasn't grown yet). The arena's `mob-spawning` flag doesn't stop them. They are scaled by the pin's loot tier: its guard scale multiplies their health and damage. They never despawn, are pulled back when they stray more than 12 blocks, and are removed when the battle ends, is stopped, or the arena goes (D349).
  - **Leftovers:** a guard that loads with no battle (after a crash, or from a chunk unloaded when the battle ended) is removed.
  - **Without Apotheosis:** a boss entry is its vanilla mob (for example `apotheosis:overworld/husk` becomes a husk) in Region Guard's gear: iron, or enchanted diamond from Epic up. Apotheosis is reached through `compat/Apotheosis` by reflection, so Region Guard still runs without it.
- **Structures and loot tiers in arena terrain (2026-12-07, E6 part 1):**
  - **Growth:** arenas now grow structures from the pack's mods and vanilla after the terrain. Pinned ones go in first, then the profile's random ones at spots rolled from the growth's seed (D343, D344, D356). A structure goes in only where its whole box fits inside the arena's shape and height; any that doesn't is skipped, never cut off. It stands on the arena's ground, or just under it if it is all underground. Plants and trees in its way are cleared, and its mob spawners are removed (D347).
  - **Chests:** each structure's chests get its loot tier (D357). Lootr tiers use Lootr's chest blocks, so each player gets their own loot. Shared tiers fill the chest at once, so players fight over one set (D346).
  - **LOOT TIERS** (from TERRAIN PROFILES or ARENA SETTINGS > TERRAIN; one list for the server, kept in `config/bsp_region_guard/arena_loot_tiers.json`): five tier cards, Common, Rare, Epic, Legendary and Champion (D345, D353, D358). Each card has its name, LOOTR or SHARED, its loot tables (+ TABLE, ×) and a guard scale for part 2. `arena_legendary` ships with strong vanilla loot. `arena_champion` ships empty, for the arena-only items still to come.
  - **The arena planner** (PLANNER, same places; look 7B, D352): the arena's next growth fills the window. It is previewed from the seed the growth will really use (D355), with its biomes, its heights, and the planned structures (pins solid, random ones dashed, red when they don't fit).
    - A folding card has the profile (◀ ▶), REROLL, the pins and the profile's random list (count, tier, ×), with + PIN and + RANDOM. Both open a searchable structure list with the ones that suit arenas first (D342).
    - A card beside a pin has TURN, LOOT, every profile or this one only, guards (part 2), MOVE and UNPIN.
    - GROW NOW regrows with that seed. It is clicked twice, and never runs during a battle.
- **Graves in arena battles (2026-12-07, E5):** a new flag, `graves-open` (deny by default). A running battle sets it to allow inside its arena and puts the arena's own value back when the battle ends (D276, D277); admins may also set it on any region. Other mods read it with `regions().gravesOpen(level, pos)` (API 12). BSP-InventorySync is asked (RG-IS1) to make a grave from a non-PvP death public at once where the flag allows it. PvP deaths stay as they are.
- **Arena insurance (2026-12-07, E4):**
  - **Tiers:** admins make up to 8 per arena on the new INSURANCE page of ARENA SETTINGS, as cards (D333). Each tier has a name, the chance each stack comes back (1 to 100%, − and + by 5), a price (0 for free cover) and PIECES or COINS. Changing or deleting a tier leaves cover already bought as it was. The page also lists the linked stands and who is covered.
  - **The Insurance Stand:** a new 2×2 block in BSP-Core's steel, like the Access Shop (D331). Its screen shows a gold shield, the arena and up to three tiers. Only admins place it (never inside an arena) or break it (one stand drops). It is linked with the Region Wand like the Arena Viewer.
  - **Buying:** a right-click opens the shop (D332): one card per tier with BUY, your cover with CANCEL, "How it works", the warning that shulker boxes and bundles come back empty (D327), and your money. Pieces come from the bank; coins from the Shatter Coins you carry, with change (D322).
  - **Cover:** cover is for the arena's next battle, one tier at a time; buying another tier pays the first back (D324), and CANCEL refunds in full until the battle starts (D323). When the battle starts, cover held by anyone who isn't a fighter is paid back.
  - **Dying with cover:** a fighter's death inside the arena during the battle uses the cover up (D329). Everything still drops. At the respawn the player gets copies of each stack they had both when they bought and when they died, each rolled whole at the tier's chance (D325). A copy is as worn as at death, in the smaller of the two counts (D326). Containers come back empty, nothing with Curse of Vanishing is copied, and loot picked up in the arena never is. A line says how many stacks came back.
  - **When cover ends:** cover held by fighters ends with the battle, used or not, with no refund.
  - `/rg arena info` shows the tiers, stands and covered players.
- **Arena map, watch overlay, CAMERAS page and the viewer's look (2026-12-07, E3 part 2):** the **Arena Viewer** is now a scrying pedestal: a polished blackstone base and column with a glowing cyan lens that sparks now and then, smaller than a block (D315, D319). Right-clicking a viewer or a viewing sign opens the **arena map**: the arena from above with 32 blocks around it, tinted red inside its outline, its cameras as gold arrows pointing where they look (a ring for one looking down), a camera list on the right and the battle's time and fighters left on top (D316, D318). Clicking an arrow or a name watches through it; M while watching opens the map again to switch. **While watching** the screen has a broadcast look: viewfinder corners, a steady red LIVE dot with the arena and camera top left, the battle's time and fighters left top right, the controls along the bottom (with your own keys); no hotbar or crosshair, and F1 hides it (D317, D320). ARENA SETTINGS has a **CAMERAS** page: each camera with GO, RENAME and DEL (click twice), ADD HERE with an optional name, the count of linked viewers and signs with LINK SIGN, and a small map of the camera arrows (click one to go there) (D321). An admin switching straight to an arena in another world with `/rg arena watch` is now kept track of in that world.
- **Cameras, Arena Viewer and viewing signs, server side (2026-12-07, E3 part 1):** each arena has up to 8 cameras, placed where the admin stands and facing where they look (`/rg arena camera add|del|rename|go|list`, named "Camera 1" and on unless named; at most 64 blocks outside the arena, in its world). The **Arena Viewer** is a new block (creative tab or `/give`, no recipe; drops itself): only admins place or break it, never inside an arena, and they link it by right-clicking it with the Region Wand (the nearest arena first, then the next on each click). `/rg arena sign <arena>` turns the sign an admin looks at into a viewing sign reading "[WATCH] / arena / N cameras", waxed and kept current when cameras change or the arena is renamed. Anyone can use both, even where a region denies using blocks. **Watching:** the player becomes a spectator at the camera, held there (the head turns, nothing else), can switch cameras, and comes back where they were with their game mode, health, food, air and fire when they leave, log out, or the camera or arena goes; a crash puts them back on the next login. Fighters still in a battle can't watch; watchers see the battle's titles and count but are never fighters. `/rg arena watch <arena> [camera]` tries it out. The map screen and what watchers see on screen come with the owner's pick of the mock-ups (https://claude.ai/artifact/HDc2sQUZYy2aAb46YAZs8e); `/rg arena info` lists the cameras and linked viewers and signs.

### Added (2026-12-08, extraction mode step X1: the raid core, server side; D381 to D417)
- **Extraction arenas:** `/rg arena mode <id> pvp|extraction`. An extraction arena's battle is a **raid**. Insurance isn't used there, and cover already bought is paid back when an arena switches.
- **Settings:** `/rg arena raid <id> set min|max|auto|every|regrow|spread <value>`:
  - 2 to 16 players at first
  - auto start every N minutes once enough have signed up (off at first)
  - regrowth after each raid (on at first)
  - raiders spread 24 blocks apart where the ground allows
- **Signing up:** players sign up between raids (the Raid Gate block comes in a later step; until then admins use `/rg arena raid <id> signup|cancel <player>`). One sign-up at a time. Signing up warns not to leave the server: leaving takes the player off the list.
- **Starting:** START, or `/rg arena start`, gives the signed-up players a 10-second title, then brings them in from anywhere on this server.
  - Their own gear, Curios slots included, goes into a **locker** saved on disk at once.
  - They get their raid kit. Raid kits come from BSP-Core (request RG-C18), so for now everyone goes in empty-handed.
  - They are spread over the arena's ground.
  - Players who are offline, spectating, dead, watching or in another battle are skipped. Too few left and the raid doesn't start, and the sign-ups stay.
  - Anyone else inside is moved out. STOP before the start cancels it.
- **Allowance:** 13 stacks without an extraction pack, up to 64 with one. Nothing reaches the stash beyond it.
- **Ways out so far:**
  - **Death:** everything drops, and the own gear comes back at the respawn.
  - **The timer:** missing in action. Everything carried is lost and the own gear comes back at the exit spot.
  - **STOP, a server stop, or the arena removed:** found loot goes to the stash up to the allowance; kit items never.
  - The raid also ends when nobody is left inside. There's no podium or winners' line.
- **Logging out during a raid:** the raid inventory is held, and the own gear is put back on before BSP-InventorySync saves the player.
  - Back within the arena's login time: back in where they left, with their raid inventory.
  - Later: it is lost.
  - `/rg arena crashed <player>` (CRASHED) sends their found loot to the stash instead.
  - A locker left by a server crash gives the own gear back at the next login, replacing what came back, never both.
- **No loot leaks:** raiders can't open ender chests, and items from inside a raid vanish once they are past the arena's edge.
- **Stash and record:** saved per player on this server, in `data/bsp_region_guard/raiders/`, with each raider's raids, stacks extracted and lost, kills and last raid. A player reset clears a player's; a season reset clears all.
- `/rg arena info` shows the mode, settings, sign-ups and raiders.
- Extraction Chests, gateways, secret doors, Raid Keys, the screens and the staff api come in steps X2 to X5.

### Added (2026-12-08, extraction mode step X2: blocks, Raid Keys and raid points; D387, D409, D410, D416, D418 to D420)
- **New blocks**, models made from BSP-Core's steel:
  - **Extraction Chest:** a drop pod.
  - **Main gateway:** a 5x5 landing pad with a ring of lights and four amber-capped pylons.
  - **Secret door:** a 3x3 round vault door with a turquoise ring and a key slot.
  - **Raid Gate:** a 2x2 terminal.
  - **Stash:** a two-tall cabinet of drawers.
  - Open chests and gateways send up a beacon-style beam, turquoise, or gold while in use.
  - Chests, gateways and doors are placed only by an arena's growth and can't be broken. Admins place and break gates and stashes, never inside an arena, and one item drops.
- **Raid points:** `/rg arena point <arena> add chest|gateway|door [any|cave|structure|hill]` where you stand, `del <n>`, `place <n> <place>`, `list`. Up to 16 per arena. The planner's buttons for them come with the other screens.
- **Every growth places the points after its structures:**
  - chests on the ground
  - gateways as a 5x5 pad with the ground levelled
  - doors in a grown structure's wall, a cave wall, or at the end of a 6-deep tunnel dug into the nearest slope, with leaves half hiding its mouth; ANY tries them in that order
  - a point that doesn't fit is skipped and its reason shown by `list`, never buried
- **Raid Key** (an old brass key, Epic): each shared Epic-or-better container in an extraction arena with secret doors has a 1 in 4 chance of holding one. It names its arena. A key never reaches a stash and vanishes when its holder leaves the raid.
- **Until the screens come (X4):** right-clicking a Raid Gate signs you up for its arena (sneak: cancel); an admin with the Region Wand links it to the nearest extraction arena, then the next. Right-clicking a Stash hands over what fits.

### Added (2026-12-08, extraction mode step X3: getting loot and players out; D388 to D391, D409 to D412)
- **Opening:** Extraction Chests and main gateways are dark at a raid's start and open a set time in: `/rg arena raid <arena> set open-after 2m` (2:00 at first; `0` opens them at once).
  - `set open-mode all` opens them all together.
  - `set open-mode random` opens the first then and the rest one by one at random moments, all before the last minute.
  - Raiders get "EXTRACTION OPEN" the first time and a line for each one after.
- **Extracting:** right-click an open chest. Put in up to 9 stacks, never more than your allowance has left, and never kit items or Raid Keys. Close it to start a 10-second countdown, shown as a boss bar.
  - Stay within 4 blocks; damage doesn't stop it.
  - Moving away gives the stacks back; dying spills them at the chest for others.
  - One raider per chest; its beam turns gold meanwhile.
  - When it's done the stacks are in your stash and chat says how many of your allowance are left.
  - Until the 11A screen comes, the chest uses the game's own one-row chest screen. (X4 replaced it.)
- **Gateways:** stand on an open pad for 10 seconds (boss bar) and you're out at the exit spot with what you carry, up to your allowance. Kit items and keys are lost, and your own gear comes back. Stepping off cancels; the beam is gold while someone leaves.
- **Secret doors:** right-click with the arena's Raid Key in your hand. The door swings open, the key is used up, and you're out at once with what you carry, up to your allowance. Without a key, or with another arena's, it stays shut. Doors work from the raid's start.
- When a raid ends, stacks in a countdown go back to their raider first, and every chest and gateway goes dark.

Untested in game.

### Added (2026-12-08, extraction mode step X4: the screens; D421, D433, D445 to D455)
- **Raid Gate screen (18A):** right-click a linked gate. The raid's state (sign-up open with the auto start's time, starting, or on with the time left), how many have signed up, and the raid's length.
  - YOUR KIT and EXTRACTION PACK cards show what waits for you at BSP-Core's Raid Kit Shop, or "No kit" and "No pack: 13 slots" (filled in once BSP-Core's raid kits exist, X6).
  - SIGN UP, then CANCEL MY SIGN-UP. Signed up for another arena: the button says which and cancels that.
  - The red warning about leaving the server, and your stash's size. The screen refreshes every second.
  - The right-click sign-up of X2 is gone. Admins still link a gate with the Region Wand.
- **Extraction Chest screen (11A):** nine slots over your inventory. Kit items and Raid Keys are dimmed and won't go in. A bar shows your allowance: got out so far (gold) and about to go (turquoise).
  - EXTRACT N STACKS starts the 10-second countdown and closes the screen. The countdown shows as a boss bar under the compass strip.
  - Closing without EXTRACT gives the stacks back. (In X3, closing started the countdown.)
- **Stash screen (12C):** your stash 54 stacks a page, with search (name or id) and SORT: NEWEST, OLDEST, NAME. Click a stack to take it; what doesn't fit stays. TAKE ALL takes what the search shows, oldest first, until your inventory is full.
  - YOUR RAID RECORD: raids, got out with loot, stacks extracted, stacks lost, kills, last raid.
  - Only works standing near the Stash. The X2 "hand everything over" right-click is gone.
- **Compass strip (14B):** raiders see a strip across the top of the screen with the compass letters, open Extraction Chests as diamonds and open gateways as arrows (gold while in use), each with its number and distance. The raid clock is under it, and "Extracted N of M stacks · K raiders left" sits bottom left. Secret doors never show. Boss bars move down under the strip.
- **EXTRACTION page (13C)** on ARENA SETTINGS, second in the page list:
  - RAID: length, players (min and max), auto start and every, regrow after, spawn spread.
  - EXTRACTION: opens after, all at once or at random, the countdown, how many points (and how many didn't fit) with PLANNER.
  - KITS: a note that kits and packs come from BSP-Core's Raid Kit Shop.
  - LIVE: the clock, a small map with every point (grey closed, turquoise open, gold in use, red didn't fit, doors violet), who is in, out, dead or missing, stacks extracted, who is extracting now, or the sign-up list between raids. START or STOP, and WATCH.
  - **MODE** on BATTLE: PVP or EXTRACT, clicked twice to switch. In extraction arenas PODIUM & SKY and INSURANCE are greyed, and INSURANCE says it isn't used.
- **Planner (7B):** in extraction arenas the list has RAID POINTS with + EXTRACT, + GATEWAY and + SECRET DOOR (click the map to place). A picked point's card has a door's PLACE (ANY, CAVE, STRUCTURE, HILL), what the last growth did with it, MOVE and DELETE. Points the last growth couldn't place are red, on the map and in the list.
- New packets (protocol stays 14: the arena work is unreleased): the gate, the stash, their actions, the compass. New menu type `bsp_region_guard:extraction_chest`. The arena detail gains `arena.mode` and `arena.raid*`.

Untested in game.

### Fixed (2026-12-09, audit of X6; B42 to B45)
- **B42:** if bringing a raider in failed before their own gear was safe in the locker, their own gear could be wiped. Now it stays, and only kit items handed out go.
- **B43:** a dead raider's drops (found loot, kit gear) stayed in the arena after the raid for anyone to pick up. They now vanish when the raid ends.
- **B44:** in extraction arenas the BATTLE page's LOGIN TIME now says raids ignore it: a raider has 10 minutes to come back.
- **B45:** the X6 GameTest reached BSP-Core directly; it goes through `compat/BspCore` now (`BspCore.RAID_KIT_MARK`).

### Added (2026-12-09, extraction mode step X6: BSP-Core's raid kits, RG-C18; D464 to D468)
- **Needs BSP-Core 1.30.0 or newer** on every server and in the modpack (Region Guard refuses an older one). BSP-Core's network protocol is 28.
- Raid kits and extraction packs bought at BSP-Core's Raid Kit Shop now go into raids:
  - the Raid Gate shows the waiting kit (name and items) and pack (name and slots);
  - the kit is handed out at the raid's start, already marked;
  - it goes back to waiting if a raider can't be brought in.
- Kit gear can't go into Extraction Chests, gateways or the stash. Every way out of a raid removes it, from the ender chest too.
- The stacks a raider gets out without a pack is now BSP-Core's number (`raidKits.baseSlots`, 13), the one the shop shows.
- **Logging out mid-raid (D466):** a raider who comes back within **10 minutes** while the raid runs is back in with everything they carried, kit included. This used to be the arena's login time. Only staying away longer loses it.
- The Raid Gate's warning now says this.
- Kit gear a raider dies with still drops for other raiders (D465). It can never be extracted.

### Fixed (2026-12-09, extraction mode step X7: audit of X1 to X5; B37 to B41)
- **B37:** stacks left in an open Extraction Chest screen got out of the raid when it ended (timer, STOP) or the raider left. The screen now gives its stacks back first, and they count as carried: stashed up to the allowance, or lost on the timer. Logging out with the screen open no longer drops them in the arena.
- **B38:** the stash screen (and the api's remove) could take the wrong stack when the stash held an item of a mod no longer installed. Takes now use the stack's saved place; such entries are never shown and stay on disk.
- **B39:** OPENS AFTER at 0 couldn't be saved from the EXTRACTION page ("0:00" was refused). 0:00, 0s and 0m now mean the start.
- **B40:** after a raid point was deleted, the LIVE map could draw another point at its spot. Points are now matched by kind too.
- **B41:** a stash page of stacks with very large NBT (shulker boxes full of books) could disconnect the player. Such stacks reach the screen as item, count and name; taking one still takes it whole.

### Changed (2026-12-09, graves with BSP-InventorySync 0.9.0, RG-IS1; D463)
- BSP-InventorySync 0.9.0 now asks `regions().gravesOpen` at each non-PvP death. A grave from a death inside a running arena opens to everyone at once.
- A spot at the world's floor or top block counts as inside a running arena whose column it is in. InventorySync asks about a void death there, and an arena's box seldom reaches the floor.
- `gravesOpen` keeps its name and parameters: InventorySync finds it by reflection.

### Added (2026-12-09, extraction mode step X5: the arenas api for Server Utilities' staff panel; D401, D414, D456 to D462)
- `RegionGuardApi.get().arenas()`, the `ArenaService`, so a staff panel tab can run every PvP arena and extraction raid. `docs/API.md` (Arenas) has the full list.
  - **Reading:** `all`/`get` give an `ArenaInfo` per arena: every page's settings (BATTLE, PODIUM & SKY, CAMERAS, INSURANCE, TERRAIN, the planner's pins and guards, EXTRACTION and its raid points) and what is happening now (fighters, sign-ups, raiders, who is extracting, the clocks). Also `profiles()`, `lootTiers()`, `structures()`, `guardChoices()`.
  - **Controls:** every in-game control, with the actor's name in the log and the region's version check, like `admin()`. Positions (SET HERE, ADD HERE) are passed in; placing blocks stays in game. START, STOP, REGROW, CRASHED and sign-ups take no version; nor do profiles and loot tiers, which every arena shares.
  - **Stash tools:** see a player's stash and raid record, give stacks back into it, remove one stack, clear it.
- `event.ArenaEvent` with `Started`, `Ended` (why, and a PvP battle's places), `Death`, `SignUp`, `Extracted` and `Exit` (gateway, door, died, missing, crashed, stopped). Not cancellable.
- API stays 12 (unreleased).

## [0.9.0] - 2026-11-26

A mine's back warp and a mines api for BSP Teleport's `/back` (its request TR7, its bug B51). **API version 11;** network protocol 13 as in 0.8.0, so 0.9.0 players and servers work with 0.8.x ones.

### Added (2026-11-26, TR7)
- **Back warp per mine:** `/rg mine backwarp <mine> <warp>` names the BSP Teleport warp that `/back` out of the mine leads to; `/rg mine backwarp <mine> none` clears it. The command suggests every BSP Teleport warp, portal warps included. A name BSP Teleport doesn't know (capitals ignored) is still saved, with a warning. `/rg mine info` shows it. With no back warp, BSP Teleport uses the mine's reset spawn.
- **Mines api:** `mines().mineHolding(player)` (the mine whose box the player's body is in; the shell doesn't count), `mines().backWarp(level, id)` and `mines().spawn(level, id)` with the record `MineSpot`. `RegionView.Mine.backWarp` and `admin().mineBackWarp` for Server Utilities' staff panel.
- **No one stuck in a reset mine after a login:** 2 seconds after a login, a player inside a mine's blocks is moved to the mine's spawn, as a reset does, with the line "<mine> reset while you were away.". This also covers coming back by a plain server switch and a teleport landing inside a refilled mine. A player in a dug-out part of the mine stays put, even next to a boat.

- **Admin screen:** the MINE tab has a BACK WARP line under the reset buttons: the warp name (or "none (reset spawn)"), SET to type a name in the screen's text field, and CLEAR. The server's answer, with any warning, shows in the screen.

### Fixed (2026-11-26)
- A mine whose set reset spawn is in a world the server doesn't have now sends players above the mine on a reset. Before, they were left inside while it refilled.

Untested in game.

## [0.8.0] - 2026-11-26

A regions api for BSP Server Utilities' staff web panel (its requests SU-RG3 to SU-RG5). **API version 10;** network protocol 13 as in 0.7.4, so 0.8.0 players and servers work with 0.7.x ones. Server side only.

### Added (2026-11-26, SU-RG3 to SU-RG5)
- **Worlds:** `regions().world(level)` gives a world's heights, whether it is a PvP world and whether plots may be made there.
- **Reading every region:** `regions().all(level)` and `regions().view(level, id)` give every region of a world (the world default, mines' shells, claims, plots, open areas, mines, protected areas) as a read-only `RegionView`: box, priority, parent, owners and members with names, flags as `/rg flag` text, the owner and member lists of plots, the plot, claim and mine settings, the world border, and the triggers. `regions().flags()` lists every flag (other mods' too) with its kind, default, group and description.
- **Region changes:** `RegionChangedEvent` (created, changed, removed) after every region change from any route, once per region per tick.
- **Admin edits:** `RegionGuardApi.get().admin()` edits a region as `/rg` does (flags and the owner and member lists, name, id, priority, parent, kind, box, owners and members by UUID offline too, plot and open-area settings, mine fill, interval, spawn and shell, the world border, triggers, remove). Each edit checks the version the caller read, so an edit made in game is never overwritten unseen. Each change is one line in the server log naming who made it.
- **Creating from two corners:** `admin().create` makes a protected region, mine, plot for sale or open area with the commands' and the region map's checks; `admin().preview` runs the same checks without making anything.

### Changed (2026-11-26)
- A mine's timer (its next reset) no longer raises the version other mods see, so a staff edit is not refused because the mine reset meanwhile. Shared storage still gets the change.
- `/rg define` (and the admin screen's NEW) refuse a box beyond the world's height, as `/rg redefine` and the region map already did.
- Removing a mine removes its shell too, with `/rg remove`, the admin screen, the region map and the api. On the region map, UNDO brings the mine back and a second UNDO its shell. The world default can no longer be removed with `/rg remove`.
- A mine with a shell can't be renamed to an id too long for its shell's id (32 characters), and a mine with too long an id gets a clear refusal instead of a shell. Before, the rename stopped half way.
- `/rg define __global__` (and the admin screen's NEW) is refused; it used to make a protected region under the world default's id.
- No region can be parented to the world default (`__global__`) or renamed to its id; `/rg rename` to it is refused instead of failing with an error.
- Staff removing a claim through the api pays the owner the refund an admin's `/claim abandon` gives; `ClaimAbandonedEvent.system()` is then true.

The api refuses calls from any thread but the server's, and every edit answers instead of throwing. Untested in game: there is no client part, and Server Utilities' side (its SU-158) is not built yet.

## [0.7.4] - 2026-11-24

### Added (2026-11-24, season reset: BSP Core decision SR11)
- **BSP Core's season reset (`/bsp season reset`) now also starts every player over in Region Guard.** On every server the reset reaches, in every world: every claim is given up with **no refund** (an admin plot goes back on sale at its original price with its owners and members cleared; an outlined claim is removed), co-owned claims included. Blocks stay as built. Plots for sale lose any owners and members they had; protected areas, open areas and mines keep theirs. Every purchase still waiting for the bank completes nothing and pays nothing back, and all coins waiting for a login are dropped.
- For each claim given up, BSP Core is asked to give back the store credit that paid for it (a fresh ticket of each kind, through `BspStoreCredit.seasonRefundClaim`). A claim paid with store credit before BSP Core kept which tickets paid is named in the server log, so staff can give the ticket by hand.
- `ClaimAbandonedEvent` is posted for each claim given up, with `system()` true and refund 0. Region Guard finds BSP Core's event and the refund by name, so it still runs with an older BSP Core (then a season end keeps claims, as before); the season reset needs BSP Core 1.24.2 or later. A plain season end or a full reset still keeps claims. The same reset heard twice changes nothing more. Server side only; no protocol change. Untested on a real server and with the BSP Core build that has the season reset.

## [0.7.3] - 2026-11-24

### Changed
- Built against BSP-Core 1.23.0, so the older BSP-Core jars are no longer needed to build it. It still runs with the BSP-Core versions it ran with before.

### Added (2026-11-24, player reset: BSP Core decision PR16)
- **A player reset with BSP Core's `/bsp player reset` now also starts the player over in Region Guard.** On every server the reset reaches, in every world: each claim the player owns alone is given up with **no refund** (an admin plot goes back on sale at its price with its owners and members cleared; an outlined claim is removed). The player is taken off claims and plots they share or are a member of; a claim with other owners stays with them, and if the reset player bought it, what they paid is cleared so a later give-up refunds nobody their money. Other regions (protected areas, open areas, mines) keep the player. A purchase of theirs still waiting for the bank completes nothing and pays nothing back. Coins waiting for their next login are dropped. A server that was down at the reset does it when the reset reaches it, even hours later; a claim bought after the reset is kept. Doing it twice changes nothing more.
- `ClaimAbandonedEvent` is posted for each claim given up, with the new `system()` true and refund 0; its player is the owner (online, or a fake player with their profile). Region Guard finds BSP Core's event by class name, so it still runs with an older BSP Core (then nothing happens on a reset). Server side only; no protocol change. Untested on a real server and with the BSP Core build that has the event.

### Fixed (2026-11-24, shared storage)
- A region removed while shared storage was reading this server's regions (at a world's load or `/rg storage sync`) could come back from the older copy just read. Removals made after the read began are now skipped by it; the removal's tombstone follows as before.

## [0.7.2] - 2026-11-20

The BANNED inventory button now comes after BSP Server Utilities' SUPPORT BSP key. Client side only: **network protocol 13 and API version 9, as in 0.7.1,** so 0.7.2 players and servers work with 0.7.1 ones.

### Changed (2026-11-20, SU-RG1: BANNED after SUPPORT BSP)
- **The BANNED inventory button now comes after BSP Server Utilities' SUPPORT BSP key,** so the top left corner reads TEAM, KITS, SUPPORT BSP, BANNED on every window size (Server Utilities decision D587). Before, on a small window (1366 x 768 at GUI scale 3), SUPPORT BSP moved down a row while BANNED still fitted after KITS, giving TEAM KITS BANNED on top and SUPPORT BSP alone below. BANNED now starts on SUPPORT BSP's row, right of it, then steps past anything in its way as before. It only counts SUPPORT BSP while it is drawn: when it's hidden (no support link on the server, or no room) or Server Utilities isn't installed, BANNED stands exactly where it did. Without BSP Core but with SUPPORT BSP, BANNED stands right of SUPPORT BSP. When BANNED would not fit in the left half of the window after SUPPORT BSP (the creative inventory on the smallest window, 320 x 240), it moves down a row, as SUPPORT BSP and BSP Core's keys do. Server Utilities is optional: Region Guard knows its key by class name only. Client side only; no protocol change. Untested in a game client.

## [0.7.1] - 2026-11-18

Everything since 0.6.0. **Network protocol 13:** servers and players need this version together. **API version 9.** A 0.7.0 jar was built on 2026-11-08 only so BSP Teleport could compile against API 9; it was never released, and 0.7.1 is 0.7.0 plus the world border fixes below (B25 to B27).

### Fixed (2026-11-18, B25 to B27: ways past the world border)
- **Getting out of a boat at the border no longer leaves you outside (B25).** The game of the player steering a boat (or a horse or other mount) ignores the server moving it, so Region Guard put the boat back on the server while the player's game kept it past the edge, and the next move from the player was accepted from there. The player's game is now told where the boat is, as Minecraft does for a vehicle that moved wrongly. The cause behind every "put back" not holding: Minecraft puts the server's copy of a player back where they stood at the start of their tick right after it, so a player moved by Region Guard stood outside again on the server until their game answered, and with a ping above one tick the push-back repeated every tick. Region Guard now makes the new spot the tick's starting point. This also steadies the push-back at a region's entry rule.
- **Nothing outside the border can be broken any more, by any tool (B26).** Breaking, placing and the rest of the build family outside the border are refused for everyone but admins with bypass on and server operators who are not on BSP Core's admin list, whatever the regions allow. The Mining Gadget asks first for every block it lasers, so it now stops at the edge. **Just Hammers** breaks the blocks around the one you mine without Forge's break event, so its extra blocks got past every region and the border; they now follow `block-break` and the border too (new mixin switch `mixins.playerBreaks`, on by default).
- **Teleports that would land outside the border are refused (B27),** wherever they start. One rule covers every teleport that fires Forge's teleport event: Travel Anchors' Teleportation enchantment and Travel Staff (shift + right-click), ender pearls and chorus fruit. A teleport from a mod that fires no event, and `/tp` or `/spreadplayers` to outside (their event doesn't say which world they land in), are caught by the border, which now puts the player just inside for good (B25). Edge travel to another server is unchanged. Server side only; no protocol change.

### Added (2026-11-08, edge links on the API: BSP Teleport request TR6)
- **API 9: `regions().edgeWorlds()`** lists every world on the network that has a border or edge links, this server's own included, as the records `EdgeWorld` (server, world, border, links) and `EdgeTarget` (server, world, side). Sides are the plain words `north`, `east`, `south` and `west`. Each link is listed once, on the world whose admin made it. Other servers' worlds come from the copy Region Guard already keeps for edge travel (read every 5 minutes and when a link or border changes), so the call never waits on the database. It is empty when shared storage is off. Read only. BSP Teleport's MAP tab will use it to draw the worlds as a grid. No protocol change.

### Added (2026-11-05, plot owner flags: VISITORS, OWNERS and MEMBERS; D159 to D168)
- **Plots have separate flags for visitors, owners and members.** Before, a world default that denied building also stopped a plot's owner when the plot was left on inherit, and allowing it on the plot opened it to everyone. Now plots for sale, claims and open areas have three lists. VISITORS is the plot's ordinary flags and still inherits the world default. OWNERS is for the plot's owners: inherit there means owners may build. MEMBERS is for the members: the admin sets starting values and the owner changes them, except where the OWNERS list denies.
- **Admin screen:** VISITORS / OWNERS / MEMBERS buttons above the FLAGS tab's list. The hint says what inherit gives on each list. On VISITORS a gold **BUYER** chip per flag marks what the buyer may set; it replaces the typed list on the SALE tab.
- **Claim card:** the rules have VISITORS and MEMBERS buttons. MEMBERS shows what members may do; a flag the plot denies for owners is faded and can't be changed.
- **Commands:** `/rg flag <plot> <flag> <value> owners` (or `members`, `visitors`); `/claim flag <claim> <flag> <value> members` for owners.
- Player flags with three values: the build flags plus item drop and pickup, ender pearls and chorus fruit. PvP, fire, mobs, explosions, weather and messages keep one value.
- Copying a plot copies all three lists; giving a plot back resets members to the admin's starting values.
- **Existing plots keep their behaviour:** a build-flag deny on a plot (its own, or from a parent region without lists) is also put in its OWNERS list, except a claim's own deny on a flag its buyer could set. This runs once per region, also for plots arriving from the shared database or a wipe backup, and the result is written back to the database.
- The owner's choices for members come before the admin's starting values; a region at the plot's priority that denies a flag still stops owners; setting a claim back to a plot for sale resets the member choices; list values take yes/no/on/off like other flags.

### Fixed (2026-11-05, B24: tags on the admin BANNED tab; D158)
- **A banned tag or whole mod now shows what it covers on the admin BANNED tab.** A datapack tag such as `#bsp:sanctuary_bans` took a single slot marked "#", so its items were nowhere on the screen, and the block browser left them unmarked. Each tag and whole mod now has a wide line at the top of the grid with its name, how many items it covers, and **OPEN**, which shows those items in the grid (read-only) under **< BACK**. The card names the tag an item belongs to. Its rules and REMOVE still apply to the whole tag.
- **The block browser marks covered items:** a dashed frame in the rule's colour and a "#" (tag) or "*" (whole mod).
- **Add a tag from the screen:** type it in the field under BAN WHOLE MOD (`#bsp:sanctuary_bans`, the `#` is optional) and press Enter. It is banned with the rule on the bar. A tag that isn't loaded is refused with a message. In an opened tag the search box narrows its items, the wheel moves three rows, and Esc goes back to the entries. Client side only; no protocol change.

### Added (2026-11-05, the rank needed on entry refusal; D149 to D157)
- **A player kept out by a region's ranks is told which rank they need,** in the middle of the screen like `/title`. A rank on a BSP-RankUp ladder is named with where they stand: "You need Knight to enter" over "You are Squire: 200 more points." or "You are Peasant, 2 ranks to go.". With several ladders the ladder is named. Ranks on no ladder: "You need to be VIP to enter". Without BSP-RankUp the LuckPerms group names are used.
- **A player above a listed rank on a ladder now gets in** even when the LuckPerms groups don't inherit, so a region only needs its lowest rank listed.
- A region's own `entry-deny-message` still wins; `{rank}` in it is replaced by the rank needed. Entry refusals (entry deny, ranks, and acting on a kept-out region from outside) all show as a title now; exit refusals stay on the action bar.
- Fixed: rank refusals always showed the general "You are not allowed in there." because the flag's default text counted as the region's own message (B23). Server side only; no protocol change.

### Added (2026-11-05, OFFICE PLOTS: choose which plots a Land Office lists; D140 to D148)
- **Admins can choose which plots each Land Office lists.** Sneak and right-click a Land Office with the Region Wand (or use the Land Office's ADMIN key once BSP Core adds it) to open **OFFICE PLOTS**. EVERY PLOT lists every plot for sale in the world, as before; CHOSEN lists the plots ticked there and every plot in the sale groups ticked there. The first tick switches an office to CHOSEN.
- **Sale groups.** Put a plot in a group (for example "market") on the PLOTS tab, or with `/rg flag <plot> sale-group market`; tick groups on the GROUPS tab. Several offices can list the same group.
- A copy of a ticked plot made on the region map is ticked at the same offices and keeps its group; a renamed plot stays ticked. A broken Land Office forgets its list. Open areas are chosen like plots.
- **API 8:** `claims().plotsForSale(level, office)`, `claims().openAreas(level, office)`, `claims().listedAt(level, office, id)` and `api.client.OfficePlotsView.open(office)`. Until BSP Core uses them (request RG-C15), every Land Office still lists every plot.

### Added (2026-11-05, BANNED HERE: players can see what is banned; D133 to D139)
- **A BANNED button in the inventory.** While you stand where blocks or items are banned, a BANNED button shows in the top left of the survival and creative inventory, beside BSP Core's TEAM and KITS buttons and in their look. It opens **BANNED HERE**: every banned item in one grid grouped by mod, a search like JEI's (`@mekanism`), chips that show one rule at a time with counts (PLACE, USE, BREAK, BRING IN), and a card with the rules for the item under the mouse. Tags and whole mods are shown as their items. Players can turn the button off with `ui.bannedButton = false` in `config/bsp_region_guard-client.toml`.
- **After buying a plot,** the "you bought it" pop-up says how many blocks and items are banned there and has a BANNED HERE button.
- **`/claim banned`** opens the list for where you stand; `/claim banned <plot>` for a plot.
- **API 7: `api.client.BannedListView`** (`open`, `count`), so BSP Core's Land Office can show a plot's bans before buying (request RG-C12).

### Fixed (2026-11-02, B21 and B22: acting on a region from outside)
- **A player kept out of a region can no longer act on it from outside.** Entry and rank rules were only checked when a player walked in, so a player held at a ranked mine's edge could still dig it from the rim, from above, or from the shell around it, and place blocks, open chests and use doors the same way. Every building action now follows the same rule as walking in: breaking, placing, chests, doors and buttons, beds, riding, lighters, boats and minecarts, trampling, item frames, anvils, dripleaf and hurting animals. Entry deny or a missing rank refuses them with the entry message; members and admins with bypass still act. This applies to every region, not only mines. Server side only.

### Fixed (2026-10-31, B18 to B20: mines and ranks)
- **Ticking a rank on the RANKS tab now keeps other ranks out (B20).** The tab saved to a list the entry check never read, so on every region it did nothing; only `/rg flag <id> allowed-ranks` worked. The tab now sets the `allowed-ranks` flag. **Ranks already ticked on a region start to count after this update:** look over the RANKS tab of your regions before you restart. The region map's card has a RANKS button in REGION and MINE mode, and ACCESS in MINE mode too.
- **A mine with a long block list no longer goes blank (B18).** A list over 256 characters (about 8 to 12 blocks) saved, but the server then failed to send that region to the screen. MINE FILL opened empty, and the RANKS, FLAGS, ACCESS and other tabs of that mine showed nothing, while resets still used the right blocks. The limit is now far above what a mine can reach, for banned block lists too. The MINE FILL window also asks the server afresh each time it opens.
- **A mine set to another type keeps its settings (B19).** They were always kept on the server, but the MINE tab showed only "Not a mine". It now says they are kept and how many blocks there are, and MAKE THIS A MINE brings them back. The timer starts afresh, so a reset that fell due meanwhile does not fire at once.
- **The MINE type button makes a working mine (B19).** On the INFO tab and the region map it only changed the type; it now also allows breaking and refuses placing, as MAKE THIS A MINE does.

### Changed (2026-10-28, T14: network passwords no longer reach players; D126 to D129)
- **The shared storage's connection moved to its own file, `config/bsp_region_guard-network.toml`.** Forge sends every server config file to each player at login, so the database and Redis passwords in `bsp_region_guard-server.toml` reached every player who joined. The new file is a common config and is never sent. It holds `[database]` host, port, database, user, password, tablePrefix and `[redis]` host, port, username, password. `storage.mode`, `storage.serverId`, `pollSeconds`, `syncMineResets`, `storage.redis.enabled`, `channel` and `safetyPollSeconds` stay in the server config.
- **The move happens by itself** at the first start, before shared storage connects: each old value moves (a value already in the new file is kept), the old key stays in the server config empty with a note, and the log names the keys that moved, never a value. `RegionGuardApi.serverId()` is unchanged.
- **After updating, change the database and Redis passwords**, remove them from any `defaultconfigs/` copy, and never ship `config/*-network.toml` in a client pack.

### Fixed (2026-10-27, B17: missing ranks on the RANKS tab)
- The RANKS tab showed at most 18 LuckPerms groups (six rows of three), so on a server with more groups the rest (in the owner's case everything after `titan_slayer`: vanguard, wanderer, warden, warlord...) never appeared. It now fills as many rows and columns as the pane has room for, the mouse wheel scrolls through the rest, and a line says how many more there are.

## [0.6.0] - 2026-10-25

Plot markers and the PLOT LOOK window, the teleport offer after buying, the MINE FILL window, region outlines only with the wand, renaming that changes the id, and lighter drawing. **Network protocol 9:** servers and players need this version together. **Needs BSP-Core 1.4.6 or newer** (was 1.4.3); Region Guard now builds against 1.4.6. The API is unchanged (version 6).

### Added (2026-10-25, mine fill window: D115 to D119)
- **MINE FILL window** (EDIT FILL on the MINE tab, or on the region map's card in MINE mode): the mine's blocks on the left, each with a percentage box (one decimal, so 0.5% diamond works) and the mine's **total** under them; a creative-style block browser on the right (the creative tabs with blocks, search, `@mod`), blocks already in the mine marked in gold. Click a block to add it.
- **REST:** one block can be marked to fill whatever share is left; it is the mine's base, and the others grow as veins. The first block added to an empty mine is REST. Without a REST block the biggest share is the base, as before.
- **SAVE** only when the total is 100%; the window says how much is left or too much. Existing mines open with their weights turned into percentages. Up to 24 blocks.
- The MINE tab shows each block's share with one decimal and marks the REST block. Blocks are no longer typed in by name there (`/rg mine add` still works).

### Changed (2026-10-25, region outlines: D120 to D124)
- **Region outlines show while you hold the Region Wand** (either hand) and go away when you put it down; the gold outline of a selection too. The region key (B) still shows them without the wand and now **starts off for everyone**. Plots for sale keep showing to everyone with their markers. Players holding the plot tool see their own claims.

### Fixed (2026-10-25, B16: renaming changes the id too)
- Renaming a region (INFO tab, the region map's card, or `/rg rename`) only changed its display name, so the old id stayed taken ("a region named 'mine-i' already exists"). A rename now changes the id as well: the name "Mine-II" gives the id `mine-ii`, "Tadana Plot 1" gives `tadana_plot_1` (lower case, spaces as `_`, only letters, digits, `_` and `-`). Everything the region holds comes along; regions whose parent it was follow it; a mine's `_shell` is renamed with it; the region map's undo steps and a plot's backup files follow the new id; shared storage drops the old id and writes the new one. A name whose id is already taken is refused. The world default keeps its id. The screen and the map stay on the renamed region.

### Fixed (2026-10-25, B15: names in the region list)
- The admin screen's region list showed each region's id, so a name set on the INFO tab (for example "Tadana Plot 1" for `tadana`) never showed there. The list now shows the name (the id until one is set); the id stays in the header above the tabs, and search finds either.

### Fixed (2026-10-25, B14: buttons that seemed to do nothing)
- The admin screen's buttons (RESET NOW, MOVE SPAWN, INTERVAL, RESIZE SHELL on the MINE tab, and every other one) worked, but the server's answer went to the action bar, which is hidden behind an open screen. Every button now lights up for a moment when clicked, and the answer shows in the screen's bottom line for six seconds (teal when it worked, red when it was refused). With no screen open it still goes to the action bar.

### Added (2026-10-23, plot markers: D105 to D114)
- **How plots for sale look in the world.** Every plot for sale and open area shows to every player in its own colour, with a marker over its middle carrying its name, until it is bought; then it disappears (the owner can still show their claim with the region key).
  - Markers: **arrow** (a big downward arrow at 20% with the name above, bobbing), **orbit sphere** (the name's letters circling a glassy sphere), **spire beacon** (a pulsing beam with a turning crystal), **for sale sign** (FOR SALE, the name and the price), or **outline only**. New plots start with the gold arrow.
  - Settings: colour (eight colours or any hex), marker size and name size (0.5x to 3x), height above the ground in the plot's middle (kept below the plot's top). Markers show within 96 blocks.
  - Set in the new **PLOT LOOK** window (LOOK on the SALE tab, or on the region map's plot card in PLOT mode) with a preview that turns, or `/rg look <id> [marker|colour|size|namesize|height] <value>`.
  - A copied plot takes the look and shows its own name.
- **Teleport after buying** (D113): after buying a plot at a Land Office (or an outlined plot), a pop-up offers TELEPORT (to the ground in the plot's middle, or its teleport point) or STAY.

### Changed (2026-10-23)
- While an admin looks at another server's regions, the world drawing keeps showing this server's regions.
- **Less work per frame** (review 2026-10-23): regions out of view are skipped; boxes are drawn in one batch for all faces and one for all edges (was two or three draws per region); a region's box is built once per list, not every frame; the sphere's shape is worked out once.
- **The region map's terrain** is drawn as one picture per 8 by 8 chunks (was one draw per chunk, about two thousand a frame at the widest zoom). A picture is repainted only where new chunk colours arrive, and pictures far out of sight are let go after 300.
- **Fewer packets:** a change to regions now sends each player in that world one fresh list at the end of the tick, however many regions changed in it.

### Fixed (2026-10-24, B13: stuck in RESHAPE)
- On the region map, RESHAPE could not be left: Esc dropped the pending shape, but the bar started the same reshape again on the next frame, so Esc never reached closing the map. The reshape bar now has **CANCEL** (also while folded), and Esc while reshaping goes back to PICK; a second Esc closes the map as before.

### Fixed (2026-10-23, review before release)
- A plot's faint box hid its own marker from outside the plot (the faces were drawn first and blocked it). Markers are drawn first now.
- The for sale sign's lines ran into each other at name size 2 and above; the board grows with the name size. Sphere letters ran together when the name size was larger than the marker size.
- The PLOT LOOK preview lost its lines with Fabulous graphics; it now draws them on the screen itself.
- Text that ran out of its box: the SALE tab's BUYER MAY SET line (now cut with "..."), the PLOT LOOK title and hint, the bought pop-up's question (now wrapped), the BORDER tab's server name and centre, long names on the sign, and VERTICAL FILL on the region map's card. A priority of three digits no longer runs into its "-" button. "1 blocks" reads "1 block".

## [0.5.0] - 2026-10-23

Plots in PvP worlds, plot limits per region, and plots priced in Shatter Coins. **Needs BSP-Core 1.4.3 or newer** (was 1.1.0): coins go through BSP-Core's new `api.BspCoins` (request RG-C9); Region Guard now builds against BSP-Core 1.4.3. API version 6. Network protocol unchanged (7).

### Fixed (2026-10-23, B12: map terrain after a server switch)
- After moving to another server through the proxy, the region map kept drawing the previous server's terrain for worlds with the same name (every server has an overworld). The map's tiles now belong to one server: they are dropped when the client's world changes, on login and on logout (`client/MapTileCache`, `ClientSetup`).

### Fixed (2026-10-23, B11: plots in PvP worlds)
- A world counted as a PvP world for plots whenever BSP Core allows Shatter Totems there, even with `pvp` denied on its world default. Now a world default with **`pvp` deny counts as not PvP for plots** (D93). The totem rule is unchanged: raiders are still not stopped near another player's totem (D94).
- The refusal now says why the world counts as a PvP world and how to allow plots.

### Added (2026-10-23)
- **Plot limits per region** (D100 to D102): any region can limit how many plots one player may own inside it (by ground, x and z), with **Plots per player inside** on its SALE tab or `/rg plotlimit <id> <n|none>`. The world default's limit (MAX on its BORDER tab's PLOTS HERE card, or `/rg plotlimit __global__ <n>`) takes the place of `claims.maxPerPlayer`; rank limits can still raise it. Every limit must pass.
- **Shatter Coin prices** (D95 to D98): `claims.currency = coins` (server config) makes plots cost coins of one tier from the player's inventory, any tiers adding up to the value, with change. The tier is set per plot or open area (tier chips on the SALE tab, `/rg cointier <id> <tier|default>`), else `claims.coinTier` (copper). Giving a plot up pays half back in coins (at the next login if offline). Claims keep what they cost in each currency. **API 6:** `claims().paysInCoins()`, `claims().priceText(...)`. BSP-Core 1.4.3's Land Office shows coin prices (RG-C9).
- **Plots in a PvP world, per world** (D92): ALLOW, REFUSE or CONFIG on a new PLOTS HERE card on the world default's BORDER tab, or `/rg claims pvp allow|deny|default` (no argument: shows the current rule and why). CONFIG follows `claims.allowInPvpWorlds`. The setting is stored on the world default, so it is mirrored with it.

## [0.4.0] - 2026-10-23

The region map: one map that makes, reshapes and manages every region, plot and mine; regions made without the wand; size editing and vertical fill. Network protocol 7: servers and players need this version together. The API is unchanged (version 5).

### Added (2026-10-22, region size and corners: B6, B7)
- **Regions without corners** (owner decisions D71 to D79): **+ NEW** with no wand selection, `/rg define <id>` or the new alias `/rg create <id>` without one, makes a region that protects nothing and applies nowhere until it has corners.
  - It shows NO CORNERS in the list and "no corners yet" in `/rg list` and `/rg info`.
  - Flags, owners, members, ranks and the name can be set beforehand. Teleport, sale, open for buying, mine, other types and SELECT refuse until it has corners.
  - It is saved with a one-block box far below the world, so an older Region Guard on another server reads it as a tiny region, never as the world default.
- **Corners on the plot map:** + NEW without a selection, or SET CORNERS ON MAP on the INFO tab, opens the plot map in corner mode.
  - Click the first and second corner; a drag still pans. SNAP lands a corner just outside a neighbour's side.
  - The height is the whole world unless the corner bar's two height fields say otherwise.
  - Protected regions and mines show as grey dotted outlines.
  - CONFIRM sets the corners and goes back to the admin screen; CANCEL or Esc changes nothing. UNDO and REDO cover it.
  - Plots, claims and open areas keep to the overlap rule (D59).
- **Size editing on the INFO tab:** the corners are six fields (Enter saves, Esc puts them back), with VERTICAL FILL, SET CORNERS ON MAP and USE WAND SELECTION (which replaces REDEFINE under the tabs).
- **Vertical fill:** from the world's lowest block to its highest buildable block (-64 to 319 in the Overworld). VERTICAL FILL on the INFO tab; `/rg vfill <id>` for a region, `/rg vfill` for your wand selection.
- **Typed corners:** `/rg redefine <id> <x1 y1 z1> <x2 y2 z2>` (`~` works). Heights outside the world are refused.
- Seven GameTests (98 at the time).

### Changed (2026-10-22, screens; D80, mock-up option A)
- **The admin screen fills the window** and is drawn at 80% of `ui.scale`. The region list shows as many rows as fit; the MAP tab's map and the FLAGS list grow with the pane.
- **The plot map's cards are drawn at 80%:**
  - UNDO and REDO sit in the world card at the top right, so they no longer overlap the other cards.
  - The picked plot's card and the toolbar under a copied or moved plot fold to one line with ▾ / ▸; the PLOTS card uses the same button.
  - The toolbar has a title line (COPY OF ..., MOVING ...).

### Added (2026-10-23, the region map: one map that edits everything; D82 to D91, mock-up option A)
- **One map for everything.** The plot map is now the region map. The admin screen's **MAP** button (formerly PLOT MAP) opens it centred on the selected region, and so do `/rg map` and `/rg plotmap`. On this server the admin screen's small MAP tab is gone; it still shows while you look at another server's regions.
- **One top bar:**
  - **REGION, PLOT, MINE modes.** Each mode shows its own kind of region and dims the rest, which can't be picked. REGION shows everything.
  - **PICK, DRAW, RESHAPE tools.**
  - In MINE mode, **RESET** and **SHELL** (5 blocks) for the picked mine.
  - The world switcher, UNDO and REDO.
- **DRAW:** drag a box, or click two corners. A card then makes a protected region, a plot for sale (with its price) or a mine, depending on the mode, with an id, a priority and a height. A new mine starts 16 blocks below your feet rather than the whole height.
- **RESHAPE:** drag the eight handles on the picked region's sides and corners, set the height in the bar, then DONE.
- **Panning:** hold **SPACE** and drag, or drag with the right button, in every mode, so you can click one corner, pan, and click the second.
- **The card:**
  - Every mode: the name (Enter saves) and priority.
  - REGION mode: the type.
  - PLOT mode: copy, lock and backups.
  - Buttons open the region's FLAGS, ACCESS, TELEPORT, INFO, SALE or MINE tab in the admin screen; Esc there brings the map back.
  - VERTICAL FILL, RESHAPE and **DELETE** (click twice).
- **UNDO and REDO** now also cover regions drawn and deleted on the map. Undoing a delete brings the region back with its flags, owners and everything else.
- Three GameTests (103 in all). Network protocol 7 (unchanged since 2026-10-22).

### Changed (2026-10-22, every region on the plot map; B10, D81)
- **The plot map lists and draws every region**, not only plots. Protected areas show in teal and mines in gold, as outlines. The list card is now called REGIONS and has PROT and MINE filters.
- **SET CORNERS ON MAP** is on every card. It starts corner mode for that region and stays on the map afterwards. A region that already has corners keeps its height until it's changed.
- Copying, moving, locking and backups stay for plots. One GameTest (100 in all).

### Fixed (2026-10-22)
- Corners clicked on the plot map could land a block or two off (B9). SNAP was on and pulled a corner to just outside any side within two blocks, including the region's own old box, which is hard to see when blocks are small. In corner mode SNAP is now off at first and never uses the region itself. A white frame marks the block a click will use at every zoom, and the corner bar shows the corners' x and z. One GameTest (99 in all).
- After a region changed size, it stayed listed under the ground it used to cover. Lookups still checked the box, so nothing was protected wrongly, but quick checks were slower there. It is now listed only where it is.
- The BORDER tab could miss other servers' worlds on a network with many worlds (B5): it read at most 50 entries, and each server listed the others in a different order, so a world one server offered could be missing on another. Now only worlds with a border (the only ones that can be linked) are sent, all of them, in the same order everywhere. One GameTest (91 in all).

## [0.3.0] - 2026-10-20

The plot map: copy, move, back up and find plots on a full-window map. Network protocol 6: servers and players need this version together.

### Fixed (2026-10-20)
- The plot map's PLOTS card drew its filter buttons over the search box; they now sit below it.

### Added (2026-10-20, moving a plot's blocks)
- **MOVE BLOCKS / COPY BLOCKS** on the plot map's toolbar (owner decisions D67 to D70). A plot's blocks travel with it when it is moved or pasted:
  - **What goes:** chest contents, signs and other block entities, plus item frames, armour stands, paintings and animals. Blocks turn with a turned plot.
  - **Batches:** large plots move a little each tick against a time budget, with a progress line. Players standing inside go along.
  - **The old spot** is rebuilt as natural ground from the world's generator: its shape, water and caves, with the biome's grass, sand, deepslate and bedrock. Trees, ores and structures don't regrow.
  - **Backups first:** both spots are saved to `world/bsp_region_guard/backups/plots/` before anything is overwritten, and UNDO puts both back from them.
  - Copying a plot with its blocks copies chest contents too.
- **BACKUP and BACKUPS on a plot's card:** save a plot's blocks at any time, list its backups, and click one twice to restore it. By command: `/rg plot backup <plot>`, `/rg plot backups <plot>`, `/rg plot restore <file>`.
- Two GameTests (89 in all).

### Added (2026-10-20, the plot map screen)
- **The plot map** (owner decisions D57 to D66, mock-up option B): `/rg plotmap` or PLOT MAP under the admin screen's region list.
- **The map:** the whole window is a map of the world, from one pixel a block up to 16 with a block grid and the x/z under the cursor. It shows plots for sale, claims and open areas.
- **Finding plots:** a folding PLOTS card searches and filters them; click one to snap to it.
- **Copying:** the picked plot's card has COPY. The copy follows the mouse until a click drops it, then drags.
- **Moving:** the card's UNLOCK lets the plot move the same way; cancelling locks it again.
- **The toolbar under a copy or moved plot:** the copy's name, priority, height ▲/▼, ROTATE (or R), SNAP (lines edges up with neighbours; SHIFT flips it), CONFIRM and CANCEL. It shows red with the reason where it would partly overlap a plot or needs a higher priority.
- **Claims someone owns** ask before they move.
- **UNDO and REDO** take back or redo the last 15 actions.
- **Other worlds** can be viewed with the world switch (gold frame, read-only); only the world you stand in can be edited.
- One GameTest (87 in all). Network protocol 6.

### Added (2026-10-20, plot map terrain)
- The plot map's terrain (D61): the server colours chunks as a Minecraft map would (top block, shaded by slope, water by depth), answering loaded chunks at once and loading finished chunks from disk a few per tick. Ground that was never generated comes back empty and is never generated. Colours are cached per world and refreshed on request. Admins only. Network protocol 6. Two GameTests (86 in all).

### Added (2026-10-20, plot map, server side)
- The groundwork for the plot map (owner decisions D57 to D65): copying a plot to a new plot for sale (size, height span, flags and banned blocks, the buyer's allowed flags, price, messages, triggers and priority; never owners or members; turned 90 degrees if wanted; teleport and respawn points move with it), moving a plot once unlocked (plots are locked until an admin unlocks them, and lock again after a move; a claim someone owns moves only after the admin confirms), the nesting rule (a plot may sit wholly inside a plot, claim or open area of lower priority; never partly overlap one or cover one), and undo/redo of each admin's last 15 pastes and moves. Admins only, in the world they stand in. The map screen follows. Four GameTests (84 in all).

## [0.2.0] - 2026-10-19

Banned blocks per region. Built against BSP Core 1.3.0 (requires 1.1.0 or newer). Network protocol 5: servers and players need this version together.

### Fixed (2026-10-19)
- The banned blocks editor's two hints beside BAN WHOLE MOD ran off the right edge of the screen; they now wrap in the space beside the button.

### Added (2026-10-19, banned items pop-up)
- A player turned away for carrying banned things now gets a **window** ("YOU CAN'T BRING THESE INTO SPAWN") showing a picture and the name of each banned thing they carry and where it is ("x 12", "in Shulker Box"), with "Remove them from your inventory to enter." and an OK button. Up to six are shown, the rest counted. It opens at most every 5 seconds; the action-bar line still shows each time. The same window opens when someone holding a banned item is moved out from inside. Network protocol 5 (players need the new jar). One GameTest (80 in all).

### Added (2026-10-19, banned blocks screen)
- **BANNED** tab in the admin screen opens the **banned blocks editor** (owner decision D56, mock-up option C). On the left is a grid of the region's banned blocks; on the right, Minecraft's creative tabs with a search box (`@mod` shows one mod's blocks, as in JEI; `@mod words` narrows it).
- **Using it:**
  - Pick a rule on the bar (PLACE, USE, BREAK, CARRY), then drag blocks into the grid, or shift-click them.
  - Right-click a banned block to step through its rules, or hover it for its four switches.
  - Drag it back, or press x, to allow it again.
  - BAN WHOLE MOD bans every block of the last block you pointed at.
- **Saving:** every change is saved as the region's `deny-*` lists at once.
- The tab row narrows its spacing so nine tabs fit. Two GameTests (79 in all).

### Added (2026-10-18, banned blocks, server side)
- **Banned blocks per region** (owner decisions D51 to D56). Four list flags: `deny-place`, `deny-use`, `deny-break` and `deny-carry`. Entries are ids, whole mods (`@create` or `create:*`) or tags (`#minecraft:beds`). They apply to owners and members too; only admins with bypass pass. The lists add up across overlapping regions and parents.
- `deny-carry` keeps a block or item out of the region entirely: players carrying one (anywhere in their inventory, Curios slots, or inside carried shulker boxes, bundles and backpacks) are put back at the edge, refused by `teleport-in`, can't pick one up inside, can't take one out of any container inside (the ender chest included; new mixin group `containers`), and are moved out if found inside holding one.
- Built against BSP Core 1.3.0 (still requires 1.1.0 or newer). Six GameTests (77 in all). The BANNED BLOCKS screen and the player's pop-up follow.

## [0.1.0] - 2026-10-18

First release on CurseForge.

### Changed (2026-10-17, from the network test)
- **The screens are drawn twice as big** (the admin screen, the claim screen and the travel window): a new client setting, `ui.scale` in `config/bsp_region_guard-client.toml` (default 2, from 1 to 4). A screen that would not fit the window at that size is drawn as large as fits, never smaller than before. One GameTest for the sizing rule.

### Fixed (2026-10-17, landing after edge travel)
- **Travellers across a linked edge sometimes landed underground** (B4): when the top of the column was not plain standing ground (a tree trunk capped by leaves, water, lava), the landing search fell back to the height the player left the other server at and could pick a cave. Arrivals now always land on the ground open to the sky: the top of the column (through grass, flowers and thin snow) when it is solid and safe, otherwise the nearest such column within 12 blocks (kept clear of the edge), and with no dry ground near (open sea) the water's surface. Worlds with a ceiling keep the old search. One GameTest (71 in all).

### Fixed (2026-10-17, from the first network test)
- **A linked edge never asked whether to travel in the Overworld** (B1): the question came only once a player was past the edge, but Minecraft's own wall (which Region Guard sets in the Overworld) stops everyone just inside it. The question now comes within a block of a linked edge, and admins with bypass on are asked too. Two GameTests (69 in all).
- The BORDER tab showed the centre as "around 0.0d, 0.0d" and other numbers from region data with NBT suffixes (B2); the screen now gets plain numbers.

### Added (2026-10-15, server name on the API)
- API version 5: `RegionGuardApi.get().serverId()` gives this server's `storage.serverId` (also when shared storage is off), so BSP Teleport can check it against its own server name without reading Region Guard's config by reflection (BSP Teleport's TR4). One GameTest (67 in all).

### Changed (2026-10-15, BSP Core 1.1.0)
- Built against **BSP Core 1.1.0** and now requires it (`[1.1.0,)`): earlier 1.0.1 builds may lack the totem calls added for Region Guard (RG-C5). Nothing else changes; `tools/setup_test_server.sh` picks up the new version from `gradle.properties`.

### Changed (2026-10-15, BSP Core 1.0.1 Land Office)
- Finishing a wand outline opens **BSP Core's Land Office** with that ground drawn and priced (for players in worlds where claims are allowed; not for BSP Core admins with bypass on, who draw regions with the same wand). The claim screen's ENLARGE opens it too. Players now buy and enlarge only there: `/claim buy` and `/claim enlarge` tell them so; admins keep both (owner decisions D46, D47).
- API version 4: `claims().selection(player)`, `claims().claimsNear(level, area)` (claims, plots for sale and open areas touching some ground, with owner name and bounds), and `bounds()` on `ClaimPurchasedEvent` and `ClaimAbandonedEvent` (BSP Core's CR-1 to CR-4).
- The remaining totem lookups go through BSP Core's api (`BspTotems.allPlaced`, `stealRadius`, `isTotem`, `thiefAt`, RG-C5). BSP Core's full jar now starts on Mohist (RG-C4, verified); `CORE_JAR=full tools/setup_test_server.sh` uses it.
- One GameTest (66 in all).

### Added (2026-10-15, claim wipe in the screen)
- The admin screen can wipe a world's claims (owner decision D45, mock-up option C): with the CLAIM filter on and the search empty, a red WIPE ALL N CLAIMS sits under the region list (N counts every claim in the world). It turns the right pane into the confirmation: what goes (every claim, bought plots included), the one-time code in large figures, a box to type it back, the seconds left, the server's answer, and the backups with RESTORE. The same rules as `/rg claims wipe` apply (BSP Core admins only, code within a minute, backup first, admins told). Network protocol 4. One GameTest (65 in all); both wipe tests now run in their own batches, since a wipe removes every claim in the test world.

### Changed (2026-10-15, server switcher)
- The admin screen's header has a **server picker** ("SERVER < survival-2 > 2 of 5") when shared storage is on (owner decision D44, mock-up option C). Picking another server swaps the region list and the map to that server's regions in this world, in their own colours, read from the shared storage. While looking the screen is **read-only**: gold frame, READ-ONLY in the header, only MAP, FLAGS and INFO, no editing controls, a BACK TO button; the server also refuses every edit from that screen, so a region id both servers use cannot be changed here by mistake. "+ THIS SERVER" on the map lays this server's regions underneath in grey. Region changes on this server do not pull the admin out of the view; changing world, BACK, Esc or reopening the screen does. This replaces the all-at-once OTHER SERVERS overlay. Network protocol 3. One GameTest (64 in all).

### Added (2026-10-15, tab completion)
- `/rg trigger add <region> <cause> <destination>` completes the destination word by word: for a timer the seconds first (10, 30, 60, 300), then `here`, this server's worlds (with and without `minecraft:`) and the other servers' worlds as `server/world` (from the shared storage), then your own x y z, then nothing (the rest is the message). One GameTest (63 in all).

### Changed (2026-10-15, screen text)
- All text on the admin screen, the claim screen and the edge travel pop-up (and the show-regions key message) now comes from the language file, `assets/bsp_region_guard/lang/en_us.json`, under `gui.bsp_region_guard.*`: 252 keys, with `%s` for filled-in values and `.one` / `.many` forms for counts ("1 owner", "2 owners"). The file is written by `tools/gen_assets.py` (table `GUI`); a translation is another `xx_xx.json` with the same keys. `tools/check_lang.py` checks that every key the screens use exists, that texts given values have `%s`, and that no stray `%` would break a text. Flag names, flag hints and messages sent by the server are still English.

### Added (2026-10-15, edge links)
- **Edge links between servers** (owner decisions D40 to D42): an edge of a world's border leads to an edge of a world on another server. A player who walks into a linked edge gets a window: TRAVEL hands them to BSP Teleport (a `RegionTriggerEvent` with the new cause `EDGE`, API version 3) to arrive at the same fraction along the other edge, 16 blocks inside, and the arriving server moves them onto standing ground; STAY pushes them back and they are not asked again until they leave the warning band. Links are stored on the world default of the server where they were made and work both ways because every server reads the others' world defaults from the shared storage (at start, every 5 minutes, on any border or link change, and when the BORDER tab opens). Unlinking from either side works.
- Admin screen: the world default has a **BORDER** tab (the compass layout chosen from the mock-ups): the border with CHANGE, and a slot per edge showing where it leads or + LINK with a list of the other servers' worlds (matching edge first). SALE and MINE are hidden for the world default, which can be neither.
- Commands `/rg border links`, `/rg border link <side> <server> <world> <their side>`, `/rg border unlink <side>`. A warning at start when `storage.serverId` and BSP Teleport's server name differ (they must match). Network protocol 2.
- Five GameTests (62 in all): arrival geometry; a link made on another server works both ways and unlinks; the question is asked once per approach and TRAVEL goes to the teleport mod with the right destination; arrivals are put on standing ground; the BORDER tab's actions.

### Changed (2026-10-14, API)
- **API version 2.** `Cuboid` moved from `region` to `api`, `RegionQuery.Exemption` became `api.Exemption`, and the world border's shape is `api.Border`. New `regions().bounds(level, id)` and `regions().border(level)`. Every public type and method in `api` now has javadoc; `docs/API.md` lists what other mods may compile against (the `api` package and its events, plus the flag types in `flag`). Mods that only use `regions().allows`, `publish` and the events (BSP Teleport) need no change.

### Added (2026-10-14, world border)
- **World border per world** (owner decisions D36 to D39): `/rg border`, `/rg border set <width> [<centerX> <centerZ>]`, `/rg border off`. The border belongs to the world's global region, which every world now has from the start, and travels with it through the shared storage. Players are warned `border.warnDistance` (10) blocks before the edge (flag `border-warning`), put back where they stood when they step over it (flag `border-message`), and moved just inside onto standing room when found outside after a login, teleport, respawn or a smaller border; riders move with their mount. `teleport-in` and `set-home` answer no outside the border, so BSP Teleport refuses teleports and homes there. Admins with bypass on pass.
- In the Overworld, Minecraft's own border is set to match so the wall shows (`border.vanillaWall`); the other worlds' Minecraft border is then lifted, because Minecraft would copy the Overworld's size into them. Without a Region Guard border in the Overworld, Minecraft's border is left alone.
- Two GameTests (57 in all), in their own batch: warning, push-back, moving in from outside, refused teleports and homes, admin bypass; the Overworld wall follows and the Nether's is lifted.

### Changed (2026-10-14, later)
- The `/rg` commands and the admin screen now make every region edit through one shared class (`command/RegionEdits`), so each rule lives in one place. Rules that differed between the two now match:
  - `/rg sale <id> 0` takes a plot off sale (it used to leave it marked for sale with no price), and `/rg open <id> 0` closes an open area.
  - A price or cost of 0 from the SALE tab only reverts a plot for sale or an open area; it no longer turns a mine or other region into a plain protected one.
  - `/rg open` refuses an owned claim, like `/rg sale` did.
  - The screen can no longer change the world default's priority, and its mine settings (blocks, interval, spawn, reset) need a mine, as the commands did.
  - Messages are the commands' fuller sentences on both; the screen still stays quiet when a field edit works.
- One GameTest (55 in all) checks these shared rules.

### Added (2026-10-14)
- **Redis for cross-server messages** (owner decision D34; `storage.redis` section: `enabled`, `host`, `port`, `username`, `password`, `channel`, `safetyPollSeconds`). Mine resets, region triggers, BSP Teleport's landings and other `publish` calls now arrive within milliseconds. Region Guard has its own small Redis client (AUTH, PUBLISH, SUBSCRIBE, PING over a plain socket, for a local network); no library is bundled, so nothing can clash with Mohist or the other BSP mods. It reconnects by itself, waiting longer after each failure, and pings a quiet connection to notice a dead one.
- Every message also goes into the MySQL message table with a unique id (new column `uid`, added to existing tables on start); a server handles each id once, whichever copy arrives first. While Redis is connected the table is read only every `safetyPollSeconds` (30); while it is down, every `pollSeconds` as before. On stop, Redis's queue is sent before the database worker's.
- `/rg storage status` gains a Redis line (connected, receiving only, sending only or down; sent, received, not sent; last error). `docs/NETWORK.md` describes the four-machine setup.
- Three GameTests (54 in all) against an in-process fake Redis on a real socket: messages arrive before the table is written and the table copy is dropped; an outage falls back to the table and the link comes back by itself; a wrong password is reported.

### Changed (2026-10-12)
- **Claims are paid from the BSP Core bank** in Shatter Pieces, no longer with coins from the inventory (owner decision D31). Prices, costs per block and refunds are in pieces and are now `long`s. `ClaimService.purchasePlot`, `purchaseOpen` and `enlarge` answer through a callback, because on a network the bank answers after a database round trip: meanwhile the plot or outline is held for the buyer and the buyer cannot start a second purchase; if the plot changed before the money arrived, the money is paid straight back. `abandon` pays the refund into the owner's bank, also when an admin removes the claim of an offline player. The screens and commands say "pieces".
- Built against **BSP Core 1.0.1**; the BSP Core adapter now goes through BSP Core's `api` package (admins, coins, dimensions, bank, Anti Totem zones). A few calls still use BSP Core internals where the api has no equivalent yet (every placed totem, steal radius, the totem block, test helpers). `tools/setup_test_server.sh` copies the slim jar of the version in `gradle.properties`.
- BSP Core's Anti Totem zones count as well (owner decision D32): `teleport-in`, `teleport-out`, `set-home`, `totem-place` and `totem-drop` answer no where either a region or a BSP Core zone blocks them, so BSP Teleport and BSP Core need only ask Region Guard.

### Fixed (2026-10-12)
- A stopping server now sends everything the storage worker still has queued (up to 5 seconds) before closing the database, instead of interrupting it. Landing messages published during shutdown (BSP Teleport's SHUTDOWN trigger moves, its request TR2) used to be lost, so players reached the holding server at its default spot.

### Added (2026-10-12)
- Three GameTests (51 in all): queued messages are sent on stop; a BSP Core zone denies the matching flags; a charge in flight holds the plot, refuses a second purchase and pays back when the price changed.

### Added
- The TELEPORT tab now lists a region's triggers with a remove button and adds new ones (pick ENTER, EXIT, TIMER or SHUTDOWN, type the destination). The MAP tab's OTHER SERVERS button overlays other servers' regions from the shared storage in grey (read-only, prefixed with the server name).
- Region triggers: `/rg trigger add <region> <enter|exit|timer|shutdown> [<seconds>] <here | world x y z | server/world x y z> [message]`, `/rg trigger list|remove`. A trigger fires `RegionTriggerEvent` for the player; same-server destinations are carried out by Region Guard, cross-server ones are left to BSP Teleport (which cancels the event to take over) and are also published through the shared storage as kind `trigger`. Shutdown triggers fire for everyone inside when the server stops.
- The public API gained `regions()` (regions at a position, flag answers, flag registration, exemptions), `mines()` (is mine, reset, countdown) and `publish(...)`; see `docs/API.md`.
- One more GameTest (47 in all): an enter trigger moves the player, a cancelling listener takes it over, the API facade answers.
- Shared storage for several servers (`storage` section of the server config, `mode = mysql`): every region of this server is mirrored to MySQL under its `serverId` as it changes (removals leave tombstones); on start each world is reconciled with the database (newer rows replace, tombstones remove, unknown local regions are pushed); messages between servers travel through a table polled every `pollSeconds` and arrive as `RemoteMessageEvent`; a mine reset on one server resets the mine with the same id in the same world on the others (`syncMineResets`). No database driver is bundled: BSP Core's full jar provides one on Forge servers and Mohist ships its own. `/rg storage status|sync|servers`.
- Three more GameTests (46 in all) on an in-memory backend: push and tombstones, reconcile, messages between two servers with a synced mine reset.
- LuckPerms on Mohist: the bridge now also reaches the Bukkit edition of LuckPerms, found through Bukkit's plugin manager and used by reflection, so a Forge mod on a Mohist backend sees the same groups the plugins do. Verified on a local Mohist 1.20.1 server with LuckPerms Bukkit 5.5.87: `rg ranks` lists the groups. The startup log says which edition was reached.
- `/rg ranks [players]`: a console-friendly check of the LuckPerms bridge and a player's groups.

### Changed
- The world-rule patches no longer redirect block-setting calls (Mohist rewrites those for its Bukkit events, which made the server fail to start). Fire spread is cut at the ignite-odds check, fire burning at the burn method, lava fire at lava's random tick, ice and snow at the biome's freeze and snow checks, grass and mycelium at the propagate check, farmland drying at its random tick, Frost Walker at its entry, and natural regeneration through Forge's heal event marked by the food tick. Only `falling-blocks` still redirects a call and is skipped on Mohist.
- LuckPerms verified against the real LuckPerms Forge mod in the development server: groups are listed, a player's inherited groups resolve, rank-gated entry (`allowed-ranks`) and claim limits by rank (`claims.limitsByRank`) work. The jar is a dev-run-only dependency (`libs/`, not shipped); `tools/make_luckperms_dev_jar.py` explains how it is prepared. One GameTest (43 in all) covers it and skips itself when LuckPerms is absent.
- Automated mines. `/rg mine create <id>` turns a region into a mine (anyone may dig inside, nobody may place); `/rg mine add <id> <block> <weight>` builds the fill table, `/rg mine interval <id> <seconds>` sets the timer, `/rg mine spawn <id>` where players inside are moved on a reset, `/rg mine shell <id> <radius>` wraps the mine in a region where only the mine itself can be dug and nothing placed, `/rg mine reset <id>` and `/rg mine info <id>`. A reset moves the players inside out, replaces every block in the mine, lays the heaviest block everywhere and grows the others as veins from a new seed each time, and is written in batches (`mines.blocksPerTick`) so big mines do not freeze the server. Players within 48 blocks are warned at 60 and 10 seconds (`mines.warnSeconds`) and told when the reset happens. The MINE tab in the admin screen edits all of this and shows the countdown; `MineResetEvent` fires on the Forge bus.
- Four more GameTests (42 in all): fill proportions and vein clustering with a fresh layout per seed, reset with player relocation and scheduling, the shell rule, the timer.
- The player claim screen (`/claim gui`, or sneak and right-click with the plot tool): a map of the claim and its surroundings, members as chips with add and remove, the flags the owner may set as plain on/off switches worded as sentences ("strangers may open chests"; grey means follow the area's rule), message editing, PLOT TOOL, ENLARGE, TELEPORT and GIVE UP with a second click to confirm. Arrows step through a player's claims. With no claim it lists what is for sale.
- Admin plots carry their own list of flags the buyer may set (`/rg plotflags <id> <flags|default>`, or the SALE tab); open areas may too, and their plots inherit it. The config list is the default.
- A Shatter Totem cannot be placed in a claim whose rules could stop a steal (entry, exit, building, interaction, PvP off, invincibility, pearls), and such a rule cannot be set on a claim that already holds a totem.
- Two more GameTests (38 in all): the totem restriction and per-plot flag lists with the claim screen's server side.
- Land claims. Admins put a region up for sale at a fixed price (`/rg sale <id> <price>`, or the SALE tab) or open an area where players outline their own plot and pay per block of ground (`/rg open <id> <costPerBlock> [minSize] [maxSize]`). Players use `/claim list`, `/claim tool` (the wand), `/claim quote`, `/claim buy <plot or area>`, `/claim enlarge`, `/claim abandon`, `/claim add|remove <player>`, `/claim flag` (a config list of flags an owner may set) and `/claim here`. Rules: plots 5 to 64 blocks a side by default, full world height, never overlapping another claim; a limit of claims per world per player, raised by LuckPerms group (`claims.limitsByRank`); abandoning refunds half (`claims.abandonRefundPercent`), an admin plot goes back on sale at its old price, an outlined plot disappears; no claims in PvP worlds unless `claims.allowInPvpWorlds`. Money moves through BSP Core's wallet in the same server step as the claim.
- The claim API for BSP Core's shop screen: `RegionGuardApi.get().claims()` with listings, quotes, purchase, enlarge and abandon, each answering with a `ClaimResult`; `ClaimPurchasedEvent` and `ClaimAbandonedEvent` on the Forge bus. See `docs/API.md`.
- Wiping claims per world, with safeguards: `/rg claims wipe` reports what would go and gives a one-time code; `/rg claims wipe <code>` within a minute writes a backup under `<world>/bsp_region_guard/` and removes that world's claims only; `/rg claims backups` and `/rg claims restore <file>` put them back; BSP Core admins only; every admin online is told. `/rg claims list` shows the claims of the world.
- Three more GameTests (36 in all): buying and abandoning a plot, the open-area rules (size, overlap, limit, enlarge, refund), the wipe flow with backup and restore.
- Regions drawn in the world: wire-edged boxes with faint faces in the type's colour (turquoise protected, violet claims, gold mines and plots for sale) and the id floating above, within 256 blocks. Admins see every region; other players see their own claims and the plots for sale. The B key (configurable, "Show regions") toggles them. The wand selection is drawn the same way in gold, with both corners marked; the old particle outline is gone.
- Clients get the region list on login, after a world change or respawn, and whenever a region changes, so the drawing and an open screen stay current.
- One more GameTest (33 in all): players receive only their own claims and the plots for sale.
- The admin screen: `/rg gui`, or sneak and right-click with the Region Wand. The world's regions in a searchable, filterable list on the left; the selected region on the right with tabs MAP (a top-down map of the loaded terrain with every region drawn in its type's colour, click to select, double-click for FLAGS, wheel to zoom), FLAGS (every flag grouped by category with an inherit / allow / deny switch or an edit box, hints under the names, a "set only" filter), ACCESS (owners and members, add by name, remove), RANKS (LuckPerms groups as tick boxes, or typed), TELEPORT (teleport and respawn points set to where you stand, the message after teleport), INFO (name, type, priority steps, parent, bounds, version); SALE and MINE are placeholders for Phases 4 and 5. Buttons: new region from the wand selection, give wand, teleport, redefine from the selection, copy bounds to the selection, delete with a second click to confirm. Every change goes to the server at once; only operators and BSP Core admins may open it.
- Network channel `bsp_region_guard:main` with the list, detail and action packets.
- Flags carry a category and a one-line hint, used by the screen and the docs.
- Two more GameTests (32 in all): packet round trips and every screen action against the region store.
- The Shatter Totem rule: near another player's placed totem (within BSP Core's steal radius, or `totem.exemptRadius`) in a world where totems live, regions do not stop a raider: entry and exit, interaction, PvP and, unless `totem.exemptBuild` is off, breaking and placing all go ahead. The totem's own owner gets no exemption. Claims cannot be created in PvP worlds (`claims.pvpWorlds`, defaulting to BSP Core's totem dimensions) unless `claims.allowInPvpWorlds` is set.
- API: `RegionQuery.addExemption` lets another mod lift region rules for a player in a spot, the way the totem rule does.
- Three more GameTests (30 in all): raider exemptions by flag, owner and distance; a raider walking into an entry-deny region near a totem; claims refused in PvP worlds.
- The flags that need patches into Minecraft's own code (mixins), in eight groups each with a switch in the server config under `mixins`: **fire** (`fire-spread`, `fire-burn`, `lava-fire`), **fluids** (`water-flow`, `lava-flow`, checked where the fluid would arrive, so nothing flows into a region from outside), **weather** (`snow-fall`, `snow-melt`, `ice-form`, `ice-melt`, `frosted-ice-form`, `frosted-ice-melt`), **growth** (`grass-growth`, `mycelium-spread`, `vine-growth`, `mushroom-growth`, `sculk-growth`, `leaf-decay`, `rock-growth`, `soil-dry`, `coral-fade`, `copper-fade`), **dispensers** (`dispenser-use`), **fallingBlocks** (`falling-blocks`: sand and gravel landing inside drop as items), **eggs** (`block-trampling` for turtle eggs), **hunger** (`natural-hunger-drain`, `natural-health-regen`). 28 small patches, all server side; a world with no region in the column answers from one lookup.
- Seven more GameTests (27 in all): fire spread and burn, water flow across a border, falling sand, dispensers, grass spread and leaf decay, coral fade, hunger drain.
- Movement rules, checked every tick as players cross region borders: `entry` and `exit` (members may always pass unless the flag targets them; a refused move puts the player back), `exit-via-teleport`, `exit-override`, `entry-deny-message`, `exit-deny-message`, `allowed-ranks` (LuckPerms groups; skipped with a warning when LuckPerms is absent), `greeting`, `farewell`, `greeting-title`, `farewell-title`, `notify-enter`, `notify-leave` (to BSP Core admins), `game-mode` (restored on leaving, even across a relog), `time-lock` and `weather-lock` (what the player sees), `heal-delay`/`heal-amount`/`heal-min-health`/`heal-max-health`, `feed-delay`/`feed-amount`/`feed-min-hunger`/`feed-max-hunger`, and `spawn` (where a player who dies inside respawns).
- API: `RegionEnterEvent` and `RegionLeaveEvent` on the Forge bus, one per region crossed, cancellable to refuse the move. The first hooks for BSP Teleport.
- Four more GameTests (20 in all): entry refusal and member entry, exit refusal with teleport and override, forced game mode, heal and feed timers.
- Enforcement of every flag that Forge fires an event for: breaking, placing, using and interacting with blocks (doors, buttons and levers under `use`, containers under `chest-access`, anvils, beds, respawn anchors, dripleaf, lighters, boats and minecarts, tools that change blocks, buckets, bone meal, trampling), damage (`pvp` checked where both players stand, `mob-damage`, `invincible`, `fall-damage`, `firework-damage`, `damage-animals`), hanging entities and armour stands, riding, sleeping, ender pearls and chorus fruit, item drop and pickup, experience drops, splash potions and fireballs, explosions (an explosion starting inside a forbidding region is cancelled; one reaching in from outside spares that region's blocks and entities; `creeper-explosion`, `tnt`, `wither-damage`, `ghast-fireball`, `other-explosion`), mob griefing (`enderman-grief`, `snowman-trails`, `ravager-grief`, `enderdragon-block-damage`), `mob-spawning` and `deny-spawn`, `lightning`, `crop-growth`, `pistons` (the piston, every moved block and every landing spot), `blocked-cmds`, `allowed-cmds`, `send-chat`, `receive-chat`.
- Refusals show the region's `deny-message` on the action bar, at most once every 1.5 seconds per player.
- BSP Core admins bypass every player-action check; `/rg bypass` switches that off and on for yourself.
- Six more GameTests (16 in all): breaking by stranger and member, explosion pruning and cancelling, spawning and `deny-spawn`, PvP at either end, item drop and pickup, pistons.
- Regions: named cuboids per world with priority, parent, owners, members, allowed ranks and typed flags, saved with the world and indexed in 64-block cells for fast lookup. A per-world global region holds defaults.
- The full flag set (every WorldGuard flag plus the BSP additions), resolved by priority with deny beating allow, parent inheritance, the `build` fallback family and member bypass. Not enforced yet: this release only stores and resolves them.
- `/rg` commands: `wand`, `pos1`, `pos2`, `select`, `define`, `redefine`, `remove`, `list`, `info`, `here`, `flags`, `flag`, `addowner`, `removeowner`, `addmember`, `removemember`, `addrank`, `removerank`, `priority`, `parent`, `type`, `rename`, `teleport`. `/regionguard` is an alias. Operators and BSP Core admins may use them.
- Region Wand: left-click a block for the first corner, right-click for the second; the selection is outlined with particles while the wand is held.
- Forge GameTests for containment, the index, every resolution rule and save/load (`./gradlew runGameTestServer`, 10 passing).
- Project skeleton: Forge 47.4.10 build with BSP Core as a mandatory dependency, BSP Teleport optional, LuckPerms API compile-only, mixin wiring (no mixins yet), server config, GameTest run configuration, and the `api` package entry point.
