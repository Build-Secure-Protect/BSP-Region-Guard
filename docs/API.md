# BSP Region Guard API

Other mods compile against the package `com.mrgregles.bsp_region_guard.api` (with its `event` subpackage) and the flag types `flag.Flag`, `flag.StateFlag`, `flag.State` and the constants in `flag.Flags`. Everything else may change without notice. Every public type and method in `api` carries javadoc (`./gradlew javadoc`).

## Getting the API

```java
RegionGuardApi api = RegionGuardApi.get();
```

Available from `FMLCommonSetupEvent` on; call the services on the server thread. A mod that treats Region Guard as optional checks `ModList.get().isLoaded("bsp_region_guard")` and keeps every call in one class.

`RegionGuardApi.API_VERSION` is raised whenever a method is added or changed. **Version 2** (2026-10-14): claims are paid from the BSP Core bank in Shatter Pieces and `purchasePlot`, `purchaseOpen`, `enlarge` answer through a callback; `Cuboid` (from `region`), `Exemption` (from `region.RegionQuery.Exemption`) and the new `Border` are in `api`; `regions().bounds` and `regions().border` are new. **Version 3** (2026-10-15): `RegionTriggerEvent.Cause.EDGE`, fired when a player chooses to travel across a world edge linked to another server (region `__global__`, a cross-server destination 16 blocks inside the other world's edge). A listener that handles every cross-server `RegionTriggerEvent` (as BSP Teleport's does) needs no change. **Version 4** (2026-10-15): `claims().selection(player)`, `claims().claimsNear(level, area)` and `bounds()` on `ClaimPurchasedEvent` / `ClaimAbandonedEvent`, for BSP Core's Land Office. **Version 5** (2026-10-15): `serverId()`. **Version 6** (2026-10-23): plots can be priced in Shatter Coins; `claims().paysInCoins()` and `claims().priceText(level, regionId, amount)`. **Version 7** (2026-11-05): `api.client.BannedListView` (client only): `open(regionId)` and `count(regionId, answer)` show a region's banned blocks and items to the player, for the Land Office. **Version 8** (2026-11-05): plot lists per Land Office: `claims().plotsForSale(level, office)`, `claims().openAreas(level, office)`, `claims().listedAt(level, office, regionId)`, and `api.client.OfficePlotsView.open(office)` (client only) for the Land Office's ADMIN key. **Version 9** (2026-11-08): `regions().edgeWorlds()` with the records `EdgeWorld` and `EdgeTarget`: every world on the network with a border or edge links, read only (BSP Teleport request TR6). **Version 10** (2026-11-26, Server Utilities requests SU-RG3 to SU-RG5, for its staff web panel): `regions().all`, `regions().view`, `regions().flags` and `regions().world` with the records `RegionView`, `FlagInfo` and `WorldView`; `admin()`, the `RegionAdmin` service (edits with a version check, `create` and `preview`); and `event.RegionChangedEvent`. See Reading every region, Admin edits and Region changes below. **Version 11** (2026-11-26, BSP Teleport request TR7, for `/back` out of a mine): `mines().mineHolding`, `mines().backWarp` and `mines().spawn` with the record `MineSpot`; a mine's back warp in `RegionView.Mine.backWarp` and `admin().mineBackWarp`. See Mines below. **Version 12** (2026-12-06, PvP arenas): the region type `arena`, `RegionView.shape` (`box`, `circle`, `hexagon`) and `RegionView.Arena`, read only. The API 10/11 `RegionView` constructor is kept. Also the flag `Flags.GRAVES_OPEN` (`graves-open`) and `regions().gravesOpen(level, pos)`, for BSP-InventorySync's graves (D277). Also in version 12, for Server Utilities' staff panel: `arenas()`, the `ArenaService` with `ArenaInfo`, and `event.ArenaEvent` (extraction mode, D401, D414). See Reading every region and Arenas below. **Version 13** (2026-12-09, arena schedules and announcements, D470 to D479): `ArenaInfo.schedule`, the schedule edits and `upcoming` on `arenas()`, and `ArenaEvent.Announced`. See Arenas below.

Value types in `api`: `Cuboid` (a box of whole blocks, both corners inclusive: `of`, `contains`, `intersects`, `sizeX/Y/Z`, `area`, `volume`), `Border` (a world border: a square `size` blocks across around `centerX, centerZ`: `contains`, `toEdge`, `minX ... maxZ`), `ClaimResult`.

## Services

