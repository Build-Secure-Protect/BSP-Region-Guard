# BSP Region Guard API

Other mods compile against the package `com.mrgregles.bsp_region_guard.api` (with its `event` subpackage) and the flag types `flag.Flag`, `flag.StateFlag`, `flag.State` and the constants in `flag.Flags`. Everything else may change without notice. Every public type and method in `api` carries javadoc (`./gradlew javadoc`).

## Getting the API

```java
RegionGuardApi api = RegionGuardApi.get();
```

Available from `FMLCommonSetupEvent` on; call the services on the server thread. A mod that treats Region Guard as optional checks `ModList.get().isLoaded("bsp_region_guard")` and keeps every call in one class.

`RegionGuardApi.API_VERSION` is raised whenever a method is added or changed. **Version 2** (2026-10-14): claims are paid from the BSP Core bank in Shatter Pieces and `purchasePlot`, `purchaseOpen`, `enlarge` answer through a callback; `Cuboid` (from `region`), `Exemption` (from `region.RegionQuery.Exemption`) and the new `Border` are in `api`; `regions().bounds` and `regions().border` are new. **Version 3** (2026-10-15): `RegionTriggerEvent.Cause.EDGE`, fired when a player chooses to travel across a world edge linked to another server (region `__global__`, a cross-server destination 16 blocks inside the other world's edge). A listener that handles every cross-server `RegionTriggerEvent` (as BSP Teleport's does) needs no change. **Version 4** (2026-10-15): `claims().selection(player)`, `claims().claimsNear(level, area)` and `bounds()` on `ClaimPurchasedEvent` / `ClaimAbandonedEvent`, for BSP Core's Land Office. **Version 5** (2026-10-15): `serverId()`. **Version 6** (2026-10-23): plots can be priced in Shatter Coins; `claims().paysInCoins()` and `claims().priceText(level, regionId, amount)`. **Version 7** (2026-11-05): `api.client.BannedListView` (client only): `open(regionId)` and `count(regionId, answer)` show a region's banned blocks and items to the player, for the Land Office. **Version 8** (2026-11-05): plot lists per Land Office: `claims().plotsForSale(level, office)`, `claims().openAreas(level, office)`, `claims().listedAt(level, office, regionId)`, and `api.client.OfficePlotsView.open(office)` (client only) for the Land Office's ADMIN key. **Version 9** (2026-11-08): `regions().edgeWorlds()` with the records `EdgeWorld` and `EdgeTarget`: every world on the network with a border or edge links, read only (BSP Teleport request TR6).

Value types in `api`: `Cuboid` (a box of whole blocks, both corners inclusive: `of`, `contains`, `intersects`, `sizeX/Y/Z`, `area`, `volume`), `Border` (a world border: a square `size` blocks across around `centerX, centerZ`: `contains`, `toEdge`, `minX ... maxZ`), `ClaimResult`.

## Services

| Call | What |
|---|---|
| `regions().regionIdsAt(level, pos)` | ids of the regions at a position, highest priority first, world default last |
| `regions().allows(level, pos, flag, player)` | whether a state flag allows the action there (exemptions included); flags are the constants in `flag.Flags`. For `teleport-in`, `teleport-out`, `set-home`, `totem-place` and `totem-drop` it also answers no inside a BSP-Core Anti Totem zone that blocks the same rule, and `teleport-in` and `set-home` answer no outside the world border, so callers need ask only Region Guard |
| `regions().value(level, pos, flag)` | a flag's value there, or null |
| `regions().bounds(level, regionId)` | a region's `Cuboid`, or null for an unknown id, the world default, or a region made without corners that has none yet (since 2026-10-22; such a region applies nowhere) |
| `regions().border(level)` | the world's `Border`, or null when it has none (it belongs to the world's global region; set with `/rg border`) |
| `regions().edgeWorlds()` | every world on the network with a border or edge links, as a `List<EdgeWorld>` (API 9; see Edge links below) |
| `regions().registerFlag(flag)` | add your own flag before the server starts; it appears in the admin screen |
| `regions().addExemption(exemption)` | lift region rules for a player in a spot (an `api.Exemption`, see below) |
| `serverId()` | this server's name in the shared storage (`storage.serverId`), which must equal its Velocity server name; given even when shared storage is off, so a mod can check it against its own name for this server |
| `claims()` | see Claims below |
| `mines().isMine / reset / secondsToReset` | mines |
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

## Exemptions

`RegionGuardApi.get().regions().addExemption((level, pos, flag, player) -> ...)` registers an `api.Exemption`: a rule that lifts a region's decision for a player in a spot, the way the Shatter Totem rule does. Exemptions are asked only when a region would refuse a player, never for the world's own events (fire, fluids, mobs), on the server thread and possibly every tick for a moving player, so keep them quick. Register once, early.

## Events (Forge bus, `com.mrgregles.bsp_region_guard.api.event`)

| Event | When | Cancel means |
|---|---|---|
| `RegionEnterEvent` | a player is about to enter a region; one event per region, with `regionId()`, `dimension()` and `byTeleport()` | the player is put back where they came from |
| `RegionLeaveEvent` | a player is about to leave a region; same fields | the player is put back inside |

Both extend `PlayerEvent`; `getEntity()` is the `ServerPlayer`. They fire from the server tick, so a listener may teleport or message the player freely.

| `MineResetEvent` | a mine starts refilling (players inside already moved out); `level()`, `mineId()`, `blocks()` | not cancellable |
| `ClaimPurchasedEvent`, `ClaimAbandonedEvent` | see the claims section | not cancellable |
| `RegionTriggerEvent` | a region trigger fired for a player: `player()`, `regionId()`, `cause()` (ENTER, EXIT, TIMER, SHUTDOWN), `destinationServer()` (empty = this server), `destinationWorld()`, `x() y() z()`, `message()`; cancel to take the move over | cancellable |
| `RemoteMessageEvent` | another server published a message through the shared storage: `source()`, `kind()`, `dimension()`, `regionId()`, `payload()`; publish with `storage.RegionMirror.active().publish(kind, dimension, regionId, payload)` (null when storage is off) | not cancellable |

Mines are driven by `com.mrgregles.bsp_region_guard.mine.Mines` (`reset`, `schedule`, `secondsToReset`, `makeShell`, `spawnOf`) and `MineData` (fill table, interval, spawn); a `MineService` in the `api` package wraps them in Phase 9.