| Call | What |
|---|---|
| `regions().regionIdsAt(level, pos)` | ids of the regions at a position, highest priority first, world default last |
| `regions().allows(level, pos, flag, player)` | whether a state flag allows the action there (exemptions included); flags are the constants in `flag.Flags`. For `teleport-in`, `teleport-out`, `set-home`, `totem-place` and `totem-drop` it also answers no inside a BSP-Core Anti Totem zone that blocks the same rule, and `teleport-in` and `set-home` answer no outside the world border, so callers need ask only Region Guard |
| `regions().value(level, pos, flag)` | a flag's value there, or null |
| `regions().bounds(level, regionId)` | a region's `Cuboid`, or null for an unknown id, the world default, or a region made without corners that has none yet (since 2026-10-22; such a region applies nowhere) |
| `regions().border(level)` | the world's `Border`, or null when it has none (it belongs to the world's global region; set with `/rg border`) |
| `regions().gravesOpen(level, pos)` | API 12: whether a grave made at this spot opens to everyone at once: the `graves-open` flag allows it there. A running arena battle turns it on inside its arena (D276, D277); admins may set it on any region. A plain method so a mod that reaches Region Guard by reflection needs no flag object |
| `regions().edgeWorlds()` | every world on the network with a border or edge links, as a `List<EdgeWorld>` (API 9; see Edge links below) |
| `regions().all(level)` | every region of the world as `RegionView`s, the world default and mines' shells included (API 10; see Reading every region below) |
| `regions().view(level, regionId)` | one region as a `RegionView`, or null for an unknown id (API 10) |
| `regions().flags()` | every registered flag as a `FlagInfo`, other mods' included (API 10) |
| `regions().world(level)` | a `WorldView`: the world's heights, whether it is a PvP world and whether plots may be made there (API 10) |
| `admin()` | admin edits, create and preview (API 10; see Admin edits below) |
| `arenas()` | PvP arenas and extraction raids: every arena's settings and state, every in-game control, the raid stash tools (API 12; see Arenas below) |
| `regions().registerFlag(flag)` | add your own flag before the server starts; it appears in the admin screen. Near another player's placed totem a `StateFlag` counts as the built-in flag it falls back to: with the fallback `Flags.BUILD` a raider passes where they may build (since 0.11.3; see the Shatter Totem rule in `docs/FLAGS.md`) |
| `regions().addExemption(exemption)` | lift region rules for a player in a spot (an `api.Exemption`, see below) |
| `serverId()` | this server's name in the shared storage (`storage.serverId`), which must equal its Velocity server name; given even when shared storage is off, so a mod can check it against its own name for this server |
| `claims()` | see Claims below |
| `mines().isMine / reset / secondsToReset` | mines |
| `mines().mineHolding / backWarp / spawn` | which mine holds a player, its back warp and its reset spot (API 11; see Mines below) |
| `publish(kind, dimension, regionId, payload)` | send a message to the other servers through the shared storage: through Redis within milliseconds when it is configured, and always through the MySQL message table as the safety net (each message is handled once); false when storage is off. See `docs/NETWORK.md` |

## Edge links (`regions().edgeWorlds()`)

Since API 9 (BSP Teleport request TR6). Read only: it shows the network's worlds as Region Guard already holds them, for example to draw them as a grid joined where their edges link.

```java
List<EdgeWorld> worlds = RegionGuardApi.get().regions().edgeWorlds();
// EdgeWorld(String server, String dimension, @Nullable Border border, Map<String, EdgeTarget> links)
// EdgeTarget(String server, String dimension, String side)
```

- **Which worlds:** every world on every server that has a border or at least one edge link, in every dimension, this server's own included. Worlds with neither are left out. The list is sorted by server, then world, so it is the same on every server.
- **This server's worlds** are read from their world defaults when you call, so they are always current. `server` is this server's `storage.serverId` (the same as `serverId()`).
- **Other servers' worlds** come from the cache Region Guard keeps for edge travel: read from the shared storage 10 seconds after start, every 5 minutes, and whenever a server changes a border or link. The call never waits on the database.
- **Links:** the key of `links` is a side of that world, `"north"`, `"east"`, `"south"` or `"west"`; the value is the other world's edge. Each link appears **once**, on the world whose admin made it. A link from A's east to B's west shows on A only; B's `links` does not repeat it, so walk the list both ways to join worlds.
- **Border:** the world's `Border`, or null when it has links but no border.
- **Empty** when shared storage is off (edge links then do nothing).
- Server thread only. The list and maps are unmodifiable; each `links` map is in the order north, east, south, west.

## Region triggers

Admins attach triggers to regions (`/rg trigger add ...`): on enter, exit, a timer while inside, or server shutdown, send the player to a world and position on this server or on another server. Each firing is a `RegionTriggerEvent` (cancellable). Region Guard carries out same-server moves itself; cross-server moves are BSP Teleport's: it listens, cancels and moves the player. When no listener cancels a cross-server trigger, Region Guard publishes kind `trigger` with payload `uuid;server;world;x;y;z` through the shared storage.

## Claims (`RegionGuardApi.get().claims()`)

For a shop screen or any mod that sells land. Region Guard keeps the rules and the claims; a call either answers a question or does the whole thing (checks, charges the player's BSP Core bank, creates or changes the claim) in one server-side step, so the caller never touches money.

**Money is in Shatter Pieces**, BSP Core's bank unit (owner decision D31; BSP Core's default is 1,000 pieces to a Copper coin). Prices are `long`. The bank answers a charge through a callback: at once on a single server, after a database round trip on a network. So `purchasePlot`, `purchaseOpen` and `enlarge` answer through a `Consumer<ClaimResult>`, always on the server thread. While a charge is in flight the plot (or the outlined ground) is held for the buyer, other players are told someone is buying it, and the buyer cannot start a second purchase. When the money arrives the purchase is checked again; if the plot was taken or its price changed meanwhile, the money goes straight back to the buyer's bank and the result says so. A hold lapses after 60 seconds if the bank never answers.

**Shatter Coins instead (API 6, owner decisions D95 to D98):** with `claims.currency = coins` in the server config, a plot's price and an open area's cost per block are numbers of coins of that plot's tier (its own, set on the SALE tab or with `/rg cointier`, else `claims.coinTier`). So `Listing.price`, `Listing.costPerBlock` and `ClaimResult.price` count coins, not pieces: show them with `priceText`. The player pays from their inventory with any tiers adding up to the value, change given back; the purchase completes in the same tick (no hold). Refunds pay coins back into the inventory, or at the next login on this server for an offline player. A claim keeps what it cost in each currency, so a claim bought with pieces still refunds pieces after the switch.

| Method | What it does |
|---|---|
| `plotsForSale(level)`, `openAreas(level)` | `Listing(id, name, bounds, price, costPerBlock, minSize, maxSize, open)` for each plot or area in the world; `minSize`/`maxSize` are 0 when the config decides. |
| `claimsOf(level, uuid)` | ids of the player's claims in that world. |
| `claimLimit(player)` | how many claims the player may own per world: the world default's plot limit if it has one, else `claims.maxPerPlayer`; raised by LuckPerms group. Regions can also limit the plots one player owns inside them (`/rg plotlimit`); quotes and purchases check those too. |
| `quotePlot(player, plotId)` | the price and whether the player may buy; changes nothing. Checks the balance this server last knew. `ClaimResult.price` is set even when `ok` is false for lack of money. |
| `quoteOpen(player, openId, ground)` | same for a self-outlined plot: `ground` is a `Cuboid` whose x and z matter (y is ignored; claims are full height). Reports size, overlap and limit problems. |
| `purchasePlot(player, plotId, then)`, `purchaseOpen(player, openId, ground, then)` | buy: charge the bank, then make the plot a claim owned by the player (plot) or create a child claim of the area (open); the answer goes to `then`. |
| `enlarge(player, claimId, ground, then)` | grow an outlined plot; the new outline must contain the old one; pays for the added ground. |
| `abandon(player, claimId)` | give up at once: `claims.abandonRefundPercent` of what was paid goes back into the owner's bank (also when an admin removes the claim of an offline player); an admin plot goes back on sale, an outlined plot is removed. The result's `price` is the refund. |
| `claimsAllowedIn(level)` | false in PvP worlds (worlds where BSP Core allows totems, or `claims.pvpWorlds`) unless `pvp` is denied on the world default, the world allows plots (`/rg claims pvp allow`), or `claims.allowInPvpWorlds` is on. |
| `paysInCoins()` | true when plots are paid in Shatter Coins (API 6). |
| `priceText(level, regionId, amount)` | an amount in that plot's or area's currency as players read it: `12,500 pieces` or `5 gold coins` (API 6). |
| `selection(player)` | the player's wand outline (`Cuboid`) in the world they stand in, or null; what a shop prices when opened without an outline. |
| `claimsNear(level, area)` | `Nearby(id, name, type, ownerName, owner, bounds)` for every claim, plot for sale and open area whose ground touches `area` (x and z only); for drawing neighbours on a shop map. |

**BSP Core's Land Office** (owner decisions D22, D46, D47): when a player (not a BSP Core admin with bypass on) finishes a wand outline in a world where claims are allowed, Region Guard calls `BspLandOffice.open(player, x1, z1, x2, z2)`; the claim screen's ENLARGE does the same with the player's outline. Players buy and enlarge only there; `/claim buy` and `/claim enlarge` answer "Buy at a Land Office" for them and stay available to admins.

`Claims.INSTANCE.setPlayerFlag(player, claimId, flag, value)` is what the claim screen and `/claim flag` use: it checks the plot's allowed-flag list (the plot's own, its area's, or the config's) and the Shatter Totem rule (no rule that could stop a steal while a totem stands inside).

`Claims.INSTANCE.setMemberFlag(player, claimId, flag, value)` sets what the claim's members may do (plot owner flags, D162): any player flag the plot's OWNERS list doesn't deny. `RegionQuery.allows(level, pos, flag, player)` already answers with the plot's OWNERS or MEMBERS list for its owners and members; the lists themselves are in `claim.OwnerFlags` (not part of the stable API).

Every answer is a `ClaimResult(ok, message, claimId, price)`; `message` is a plain sentence for the player. Events on the Forge bus: `ClaimPurchasedEvent(player, claimId, dimension, price, enlarged, bounds)` and `ClaimAbandonedEvent(player, claimId, dimension, refund, bounds)`, both after the fact and not cancellable (`bounds()`: the claim's box, the new one after an enlargement). `ClaimAbandonedEvent.system()` is true when nobody acted: BSP Core reset the claim's owner (`/bsp player reset`) or the whole season (`/bsp season reset`), so the claim was given up with no refund (`refund()` 0) and the event's player is the owner, online or a Forge fake player with the owner's profile. Plots for sale and open areas are already sent to every client and drawn in gold in the world, so a shop screen can highlight the one being bought without extra packets.

## Banned lists for players (`api.client.BannedListView`, client only)

Since API 7. For a screen on the player's side, such as BSP Core's Land Office:

| Call | What it does |
|---|---|
| `BannedListView.open(regionId)` | Opens Region Guard's BANNED HERE screen for the region: every item banned there, grouped by mod, with the rules that stop each. Esc returns to the screen that was open (a container screen stays open underneath). |
| `BannedListView.count(regionId, answer)` | Asks the server how many items are banned there; `answer` (an `IntConsumer`) runs on the client thread with the number, 0 for none or an unknown region. |

Both read the lists at the middle of the region's box, so they show what the server enforces there: the region's own lists, its parents', overlapping regions and the world default. Tags and whole mods are opened into items on the player's side with the server's matching. Call them only from client code; a server never loads the class.

## Plot lists per Land Office

Since API 8 (owner decisions D140 to D148). Admins choose which plots each Land Office lists; Region Guard keeps the choice by the office's world and position.

| Call | What it does |
|---|---|
| `claims().plotsForSale(level, office)` | The plots for sale that office lists: with no choice, or set to EVERY PLOT, every plot in the world (as `plotsForSale(level)`); set to CHOSEN, the plots ticked for it and the plots in the sale groups ticked for it. |
| `claims().openAreas(level, office)` | The same for open areas. |
| `claims().listedAt(level, office, regionId)` | Whether that office lists the plot or open area. Check it before quoting or selling at an office, so a plot it does not list can't be bought there. |
| `api.client.OfficePlotsView.open(office)` | Client only: opens OFFICE PLOTS for that office. The server checks the player is an admin or operator and that a Land Office stands there. Show the key only to admins and operators. Esc returns to the Land Office. |

A plot's sale group is its `sale-group` flag. A broken Land Office forgets its list.

## Reading every region (`regions().all`, `view`, `flags`)

Since API 10 (Server Utilities request SU-RG3). **Server thread only:** from another thread `all` and `view` throw `IllegalStateException`, so a web or network thread wraps the call in `server.execute(...)`. `all(level)` lists every region of that world in store order: protected areas, plots for sale, open areas, claims, mines, mines' shells, and the world default (`__global__`) once it exists. `view(level, id)` gives one, or null. Each `RegionView` is an immutable record read at the moment of the call:

| Field | What |
|---|---|
| `id`, `name`, `type`, `dimension` | `type` is the `RegionType` key: `protected`, `global`, `plot_for_sale`, `open_for_buying`, `claim`, `mine`, `arena` (API 12); `dimension` the world id |
| `bounds`, `hasCorners` | both corners inclusive; null for the world default and for a region made without corners (`hasCorners` false) |
| `priority`, `parentId` | the world default has `Integer.MIN_VALUE` |
| `owners`, `members` | `Person(id, name)`: UUID and last known name (blank when the server never saw the player) |
| `flags` | the region's own values, flag name to the text `/rg flag` prints: `allow`/`deny`, `true`/`false`, numbers, game modes, locations as `world x y z yaw pitch`, string sets joined with commas. Unset flags are absent. For plots, open areas and claims this is the VISITORS list |
| `lists` | plots for sale, open areas and claims: `owners` and `members` (the admin's starting values), and for a claim `memberSet` (the owner's own choices), each flag name to `allow` or `deny`; empty for other kinds |
| `shellOf` | for a mine's shell (`<mine>_shell`): the mine's id |
| `plotLimit` | the most plots one player may own inside (D100), -1 for none |
| `claim` | plots, open areas and claims: `price`, `costPerBlock`, `minSize`, `maxSize`, `coinTier`, `buyerFlags`, `look` (`marker;#RRGGBB;size;nameSize;height`), `boughtFor`, `boughtCoins`, `boughtAt`, `origin` (`plot` or `open`) |
| `mine` | mines: `fill` (block id and share in tenths of a percent, 1000 in all), `filler`, `intervalSeconds`, `nextResetAt`, `spawn`, `shellId`, `backWarp` (`""` for none, API 11; the old six-value constructor is kept) |
| `world` | the world default: `border` (or null) and `plotsInPvp` (`allow`, `deny`, `default`). Edge links are in `regions().edgeWorlds()` |
| `triggers` | `cause`, `server`, `world`, `x y z`, `intervalSeconds`, `message`, and `text` as `/rg trigger list` shows it (numbered from 1) |
| `version` | raised by every change except a mine's timer (D180); the admin api checks it |
| `updatedAt` | when it last changed (ms), a mine's timer included |
| `shape` | API 12: the outline inside `bounds`: `box` for every region but some arenas, which may be `circle` (the ellipse that fits the box; a true circle from the wand) or `hexagon` (corners at the middle of the east and west sides, flat north and south sides). Block centres are tested. Draw maps and check overlaps with the box |
| `arena` | API 12, arenas only (else null), read only: `radius` (circle or hexagon, east to west; 0 for a box), `exit` (where players who die in a battle come back, or null), `battleSeconds` (the time START uses), `secondsLeft` and `fighters` / `fightersLeft` (0 without a battle), `pvp` (the arena's `pvp` flag allows it now), `combatLog` and `loginSeconds` (the penalty for fighters who log out and come back late), `profiles` (terrain profile ids it grows, in order), `random` (else in turn), `nextProfile` (id, `""` for random or none), `lastProfile` and `lastGrownAt` (`""` and 0 when never), `regrowing` (0 to 100 while its terrain regrows, else -1) |

Arenas are run in game (`/rg arena ...`, the ARENA tab, the battle panel) or through `arenas()` (see Arenas below); the admin api leaves their kind, battles and terrain alone. `admin().setType` keeps refusing kinds other than protected, plot for sale and open area (D190), so an arena can't be made or unmade through it; flags, names, priority, corners and the rest work as for any region (a circle or hexagon keeps its shape when its corners change).

`flags()` lists every registered flag in registration order as `FlagInfo(name, kind, def, group, about, lists)`. `kind` is `state`, `boolean`, `string`, `string-set`, `int`, `double`, `location`, `game-mode`, or `other` for a flag class of another mod. `def` is the default as text, `build` for the build family (members may, others may not, unless set), empty when there is none. `group` is the flag's category (as in `docs/FLAGS.md`), `about` its one-line hint, `lists` true when plots, open areas and claims keep owner and member values for it.

`world(level)` gives a `WorldView(dimension, minY, maxY, pvpWorld, plotsAllowed, plotRule, border)`: `minY` and `maxY` are the lowest and highest blocks a region may cover (both inclusive), `pvpWorld` whether it counts as a PvP world (`claims.pvpWorlds`, else BSP Core's totem worlds), `plotsAllowed` whether plots for sale and open areas may be made there, and `plotRule` why (`not_pvp`, `pvp_denied`, `world_allows`, `config_allows`, `world_refuses`, `config_refuses`). For the list of worlds, call it for each of `server.getAllLevels()`.

## Admin edits (`RegionGuardApi.get().admin()`)

Since API 10 (Server Utilities requests SU-RG4 and SU-RG5). A `RegionAdmin` service for a mod that has already decided its user may edit regions (Region Guard does not check who asks). **Server thread only:** from another thread every call is refused (`ok` false, nothing changed); wrap it in `server.execute(...)`. Each call applies the same rules and side effects as `/rg` and the admin screen: the clients' region lists, shared storage, and `RegionChangedEvent`. `actor` is a name for one line in the server log per change ("Region api, <actor> in <world>: <message>", D187).

**Versions.** Every edit takes `expectedVersion`, the `RegionView.version()` the caller read. When the region changed since, nothing happens and the `Result` has `stale` true, so an edit made in game is never overwritten unseen. A successful edit returns the new `version`: pass it to the next call when one save makes several edits. Nothing is rolled back when a later call is refused (D182). A mine's timer does not move the version (D180).

`Result(ok, stale, message, regionId, version)`: `ok` false means refused and nothing changed, except after an unexpected error part way through, which the message says ("That could not be done: ...") and the server log shows. `message` is the sentence `/rg` would print, or the reason; `regionId` the id afterwards (the new one after `rename`; null after a removal); `version` the version afterwards (-1 when gone).

| Call | Rules |
|---|---|
| `setFlag(level, id, v, actor, flag, value, audience)` | `value` as `/rg flag` takes it (`allow`/`deny`, `true`/`false`, numbers, game modes, `world x y z [yaw pitch]`, sets with commas; not `here`); null or blank clears. `audience` null or `visitors` sets the region's own value; `owners` or `members` a plot's, open area's or claim's list (`allow`, `deny`, null) for the flags `FlagInfo.lists` marks |
| `setName(..., name)` | the shown name only; the id stays (D188). Blank goes back to the id; at most 64 characters |
| `rename(..., newId)` | a new id; a mine's shell, the region map's undo steps, Land Office lists and plot backups follow, and a name that was just the old id becomes the new id. `__global__`, a taken id, the world default, a shell on its own, and an id whose `_shell` would pass 32 characters for a mine with a shell are refused (D188, D189, D199) |
| `setPriority(..., priority)` | not the world default; a plot keeps to D59 (above a plot or open area it sits in, below one inside it); a mine stays above its shell and a shell below its mine (D198) |
| `setParent(..., parentId)` | null or blank removes it; loops, `__global__` and the world default's own parent are refused (D189) |
| `setType(..., type)` | only between `protected`, `plot_for_sale` and `open_for_buying`, and only for a region that is one of these: a claim, a mine and the world default keep their kind (D190). A plot for sale needs a price already, an open area a cost; plots keep to the nesting rule D59 |
| `redefine(..., box)` | within the world's height; a plot keeps to D59 |
| `addOwner`, `removeOwner`, `addMember`, `removeMember` `(..., uuid)` | by UUID, online or not. A claim's last owner is refused: remove the claim instead (D186) |
| `sale(..., price)` | as `/rg sale`: sets the price and makes it a plot for sale; 0 takes it off sale (protected). Protected, plots and open areas only; PvP-world rule and D59 |
| `open(..., cost, min, max)` | as `/rg open` with the size limits (0: the config's); 0 closes it |
| `coinTier(..., tier)`, `plotLimit(..., n)`, `look(..., line)`, `buyerFlags(..., list)` | as `/rg cointier`, `/rg plotlimit` (-1 none), `/rg look`, and `/rg plotflags` (BUYER chips; null: the config's list) |
| `mineFill(..., fill, filler)` | the whole table, shares in tenths of a percent adding up to 1000; `filler` one of its blocks or null |
| `mineInterval(..., seconds)`, `mineSpawn(..., location)`, `mineShell(..., radius)` | 0 seconds for no automatic reset; a null spawn means just above the mine; a shell 1 to 64 blocks thick |
| `mineBackWarp(..., warp)` | a BSP Teleport warp name, saved as given (one word, at most 64 characters, no control characters); null, blank or `none` clears it; setting the value it already has changes nothing, not even the version. With BSP Teleport installed, a name that is not one of its warps (capitals ignored) is saved with a warning in the message (API 11) |
| `resetMine(level, id, actor)` | as `/rg mine reset`; takes no version |
| `border(level, v, actor, border)`, `plotsInPvp(level, v, actor, value)` | the world default's (`v` is its version, 0 when `view(level, "__global__")` is null: the first edit makes it): a square at least 16 blocks across, null for none; `allow`, `deny` or `default` |
| `addTrigger(..., cause, destination)`, `removeTrigger(..., index)` | as `/rg trigger add` (not `here`, D195) and `/rg trigger remove` (from 1) |
| `remove(level, id, v, actor)` | a claim is given up with the refund an admin's `/claim abandon` gives (the refund percentage of what was paid to the first owner's bank, coins at their next login): an admin plot goes back on sale, an outlined claim is removed, and `ClaimAbandonedEvent` is posted with `system()` true (D183). A mine takes its shell with it; a shell on its own and the world default are refused (D184) |

**Creating from two corners.** `create(level, newRegion, actor)` and `preview(level, newRegion)` take a `RegionAdmin.NewRegion(id, box, type, priority, parentId, name, price, costPerBlock, minSize, maxSize, fill, intervalSeconds)` (`NewRegion.protectedRegion(id, box, priority)` for the plain case). `type` is `protected`, `mine`, `plot_for_sale` (price above 0) or `open_for_buying` (cost above 0). `preview` runs exactly the checks of `create` and makes nothing, so a page can say "Can't put it here: it partly overlaps market_3." while the outline is drawn. The checks (D191): the id rules and that it is free; the world's height; the parent exists and is not the world default; plots and open areas only where the PvP-world rule allows them, never partly over another plot, claim or open area, and inside one only with a higher priority (D59); a mine's fill adds up to 100%. Claims (players buy them) and a second world default are refused. A new mine gets no shell (`mineShell` adds one), as with `/rg mine create`; its id is at most 26 characters, so `<id>_shell` fits (D199).

## Arenas (`RegionGuardApi.get().arenas()`)

For Server Utilities' staff panel: a tab that controls every PvP arena and extraction raid (extraction mode step X5, D401, D414). Reading, the controls and the actions came with **API 12** (Region Guard 0.10.0); schedules and announcements with **API 13** (0.11.0). Each heading below names its version. The rules are the admin api's: Region Guard does not check who asks, **server thread only** (from another thread every call is refused, and the reads give nothing), `actor` names who did it in the server log, and each call answers with a `RegionAdmin.Result` holding the sentence the game would show.

**Versions.** Edits of an arena's settings take `expectedVersion`, the `ArenaInfo.version()` read last (it is the region's version, so `RegionView.version()` is the same number), and are refused as `stale` when it changed since; a successful edit returns the new version. Actions that change no setting take no version: `start`, `stop`, `regrow`, `markCrashed`, `signUp`, `cancelSignUp`. Neither do edits of things every arena shares: terrain profiles, loot tiers, stashes. Starting and ending a battle moves the version.

**Positions.** Controls that use an admin's position in game (SET HERE, ADD HERE) take a `RegionView.Location` instead (a blank world means the arena's). Placing blocks (Arena Viewers, Insurance Stands, Raid Gates, Stashes, viewing signs) stays in game.

### Reading (API 12)

| Call | What |
|---|---|
| `all(level)` | the world's arenas as `ArenaInfo`, by id |
| `get(level, id)` | one arena, or null |
| `profiles()` | every terrain profile: `Profile(id, name, json)`, the JSON being the profile's file |
| `lootTiers()` | the five loot tiers: `LootTier(key, name, colour, lootr, tables, guardScale)` |
| `structures(level)` | what a pin can grow, the ones that suit arenas first |
| `guardChoices(bosses)` | Apotheosis bosses (vanilla stand-ins without it) or mobs, for a pin's guards |
| `stash(server, uuid)`, `record(server, uuid)` | a player's raid stash on this server (copies, oldest first) and raid record (`RaidRecord(raids, gotOut, extracted, lost, kills, lastRaid)`) |

`ArenaInfo(id, name, version, dimension, shape, radius, box, mode, battle, podium, sky, cameras, viewers, signs, insurance, stands, covered, terrain, pins, raid, live)`:

| Field | What |
|---|---|
| `mode` | `pvp` (battles) or `extraction` (raids) |
| `battle` | `Battle(seconds, pvp, exit, combatLog, loginSeconds)`: the time START uses, the `pvp` flag between battles, the exit spot (or null) |
| `podium`, `sky` | `Podium(first, second, third, announce)` (spots or null; `off`, `server`, `network`); `Sky(on, style, height, east, south, size)` |
| `cameras`, `viewers`, `signs` | `Camera(name, spot, facing)` in order (numbers from 1), and how many viewers and viewing signs are linked |
| `insurance`, `stands`, `covered` | `InsuranceTier(name, percent, price, coins)` in order (numbers from 1), linked stands, `Cover(player, name, tier, live)` |
| `terrain` | `Terrain(profiles, random, next, last, lastGrownAt, regrowing)` (regrowing 0 to 100, else -1) |
| `pins` | `Pin(structure, x, z, turn, tier, profiles, guards)` (indexes from 0; turn -1 is random; empty profiles: every one), `Guard(kind, id, count)` |
| `raid` | extraction arenas only, else null: `Raid(min, max, autoStart, everySeconds, regrow, spread, openAfter, openAtRandom, points)`. `RaidPoint(kind, x, z, place, grown, fits, why, at, state)`: `chest`, `gateway` or `door`; a door's place `any`, `cave`, `structure` or `hill`; whether the last growth placed it, why not, where; `closed`, `open` or `busy` in a running raid |
| `live` | `Live(running, secondsLeft, startsIn, autoStartIn, fighters, signedUp, raiders, extracting)`. `Fighter(id, name, state)`: `in`, `died`, `out`, `late`, `crashed`. `Raider(id, name, how, used, slots)`: `in`, `away`, `out`, `died`, `missing`, `crashed`, `stopped`. `Extracting(name, kind, number)`. `startsIn` is the raid's 10-second warning (-1 otherwise), `autoStartIn` the next auto start (-1 when off) |

### Controls with a version (`level, arenaId, expectedVersion, actor, ...`) (API 12)

| Call | As in game |
|---|---|
| `make(level, regionId, v, actor)` | makes a region an arena |
| `setMode(..., extraction)` | MODE: PvP battles or extraction raids (not while one runs; insurance is paid back, sign-ups cleared) |
| `setPvp`, `setShape(box/circle/hexagon)`, `setHeight(bottom, top)`, `setExit(location or null)`, `setCombatLog`, `setLoginTime(seconds)` | the BATTLE page |
| `setPodium(place 1-3, location or null)`, `setAnnounce(off/server/network)`, `sky(setting)` | PODIUM & SKY; `sky` takes `on`, `off`, `style <s>`, `height <n>`, `offset <east> <south>`, `size <x>` |
| `addCamera(location, name)`, `deleteCamera(n)`, `renameCamera(n, name)` | CAMERAS (up to 8, at most a few blocks outside the arena) |
| `addInsuranceTier()`, `setInsuranceTier(n, field, value)`, `deleteInsuranceTier(n)` | INSURANCE: `name`, `percent`, `price`, `currency` (`pieces`/`coins`) |
| `useProfile(profile, on)`, `setRandomProfiles(random)`, `reroll()` | TERRAIN and the planner's REROLL |
| `pin(structure, x, z)`, `editPin(index, what, value)`, `editGuards(pin, what, value)` | the planner: `move` "x z", `turn` -1..3, `tier` key, `only` profile or blank, `del`; guards `add` "boss/mob id", `count` "entry n", `del` entry (from 0) |
| `raidSetting(setting, value)` | EXTRACTION: `min`, `max`, `auto` on/off, `every` time, `regrow` on/off, `spread` blocks, `open-after` time, `open-mode` all/random |
| `addRaidPoint(kind, x, z, place)`, `moveRaidPoint(n, x, z)`, `setRaidPointPlace(n, place)`, `deleteRaidPoint(n)` | the planner's + EXTRACT, + GATEWAY, + SECRET DOOR (up to 16; numbers from 1); placed at the next growth |

### Actions and shared things (no version) (API 12)

| Call | As in game |
|---|---|
| `start(level, id, actor, seconds or null)` | START: a battle, or a raid's 10-second warning (null: the arena's last time) |
| `stop(level, id, actor)` | STOP: ends it (raiders' found loot goes to their stashes), or cancels a raid that is starting |
| `regrow(level, id, actor, profile or null)` | REGENERATE |
| `markCrashed(level, actor, name)` | CRASHED for a fighter or raider who logged out |
| `signUp(level, id, actor, uuid)`, `cancelSignUp(level, actor, uuid)` | as `/rg arena raid <id> signup|cancel` (sign-up needs the player online here) |
| `createProfile`, `copyProfile`, `deleteProfile`, `setProfile(profile, setting)` | TERRAIN PROFILES; `setting` as `/rg arena profile set` takes it |
| `editRandomStructures(profile, what, index, value)` | a profile's random structures: `add` (value: structure), `count`, `tier`, `del` |
| `editLootTier(tier, what, value)` | LOOT TIERS: `name`, `chest` lootr/shared, `add` table, `remove` table, `scale` |
| `addToStash(server, actor, uuid, stacks)` | gives stacks back into a player's stash, online or not |
| `removeFromStash(server, actor, uuid, index, expected)` | removes one stack if it is still `expected` (item, count and tags) |
| `clearStash(server, actor, uuid)` | empties a player's stash |

### Schedules and announcements (API 13)

`ArenaInfo.schedule` is `Schedule(times, warnings, atStart, reach, minPlayers, nextStart, zone)`:
- `times` are `Time(time, days, lengthSeconds)`: `HH:MM`, days `mon` to `sun`, and 0 for the arena's own length.
- `warnings` are minutes before the start: any of 30, 10, 5, 1. `atStart` says whether "starting now" is announced.
- `reach` is `off`, `server` or `network`.
- `nextStart` is in ms, -1 for none in 8 days. `zone` is the network's time zone (`arenas.timeZone`).

| Call | As in game |
|---|---|
| `addScheduleTime(level, id, v, actor, time, days, lengthSeconds)` | + TIME (up to 200, a start every 15 minutes if wanted; empty days: every day; length 0: the arena's) |
| `editScheduleTime(..., number, time, days, lengthSeconds)`, `deleteScheduleTime(..., number)` | numbers from 1 |
| `setWarnings(..., minutes, atStart)` | which warnings go out |
| `setReach(..., reach)` | `off`, `server`, `network` |
| `setMinPlayers(..., players)` | the fewest a scheduled start needs (an extraction arena's raid minimum) |
| `upcoming(server)` | the network's events in the next 7 days, earliest first, as `Upcoming(server, dimension, arenaId, arenaName, mode, startMillis)`: this server's, and what the others last told it |

A scheduled start that has too few players, or finds the arena busy for 5 minutes, is skipped and announced. Times missed while the server was down are skipped.

### Arena events (`event.ArenaEvent`) (API 12; `Announced` API 13)

Posted on the Forge bus on the server thread after the change; none is cancellable. Every one has `level()`, `dimension()`, `arenaId()`, `arenaName()` and `raid()`. Listen to one kind or to `ArenaEvent` for all.

| Event | When |
|---|---|
| `ArenaEvent.Started` | a battle or raid started: `fighters()` (a raid's raiders), `seconds()` |
| `ArenaEvent.Ended` | it ended: `reason()` (`TIMER`, `LAST_STANDING`, `NOBODY_LEFT`, `STOPPED`, `SERVER_STOP`, `ARENA_GONE`), `places()` (a PvP battle's first to third when it ended by the timer or one left, else empty) |
| `ArenaEvent.Death` | a fighter or raider died: `player()`, `playerName()`, `killer()` (a player, or null) |
| `ArenaEvent.SignUp` | the sign-up list changed: `player()`, `change()` (`SIGNED_UP`, `CANCELLED`, `LEFT_SERVER`), `signedUp()` (how many now) |
| `ArenaEvent.Extracted` | an Extraction Chest's countdown ended: `stacks()`, `used()` and `slots()` of the allowance, `point()` |
| `ArenaEvent.Announced` | API 13: an announcement went out from this server: `stage()` (the minutes left as a number, normally `30`, `10`, `5` or `1` but fewer for a start added late; `now`; `skip`), `startMillis()`, `reach()`, `text()` |
| `ArenaEvent.Exit` | a raider's raid is over for them: `how()` (`GATEWAY`, `DOOR`, `DIED`, `MISSING`, `CRASHED`, `STOPPED`), `kept()` and `lost()` stacks on the way out |

## Region changes (`RegionChangedEvent`)

Since API 10 (SU-RG3). Posted on the Forge bus after a region of this server was created, changed or removed, by any route: commands, the admin screen, the region map, purchases, abandons, wipes, resets, the admin api and shared storage. It comes at the end of the server tick in which the change happened, once per region per tick with its last state (D181): `level()`, `regionId()`, `change()` (`CREATED`, `CHANGED`, `REMOVED`), `version()` (as `RegionView.version()`; for a removal the last one), `timerOnly()` (true when only a mine's timer moved, the version did not), `renamedFrom()` (on the `CREATED` of a rename: the old id, the first one when renamed twice in a tick; the old id gets a `REMOVED`; also on a `CHANGED` when a region was renamed onto an id removed earlier in that tick). A storage reconcile that replaces a region is a `CHANGED`. Not cancellable. Other servers' regions do not post it on this server.

## Exemptions

`RegionGuardApi.get().regions().addExemption((level, pos, flag, player) -> ...)` registers an `api.Exemption`: a rule that lifts a region's decision for a player in a spot, the way the Shatter Totem rule does. Exemptions are asked only when a region would refuse a player, never for the world's own events (fire, fluids, mobs), on the server thread and possibly every tick for a moving player, so keep them quick. Register once, early.

## Events (Forge bus, `com.mrgregles.bsp_region_guard.api.event`)

| Event | When | Cancel means |
|---|---|---|
| `RegionEnterEvent` | a player is about to enter a region; one event per region, with `regionId()`, `dimension()` and `byTeleport()` | the player is put back where they came from |
| `RegionLeaveEvent` | a player is about to leave a region; same fields | the player is put back inside |

Both extend `PlayerEvent`; `getEntity()` is the `ServerPlayer`. They fire from the server tick, so a listener may teleport or message the player freely.

| `MineResetEvent` | a mine starts refilling (players inside already moved out); `level()`, `mineId()`, `blocks()` | not cancellable |
| `ClaimPurchasedEvent`, `ClaimAbandonedEvent` | see the claims section; `ClaimAbandonedEvent.system()` is true when no player acted (a player reset, or staff through `admin().remove`) | not cancellable |
| `RegionChangedEvent` | a region of this server was created, changed or removed (API 10; see Region changes) | not cancellable |
| `RegionTriggerEvent` | a region trigger fired for a player: `player()`, `regionId()`, `cause()` (ENTER, EXIT, TIMER, SHUTDOWN), `destinationServer()` (empty = this server), `destinationWorld()`, `x() y() z()`, `message()`; cancel to take the move over | cancellable |
| `ArenaEvent` and its kinds | arenas and raids (API 12; see Arenas above) | not cancellable |
| `RemoteMessageEvent` | another server published a message through the shared storage: `source()`, `kind()`, `dimension()`, `regionId()`, `payload()`; publish with `storage.RegionMirror.active().publish(kind, dimension, regionId, payload)` (null when storage is off) | not cancellable |

## Mines (`RegionGuardApi.get().mines()`)

A mine is a region of type `mine`; admins set its fill table, interval, spawn and back warp. `MineResetEvent` fires after each reset. Server thread.

| Call | Gives |
|---|---|
| `isMine(level, id)` | true when the region exists in that world and is a mine |
| `reset(level, id)` | resets it now (players inside are moved to its spawn first, the fill is written over a few ticks); the message a player would see |
| `secondsToReset(level, id)` | seconds to the next automatic reset; -1 when none is planned or the id is not a mine |
| `mineHolding(player)` | `Optional<String>`: the mine whose box the player's body overlaps, the same test a reset uses. The shell around a mine never counts, and a player standing on top of a mine is not in it. With overlapping mines: the highest priority, then the lowest id. Works for a dying player (`LivingDeathEvent`) and during `ServerStoppingEvent` (API 11) |
| `backWarp(level, id)` | the mine's back warp, a BSP Teleport warp name exactly as an admin typed it; `""` when none is set or the id is not a mine. Region Guard does not check that the warp still exists: a caller that finds no such warp uses `spawn` (API 11) |
| `spawn(level, id)` | `Optional<MineSpot>`: where a reset sends the players inside, the mine's set spawn, else just above the top of its centre (also when the set spawn is in a world this server doesn't have); empty when the id is not a mine in that world (API 11) |

`MineSpot(String dimension, double x, double y, double z, float yaw, float pitch)`: `dimension` is a dimension id such as `minecraft:overworld`, always a world of this server.

**Logins inside a mine.** About 2 seconds (40 ticks) after a player logs in, Region Guard checks them: when their body overlaps a mine's box and they are inside solid blocks (only blocks count: a boat, a shulker or the world border next to them doesn't), they are moved to the mine's spawn with the action-bar line "<mine> reset while you were away.". A player in a dug-out part of the box stays where they are, and spectators are left alone. The check comes after BSP Teleport's landings, so a landing inside a refilled mine is caught too.

Internally, mines are run by `mine.Mines` and `mine.MineData`; other mods use only `MineService`.
