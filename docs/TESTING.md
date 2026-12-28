# Testing BSP Region Guard in game

What to try after each build, in the order the features were added. Tick what works, note what does not. Claude cannot run the client, so this list is the hand-off between a build and the owner.

Headless checks already run by Claude: `./gradlew runGameTestServer` (43 tests: regions, every enforcement rule a server can exercise, movement, mixins, the totem rule, the screens' server side, claims, mines, and LuckPerms with the real LuckPerms Forge mod loaded from `libs/`).

**LuckPerms on the live network.** Verified on a local Mohist 1.20.1 server with the Bukkit edition of LuckPerms (5.5.87): the startup log says `LuckPerms reached through the Bukkit edition` and `rg ranks` lists the groups. On the live backends, check for the same two lines. The local test server lives in `server/` (not committed): `tools/setup_test_server.sh` copies the current jars, `server/start.sh` starts it, `tools/rcon.py "<command>"` runs console commands. **BSP Core must be the `-slim` jar on Mohist** (request RG-C4 to BSP Core): the full jar's bundled MySQL driver clashes with Mohist's own.

## Phase 1: regions, flags and commands (build 0.1.0, 2026-10-10)

Setup: a world with BSP Core installed; you are an operator or a BSP Core admin.

- [ ] Server log on start shows `BSP Region Guard ready. LuckPerms: ... BSP-Teleport: ...`.
- [ ] `/rg wand` gives a Region Wand (handheld stick with a turquoise crystal). It also appears in the Tools creative tab.
- [ ] Left-click a block with the wand: action bar says "First corner set to x, y, z" and the block is **not** broken. A gold particle marks the corner while the wand is held.
- [ ] Right-click another block: "Second corner set to ... (w x h x d, n blocks)". The box is outlined with turquoise particles while the wand is in either hand; put the wand away and the outline stops.
- [ ] `/rg pos1` and `/rg pos2` set the corners at your feet.
- [ ] `/rg define test` creates the region; `/rg list` shows it with its bounds and priority 0; `/rg info test` shows type, bounds, no owners, no flags.
- [ ] Stand inside it: `/rg here` lists `test`. Step outside: "No region here."
- [ ] `/rg flag test pvp deny`, then `/rg flag test pvp` shows `deny`, `/rg info test` lists `pvp=deny`. `/rg flag test pvp clear` removes it.
- [ ] `/rg flag test greeting Welcome to the test area` stores the whole sentence.
- [ ] `/rg flag test teleport here` then move away and `/rg teleport test` brings you back to that spot and facing. Without a teleport flag, `/rg teleport test` lands you on top of the region's centre column.
- [ ] `/rg addmember test <your name>` then `/rg info test` lists you under Members; `/rg addowner test <name>` moves you to Owners.
- [ ] `/rg flag test deny-spawn minecraft:creeper,minecraft:zombie` is accepted; `/rg flag test heal-delay abc` is refused with a plain message.
- [ ] `/rg define other 5` with a second selection overlapping the first; `/rg here` lists `other` before `test`.
- [ ] `/rg parent other test` then `/rg info other` shows "Inherits: n flags from test". `/rg parent test other` is refused ("loop").
- [ ] `/rg flag __global__ pvp deny` creates the world default region; `/rg list` shows it as "world default"; `/rg here` anywhere lists `__global__` last.
- [ ] Leave the world and come back (or restart the server): `/rg list` still shows every region with its flags.
- [ ] `/rg remove test`: gone from `/rg list`; `other` now has no parent.
- [ ] Tab completion offers region ids, flag names and, for state flags, `allow`, `deny`, `clear`.

## Phase 2a: event-driven protections (build 0.1.0, 2026-10-10)

Setup: `/rg define test` around a small area with a chest, a door, a bed, a lever, a crop and some grass in it. Test as a **non-admin** second account where it says "stranger" (admins bypass; `/rg bypass` turns your bypass off so you can test alone).

- [ ] Stranger: breaking a block in `test` is refused and the action bar says "You can't do that here." once, not every swing. Outside the region breaking works.
- [ ] `/rg flag test deny-message Keep out` changes the message.
- [ ] Stranger: placing a block, opening the chest, opening the door, flipping the lever, sleeping in the bed, using flint and steel, placing a boat on water, filling or emptying a bucket, hoeing dirt, bone-mealing a crop: all refused. `/rg addmember test <stranger>` and all of them work.
- [ ] `/rg flag test build allow`: strangers may do everything; `/rg flag test build deny`: even members are stopped; `/rg flag test block-break allow` then members and strangers may break but still not place.
- [ ] `/rg flag test pvp deny`: two players inside cannot hit each other; one inside and one outside cannot either; both outside can. Arrows count.
- [ ] `/rg flag test mob-damage deny`: a zombie inside cannot hurt you. `/rg flag test invincible allow`: nothing hurts you inside, including lava and falling.
- [ ] `/rg flag test fall-damage deny`: jump from the region's top edge inside it without damage.
- [ ] `/rg flag test item-drop deny`: pressing Q keeps the item in your inventory. `item-pickup deny`: items on the floor inside cannot be picked up.
- [ ] `/rg flag test tnt deny`: TNT lit inside does nothing; TNT lit just outside breaks blocks outside but none inside the region. Same with `creeper-explosion` and a creeper.
- [ ] `/rg flag test mob-spawning deny` at night: no mobs spawn inside while they spawn outside. `/rg flag test deny-spawn minecraft:creeper`: zombies spawn inside, creepers do not. Spawn eggs follow the same rules.
- [ ] `/rg flag test lightning deny`: a trident with Channeling in a thunderstorm does not strike inside; `/summon lightning_bolt` inside does nothing.
- [ ] `/rg flag test crop-growth deny`: crops and saplings inside do not grow (speed up with `/gamerule randomTickSpeed 200`).
- [ ] `/rg flag test pistons deny`: a piston inside does not move; a piston outside pointing in does not push a block into the region.
- [ ] `/rg flag test enderpearl deny`: throwing a pearl from inside or into the region is refused with a message; `chorus-fruit-teleport deny` likewise.
- [ ] `/rg flag test enderman-grief deny`: endermen do not pick up blocks inside. `/rg flag test ravager-grief deny` likewise if you can find a ravager.
- [ ] `/rg flag test blocked-cmds home,spawn`: `/home` inside says "You can't use /home here." but works outside. `/rg flag test allowed-cmds rg,msg`: only those commands work inside.
- [ ] `/rg flag test send-chat deny`: chatting inside is refused. `/rg flag test receive-chat deny`: a player inside sees no chat from others; players outside still see each other.
- [ ] `/rg flag test exp-drops deny`: killing a mob inside drops no XP orbs.
- [ ] Item frames inside: a stranger cannot rotate the item or break the frame; paintings cannot be hit down; arrows from outside do not break them.
- [ ] `/rg bypass` as an admin: off means regions stop you like anyone else; on means they do not.

## Phase 2b: movement rules (build 0.1.0, 2026-10-10)

Same `test` region. "Stranger" means a non-member who is not an admin (or an admin after `/rg bypass`).

- [ ] `/rg flag test entry deny`: a stranger walking in is pushed back a step with "You are not allowed in there." (once, not every tick). A member walks in. `/rg flag test entry-deny-message Members only` changes the text. Sprinting, jumping and riding a horse into the region are all pushed back.
- [ ] Ender pearl or `/tp` into an `entry deny` region as a stranger: you land, then are moved just outside the nearest face.
- [ ] `/rg flag test exit deny`: a stranger inside cannot walk out; a member can. `/tp` out works (exit-via-teleport default allow); `/rg flag test exit-via-teleport deny` and `/tp` out puts you back. `/rg flag test exit-override true` lets everyone out.
- [ ] `/rg flag test greeting Welcome!` and `farewell Bye!`: chat lines on entering and leaving. `/rg flag test greeting-title Test Area\nHave fun` shows a title with a subtitle.
- [ ] `/rg flag test notify-enter true`: another admin online sees "[Region Guard] <name> entered test in minecraft:overworld".
- [ ] `/rg flag test game-mode adventure`: a survival player becomes adventure inside and survival again outside. Log out inside, log in and walk out: still restored to survival.
- [ ] `/rg flag test time-lock midnight`: inside it looks like night and the sun does not move; outside the real time returns. `weather-lock downfall`: rain inside only; `weather-lock clear` during a real storm: dry inside, storm returns outside.
- [ ] `/rg flag test heal-delay 1` and `heal-amount 2`: lose health, stand inside, gain a heart every second up to full. `heal-max-health 10`: healing stops at five hearts. `heal-amount -1`: lose half a heart a second; `heal-min-health 2` stops it at one heart.
- [ ] `/rg flag test feed-delay 1` and `feed-amount 1`: hunger refills inside; `feed-amount -1` with `feed-min-hunger 6` drains to three shanks and stops.
- [ ] `/rg flag test spawn here` at a chosen spot, then `/kill` while standing in the region: you respawn at that spot. Die outside the region: normal respawn.
- [ ] `/rg flag test allowed-ranks vip`: on a server **with** LuckPerms, a player without the `vip` group is refused, a member or a `vip` player gets in. Without LuckPerms everyone gets in and the log warns once.

## Phase 2c: world rules (mixins) (build 0.1.0, 2026-10-11)

Same `test` region. Speed things up with `/gamerule randomTickSpeed 100` where a rule depends on random ticks, and set it back to 3 afterwards.

- [ ] `/rg flag test fire-spread deny`: light a wooden floor with a border inside the region: fire spreads across the outside part and stops at the border; nothing inside catches.
- [ ] `/rg flag test fire-burn deny`: fire placed on planks inside burns out without destroying them. `/rg flag test lava-fire deny`: a lava pool next to planks inside never sets them alight.
- [ ] `/rg flag test water-flow deny`: water poured just outside flows everywhere except into the region; water poured inside does not spread at all. `lava-flow deny` likewise with lava.
- [ ] `/rg flag test snow-fall deny` and `ice-form deny` in a snowy biome during snowfall: snow settles and water freezes outside, not inside. `snow-melt deny` and `ice-melt deny` with torches: snow and ice inside stay.
- [ ] `/rg flag test frosted-ice-form deny`: Frost Walker boots make no ice inside. `frosted-ice-melt deny`: frosted ice inside never melts.
- [ ] `/rg flag test grass-growth deny`: dirt next to grass inside stays dirt while the same setup outside turns green. `mycelium-spread deny` likewise with mycelium. `vine-growth deny`: vines inside do not creep. `mushroom-growth deny`: mushrooms inside do not spread.
- [ ] `/rg flag test leaf-decay deny`: cut a tree's trunk inside: leaves stay. `sculk-growth deny`: a sculk catalyst inside does not spread when a mob dies next to it.
- [ ] `/rg flag test rock-growth deny`: dripstone and budding amethyst inside do not grow. `soil-dry deny`: dry farmland inside does not revert to dirt. `coral-fade deny`: coral inside survives out of water. `copper-fade deny`: copper inside does not oxidise.
- [ ] `/rg flag test dispenser-use deny`: a dispenser outside pointing into the region fires nothing; one pointing away works. A dispenser inside pointing inside also does nothing.
- [ ] `/rg flag test falling-blocks deny`: sand dropped from above into the region lands as an item, not a block; sand outside lands normally.
- [ ] `/rg flag test block-trampling deny` with turtle eggs inside: a stranger jumping on them does not break them; a member does.
- [ ] `/rg flag test natural-hunger-drain deny`: sprint and jump inside: the hunger bar does not drop. `natural-health-regen deny`: with a full hunger bar, lost health does not come back inside; a potion of healing still works.
- [ ] Set `mixins.fire = false` in `world/serverconfig/bsp_region_guard-server.toml` and restart: the fire flags do nothing; the others still work.

## Phase 2d: the Shatter Totem rule (build 0.1.0, 2026-10-11)

Needs two accounts in a world where totems can be placed (the overworld by default) and a placed Shatter Totem belonging to player A.

- [ ] Admin: `/rg define base` around A's totem with `/rg flag base build deny`, `entry deny`, `pvp deny`. Player B (not a member, not an admin) can still walk up to the totem, break and place blocks within 5 blocks of it, open the totem's panel and start a steal, and hit A there. Further than 5 blocks from the totem, inside the same region, B is stopped as usual.
- [ ] Player A (the owner) is stopped by the same region everywhere, including next to their own totem.
- [ ] Set `totem.exemptBuild = false` in `world/serverconfig/bsp_region_guard-server.toml` and restart: B can still enter, interact and fight near the totem but no longer break or place blocks.
- [ ] `/rg type base claim` in the overworld is refused with "Claims are not allowed in a PvP world". In a world not in BSP Core's `restrictions.allowedDimensions` it is accepted.

## Phase 3a: the admin screen (build 0.1.0, 2026-10-11)

As an operator or BSP Core admin, with a few regions defined (use the Phase 1 commands or the screen itself). GUI scale 2 or 3 fits the screen; at "auto" on a small window it may be clipped, say so if it is.

- [ ] `/rg gui` opens the screen on the region you stand in (or the first one). Sneak + right-click with the wand (air or block) opens it too. A non-admin gets a refusal message.
- [ ] Left list: every region with a type letter (P, C, M, S, W) and priority; the search box narrows by id or name; the filter chips narrow by type; the wheel scrolls; a scrollbar appears past 12 rows.
- [ ] MAP tab: loaded terrain shows with regions as tinted boxes in turquoise (protected), violet (claims), gold (mines, sale); the selected region has a thicker outline; the gold dot is you; unloaded chunks are dark. Clicking a box selects it (the list follows); double-click jumps to FLAGS; the wheel zooms (the scale line updates); hovering shows id, type and priority.
- [ ] FLAGS tab: categories in turquoise; state flags switch between inh / allow / deny with one click and `/rg flag <id> <flag>` agrees; text and number flags open an edit line at the bottom (Enter saves, CLEAR clears, Esc cancels); a bad value (letters in `heal-delay`) shows a message on the action bar and changes nothing; SET ONLY shows the set flags; hints appear under names on a wide window and disappear on a narrow one; inherited values show in violet.
- [ ] ACCESS tab: + ADD A PLAYER then a name and +OWN or +MEM; the x removes; an unknown name is reported.
- [ ] RANKS tab: on a server with LuckPerms the groups appear as tick boxes; without, a typed rank is added; `/rg info` lists the ranks.
- [ ] TELEPORT tab: SET HERE stores your position; GO teleports there; CLEAR removes it; the respawn point likewise (die inside to check); the message edit saves.
- [ ] INFO tab: rename, type chips (claim types refused in a PvP world), priority -10/-1/+1/+10, parent set and cleared (a loop is refused), bounds and size.
- [ ] + NEW: with a wand selection, type an id and Enter creates the region and selects it; without a selection the action bar says so. WAND gives a wand. REDEFINE moves the region to the current selection; SELECT copies the region's corners to the wand (its particles move). DELETE asks SURE? then removes.
- [ ] Two admins with the screen open: a change by one shows for the other after they click anything (there is no push yet; note it if it bothers you).
- [ ] Open the screen in the nether: the title says NETHER and lists that world's regions only.

## Phase 3b: regions drawn in the world (build 0.1.0, 2026-10-11)

- [ ] As an admin, every region within 256 blocks shows as a box with a thin outline, faint faces and its id floating above the centre; colours by type (turquoise protected, violet claim, gold mine or sale). Walk inside: the faces fade a little and the box stays readable.
- [ ] Press B: "Regions hidden." and the boxes vanish; B again brings them back. The key can be changed under Controls, category BSP Region Guard.
- [ ] Set wand corners: each corner gets a small gold frame; with both set, the selection box is gold. `/rg select <id>` and the screen's SELECT button move the gold box to that region.
- [ ] Define a region in the screen or with `/rg define`: the box appears at once without reopening anything. Delete it: it disappears. Redefine: it moves. A second admin online sees the same without doing anything.
- [ ] Change world (nether portal): only that world's regions show. Die and respawn: regions still show.
- [ ] As a non-admin player: no admin regions are drawn. Make the player an owner of a region of type claim (`/rg type <id> claim` in a non-PvP world, `/rg addowner <id> <name>`): that one box shows for them in violet, and B hides it. A `plot_for_sale` region shows for them in gold.
- [ ] Log out and in: boxes are there straight away.
- [ ] Look at a region from 100 blocks away: box visible, label gone (labels show within 96 blocks).

## Phase 4a: claims (build 0.1.0, 2026-10-11)

Claims need a world that is not a PvP world: either a second dimension not in BSP Core's `restrictions.allowedDimensions`, or `claims.allowInPvpWorlds = true` in `world/serverconfig/bsp_region_guard-server.toml` for testing (from 2026-10-23 also `/rg claims pvp allow` in that world, or `pvp` deny on its world default). Claims are paid from the BSP Core bank in Shatter Pieces (D31, from 2026-10-12). Set the test player's balance with `/bsp bank set <player> 0` and `/bsp bank give <player> <pieces>`; `/bank` shows it (new accounts start with BSP Core's starting pieces, 500 by default).

- [ ] Admin: define a region and `/rg sale shop1 100`: `/rg info shop1` says plot for sale; every player sees its gold box in the world and `/claim list` lists it with the price. The SALE tab shows the price; SET PRICE 0 takes it off sale.
- [ ] Player with 0 pieces: `/claim quote shop1` names the price and says what the bank holds. With 150 pieces: `/claim buy shop1` takes 100 (the bank log shows it, paid to Region Guard), the box turns violet (a claim), `/claim here` says it is yours, you can build inside while another player cannot, and the admin screen lists it as a claim with you as owner.
- [ ] `/claim add shop1 <friend>`: the friend can build; `/claim remove` stops that. `/claim flag shop1 pvp deny` works; `/claim flag shop1 tnt deny` is refused with the list of allowed flags.
- [ ] `/claim abandon shop1`: 50 pieces back into the bank, the region is for sale again at 100, the box is gold again.
- [ ] Admin: a big region and `/rg open field 2` (2 pieces per block). Player: `/claim tool`, outline 3 x 3: `/claim buy field` refuses (too small); outline partly outside: refused; outline 6 x 6: `/claim quote field` says 72 pieces; `/claim buy field` creates `field-<name>-1` as a violet box from bedrock to sky, 72 pieces taken from the bank. A second outline overlapping it: refused. With `claims.maxPerPlayer = 1`, a second plot elsewhere: refused with the limit.
- [ ] `/claim enlarge field-<name>-1` with a bigger outline containing the plot: pays for the added blocks only; a smaller or shifted outline is refused.
- [ ] `/claim abandon field-<name>-1`: refund, the box disappears.
- [ ] Wipe: as a BSP Core admin (in the config list, or op when the list is empty), `/rg claims wipe` prints the count, the world and a four-digit code; `/rg claims wipe 0000` (wrong) wipes nothing; the right code within a minute removes every claim of that world, keeps plots for sale and protected regions, names the backup file, and other admins online see a notice; `/rg claims backups` lists it; `/rg claims restore <file>` brings the claims back with their owners. A non-admin op is refused when the admin list is set.
- [ ] In a PvP world: `/rg sale` and `/claim tool` are refused with a message about PvP worlds.

## Phase 4b: the player claim screen (build 0.1.0, 2026-10-11)

As a non-admin player in a world where claims are allowed, owning at least one claim (buy one with `/claim buy` first).

- [ ] `/claim gui` opens on the claim you stand in; sneak + right-click with the plot tool does the same (an admin gets the admin screen instead). Without a claim the screen lists what is for sale and offers the PLOT TOOL.
- [ ] The map on the left shows your plot outlined in violet with the area around it; the wheel zooms. With two claims, the arrows in the header step between them.
- [ ] "+ add", a name, Enter: the member appears as a chip; its x removes them. Adding yourself says you are the owner already; an unknown name is reported.
- [ ] The RULES switches cycle grey (follow the area) to on to off with each click; `/rg flag <claim> <flag>` as an admin agrees (grey = not set, on = allow, off = deny). Only the flags from the config list (or the plot's own list) appear.
- [ ] MESSAGES: edit "on entering", type a greeting, Enter: walking into the claim shows it; empty text clears it.
- [ ] ENLARGE with no outline says to outline first; with a bigger outline containing the plot it pays and the box grows (plots outlined in an open area only).
- [ ] TELEPORT puts you on top of the claim's centre.
- [ ] GIVE UP asks "REALLY GIVE UP?" then refunds and closes the claim; the screen moves to your next claim or the empty state.
- [ ] Admin: `/rg plotflags shop4 greeting,chest-access` then a buyer of shop4 sees only those two rules on the screen and `/claim flag shop4 entry deny` is refused with the allowed list; `/rg plotflags shop4 default` restores the config list. The SALE tab shows the list and lets you edit it.
- [ ] Totem rule (needs `claims.allowInPvpWorlds = true` or totems allowed in the claim world): in a claim with "strangers may enter" switched off, placing a Shatter Totem is refused with a message; switch it back to grey and the totem can be placed; with the totem standing inside, switching PvP off is refused ("A Shatter Totem stands in this claim"), while a greeting still works.

## Phase 5: mines (build 0.1.0, 2026-10-11)

- [ ] Define a region (say 20 x 8 x 20) and `/rg mine create quarry`: `/rg info quarry` shows type mine with `block-break=allow`, `block-place=deny`. The box turns gold in the world.
- [ ] `/rg mine add quarry minecraft:stone 80`, `minecraft:iron_ore 15`, `minecraft:gold_ore 5`, `minecraft:diamond_ore 1`: `/rg mine info quarry` lists them with percentages. `/rg mine add quarry minecraft:nothing 5` is refused.
- [ ] `/rg mine reset quarry`: the box fills with stone and ore veins (clusters, not speckles); a second reset gives a different layout. A large mine (60 x 30 x 60) fills over a few ticks without freezing; lower `mines.blocksPerTick` in the server config to watch it fill in strips.
- [ ] Stand inside and reset: you are moved just above the mine. `/rg mine spawn quarry` elsewhere, then reset from inside: you land at that spot.
- [ ] `/rg mine interval quarry 90`: `/rg mine info` shows the countdown; players within 48 blocks get "resets in 60 seconds" and "in 10 seconds" in chat and on the action bar, then "has been reset" when it fires. `/rg mine interval quarry 0` stops it.
- [ ] Any player can dig in the mine but cannot place blocks there. `/rg mine shell quarry 5`: a region `quarry_shell` appears 5 blocks around; inside the shell but outside the mine, digging says "Only the mine can be dug here." and placing is refused; beyond the shell the world behaves as before. An admin with bypass can still dig the shell.
- [ ] `/rg flag quarry allowed-ranks vip` (with LuckPerms): a player without the group is pushed back at the mine's edge; a `vip` player digs. `/rg ranks <player>` shows an online player's groups.
- [ ] Admin screen, MINE tab: on a non-mine region, MAKE THIS A MINE; on a mine, the fill table with x to remove, + ADD BLOCK ("minecraft:coal_ore 10"), INTERVAL, RESET NOW, SET SPAWN / MOVE SPAWN, MAKE SHELL / RESIZE SHELL, and the live countdown.

## Phase 7: shared storage (build 0.1.0, 2026-10-12)

Needs a MySQL database reachable from two test servers (two copies of `server/` on different ports work), each with its own `storage.serverId` and the same `tablePrefix`. On Forge backends BSP Core's full jar must be present for the driver; on Mohist the slim jar.

- [ ] With `storage.mode = mysql` and the details filled in, the log says `Region storage connected: mysql ...` and `Region storage reconcile for minecraft:overworld: ...` for each world; `/rg storage status` shows the server id, the poll interval and zero errors. A wrong password shows the error in `/rg storage status` and the server keeps running.
- [ ] Define a region: the `bsp_rg_regions` table gains a row for this server id with the region's id and version; change a flag: the version rises; delete it: the row has `deleted = 1`.
- [ ] Stop the server, delete `world/data/bsp_region_guard_regions.dat`, start again: the regions come back from the database (log line counts "added").
- [ ] Second server with another `serverId`: `/rg storage servers` on either lists both servers with their region counts; neither sees the other's regions in `/rg list`.
- [ ] A mine with the same id and world on both servers: `/rg mine reset quarry` on one resets it on the other within `pollSeconds` (the other's log shows the reset, players there see the warning line). With `syncMineResets = false` it does not.
- [ ] `/rg storage sync` re-runs the reconcile for the current world.

## Phase 8a: region triggers (build 0.1.0, 2026-10-12)

- [ ] `/rg trigger add test enter here Welcome!` while standing at a spot outside the region: walking into `test` shows "Welcome!" and puts you at that spot. `/rg trigger list test` shows it; `/rg trigger remove test 1` removes it.
- [ ] `/rg trigger add test exit minecraft:the_nether 0 70 0`: leaving the region sends you to the nether at that position.
- [ ] `/rg trigger add test timer 10 here`: standing inside, every 10 seconds you are moved to the spot.
- [ ] `/rg trigger add test shutdown here`: stop the server while standing inside: the log shows the trigger firing (the move itself needs BSP Teleport for another server; locally you are already leaving).
- [ ] `/rg trigger add test enter lobby/minecraft:overworld 0 64 0 See you there`: with no BSP Teleport installed, nothing moves and the log warns that no teleport mod handled it (or, with storage on, a `trigger` message appears in the messages table).

- [ ] Admin screen, TELEPORT tab: the triggers list shows what `/rg trigger list` shows; x removes one; pick a cause chip, + ADD, type `here` (or `30 here` for a timer), Enter: the trigger appears and works.
- [ ] (Replaced on 2026-10-15 by the server switcher; see that section.)

Not yet in this build: BSP Core's shop screen (RG-C3). (BSP Teleport's side of cross-server triggers exists since 2026-10-12; Redis since 2026-10-14.)

## 2026-10-12: bank payments, BSP-Core 1.0.1, Anti Totem zones, shutdown flush (build 0.1.0)

Needs BSP-Core 1.0.1 (its `api` package and bank). On the Mohist test server, `tools/setup_test_server.sh` now copies the slim jar of the version in `gradle.properties`.

- [ ] Bank payments: repeat Phase 4a with the bank. Also: with 100 pieces, `/claim buy` a plot priced 150 is refused with what the bank holds, and nothing changes. The bank log (`/bank`) names Region Guard as the other side of each purchase and refund.
- [ ] An admin gives up someone else's claim while that player is offline: the owner's bank gets the refund (check `/bank` when they log in).
- [ ] On a network (BSP Core with shared storage): two players try to buy the same plot at the same moment; one gets it, the other is told someone else is buying it (or, if their charge went through first, gets the money back).
- [ ] Anti Totem zones (D32): put a BSP Core Anti Totem zone with "teleport in" blocked somewhere without any region; BSP Teleport refuses a teleport into it (Region Guard answers no for `teleport-in` there). Same for "totem place" if BSP Core asks Region Guard.
- [ ] Shutdown landings (TR2): with storage on and a shutdown trigger to another server, stop the server; the player lands at the trigger's position on the holding server, not its spawn. The log shows no "queued writes not sent" warning.

## 2026-10-14: Redis messaging (build 0.1.0)

Needs the network set up as in `docs/NETWORK.md`: MySQL and Redis on the main machine, at least two backends with `storage.mode = mysql`, `storage.redis.enabled = true`, the same `tablePrefix` and `channel`, different `serverId`s. Built and tested headless only (54 GameTests against a fake Redis); this is the first real run.

- [ ] Start each backend: the log says `Region storage connected: mysql ...` and `Redis connected (redis <host>:6379, channel bsp_rg:messages)`. `/rg storage status` says the table is read every 30 s and Redis is `connected` with no error.
- [ ] Wrong Redis password on one backend: its log warns "Redis refused the login", `/rg storage status` shows it, the server keeps running and still gets messages (within 5 s, from the table).
- [ ] A mine with the same id and world on two backends: `/rg mine reset quarry` on one resets it on the other **at once** (not after a few seconds). `/rg storage status` on the receiver counts one received message.
- [ ] Stop Redis on the main machine: within a few seconds each backend's log warns once and `/rg storage status` says `down` and reading every 5 s. A mine reset still reaches the other server, within about 5 s. Start Redis again: the logs say "Redis connected again" within about 30 s, status is `connected`, resets are instant again. Nothing is reset twice.
- [ ] With BSP Teleport: a cross-server shutdown trigger (`/rg trigger add <region> shutdown <holding server>/minecraft:overworld x y z`), stop the backend while standing inside: you land at that spot on the holding server (the landing message goes out through Redis before the server finishes stopping).
- [ ] Watch for a while with players moving between servers: no "queued writes not sent" warning on stop, and the "not sent" count in the status stays at 0 while Redis is up.

## 2026-10-14: commands and screen share their edit rules (build 0.1.0)

Every edit the admin screen makes now goes through the same code as the `/rg` command. Re-check a few edits from both sides:

- [ ] `/rg sale shop1 100`, then `/rg sale shop1 0`: the plot is no longer for sale (gold box gone, `/claim list` does not list it). The same from the SALE tab (SET PRICE 0).
- [ ] On a mine, SET PRICE 0 in the SALE tab: the region stays a mine.
- [ ] `/rg open <an owned claim> 5`: refused, the claim is untouched.
- [ ] Screen: world default selected, change its priority: refused with a message.
- [ ] Screen and commands: flags, owners and members, ranks, parent, type, rename, redefine, select, teleport, triggers and the MINE tab behave as before; a failed edit shows the same sentence the command gives.

## 2026-10-14: world border (build 0.1.0)

- [ ] `/rg border set 200` in the Overworld: the chat line shows the square (x -100 to 100, z -100 to 100) and Minecraft's wall appears at it. `/rg border` repeats it.
- [ ] Walk towards the edge: about 10 blocks before it the action bar says how far the edge is (once per approach). Walk into the wall: you cannot pass (Minecraft's wall). With F3 off and an elytra or a boat along the edge: same.
- [ ] Set `/rg border set 100` while standing 80 blocks out: within a tick you are moved just inside onto solid ground with "You have reached the edge of the world."
- [ ] In the Nether: `/rg border set 300`: there is no visible wall, but stepping over the edge puts you back with the message; on a horse or in a boat you move back with it. The Nether is not limited by the Overworld's 200 (the Overworld wall does not show up in the Nether).
- [ ] Log out, `/rg border set 50` from the console for that world, log back in outside: you are moved inside.
- [ ] With BSP Teleport: a home or a teleport to a spot outside the border is refused.
- [ ] `/rg flag __global__ border-message "Turn back, traveller"` and `/rg flag __global__ border-warning "Here be dragons"`: the new texts show.
- [ ] As a BSP Core admin with bypass on, walk out past the Nether border: nothing stops you; `/rg bypass` off: you are pushed back like anyone.
- [ ] `/rg border off` in the Overworld: the wall disappears.

## 2026-10-15: edge links between servers (build 0.1.0)

Needs two backends on the proxy with shared storage (and Redis if available), BSP Teleport on both, `storage.serverId` equal to each server's proxy name (the log warns if not), and a border on each (`/rg border set 400` on A, `/rg border set 600` on B, both in the Overworld). Built and tested headless only (62 GameTests); the screens have not been seen in game.

- [ ] On A: `/rg gui`, select the world default: the tabs are MAP, FLAGS, ACCESS, RANKS, TELEPORT, INFO, BORDER (no SALE or MINE). BORDER shows A's world in the middle ("BORDER 400 wide, around 0, 0") and four + LINK slots.
- [ ] Click + LINK on the east slot: a list shows B's Overworld with its west edge first. Pick it: the east slot names B, "its west edge - 600". `/rg border links` on A says the same; on B (after a moment, or reopen the BORDER tab) the west slot names A with "made on A".
- [ ] On A, walk east: about 10 blocks before the edge the warning shows; at the wall a window asks "Beyond this edge is B" with the arrival point. STAY: the window closes, you stand at the edge, nothing asks again while you stay near it. Walk 20 blocks back west and return: it asks again.
- [ ] TRAVEL: you leave A and arrive on B 16 blocks inside its west edge, at the matching place along it (a quarter of the way along A's edge arrives a quarter of the way along B's), standing on the ground (not inside a hill or in the air).
- [ ] On B, walk back west to the edge: the window offers A. TRAVEL brings you back near A's east edge.
- [ ] Unlink from B's side (x on the west slot): A's east slot becomes + LINK again within a moment; walking into A's east edge just pushes you back with the edge message.
- [ ] With BSP Teleport removed from A: TRAVEL says travel is not available, and you stay.
- [ ] Find out with the owner whether inventory and XP follow players between your servers (that depends on how player data is shared, not on Region Guard; BSP Core carries Shatter Totems).

## 2026-10-15: screen text from the language file (build 0.1.0)

Before testing: `python3 tools/gen_assets.py && python3 tools/check_lang.py` (0 missing).

- [ ] Open the admin screen (`/rg gui`), the claim screen (`/claim gui`) and walk into a linked edge: every label, hint, button and line reads as English text. A raw key such as `gui.bsp_region_guard.set_price` anywhere means a key is missing (tell Claude which screen and where).
- [ ] Counts read naturally: "1 region" / "3 regions" in the admin header, "1 owner" / "2 owners" under a region's name, "1 px = 1 block" / "1 px = 4 blocks" under the map.
- [ ] Tabs, filter chips (ALL, PROT, ...), the FLAGS tab's inh / allow / deny switches, the type chips on INFO, the trigger causes on TELEPORT, and the BORDER tab's NORTH/EAST/SOUTH/WEST all show their labels.
- [ ] Press B (show regions): "Regions shown." / "Regions hidden."

## 2026-10-15: trigger destination completion

- [ ] Type `/rg trigger add test enter ` and press Tab: here, minecraft:overworld, overworld, the other worlds, and (with shared storage) other servers' worlds as server/world. Pick a world, space, Tab: your x y z (all three, or just x). After `here` and after z nothing is offered (the message is free text).
- [ ] `/rg trigger add test timer ` then Tab: 10, 30, 60, 300; after the seconds the destinations as above.

## 2026-10-15: server switcher in the admin screen

Needs two backends with shared storage, regions on both in the Overworld.

- [ ] On A, `/rg gui`: the header shows SERVER < A > 1 of 2 (give it ten seconds after the server starts). Click >: the frame turns gold, the header says READ-ONLY, the list and map show B's regions in their colours, only MAP, FLAGS and INFO remain, and no button changes anything. FLAGS shows B's values; INFO shows B's priority, parent, bounds.
- [ ] + THIS SERVER on the map: A's regions appear underneath in grey; clicking one does nothing.
- [ ] While looking, have someone create or change a region on A: the screen stays on B.
- [ ] BACK TO A (or Esc, or < again): back to A's regions, editing works. Reopening the screen always starts on A.

## 2026-10-15: claim wipe from the admin screen

As a BSP Core admin, in a world with a few claims (and a copy of the world, in case):

- [ ] Pick the CLAIM filter: the list shows the claims and a red WIPE ALL N CLAIMS under it. Type something in the search box: the button disappears (it always wipes every claim, so it only shows when nothing is hidden).
- [ ] Press it: the right pane shows "WIPE EVERY CLAIM IN OVERWORLD", how many claims and players, a four-digit code, a typing box with WIPE, and the seconds counting down. Type a wrong code: nothing is wiped and the answer says so. Wait a minute: the code runs out and ASK FOR A CODE appears.
- [ ] Ask again, type the right code, WIPE: the claims are gone from the list and the map, the answer names the backup file, other admins online get a chat line, and the file appears under BACKUPS.
- [ ] RESTORE on that file: the claims come back with their owners.
- [ ] A non-admin operator gets "Only BSP Core admins can wipe claims." (when BSP Core's admin list is set).
- [ ] CLOSE, or picking another filter, returns the pane to the region view.

## 2026-10-15: BSP Core's Land Office

Needs BSP Core 1.0.1 from 2026-10-15 (the Land Office) and a world where claims are allowed, with an open area.

- [ ] As a player, outline ground inside the open area with the plot tool: on the second corner the Land Office opens with the outline drawn and priced. Buying there creates the claim (Region Guard's `/claim list` shows it).
- [ ] Outline next to another player's claim: the office's map shows that claim nearby with its owner.
- [ ] Open the office from its block after outlining: it shows and prices the same outline.
- [ ] `/claim buy <area>` as a player: "Buy at a Land Office...". As a BSP Core admin: it still buys.
- [ ] As an admin with bypass on, draw a region with the wand: no Land Office opens. `/rg bypass` off: it opens.
- [ ] In the claim screen, outline a bigger plot around yours and press ENLARGE: the Land Office opens with that outline for the enlargement.

## 2026-10-17: retest after B1 and B2 (edge links)

Same setup as the edge links section: two backends with shared storage, an Overworld border on both, an edge of A linked to B.

- [ ] As a player (or `/rg bypass` off), walk to the linked edge on A: the edge-of-world warning 10 blocks before, then the travel window as soon as you stand against the wall. TRAVEL: you arrive on B 16 blocks inside its matching edge. STAY: the window closes and you are not asked again until you walk more than 13 blocks back from the edge and return.
- [ ] As an admin with bypass on: the same window appears at the wall.
- [ ] The BORDER tab shows the centre as "around 0, 0" (no "d").

## 2026-10-17: larger screens and landing on the ground (B3, B4)

The new jar on every server **and every client**.

- [ ] `/rg gui`: the admin screen is about twice as big as before (smaller only if the window has no room). Every button, the search box, list scrolling, the map (click a region) and the flag list scrolling still answer where you click. Resize the window while it is open: it re-fits.
- [ ] The claim screen (`/claim gui`) and the travel window are larger in the same way.
- [ ] `config/bsp_region_guard-client.toml`, `scale = 1.0`, reopen: the old size. `scale = 1.5`: in between.
- [ ] Travel across a linked edge several times, ending up in forest, near water and on hills: always on the ground under open sky, never in a cave or inside blocks. In the Nether (if linked) the old search still applies.

## 2026-10-18: banned blocks, server side (T10.1a)

A region (`/rg define bantest` with the wand), yourself with `/rg bypass` off, and a second account that is a member (`/rg addmember bantest <name>`).

- [ ] `/rg flag bantest deny-place minecraft:tnt`: the member can't place TNT inside ("TNT can't be placed in bantest."), it stays in their hand; they can put it in a chest inside. Outside it places as usual.
- [ ] `/rg flag bantest deny-break minecraft:bookshelf`: nobody (owner, member, stranger) can break a bookshelf inside.
- [ ] `/rg flag bantest deny-use minecraft:flint_and_steel,minecraft:lever`: flint and steel does nothing inside, levers can't be flipped.
- [ ] `/rg flag bantest deny-carry minecraft:tnt`: walk up with TNT in your inventory: you're put back at the edge with "Remove TNT from your inventory to enter bantest." Try with TNT inside a shulker box, a bundle, a backpack (Sophisticated Backpacks), and worn in a Curios slot. Drop it outside and walk in.
- [ ] With TNT in your ender chest, stand inside and open it: the TNT won't come out (click, shift-click, number keys); other items do. Outside it comes out.
- [ ] Drop TNT inside (from outside, with a dispenser or by throwing): you can't pick it up inside.
- [ ] Log out inside holding TNT (give it with `/give` first, as an admin with bypass, then `/rg bypass` off): within a second you're moved just outside.
- [ ] `@minecraft` and `#minecraft:beds` entries ban a whole mod and every bed. `/rg bypass` on: none of the bans apply to you.
- [ ] With BSP Teleport: `/tp`-style moves or homes into the region are refused while carrying TNT.

## 2026-10-19: the banned blocks editor (T10.1b)

As an admin, `/rg gui`, pick a region.

- [ ] The tab row shows BANNED at the end, and every tab still fits. BANNED opens the editor; DONE or Esc returns to the region screen on the same region.
- [ ] The right side shows the creative tabs (vanilla and modded) across the top, with arrows when there are many; clicking one lists its blocks, scrolling works, hovering shows the item's tooltip.
- [ ] Type `@minecraft`: only vanilla things. `@create` (or any installed mod): only that mod's. `@minecraft stone`: vanilla things with "stone" in the name. A plain word searches every name.
- [ ] Pick PLACE, drag TNT to the left grid: it appears with a gold frame and a P; the region's `/rg info` shows `deny-place: minecraft:tnt`. Shift-click a block on the right: it is added at once.
- [ ] Right-click the TNT on the left: P, U, B, C in turn, its frame colour changing (gold, teal, violet, red); `/rg info` follows.
- [ ] Hover a banned block: the card at the bottom shows its name, id and four switches; switching them changes the lists; x REMOVE frees it. Dragging it back to the right frees it too.
- [ ] Point at a Create block, press BAN WHOLE MOD: an entry with a star appears (`@create`).
- [ ] Close and reopen: everything is as you left it. A second admin opening the same region sees the same list.
- [ ] Check the rules from the T10.1a section still apply with lists made here.

## 2026-10-19: the banned items pop-up (T10.1c)

The new jar on the server **and** the client (network protocol 5). A region with `deny-carry minecraft:tnt,minecraft:lava_bucket`.

- [ ] Walk in carrying 12 TNT and a shulker box holding a lava bucket: you're put back and a red-framed window opens, "YOU CAN'T BRING THESE INTO <region>", showing TNT (x 12) and the lava bucket (in Shulker Box), the two lines of advice, and OK. Hovering a picture shows the item's tooltip. OK or Esc closes it.
- [ ] Keep walking into the edge: the action-bar line repeats, but the window reopens no more than every 5 seconds.
- [ ] Carry seven different banned things: six pictures and "and 1 more".
- [ ] Stand inside, get TNT (as an admin with bypass, `/give`, then `/rg bypass` off): you're moved out and the window opens.

## 2026-10-20: the plot map (T10.2)

The new jar on the server **and** the client (network protocol 6). As a BSP Core admin, in a world with a few plots for sale, a claim someone owns, and an open area.

- [ ] `/rg plotmap` (or PLOT MAP under the admin screen's list) opens a full-window map centred on you. Terrain fills in around you, then further out as you pan (drag) and zoom (wheel, 1 to 16 pixels a block). From 8 pixels a block a block grid shows; the x and z under the cursor show bottom right.
- [ ] Pan far into ground you have never visited: it fills in from the saved world. Ground never generated stays black (and is not generated: check the world folder's size or fly there).
- [ ] The PLOTS card: search, the four filters, clicking a row snaps the map to that plot. FOLD hides it.
- [ ] Click a plot for sale on the map: its card shows size, height, priority. COPY: a teal box follows the mouse; click to drop it; drag it; ROTATE or R turns it; ▲/▼ shift its height; P -/+ its priority. Over another plot it turns red with the reason; wholly inside the open area with a higher priority it turns teal.
- [ ] SNAP on: edges line up with a neighbour's within two blocks; SHIFT held, or SNAP off, places freely.
- [ ] CONFIRM with a new name: the plot appears, `/rg info <name>` shows the original's flags, banned blocks, price and buyer flags, no owner; UNDO (1) takes it away, REDO (1) brings it back.
- [ ] UNLOCK a plot for sale, drag it, CONFIRM: it moves and shows locked again. CANCEL instead: it stays and locks. Try a claim someone owns: a red question asks first.
- [ ] Do 16 actions: UNDO goes back 15.
- [ ] The world switch (< >) shows another world in a gold frame, READ-ONLY, with no COPY, UNLOCK or UNDO.

## 2026-10-20: moving a plot's blocks (T10.3)

On a copy of the world, in the plot map, with a plot for sale that has a small build inside (a chest with items, a sign, an item frame, stairs, a sheep).

- [ ] UNLOCK it, turn it once (ROTATE), switch MOVE BLOCKS on, drop it somewhere clear and CONFIRM: a progress line counts up; the build appears at the new spot turned a quarter (stairs and the chest face the new way), the chest keeps its items, the sign its text, the frame and the sheep come along; nothing is dropped on the ground.
- [ ] The old spot is natural ground again: the right height, grass or sand on top as the biome has it, no build. (No trees or ores: expected.)
- [ ] Stand inside the plot while it moves: you arrive at the same spot in the new place.
- [ ] UNDO: both spots go back as they were (the build at the old spot, the new spot as it was before).
- [ ] COPY a plot with COPY BLOCKS on: the copy has the build, the original keeps its own.
- [ ] Move a full-height 64 x 64 plot: the server keeps ticking (watch TPS); it finishes within a minute or two.
- [ ] BACKUP on a plot's card, change something inside, BACKUPS, click the newest twice (SURE? RESTORE): the change is undone. `/rg plot backups <plot>` lists the files; they are in `world/bsp_region_guard/backups/plots/`.


## 2026-10-22: region size, vertical fill and corners on the map (B6, B7)

The new jar on the server **and** the client (network protocol 7). As a BSP Core admin. Built and tested headless (98 GameTests); nothing below has been seen in a client yet.

- [ ] `/rg gui`: the admin screen fills the window with a small margin, and text is a little smaller than before. Make the window smaller and larger: it follows, never smaller than before. The region list shows more rows, the MAP tab's map is larger, FLAGS shows more flags.
- [ ] Pick a region, INFO tab: SIZE shows FROM and TO as six numbers, the size line, VERTICAL FILL (-64 to 319 in the Overworld), SET CORNERS ON MAP and USE WAND SELECTION. Click a number, change it (it turns gold), Enter: the region moves (watch in the world or on MAP). Esc while typing puts the number back.
- [ ] Type a height above the world (e.g. 400) and Enter: a red sentence, nothing changes.
- [ ] VERTICAL FILL: the region now runs from the bottom to the top of the world; `/rg info` shows it. `/rg vfill <id>` does the same; `/rg vfill` with a wand selection stretches the selection (its box in the world grows).
- [ ] `/rg redefine <id> ~ ~ ~ ~10 ~5 ~10` moves the region to typed corners.
- [ ] With no wand selection, + NEW, type `harbour`, Enter. The plot map opens with "harbour has no corners yet: click the first corner". Protected regions show as grey dotted outlines.
- [ ] Click once: a marker. Move the mouse: a teal box follows. Drag the map: it pans, no corner is placed. Click the second corner: the bar shows the size and y -64 to 319.
- [ ] Change the bar's heights (e.g. 60 to 90). CONFIRM: you are back in the admin screen on harbour with its new box; INFO shows the corners. A third click before CONFIRM starts over.
- [ ] Before giving harbour corners: the list shows NO CORNERS in gold, and the header says "no corners yet". TELEPORT, SELECT, SALE and MINE give a "has no corners yet" sentence; flags can be set. Stand anywhere with `/rg bypass` off and a `build deny` flag on harbour: you can still build everywhere.
- [ ] SET CORNERS ON MAP on a region that has corners: click new ones, CONFIRM; then PLOT MAP, UNDO (1): its old corners come back.
- [ ] CANCEL or Esc in corner mode: back to the admin screen, nothing changed.
- [ ] Plot map, normal use: UNDO and REDO are in the world card at the top right and never sit over the PLOTS card. ▾ on the picked plot's card folds it to its name; ▸ opens it again. The same on the toolbar under a copy (COPY OF ...) and on the PLOTS card. The cards are a little smaller than before.
- [ ] Another server still on the older Region Guard, sharing storage: harbour (no corners) shows there as a tiny region far below the world and protects nothing.
- [ ] B9 retest, at several zoom levels including one step out from the block grid: a white frame marks the block under the cursor; click a build's corner and compare the bar's "first corner x .., z .." with the bottom-right x and z; CONFIRM and check `/rg info` gives the same numbers. SNAP is off at first; with it on, a corner within two blocks of another region's side lands just outside it, never against the region's own old box.
- [ ] B10: the plot map's REGIONS card lists protected areas (teal) and mines (gold) as well as plots; the PROT and MINE filters show only those. Click a protected region on the map: its card shows SET CORNERS ON MAP and no COPY or UNLOCK. SET CORNERS, click two corners, CONFIRM: you stay on the map, the region has its new box and keeps its height; UNDO puts it back.

## 2026-10-23: the region map (one map with REGION, PLOT and MINE modes)

The new jar on the server and the client. As a BSP Core admin. Built and tested headless (103 GameTests); nothing below has been seen in a client yet.

- [ ] Admin screen: there is no MAP tab (unless you look at another server); the **MAP** button under the list opens the region map centred on the selected region, picked. `/rg map` and `/rg plotmap` open it too.
- [ ] The top bar: REGION / PLOT / MINE on the left, PICK / DRAW / RESHAPE next to them, the world, UNDO, REDO and refresh on the right; nothing overlaps at your usual window size and a smaller one.
- [ ] REGION mode: every region is bright; PLOT mode: only plots, claims and open areas (the rest dimmed, can't be picked); MINE mode: mines and their shells. The REGIONS list follows the mode.
- [ ] PICK a protected region: its card has the name field (change it, Enter), P - / +, the type chips, FLAGS / ACCESS / TELEPORT / INFO (each opens the admin screen on that tab; Esc returns to the map), VERTICAL FILL, RESHAPE, DELETE (twice). UNDO after DELETE brings it back with its flags and owners.
- [ ] DRAW in REGION mode: drag a box; a NEW REGION card asks for an id, priority and height (whole world at first); CREATE: it appears, picked. Also click one corner, hold SPACE and drag to pan (or right-drag), click the second corner.
- [ ] DRAW in PLOT mode: the card also asks for a PRICE (CREATE stays off without one); the new plot is for sale. Over another plot it is refused with the reason.
- [ ] DRAW in MINE mode: the height starts 16 blocks below your feet; CREATE makes a mine; RESET and SHELL on the bar work on the picked mine.
- [ ] RESHAPE: the picked region shows eight white handles; drag a side or a corner a few blocks; change the bar's heights; DONE: the region has the new box (`/rg info`), UNDO puts it back. RESET in the bar drops the changes.
- [ ] Esc steps back: a half-drawn box or a pending reshape first, then the map closes.

## 2026-10-23: plots in PvP worlds (B11)

The new jar on the server and the client. As a BSP Core admin, in a world where BSP Core allows Shatter Totems, with `claims.allowInPvpWorlds = false` (the default). Built and tested headless (104 GameTests); the BORDER tab card has not been seen in a client yet.

- [ ] `/rg claims pvp`: "Plots are refused in ... a PvP world (the config)".
- [ ] Region map, PLOT mode, DRAW a plot with a price: refused, and the message names the world and says "Deny pvp on the world default, or allow plots on its BORDER tab (/rg claims pvp allow)".
- [ ] Admin screen, the world default, BORDER tab: a red PLOTS HERE card at the bottom right says "refused: PvP world (config)", CONFIG lit.
- [ ] Click ALLOW: the card turns teal, "allowed in this PvP world". DRAW the plot again: it is made. `/rg claims pvp` agrees.
- [ ] Click REFUSE: refused again. Click CONFIG: back to the config's answer.
- [ ] With CONFIG lit, set `pvp` to deny on the world default (FLAGS tab): the card says "allowed: pvp is denied" and plots can be made. Place your own Shatter Totem nearby and have a second player try to steal it: they are not stopped (the totem rule still applies).
- [ ] A world where totems are not allowed: the card says "allowed: not a PvP world" whatever the switch says.
- [ ] With shared storage: the setting stays after a restart (it lives on the world default).

## 2026-10-23: plot limits per region

As a BSP Core admin with a second test player, in a world where plots are allowed. Built and tested headless (106 GameTests).

- [ ] Make a protected region `market` around two plots for sale. SALE tab of `market`: "Plots per player inside: no limit". EDIT, type 1, Enter: "Plots per player inside: 1". `/rg plotlimit market` agrees.
- [ ] The second player buys one plot inside `market` (Land Office or `/claim buy` as admin): it works. The second plot inside: "You already own 1 plot inside market; its limit is 1."
- [ ] A plot outside `market` can still be bought.
- [ ] `/rg plotlimit market none`: the second plot inside can be bought.
- [ ] World default, BORDER tab, PLOTS HERE card: MAX: CONFIG. Click it, type 2: MAX 2. A player with 2 claims in this world is refused the third ("your limit is 2"); a LuckPerms group with a higher `limitsByRank` entry still raises it.

## 2026-10-23: Shatter Coin prices

Needs BSP-Core 1.4.3 or newer on the server and the client (older ones refuse to load with this Region Guard). Set `currency = "coins"` in the `[claims]` section of `world/serverconfig/bsp_region_guard-server.toml` and restart. Built and tested headless (106 GameTests); the screens have not been seen in a client.

- [ ] SALE tab of a plot for sale: the price reads "for sale at 3 copper coins" and five tier chips follow SET PRICE. Click GOLD: it lights and the price reads "3 gold coins". Click GOLD again: back to the config's tier. `/rg cointier <plot> gold` does the same.
- [ ] A player with no coins: `/claim quote` (or the Land Office's buy) is refused: "That plot costs 3 gold coins; you carry coins worth 0 copper."
- [ ] Give the player a netherite coin (worth 8 copper by default). Buy: the coin is taken and coins worth 2 copper come back as change. Their bank balance does not change.
- [ ] `/claim abandon <plot>`: "you get coins worth 3 copper back", coins arrive in the inventory; the plot is for sale again at 3 gold coins.
- [ ] As admin, abandon an offline player's coin-bought claim; when they log in they get the coins and a chat line.
- [ ] An open area: cost per block in coins; outline and buy; the quote says "blocks at 1 gold coin each".
- [ ] Switch `currency` back to `pieces` and restart: prices read as pieces again; a claim bought with coins still refunds coins.
- [ ] Land Office (BSP-Core 1.4.3, RG-C9): in coin mode it shows "3 gold coins" for the price, the cost per block and the outline quote, and the coins you carry instead of the bank balance. Buying there takes coins and gives change.

## 2026-10-23: map terrain after a server switch (B12)

On the network, as an admin on two servers whose overworlds look different. Built and tested headless (106 GameTests); the fix is client side and untested in a client.

- [ ] On server A, open the region map (`/rg map`) and look around so its terrain loads. Close it.
- [ ] Move to server B through the proxy (`/server B` or an edge link). Open the region map: only server B's terrain is drawn, filling in as it arrives; nothing of server A's islands or plots remains.
- [ ] Go back to server A: its terrain loads again (fresh, not left over from before).

## 2026-10-23: plot markers and teleport after buying (D105 to D114)

The new jar on the server and every client (network protocol 8). Built and tested headless (109 GameTests); none of the drawing below has been seen in a client.

- [ ] As a player (not an admin): the region key (B) is off at first; plots for sale still show, in gold with an arrow over their middle and the name above it. Press B: your own claims show too.
- [ ] As an admin, SALE tab of a plot for sale: LOOK opens the PLOT LOOK window. The preview turns with the TURN buttons and by dragging it.
- [ ] Try each marker: ARROW (20% see-through, bobbing), SPHERE (letters circling it), BEACON (a pulsing beam from the ground, a turning crystal), SIGN (FOR SALE, the name, the price), OUTLINE ONLY (just the name). The preview follows each change.
- [ ] Pick a colour from the eight, then type one in the hex box (e.g. #FF9F40): the preview and the swatch next to the box change. MARKER SIZE and NAME SIZE go from 0.50x to 3.00x; HEIGHT goes from 0 up to the plot's height (and never past 64).
- [ ] SAVE: back on the SALE tab; in the world the plot shows the new look at once, for you and for a player nearby. CANCEL or Esc: nothing changes.
- [ ] Walk around the plot: the marker and its name turn to face you. From more than 96 blocks away the marker goes (the outline stays).
- [ ] A plot whose middle is on a hill: the marker stands the chosen height above the ground there, and never above the plot's top.
- [ ] Region map, PLOT mode, pick a plot for sale: LOOK on the card opens the same window; Esc comes back to the map.
- [ ] Copy that plot on the map: the copy has the same look and shows its own name.
- [ ] An open area: the same look over the area's middle; the sign's price says "... a block". Plots outlined inside it have no marker once bought.
- [ ] `/rg look <plot>` describes the look; `/rg look <plot> marker sign`, `colour #5AA9FF`, `size 2`, `namesize 1.5`, `height 6` each change one part.
- [ ] As a player, buy the plot at a Land Office: the Land Office closes and "You bought ..." asks TELEPORT or STAY. TELEPORT puts you on the ground in the plot's middle (or on its teleport point). STAY or Esc leaves you where you are. The plot's marker and outline are gone for everyone.
- [ ] Outline and buy a plot in an open area: the same pop-up. Enlarging a plot does not ask.
- [ ] With frame rate shown (F3), stand among several plots with markers: no noticeable drop.
- [ ] Stand outside a plot for sale and look at it: the marker shows through the plot's faint walls (it used to be hidden below the plot's top).
- [ ] Video settings, Graphics: Fabulous. Open PLOT LOOK: the preview still shows the outline and the arrow's and sign's edges.
- [ ] Sign with NAME SIZE 3: the three lines do not touch. Sphere with MARKER SIZE 0.5 and NAME SIZE 3: the letters stay apart.
- [ ] A plot whose buyer may set a long list of flags: the SALE tab's BUYER MAY SET line ends in "..." before its edit button.
- [ ] Region map, zoomed all the way out, frame rate shown (F3): it stays smooth while panning. Terrain fills in as it arrives with no gaps or stripes between 8-by-8-chunk squares; REFRESH (↻) repaints it; switching world with < > shows that world's terrain only.

## 2026-10-24: leaving RESHAPE (B13)

- [ ] Region map, pick a region, RESHAPE, change nothing: the bar shows DONE (grey), RESET and a red CANCEL. CANCEL: the bar goes, the tool is PICK again, the region is still picked and unchanged.
- [ ] RESHAPE again, drag a side, then CANCEL: the region keeps its old box (nothing was sent; UNDO count unchanged).
- [ ] RESHAPE, press Esc: back to PICK. Esc again: the map closes.
- [ ] Fold the reshape bar (▾): CANCEL is still on its title line and works.
- [ ] RESHAPE, change the box, DONE, then CANCEL: the new box stays (UNDO brings the old one back).

## 2026-10-25: button answers in the admin screen (B14, protocol 9)

- [ ] MINE tab of a mine: click RESET NOW. The button flashes, and the bottom line says "iron_mine is resetting (... blocks)." in teal for a few seconds, then goes back to "Changes save at once. Esc closes."
- [ ] MOVE SPAWN (or SET SPAWN): flashes; the bottom line says players are moved here when it resets.
- [ ] Something refused (for example SALE on a region without corners): the answer shows in red.
- [ ] A long answer is cut with "..." inside the pane.
- [ ] With the screen closed, a command answer still shows on the action bar as before.

## 2026-10-25: the MINE FILL window (D115 to D119)

- [ ] MINE tab of a mine: the fill rows show shares like "80.0%"; EDIT FILL opens the MINE FILL window with the same blocks and percentages (old weights turned into percentages that add up to 100).
- [ ] The browser on the right: the creative tabs that hold blocks (hover shows a tab's name), the search box (try "iron" and "@create"), blocks already in the mine framed in gold, the wheel scrolls the grid and the tabs.
- [ ] Click a new block: it appears at the bottom of the list with an empty box; the total turns red and says how much is left. Type a share (e.g. 2.5): the total follows.
- [ ] Mark a block REST: its box turns gold and shows what is left; the total shows 100.0% in teal and SAVE lights. Lower another share: REST grows. Raise the others past 100: "The REST block has nothing left".
- [ ] Without REST: SAVE lights only at exactly 100.0%. Type "abc" or 0: a red message, no SAVE.
- [ ] x removes a block (removing the REST block clears REST). A new, empty mine: the first block added is REST.
- [ ] SAVE: back on the MINE tab, the rows show the new shares and "REST" in gold; RESET NOW refills with the REST block as the base and the others as veins.
- [ ] Region map, MINE mode, pick a mine: EDIT FILL on the card opens the window; Esc comes back to the map.
- [ ] 25th block: "A mine takes at most 24 blocks."

## 2026-10-25: region outlines only with the wand (D120 to D124)

- [ ] As an admin, define a region with the wand and put the wand away: the region's outline and the gold selection go. Take the wand out again: every region shows.
- [ ] Wand in the off hand: outlines show too.
- [ ] Without the wand, press B: outlines show; press B again: they go. After rejoining, B is off again.
- [ ] Plots for sale keep their marker and outline with no wand and B off, for admins and players.
- [ ] A player holding the plot tool sees their own claim; putting it away hides it.

## 2026-10-25: names in the region list (B15)

- [ ] INFO tab, edit the name of a region (e.g. "Tadana Plot 1" for `tadana`), Enter: the list on the left shows "Tadana Plot 1" straight away; the header still shows "Tadana Plot 1 (tadana)".
- [ ] A region without a name set shows its id, as before. Search finds the region by its name and by its id.
- [ ] A long name is cut before the type letter and priority on the right of the row.
- [ ] From 2026-10-25 every build needs BSP-Core 1.4.6 or newer on the server and the client; with an older BSP-Core, Region Guard refuses to load.

## 2026-10-25: renaming changes the id (B16)

- [ ] A mine `mine-i` (renamed earlier to "Mine-II" but still `mine-i` underneath): INFO, set the name to "Mine-II" again, Enter. The header now reads "Mine-II (mine-ii)" and the list keeps it selected. `/rg define Mine-I` with a wand selection now works.
- [ ] The renamed mine still has its fill, flags, owners and reset timer; its shell is now `mine-ii_shell`; RESET NOW works.
- [ ] A plot with backups: rename it; the map's BACKUPS still lists them and RESTORE works.
- [ ] On the region map, rename a region from its card: the card stays on it; UNDO of an earlier move of that region still works.
- [ ] Rename to a name whose id exists ("Spawn" when `spawn` exists): refused in red, nothing changes.
- [ ] The world default can be given a name; its id stays `__global__`.
- [ ] With shared storage: another server's view of this server's regions shows the new id, and the old one is gone.
- [ ] Note: a player standing inside the region when it is renamed may see its greeting once more.

## 2026-10-27: every rank on the RANKS tab (B17)

- [ ] On a server with more than 18 LuckPerms groups (or RankUp's ladder plus other groups), open a region's RANKS tab: the grid is filled, and the bottom right says "N more: scroll for them".
- [ ] The mouse wheel over the pane scrolls the grid down to the last groups (vanguard, wanderer, warden, warlord...); every group LuckPerms has is there.
- [ ] Ticking a group further down works and stays ticked after scrolling back.
- [ ] A wider window shows more groups per row; the smallest window still shows three per row inside the pane.
- [ ] Switching to another tab and back starts the grid at the top.

## 2026-10-28: network passwords out of the server config (T14)

On a server that used shared storage with 0.6.0 (or a copy of its world and configs). Built and tested headless (112 GameTests, run twice, plus a start from an old server config).

- [ ] Start once with the new jar. The log has one warning: "Region Guard moved storage.host, ..., storage.password ... to config/bsp_region_guard-network.toml"; it shows no password or host.
- [ ] `config/bsp_region_guard-network.toml` now holds the host, port, database, user, password, tablePrefix and the Redis host, port, username and password; `serverconfig/bsp_region_guard-server.toml` shows them empty with "Moved to config/bsp_region_guard-network.toml".
- [ ] `/rg storage status` connects as before (database and Redis); other servers still see this one's regions; BSP-Teleport and BSP-RankUp still find this server's name.
- [ ] Restart: no second warning; nothing changes in either file.
- [ ] A player joins: their game never receives the network file (it is a common config); the server file they receive has no passwords.
- [ ] Change the database and Redis passwords in both the database/Redis and the network file on every server, and restart.


## 2026-10-31: mines and ranks (B18 to B20)

Built and tested headless (114 GameTests, LuckPerms test included). The screens are untested in game. Network protocol 10: server and client jars must both be new.

Before restarting with the new jar, on a server that had the old one: the server log may hold `String too big (was N characters, max 256)` from a mine save. That confirms B18 was what you hit.

- [ ] **Look first:** ranks already ticked on any region's RANKS tab start to count now. Go through them.
- [ ] A mine with 12 or more blocks: open it. RANKS shows the groups, FLAGS and ACCESS show their contents, MINE lists the blocks.
- [ ] EDIT FILL with those blocks, SAVE, EDIT FILL again: every block and share is there, REST still marked. The bottom line shows the server's answer after SAVE.
- [ ] Banned blocks: a region with 60 or more banned blocks still opens with every tab filled.
- [ ] Tick a rank on a mine's RANKS tab. A player without it is pushed back at the mine's edge with "Your rank is not allowed in there." A player with it, or a member, walks in. An admin with bypass walks in.
- [ ] Untick it: the first player walks in. The FLAGS tab's `allowed-ranks` follows the RANKS tab.
- [ ] A region that is not a mine: the same rank check works.
- [ ] Set a mine with blocks, an interval and a spawn to PROTECTED on INFO: it stops refilling, and the MINE tab says the settings are kept and how many blocks. MAKE THIS A MINE: blocks, shares, REST, interval, spawn all back, and no reset fires at once.
- [ ] Make a protected region a mine with the MINE button on INFO: FLAGS shows `block-break` allow and `block-place` deny, and a player can dig but not place.
- [ ] Region map, REGION mode: the card's row reads FLAGS, ACCESS, RANKS, TELEPORT, INFO and stays inside the card. MINE mode: EDIT FILL on its own row, then MINE, RANKS, ACCESS, FLAGS, INFO inside the card. RANKS opens that tab; Esc comes back to the map.

## 2026-11-02: digging a mine from outside (B21)

Built and tested headless (115 GameTests, LuckPerms test included). Untested in game. Server-side change; the client jar from 2026-10-31 still connects (protocol 10).

- [ ] A mine with a rank ticked on RANKS. A player without that rank stands at the edge (pushed back), then on the rim above the mine and in the shell around it: breaking any mine block is refused with "Your rank is not allowed in there." on the action bar.
- [ ] A player with the rank digs the mine from inside and from the rim.
- [ ] A member of the mine without the rank digs; an admin with bypass digs.
- [ ] A mine with `entry` deny: the same, with "You are not allowed in there." (or the region's own `entry-deny-message`).
- [ ] A mine with no ranks and no entry rule: anyone digs, as before.

## 2026-11-02: placing, chests and doors from outside (B22)

Built and tested headless (115 GameTests). Untested in game. Server side only.

- [ ] A region with a rank ticked (or `entry` deny) that has a chest and a door just inside its edge, with `chest-access` and `use` set to allow. A player without the rank, standing outside: opening the chest, using the door, and placing a block inside are all refused with the entry message.
- [ ] The same player cannot hurt an animal standing just inside, ride a horse inside, or use an anvil inside.
- [ ] A member, a player with the rank, and an admin with bypass can do all of these.
- [ ] Remove the rank and the entry rule: the stranger can open the chest and use the door again (as the flags allow).

## 2026-11-05: BANNED HERE, what players see of banned lists (D133 to D139)

Built and tested headless (117 GameTests). The screens are untested in a client. **Network protocol 11**: server and players update together.

Set up: a plot for sale with `deny-place` and `deny-use` set to `#bsp:sanctuary_bans` (or a few ids), and a player who is not an admin.

- [ ] Stand outside any banned region and open the inventory: no BANNED button. TEAM and KITS are where they always were.
- [ ] Walk into the plot and open the inventory: BANNED shows right of TEAM and KITS, same size and look, teal under the mouse, not overlapping them. With BSP Core's KITS button turned off, BANNED stands right of TEAM.
- [ ] Hover it: "Blocks and items banned in <plot>. Click to see them." Click it: BANNED HERE opens. Esc or CLOSE goes back to the inventory.
- [ ] The creative inventory has the same button in the same place.
- [ ] BANNED HERE: items grouped under mod names, the count at the top matches ALL. Scroll with the wheel. Type `@mekanism` in the search: only Mekanism items. PLACE / USE / BREAK / BRING IN chips show one rule at a time; a rule with 0 is grey and does nothing.
- [ ] Point at an item: its tooltip, and the card at the bottom with name, mod, id and the rules lit that stop it. The bottom line says you can still keep these in chests (or, with a `deny-carry` list, that BRING IN items can't come in).
- [ ] Set `ui.bannedButton = false` in `config/bsp_region_guard-client.toml` and reopen the inventory: no button.
- [ ] Buy the plot (Land Office or outline): the pop-up says "N blocks and items are banned here." and has a red BANNED HERE button. It opens the list; Esc comes back to the pop-up; TELEPORT still works.
- [ ] A plot with nothing banned: the pop-up has no count line and no BANNED HERE button, as before.
- [ ] `/claim banned` inside the plot opens the list; outside any ban it says "Nothing is banned here." `/claim banned <plot>` from anywhere opens that plot's list.
- [ ] With JEI or EMI showing items on the left, check the BANNED button is not covered (see known limits: their overlays only know BSP Core's buttons until RG-C12 is done).
- [ ] An admin with bypass on still sees the button and the list.

## 2026-11-05: OFFICE PLOTS, which plots a Land Office lists (D140 to D148)

Built and tested headless (118 GameTests). The screen is untested in a client. **Network protocol 12.** The Land Office itself only uses the choice once BSP Core switches to the new calls (request RG-C15); until then every office lists every plot, and only the screen and the rules below can be tried.

Set up: a world with a few plots for sale, an open area and two Land Offices.

- [ ] As an admin, sneak and right-click a Land Office with the Region Wand: OFFICE PLOTS opens (not the region screen). Sneak-right-click any other block: the region screen opens as before. A player who is not an admin gets their claim screen as before.
- [ ] The title line shows the office's position and world. EVERY PLOT is lit; the count says every plot is listed; the map shows all plots teal and the office as an amber square.
- [ ] Tick a plot (its box, or click it on the map): CHOSEN lights up, the line says the office now lists only the chosen plots, the map shows that plot teal and the rest grey.
- [ ] Click a plot's name: the group chips appear under the list. Make a group on the GROUPS tab ("market", Enter or + ADD GROUP), put two plots in it, tick it: those plots turn gold on the map and the count goes up. `/rg flag <plot> sale-group` shows `market`.
- [ ] TICK ALL SHOWN after a search ticks only what the search shows. CLEAR unticks everything.
- [ ] Copy a ticked plot on the region map: the copy is ticked here too and keeps its group. Rename a ticked plot: it stays ticked.
- [ ] Break the office and place it again: it lists every plot again.
- [ ] Esc closes the screen. The second office is unaffected by the first one's choice.
- [ ] Once BSP Core uses the new calls: the Land Office lists only the chosen plots; your own claims and nearby claims still show; the ADMIN key shows only for admins and opens OFFICE PLOTS; Esc returns to the Land Office.

## 2026-11-05: the rank needed on entry refusal (D149 to D157)

Built and tested headless (120 GameTests). Untested in game. Server side only (no protocol change). Needs LuckPerms; BSP-RankUp for the ladder lines.

Set up: a BSP-RankUp ladder (for example Peasant, Squire, Knight, Lord) and a region with `allowed-ranks` set to `knight`.

- [ ] A Squire walks at the region: pushed back, and the middle of the screen shows "You need Knight to enter" with "You are Squire: N more points." under it. It does not flicker while they keep walking into the edge.
- [ ] A Peasant: "You are Peasant, 2 ranks to go." A player with no rank on the ladder: "You have no rank on this ladder yet."
- [ ] A Lord walks in, even if the LuckPerms groups do not inherit Knight. A Knight walks in.
- [ ] With a second ladder set up, the title says "You need Knight (Main ladder) to enter".
- [ ] `allowed-ranks` set to `vip` (on no ladder): "You need to be vip to enter". Set to `vip,donor`: "You need to be donor or vip to enter".
- [ ] Set `entry-deny-message` to `Only {rank} and above may enter the Vault.`: the title reads "Only Knight and above may enter the Vault.". Clear it: the rank message is back.
- [ ] `entry` deny on another region: "You are not allowed in there." as a title. Exit deny still shows on the action bar.
- [ ] The Squire, standing outside, tries to break a block inside or open a chest inside: refused with the same title.
- [ ] Without BSP-RankUp installed: "You need to be knight to enter".

## 2026-11-05: tags on the admin BANNED tab (B24, D158)

Untested in a game client. Needs the `bsp_bans` datapack (or any item tag) loaded.
- [ ] A region with `deny-place #bsp:sanctuary_bans`: its BANNED tab shows one wide gold line, "#bsp:sanctuary_bans", "1,473 items" (about), and OPEN, above the single items.
- [ ] OPEN: the grid shows the tag's items with dashed frames under < BACK; the wheel scrolls them; pointing at one names it "(in #bsp:sanctuary_bans)" on the card. < BACK returns.
- [ ] While opened, the card (mouse off the items) shows the tag's rules and REMOVE; REMOVE frees the tag and returns to the entries.
- [ ] The browser: Mekanism's tab shows its banned machines with dashed gold frames and "#"; items not in the tag are plain.
- [ ] BAN WHOLE MOD on a Create block: a wide "every block of create" line with "*" marks in the browser.
- [ ] Type `bsp:sanctuary_bans` in the tag field and press Enter on a fresh region: it is banned with the bar's rule. `#nope:nothing`: refused, "No tag #nope:nothing is loaded".
- [ ] Right-click a tag's line steps its rule; dragging the line to the browser frees it.
- [ ] Audit fixes: pointing at an opened tag's item shows the whole two-line hint; Esc in an opened tag goes back to the entries (a second Esc closes); the wheel moves 3 rows; typing in the search box narrows the opened tag ("12 of 1,473 items"); dropping a block on the left while a tag is opened goes back to the entries, where the new block shows; a one-item tag reads "1 item"; a long refused tag name is cut at the screen's edge.

## 2026-11-05: plot owner flags (D159 to D168)

Built and tested headless (124 GameTests, after the audit fixes). Untested in a game client. Network protocol 13: server and players update together.

Set up: the world default with `build` deny (`/rg flag __global__ build deny`), a plot for sale `p1`, and three players: the buyer, a friend, a stranger.
- [ ] Admin screen, `p1`, FLAGS: VISITORS / OWNERS / MEMBERS buttons above the list. VISITORS looks like before, with a gold BUYER chip on each row. OWNERS and MEMBERS list only the player flags; inherit rows read "inherit: owners may (plot rule)", "inherit: same as visitors" or "inherit: same as owners".
- [ ] Click BUYER on `chest-access` and `use`: the SALE tab's BUYER MAY SET line shows them. Click both off: it reads "nothing".
- [ ] The buyer buys `p1` and adds the friend (`/claim add p1 <friend>`). The buyer breaks and places blocks inside; so does the friend. The stranger can't. Outside the plot nobody can.
- [ ] OWNERS, `lighter` DENY: neither the buyer nor the friend can use flint and steel inside. On MEMBERS that row is red: "denied for owners, so members too".
- [ ] The buyer opens the claim card (`/claim gui`), presses MEMBERS: "members may open chests" etc. The lighter row is faded. Switching "members may open chests" off stops the friend opening chests; the buyer still can.
- [ ] VISITORS, `chest-access` ALLOW: the stranger opens chests; the friend still can't (the owner's choice).
- [ ] `/rg flag p1 item-drop deny`: the buyer can't drop items (owners follow visitors for item-drop). `/rg flag p1 item-drop allow owners`: the buyer and friend can; the stranger can't.
- [ ] Copy `p1` on the region map: the copy's OWNERS and MEMBERS values match; the owner's member choices are not there.
- [ ] The buyer gives `p1` up: it is for sale again and MEMBERS shows the admin's starting values.
- [ ] An older world with a plot that had `block-break deny`: after the update its OWNERS list shows `block-break` DENY (the log says how many plots were kept this way).
- [ ] Audit fixes: on the admin MEMBERS tab, a flag the owner changed shows a gold "the owner set ... for members; that wins". A protected region at the plot's priority with `build deny` stops the owner inside it. `/rg type <claim> plot_for_sale` clears the owner's member choices. `/claim flag <claim> build no members` works. On VISITORS the BUYER chip of a greeting row doesn't cover its hint.

## 2026-11-08: edge links on the API (TR6, API 9)

Built and tested headless (125 GameTests). Nothing new to see in Region Guard itself: the call is for BSP Teleport's MAP tab.
- [ ] Two servers with shared storage, server A's Overworld east edge linked to server B's west edge, each with a border. Once BSP Teleport uses the call, its MAP tab shows A and B side by side, joined at that edge, each with its border size. Within 5 minutes of changing a border on B (or at once, with Redis), A's MAP tab shows the new size.

## 2026-11-18: ways past the world border (B25 to B27)

Built and tested headless (GameTests in `BorderEscapeGameTests`). Untested in a game client. Server side only. Test as a player who is not an admin (or an admin with `/rg bypass off`), on a world with a border, ideally from a server with some ping (not on the same machine).
- [ ] **Boat (B25):** paddle a boat hard into the border on water and on land, then press shift to get out. You end up inside, standing or back in the boat's spot; the boat doesn't creep past the edge or jitter outside. Same with a horse.
- [ ] Walk or sprint into the border in a world without Minecraft's wall (any world but the Overworld, if it has a Region Guard border): you're put back once and can walk on, with no rubber-banding loop.
- [ ] A ranked mine you can't enter: walk into it. You're put back once, cleanly (the same fix steadies this push-back).
- [ ] **Mining Gadget (B26):** stand inside near the edge and laser blocks past it: they don't break ("That is past the edge of the world."). Blocks inside still break. An admin with bypass on can break past the edge.
- [ ] **Just Hammers (B26):** mine a block just inside the edge with a 3x3 hammer: the blocks past the edge stay. Mine next to a protected region you're not a member of: the hammer's extra blocks inside the region stay too.
- [ ] Placing a block past the edge from inside is refused.
- [ ] **Travel Anchors (B27):** with a Teleportation-enchanted tool or the Travel Staff, shift + right-click looking past the edge: no teleport, "You can't teleport past the edge of the world." Looking along the edge or inward still works. Teleporting to a Travel Anchor inside still works.
- [ ] Throw an ender pearl past the edge: it is refused the same way. Eat chorus fruit near the edge: you never land outside.
- [ ] `/tp <player> <a spot outside>` on a player without bypass: they land and are moved just inside at once, once, with no loop. Your own `/tp` with bypass on stays outside. `/execute in minecraft:the_nether run tp <player> 9000 80 0` with an Overworld border of 15000 and no Nether border: they stay at 9000.
- [ ] Edge travel: walk into a linked edge, choose TRAVEL: you still go to the other server and land on the ground.

## 2026-11-20: BANNED after SUPPORT BSP (SU-RG1)

Built and tested headless (the row arithmetic in `BannedButtonRowGameTests`, 135 GameTests; also checked against BSP Core's and Server Utilities' own layout code at 18 window sizes). Untested in a game client. Client side only. Needs BSP Server Utilities 0.15.0 or later with a support link set on the server, and a place where something is banned (so BANNED shows).
- [ ] 1366 x 768, GUI scale 3, survival inventory: TEAM and KITS on the top row, then SUPPORT BSP and BANNED side by side on the row below (SUPPORT BSP first). Before this change BANNED sat after KITS on the top row.
- [ ] A large window (1920 x 1080, GUI scale 3): TEAM, KITS, SUPPORT BSP, BANNED in one row, in that order, none overlapping.
- [ ] The creative inventory: the same order, nothing over the tabs.
- [ ] The smallest window (320 x 240, the largest GUI scale it allows), creative inventory: TEAM, KITS, SUPPORT BSP on the top row, BANNED alone below at the left.
- [ ] Opening the inventory and resizing the window: BANNED may stand in its old place for one frame before SUPPORT BSP is placed (each key places itself as it is drawn). Say if the jump is visible.
- [ ] A server with no support link (SUPPORT BSP hidden): BANNED stands right after KITS, as before.
- [ ] Without Server Utilities installed: BANNED right after KITS, as before. Without BSP Core but with Server Utilities: BANNED right after SUPPORT BSP.
- [ ] Walk out of the banned area while the inventory is open: BANNED goes away and SUPPORT BSP stays where it was. Walk back in: BANNED comes back after SUPPORT BSP.

## 2026-11-24: player reset (BSP Core PR16)

Built and tested headless (`ClaimGameTests`: the forgetting itself called directly, a purchase in flight, the listener found by class name; `MirrorGameTests`: a removal during a reconcile; 139 GameTests). Untested on a real server and with the BSP Core build that has `/bsp player reset` (the dev run has BSP Core 1.4.6, without the event). Needs that BSP Core on every server.
- [ ] Player A buys an admin plot, outlines and buys an open-area claim, and is a member of player B's claim. `/bsp player reset A confirm`: the admin plot is for sale again at its price with no owner or members, the outlined claim is gone, A is no longer a member of B's claim, and A got no refund (bank and coins).
- [ ] The server log says "Player reset of A ...: gave up 2 claim(s) with no refund, left 1 region(s) ...".
- [ ] A claim in the Nether or the End goes too.
- [ ] A claim A bought, with C added as a second owner (`/rg owner add`): it stays, with C as its only owner. When C gives it up later, C gets no refund (what A paid was cleared).
- [ ] A protected region or mine with A as owner or member: A stays on it (only claims and plots forget A).
- [ ] Coins waiting for A (a refund paid while A was offline with `claims.currency = coins`): dropped; A gets nothing at the next login.
- [ ] Two servers: reset A on server 1; server 2 (up) forgets A's claims there at once. With server 2 stopped during the reset: it forgets them when it starts again (or within about 5 minutes).
- [ ] A claim bought after the reset is kept.
- [ ] A buys a plot while the bank is slow (a network server) and is reset before the purchase finishes: nothing is bought and nothing is paid back.
- [ ] A Land Office open while a reset gives up a plot: the plot shows as for sale again.
- [ ] A reset of a player who owns nothing: nothing logged by Region Guard, no error.

## 2026-11-24: season reset (BSP Core SR11)

Built in 0.7.4 and tested headless (`SeasonResetGameTests`: the reset itself over the test's own regions, a plain season end and an older BSP Core's event through the real handler, one failing claim not stopping the rest, a purchase in flight, the listener found by class name with and without the new getters). Untested on a real server and with the BSP Core build that has `/bsp season reset` (the dev run builds against BSP Core 1.23.0, without it). Needs that BSP Core on every server.
- [ ] Player A buys an admin plot, B outlines and buys an open-area claim, A and B share a third claim, and C is a member of an admin plot still for sale. `/bsp season reset`: the admin plot is for sale again at its original price with no owner or members, the outlined and shared claims are gone, the plot for sale has no members, and nobody got a refund (bank or coins).
- [ ] Every block built in those claims is still there.
- [ ] The server log says "Season reset (season N ended, typed here): gave up 3 claim(s) with no refund, cleared 1 plot(s) for sale ...".
- [ ] A claim in the Nether or the End goes too.
- [ ] A protected region or mine with A as owner or member: A stays on it.
- [ ] Coins waiting for A (a refund paid while A was offline with `claims.currency = coins`): dropped; A gets nothing at the next login.
- [ ] A plot paid partly with store credit: after the reset the buyer gets a fresh ticket of each kind that paid (now, or at their next login), and the log says BSP Core gave back the tickets.
- [ ] A plot paid with store credit on a BSP Core before the season reset: the log names it ("give its buyer a ticket by hand").
- [ ] Two servers: reset on server 1; server 2 (up) gives up its own claims at once and logs it without "typed here". With server 2 stopped during the reset: it gives them up when it starts again.
- [ ] A buys a plot while the bank is slow (a network server) and the season is reset before the purchase finishes: nothing is bought and nothing is paid back.
- [ ] `/bsp season end` and a full reset without the season reset: every claim stays.
- [ ] With an older BSP Core (no season reset): the server starts, and the log says "This BSP-Core has no season reset".

## 2026-11-26: regions api for Server Utilities' staff panel (SU-RG3 to SU-RG5, 0.8.0)

Built and tested headless (`RegionApiGameTests`, 16 tests, and one in `MapEditorGameTests`; 161 GameTests in all, run twice after the audit). Server side only; nothing to see in a client. The real test is Server Utilities' staff panel once its SU-158 is built against this jar.
- [ ] The panel's WORLDS tab lists every region of a world: the world default, protected areas, plots for sale, open areas, claims (with their owners' names), mines and their shells, with flags as `/rg flag` would show them.
- [ ] A flag set on the panel shows in game at once (`/rg info`), and the server log has one "Region api, <staff name> ..." line for it.
- [ ] Change a flag in game, then save an edit on the panel from the page read before: refused as changed meanwhile, nothing overwritten.
- [ ] A mine resetting every minute: a panel edit made two minutes after reading still goes through (the timer does not count as a change).
- [ ] Rename a region from the panel: a mine's shell follows; the old id disappears from the panel and the new one appears.
- [ ] Remove a bought admin plot from the panel: the owner gets the refund percentage back, the plot is for sale again, a Land Office shows it for sale.
- [ ] Remove a mine from the panel: its shell goes too. Removing the shell alone, or the world default, is refused.
- [ ] Draw a plot on the panel's map across an existing plot: the check refuses it naming that plot; draw it clear of plots: it is made, for sale at its price.
- [ ] `/rg define` with a selection taller than the world: refused with the world's heights.
- [ ] On the region map, delete a mine with a shell: both go. UNDO brings the mine back, a second UNDO the shell.
- [ ] `/rg rename` a mine that has a shell to a 30-letter name: refused with the id limit, mine and shell unchanged.

## 2026-11-26: a mine's back warp and logins inside a reset mine (BSP Teleport TR7, 0.9.0)

Built and tested headless (`MineBackGameTests`, 4 tests; 165 GameTests in all). The `/back` swap itself is BSP Teleport's, once it builds against this jar. Untested in game.
- [ ] `/rg mine backwarp deepcopper mine_entrance` with BSP Teleport's warp `mine_entrance`: the reply names the warp, with no warning. `/rg mine info deepcopper` shows "back warp: mine_entrance".
- [ ] Tab after `/rg mine backwarp deepcopper `: `none` and every warp, portal warps too.
- [ ] `/rg mine backwarp deepcopper mine_entrence` (a typo): the reply is "Saved, but there is no warp called mine_entrence yet." `MINE_ENTRANCE` gives no warning.
- [ ] `/rg mine backwarp deepcopper none`: cleared; `/rg mine info` shows "none (reset spawn)".
- [ ] Admin screen, MINE tab of a mine: under the reset buttons, BACK WARP shows "none (reset spawn)" and a SET button. SET, type `mine_entrance`, Enter: the line shows the name and a CLEAR button. CLEAR: back to none. A name BSP Teleport doesn't know shows the warning in the screen.
- [ ] At the smallest window size, press INTERVAL or SET: the text field sits where the BACK WARP line was, with nothing drawn over it; Esc brings the line back.
- [ ] Restart the server: the back warp is still set. On a second server with shared storage, the mine shows the same back warp.
- [ ] Stand inside the mine, log out, reset the mine (`/rg mine reset deepcopper`) from another account or the console, log back in: about 2 seconds later you are at the mine's spawn, with "Deepcopper reset while you were away." in the action bar.
- [ ] Same, but dig out the spot first and log out there, with no reset: logging back in leaves you where you were.
- [ ] Same as the reset case in spectator mode: you are left where you are.
- [ ] Log out in a dug-out part of the mine sitting in a boat, log back in: you stay in the boat where you were.
- [ ] Log out in the mine's shell (around the mine, not in it) next to solid rock: not moved.
- [ ] With BSP Teleport built against 0.9.0: teleport out of the mine, reset it, `/back`: you land at `mine_entrance` (or at the mine's spawn with no back warp).



## 2026-12-06: PvP arenas, step A (shapes, the wand, arena define and height)

Built and tested headless (`ArenaGameTests`, 4 tests; 169 GameTests in all). Needs every player and server on this build (network protocol 14). Untested in game.
- [ ] As an admin, hold the Region Wand and press Shift and scroll: the action bar goes "Wand shape: CIRCLE ...", "HEXAGON ...", "BOX ..." and round, both ways. The hotbar does not move while you do it.
- [ ] As a player who is not an admin, Shift and scroll with the wand: the hotbar moves as normal.
- [ ] CIRCLE: left-click a block (the action bar says "Centre set to ..."), right-click a block 10 blocks away: "Edge set to ... (circle, radius 10, y A to A+63)". A gold ring shows at the bottom and top with upright lines.
- [ ] HEXAGON with the same clicks: a gold hexagon with corners east and west and flat sides north and south.
- [ ] `/rg arena define pit`: "Arena pit created: a circle of radius ..." The arena shows as a red ring; the admin list shows it with the letter A.
- [ ] Inside the ring: PvP, breaking and placing are refused. In the corner of the box, outside the ring: they follow the world default.
- [ ] `/rg arena shape pit hexagon`, then `box`: the outline changes each time; as a box it covers the corners.
- [ ] `/rg type pit protected` while it is a circle: refused with the hint to make it a box first.
- [ ] `/rg arena height pit 60 90`: the outline now runs from 60 to 90 with the same sides.
- [ ] `/rg define test2` with a circle selection: it is made as an arena. `/rg redefine <a protected region>` with a hexagon selection: refused.
- [ ] `/rg select pit`, then look: the selection matches the arena's outline. Click a new centre: the wand's own reading takes over.
- [ ] Restart the server: the arena keeps its shape. With shared storage, a second server shows the same ring.


## 2026-12-06: PvP arenas, step B (battles, server side)

Built and tested headless (`ArenaBattleGameTests`, 5 tests; 174 GameTests in all, run twice). Commands only until the ARENA tab is built. Untested in game. Use two player accounts and an admin.
- [ ] `/rg arena exit pit` standing outside the arena: "Exit spot of pit set to ...". `/rg arena info pit` shows it.
- [ ] Both players stand inside. `/rg arena start pit 2m`: both see the title "BATTLE / PvP on for 2:00"; the reply says 2 fighters. They can hit each other, break and place blocks.
- [ ] A third player outside walks at the arena: they are put back with "A battle is on in pit. Nobody goes in until it ends." A fighter walks at the edge from inside: put back with "... Nobody leaves until it ends."
- [ ] A fighter throws an ender pearl over the edge: it is refused. One thrown inside the arena works. Chorus fruit inside: it doesn't land them outside.
- [ ] `/home`, `/spawn` and `/back` from inside (BSP Teleport) are refused during the battle; a warp into the arena from outside too.
- [ ] An admin with bypass on walks in and out freely; with `/rg bypass` off they are held like anyone.
- [ ] A fighter dies: they respawn at the exit spot, even with a bed set. Their items drop in the arena. They can't walk back in.
- [ ] `/rg arena pvp pit off` during the battle: hitting stops, the clock runs on. `on` again: hitting works.
- [ ] The action bar counts "Battle ends in 1:00", 30, 10, then 5 to 1 seconds. At the end: title "BATTLE OVER / PvP is off". PvP, breaking and placing are refused again; nobody is moved; players can walk out.
- [ ] `/rg arena start pit` with no time: a 2:00 battle again. `/rg arena stop pit`: it ends at once.
- [ ] A fighter logs out during a battle and back in: they are where they were. A player who wasn't in the fight logs in inside (they logged out there before it started): moved to the exit spot with "A battle is on in pit. You were moved out." Clear the exit spot and repeat: moved just outside the arena's edge.
- [ ] Stop the server during a battle and start it again: PvP is off in the arena and nobody is held.
- [ ] `/rg type pit protected` during a battle: refused, "Stop it first".


## 2026-12-06: PvP arenas, the ARENA tab and the battle panel (layout A)

Client screens: no GameTest can draw them (`the_arena_tab_gets_its_settings_and_fighters` covers what the server sends them; 175 GameTests in all, run twice). Untested in a client.
- [ ] Admin screen, pick a protected region, ARENA tab (after MINE): "Not an arena..." and MAKE ARENA. Click it: the list letter turns to A, the header says "PvP arena", the tab shows the cards.
- [ ] The world default shows no ARENA tab. At the smallest window all tabs still fit in one row.
- [ ] SHAPE: BOX, CIRCLE, HEX light up as picked and the outline in the world changes. HEIGHT SET opens the text field with "bottom top"; Enter applies it; the INFO tab's corners agree.
- [ ] EXIT SPOT: SET HERE shows the coordinates; GO THERE takes you there; CLEAR goes back to "none: normal respawn".
- [ ] BATTLE: click the time (10:00), type 2m, Enter: the battle starts; the clock counts down in red with "of 2:00" and the bar shrinks. FIGHTERS lists the players inside with "in the fight"; a death shows "died", a log-out "logged out" with a dim CRASHED.
- [ ] START with no time typed starts at the last time. STOP ends it. PVP ON/OFF light up and work during the battle.
- [ ] COMBAT LOG and TERRAIN are dim and do nothing.
- [ ] OPEN BATTLE PANEL: the panel shows on the right with the game in view. Esc goes back to the admin screen; FULL SETTINGS too.
- [ ] Controls: set a key for "Open battle panel". Press it standing in an arena: that arena. Standing elsewhere: the nearest. With two arenas, click the name at the top: the other one. As a player who isn't an admin: the key does nothing.
- [ ] `/rg arena panel` and `/rg arena panel <id>` open it. The clock and fighters update about every second; START (with the field), STOP and PVP work; the server's answer shows at the bottom.


## 2026-12-06: PvP arenas, step B2 (combat logging)

Built and tested headless (`ArenaBattleGameTests`: a late fighter, no penalty cases, a server stop; 177 GameTests in all, run twice). Untested in game. Two player accounts and an admin; the arena has an exit spot.
- [ ] ARENA tab: COMBAT LOG shows ON lit and LOGIN TIME 3:00. Click 3:00, type 1m, Enter: it shows 1:00. OFF and ON switch it.
- [ ] Start a 10-minute battle with both players inside. One logs out. The tab and the panel show them as "logged out, 0:59 to return", counting down, with a CRASHED button.
- [ ] They log back in within the minute: they are where they left, still fighting, nothing happens.
- [ ] They log out again and come back after more than a minute: about 2 seconds after joining they die where they logged out, with the chat line "You logged out during the battle in ... and didn't come back within 1:00." Their items lie there; they respawn at the exit spot. The tab shows them as died.
- [ ] Same, but click CRASHED (or `/rg arena crashed <name>`) while they are away: they show "crashed, no penalty", and coming back late does nothing.
- [ ] Set the login time to 5:00 and start a 4-minute battle; a fighter logs out and comes back after 6 minutes: no penalty (less time was left than the login time).
- [ ] A fighter logs out, the battle ends (STOP), they come back late: still penalised.
- [ ] With COMBAT LOG off, a late return does nothing.
- [ ] A fighter logs out, restart the server, they come back late: no penalty.
- [ ] A fighter with a Totem of Undying in hand comes back late: the totem doesn't save them. In creative they still die.


## 2026-12-06: PvP arenas, step C (terrain, server side)

Built and tested headless (`ArenaTerrainGameTests`, 3 tests: profiles saved and read back; layers, air and biome inside a circle only; a forest's trees inside and nothing changed outside, caves keep the floor, rotation, a desert's own sand over sandstone; 180 GameTests in all, run twice). Untested in game. The profile screen comes after the owner picks a layout; until then use commands.
- [ ] `/rg arena profile create Rolling Meadow`: a file `config/bsp_region_guard/arena_profiles/rolling_meadow.json` appears. `/rg arena profile list` shows it.
- [ ] `/rg arena profile set "Rolling Meadow" depth 30`: the reply ends "Terrain 30 deep: caves possible." With 12: "too shallow for caves (needs 24)".
- [ ] `/rg arena profile set "Rolling Meadow" biome add ` + Tab: every loaded biome is offered, Terralith's and Biomes O' Plenty's too. Add two and one modded one.
- [ ] `/rg arena use pit "Rolling Meadow" on`, then REGENERATE on the ARENA tab (or `/rg arena regen pit`): the TERRAIN card shows "Regrowing" with a bar; walking in is refused while it runs; then "pit regrown as Rolling Meadow."
- [ ] Look at the arena: hills inside the circle up to the depth, air above; patches of the chosen biomes with their own grass colour, sky and ground (a Terralith or Biomes O' Plenty biome shows its own top blocks); trees and flowers; nothing outside the circle or above the arena changed, even where trees stand at the edge.
- [ ] Dig down: deepslate at the bottom for the deepslate height, stone above it; with depth 30 and caves on, some caves, never through the floor's bottom 3 blocks or the top 6.
- [ ] Try each hills preset: flat, gentle, rolling, hilly, extreme, plateaus (flat steps), canyons (cuts in high ground).
- [ ] Stand inside and REGENERATE: refused with your name. Start a battle and REGENERATE: refused. During a regrowth, START: refused.
- [ ] Tick two profiles: REGENERATE grows them in turn (ROTATE); RANDOM picks one at random, never the last one twice running. The card shows "next:" and "last: ..., N min ago".
- [ ] Rename a profile (`/rg arena profile set <old> name <new>`): it stays ticked.
- [ ] Drop some items and arrows in the arena and spawn a mob, then REGENERATE: they are gone.
- [ ] A large arena (radius 60 or more): the server keeps running smoothly while it regrows.


## 2026-12-06: PvP arenas, the terrain profile screen (layout A)

Client screen: no GameTest can draw it (`the_profile_screen_edits_profiles_and_the_rotation` drives its server actions; 181 GameTests in all, run twice). Untested in a client.
- [ ] ARENA tab of an arena with nothing ticked: REGENERATE says no profile is ticked and opens TERRAIN PROFILES. PROFILES opens it too; the header says "for <arena> (circle, y .. to ..)".
- [ ] + NEW: "Profile" appears selected in the list with plains, ROLLING, depth 20. COPY: "Profile copy". DELETE asks SURE? first.
- [ ] Click the name, type "Rolling Meadow", Enter: renamed in the list. Esc while typing puts the old name back.
- [ ] + ADD: the pop-out lists every biome under MINECRAFT, TERRALITH, BIOMESOPLENTY and other mods' names. Type "jungle": only matching ones. Click one: it gets a filled square and a chip in BIOMES; click again or the chip's x: removed. The last biome can't be removed (the answer says so). Esc or X closes the pop-out.
- [ ] LAYOUT, HILLS (all seven), CAVES and PLANTS light up as picked; the side view's hills change with HILLS.
- [ ] DEPTH 30, Enter: the side view's DEPTH line moves; the tip says "Terrain 30 deep: caves possible." and caves show. DEPTH 12: "too shallow for caves (needs 24)" in orange and no caves. In an arena 20 high, DEPTH 30 shows 20 (the arena's height).
- [ ] DEEPSLATE 6: a purple band at the bottom with its line; more than the depth is refused.
- [ ] IN ROTATION marks the profile "in rotation" in the list; ROTATE and RANDOM switch; "next up" shows the profile ROTATE grows next.
- [ ] With many profiles the list scrolls with the wheel; the biome pop-out scrolls too.
- [ ] Esc returns to the admin screen.


## 2026-12-06: PvP arenas, after the audit

Built and tested headless (184 GameTests, run three times; the exit-spot test was checked to fail without its fix). Untested in game.
- [ ] Set an arena's exit spot inside it, start a battle, a fighter dies: they come back at the exit spot inside and stay there.
- [ ] REGENERATE, then throw an ender pearl into the arena from outside: refused. An admin with bypass on walking in during the regrowth is refused too.
- [ ] A very large arena (radius 100) regrows to the end with the server busy.
- [ ] `/rg arena profile create` with a 70-character name: refused (at most 64).
- [ ] An admin with the wand on CIRCLE outlines a plot with the plot tool: the wand switches back to BOX and the two clicks are the corners.
- [ ] `/rg select <circle arena>`, then right-click a new edge: the circle keeps its centre with the new radius.


## 2026-12-07: PvP arenas, winners and podium (E1) and ARENA SETTINGS

Built and tested headless (`ArenaBattleGameTests`: the last one standing wins and goes to the podium; places by kills, health and order of deaths; STOP gives no podium; 186 GameTests, run twice). The screen is untested in a client.
- [ ] ARENA tab: BATTLE and FIGHTERS on the left; on the right AT A GLANCE (shape and height, exit spot, podium N of 3, combat log, terrain rotation) and an ARENA SETTINGS button. The battle card has OPEN BATTLE PANEL and ARENA SETTINGS side by side.
- [ ] ARENA SETTINGS: pages BATTLE, PODIUM & SKY, CAMERAS, INSURANCE, TERRAIN down the left; BACK and Esc return to the ARENA tab. CAMERAS and INSURANCE say they come later.
- [ ] BATTLE page: the battle time field (type 2m, Enter starts), START, STOP, PVP, fighters with CRASHED for late ones, SHAPE chips, HEIGHT fields (Enter or SET), EXIT SPOT, COMBAT LOG and the login time field (Enter saves).
- [ ] PODIUM & SKY: SET HERE for 1st, 2nd, 3rd; GO and CLEAR once set. ANNOUNCE: OFF, THIS SERVER, WHOLE NETWORK (with shared storage off, a warning says it stays on this server).
- [ ] TERRAIN page: REGENERATE with progress, TERRAIN PROFILES opens the workbench (Esc returns to ARENA SETTINGS), ROTATE / RANDOM, next up.
- [ ] Three players fight: when one is left, the battle ends at once; the winner and the last to die are teleported to the 1st and 2nd spots with "1ST PLACE" / "2ND PLACE" titles; the chat line names them (on this server, or every server with WHOLE NETWORK).
- [ ] The timer runs out with two alive: the one with more kills wins (with equal kills, more health).
- [ ] STOP: nobody is moved, no line.


## 2026-12-07: PvP arenas, chunks kept loaded during battles (D296)

Built and tested headless (`an_arena_keeps_its_chunks_loaded_while_it_fights`, and the regrowth test; 188 GameTests). Untested in game.
- [ ] Start a battle with nobody near part of a big arena: `/rg arena info <arena>` shows "Chunks kept loaded: N"; mobs and redstone in a far corner keep running; no chunk loading lag when fighters run across it.
- [ ] Stop the battle: the line goes from `/rg arena info`; the far chunks unload once nobody is near.
- [ ] REGENERATE a big arena with nobody near: it still finishes, at a steady pace.
- [ ] A huge arena (radius 300): START's reply says only its middle 1024 chunks stay loaded.
- [ ] `/forceload add` a chunk inside the arena before a battle: after the battle it is still force-loaded.
- [ ] Stop the server during a battle and start it: the log line about dropped tickets shows only if any were left; nothing stays loaded.


## 2026-12-07: PvP arenas, the sky timer drawn (E2, all four styles)

Client drawing: no GameTest can draw it (the server side is covered by `the_sky_timer_follows_its_settings_and_the_battle`). Untested in a client.
- [ ] Start a battle: the clock hangs 8 blocks above the arena's top, over its centre, facing you wherever you stand; it counts down every second and stays in step with the ARENA tab.
- [ ] Each style on ARENA SETTINGS > PODIUM & SKY: BLOCKY (red pixel digits with a dark red shadow), NEON (white with a red glow), SCOREBOARD (dark panel, gold arena name, red clock, "N OF M LEFT"), MINIMAL (light text). The change shows within a moment for everyone.
- [ ] Last 10 seconds: BLOCKY and MINIMAL blink, NEON's glow pulses, SCOREBOARD's panel turns red. At the end "BATTLE OVER" for about 5 seconds, then nothing.
- [ ] Height, east/south offset and size move and resize it as set; size 0.25 and 4 both look right.
- [ ] From 300 blocks away (past your render distance) the clock still shows, about the size it should look. Past 512 blocks it is gone.
- [ ] Blocks between you and the clock hide it (it never shows through a nearby wall).
- [ ] Players in other worlds see nothing. A player who joins mid-battle sees it at once.
- [ ] In `config/bsp_region_guard-client.toml`, `arena.skyTimers = false`: no sky timers for that player only.
- [ ] SCOREBOARD: the panel sits behind the text (if the text is hidden behind the panel, note it in the Bug Log).


## 2026-12-07: PvP arenas, cameras, Arena Viewer and viewing signs (E3 part 1, server side)

Tested headless (`ArenaViewerGameTests`: cameras, viewer links and who may place or break it, signs, watching and putting back, map tiles; 193 GameTests). The map screen and the watch overlay are not built yet (waiting for the pick), and the viewer has no model or texture yet (it shows as the missing-texture block). Untested in game.
- [ ] `/rg arena camera add <arena>` where you stand: "Camera 1 added ... looking south". Add a named one; `/rg arena camera list <arena>` shows both with their facing.
- [ ] Too far (more than 64 blocks outside the arena) or in another world: refused. A ninth camera: refused.
- [ ] `/rg arena camera rename <arena> "Camera 1" Pit gate`, `/rg arena camera go <arena> Pit gate`, `/rg arena camera del <arena> 2`.
- [ ] Creative tab Functional Blocks: Arena Viewer. A player who isn't an admin can't place or break it. An admin can't place it inside an arena.
- [ ] Right-click it with the Region Wand: "linked to <nearest arena>". Again: the next arena. With two arenas, again: back to the first.
- [ ] A player right-clicks an unlinked viewer: "This viewer isn't linked to an arena yet." Remove the arena it is linked to: "That arena is gone."
- [ ] Look at a sign, `/rg arena sign <arena>`: it reads [WATCH] (gold) / arena / N cameras on both sides and can't be edited. Add a camera: the count changes. Rename the arena: the sign shows the new name.
- [ ] In a spawn region that denies using blocks, a player can still right-click the viewer and the sign.
- [ ] `/rg arena watch <arena> 1`: you become a spectator at the camera, looking its way. You can turn your head but not move, fly, open the spectator menu (number keys, scroll) or teleport off.
- [ ] Left click: previous camera. Right click: next. Sneak: back where you were, in your game mode, with the same health and food. Esc: the same, no pause menu.
- [ ] Watch during a battle (camera inside the arena): you see the BATTLE titles and the count; you are not a fighter and nothing pushes you out.
- [ ] A fighter in the battle can't watch.
- [ ] Log out while watching and back in: you are where you were before watching, not a spectator. Kill the server while watching, start it, log in: the same.
- [ ] Delete the camera being watched: you move to the first camera; delete the last: you are sent back.
- [ ] If another mod uses M (a minimap), note whether both open while watching.


## 2026-12-07: PvP arenas, arena map, watch overlay, CAMERAS page and the viewer's look (E3 part 2)

Tested headless: `switching_arenas_keeps_the_first_spot_and_the_map_and_page_get_each_cameras_look` (194 GameTests, twice). Asset and language checks pass. The screens, the overlay and the block's look are untested in game.
- [ ] The Arena Viewer looks like a pedestal: blackstone base and column, a cyan lens that glows in the dark and sends up a spark now and then. Its outline when you look at it fits the model. In the hand and the creative tab it shows the same model.
- [ ] Right-click a linked viewer (or a viewing sign) as a player who is not an admin: the map opens. The arena is tinted red with a red outline (try a box, a circle and a hexagon), with the ground around it.
- [ ] Terrain shows around the arena only. Far chunks stay dark (as they should for a player who is not an admin).
- [ ] Cameras show as gold arrows pointing the way they look. A camera looking straight down shows as a ring. Hovering an arrow shows "name, looking south" and turns it white.
- [ ] The list on the right: number, name, facing. During a battle the top shows the red dot, the time counting down and "N of M fighters left". Without one it shows "NO BATTLE NOW". While the terrain regrows it shows REGROWING.
- [ ] Click an arrow or a name: you watch through that camera. CLOSE, Esc or M closes the map without watching.
- [ ] While watching:
  - Viewfinder corners. Top left: a red dot, LIVE, the arena, "CAM 1 of 3 name".
  - Top right: the time and fighters left, or "No battle now". The time turns red in the last 30 seconds.
  - Along the bottom: the controls, naming your own keys.
  - No hotbar and no crosshair. F1 hides it all.
- [ ] M while watching: the map opens with the watched camera in red. Click another camera: you switch to it. Close the map: you are still watching.
- [ ] ARENA SETTINGS > CAMERAS:
  - ADD HERE with the name field empty: "Camera 1" where you stand.
  - Type a name, then Enter: a named camera.
  - RENAME: the field fills with the name. Change it and press Enter. Esc cancels.
  - DEL turns into SURE?, and a second click deletes. It goes back to DEL after 3 seconds.
  - GO takes you there.
- [ ] With 8 cameras, ADD HERE is dimmed with a note.
- [ ] The VIEWERS & SIGNS card counts viewers and signs. LINK SIGN with a sign in view makes it a viewing sign. The small map shows numbered arrows, and clicking one takes you there.
- [ ] The language file has no raw keys anywhere on these screens.


## 2026-12-07: PvP arenas, insurance (E4)

Tested headless (`ArenaInsuranceGameTests`: tiers and their limits, buying in pieces and coins, replacing, cancelling, refunds when a battle starts, a death in battle bringing copies back at the respawn, what is copied, stand linking and buying only at the stand; 199 GameTests, twice). The stand's look and its screen, the shop screen and the INSURANCE page are untested in game.
- [ ] Creative tab Functional Blocks: Insurance Stand. An admin places it outside an arena: 2 wide, 2 tall, facing you, in steel, with a turquoise strip and amber lights. It is refused inside an arena and for players who aren't admins.
- [ ] Its screen shows a gold shield, INSURANCE, "not linked". Right-click with the Region Wand: linked to the nearest arena; again: the next. The screen names the arena.
- [ ] ARENA SETTINGS > INSURANCE: + TIER three times gives Bronze 25%, Silver 50%, Gold 100% cards. Change a name or price and press Enter. − and + move the chance by 5. PIECES or COINS. DELETE turns into SURE?. A fifth card scrolls with < and >.
- [ ] The stand's screen shows up to three tiers with their prices, in bronze, silver and gold.
- [ ] A player right-clicks the stand: the shop with the tier cards, "How it works", the warning about shulker boxes and bundles in orange, and YOU HAVE with pieces and coins.
- [ ] BUY with too little money: a red line says what you need. With enough: "Covered: ..." and the card lights up with CANCEL. Buy another tier: the first is paid back. CANCEL: paid back.
- [ ] A coins tier takes Shatter Coins from your inventory and gives change.
- [ ] Walk more than 8 blocks away with the shop open: BUY does nothing.
- [ ] Start a battle with a covered player outside the arena: they get "started without you" and their money back.
- [ ] A covered fighter's top line shows "cover in use" and BUY is greyed out.
- [ ] A covered fighter carrying a sword, arrows and a full shulker box picks up loot, then dies:
  - Everything drops for the others.
  - At the respawn the sword (as worn as it was), the arrows and an empty shulker box come back, and the loot doesn't.
  - Chat says "N of M stacks came back".
- [ ] A covered fighter who survives the battle: their cover is gone afterwards, with no refund.
- [ ] Rename the arena: the stand follows and shows the new name.
- [ ] `/rg arena info <arena>` shows the insurance line.


## 2026-12-07: PvP arenas, graves open in battles (E5)

Tested headless (`ArenaGraveGameTests`; 200 GameTests, twice). The grave itself is BSP-InventorySync's and waits on request RG-IS1. Untested in game.
- [ ] `/rg flag <arena>` (or the FLAGS tab) lists `graves-open` under BSP, deny by default.
- [ ] Start a battle: the arena's `graves-open` shows allow. Stop it: it goes back to what it was.
- [ ] Once BSP-InventorySync has RG-IS1: a fighter who dies by falling or to a mob in the battle leaves a grave anyone can open at once. A PvP kill leaves no grave, as before. Outside battles graves stay private for their time.


## 2026-12-07: PvP arenas, structures and loot tiers (E6 part 1)

Tested headless (`ArenaStructureGameTests`: the loot tier file and its edits, shared and Lootr chests, pins, and a growth that builds a pinned desert pyramid with shared Legendary loot, no spawners, and a random igloo on the arena's ground, nothing outside; 204 GameTests, five runs with different seeds). Lootr isn't in the development setup, so Lootr chests are untested. The planner and LOOT TIERS are untested in game.
- [ ] ARENA SETTINGS > TERRAIN: PLANNER and LOOT TIERS. TERRAIN PROFILES has both too.
- [ ] LOOT TIERS: five cards. Common and Rare are LOOTR; Epic, Legendary and Champion are SHARED. Champion's table shows as empty.
  - Change a name and press Enter.
  - Type a table id (`minecraft:chests/igloo_chest`) and press Enter; × removes it.
  - − and + change the guard scale.
  - Close and reopen: everything is kept.
- [ ] PLANNER:
  - The arena fills the window in its biomes' colours, lighter where higher, with a red edge.
  - The wheel zooms around the mouse and a drag pans.
  - ◀ ▶ changes the profile. REROLL changes the preview.
- [ ] + PIN: a list of structures, Structory and others first, with a search. Pick one and click the map: a pin with its box. A pin too big for its spot shows red with the reason.
- [ ] Click a pin: its card.
  - TURN, LOOT, and "only with this profile".
  - MOVE, then click elsewhere on the map.
  - UNPIN, clicked twice.
- [ ] + RANDOM: added to the profile's list, shown dashed on the map. − + change the count and the tier chip cycles. "N found no spot" when they don't fit.
- [ ] GROW NOW (twice):
  - The terrain grows as previewed, then the structures go in, standing on the ground.
  - Shared chests already hold loot, and nothing is built outside the arena.
  - With Lootr installed, Common and Rare chests are Lootr chests: each player sees their own loot.
- [ ] After a growth the preview shows a new seed.
- [ ] Try a jigsaw structure from the pack (`structory:ruin_grassy`, `structory_towers:wizard_tower`, a YUNG's dungeon) and a vanilla one (`minecraft:desert_pyramid`). Note any that float, sink or are cut in the Bug Log.


## 2026-12-07: PvP arenas, guards (E6 part 2)

Tested headless (`ArenaStructureGameTests`: guard entries and their limits; a battle that brings a vanilla stand-in boss in diamond and two zombies at Epic's ×2, even where mob-spawning is denied, then pulls a stray back and removes them all at the end; a leftover guard that doesn't load; the guard spot at a grown pin's chest; 206 GameTests, three runs). Apotheosis isn't in the development setup, so real Apotheosis bosses are untested. Untested in game.
- [ ] PLANNER, click a pin:
  - GUARDS shows "none".
  - + BOSS lists "random boss" and Apotheosis's bosses (`apotheosis:overworld/...`).
  - + MOB lists every monster, the pack's mods included.
  - Add a boss and three zombies; − + and × work.
- [ ] GROW NOW, then start a battle:
  - The guards stand by the structure's chest.
  - The boss is an Apotheosis boss (named, affixed gear).
  - At Legendary their health is x3 (check with a damage indicator, or `/data get entity`).
- [ ] Lead a guard more than 12 blocks away: it is put back.
- [ ] The guards attack you. They don't despawn while you stand far off.
- [ ] Stop the battle: all guards and any mounts vanish.
- [ ] Kill the server during a battle and start it: no guards are left in the arena.
- [ ] A desert pyramid pin: its guards stand in the hidden room, on top of the TNT trap's pressure plate. Note what happens.
- [ ] Without Apotheosis (a test server): a boss entry is its vanilla mob in iron, or diamond from Epic up, and the pin card says so.


## 2026-12-07: after the arena audit

Tested headless: the new checks are in `ArenaViewerGameTests`, `ArenaInsuranceGameTests` and `ArenaStructureGameTests` (206 GameTests, five runs). Untested in game.
- [ ] Break any part of an Insurance Stand in survival: exactly one stand drops. In creative: none.
- [ ] Hold a sword or a block and right-click a viewer, a viewing sign or a stand in spawn (where building is denied): it opens.
- [ ] Watch, then alt-tab: still watching. Press Esc: you leave.
- [ ] While watching, hold the "Highlight Players" key: no outlines.
- [ ] With BSP-InventorySync: be owed a coin refund, log in; the coins arrive after the inventory is restored and stay.
- [ ] Buy cover, then remove the arena: the money comes back with a chat line.
- [ ] Insure Shatter Coins at 100% and die in a battle: the coins don't come back.


## 2026-12-08: extraction mode, the raid core (X1)

Tested headless (`ArenaRaidGameTests`, batch `arena_raid`, 10 tests: settings and sign-ups, the locker and bringing raiders in, STOP and the allowance, the timer, deaths, logging out and back, a crash's locker, ender chests and thrown loot, auto start, the stash on disk). Untested in game. There are no screens yet: use commands. Raid kits wait for BSP-Core (RG-C18), so everyone goes in empty-handed.
- [ ] `/rg arena mode <arena> extraction`, `/rg arena exit <arena>` outside it, `/rg arena raid <arena> set min 1`. Sign two players up: `/rg arena raid <arena> signup <name>`. Each gets the warning about leaving the server.
- [ ] `/rg arena start <arena> 5m`: both get "RAID IN 10", then are brought in from wherever they are (another world too), spread apart, with empty inventories. `/rg arena info` lists them with "0 of 13 stacks out".
- [ ] Wear something in a Curios slot before the start: it goes in the locker and comes back afterwards.
- [ ] Pick up loot, then `/rg arena stop`: up to 13 stacks are in the stash (check the stash file or `/rg arena info` later; the screen comes in X4), the own gear is back, the player stands at the exit spot.
- [ ] Let the timer run out with loot: everything carried is gone, the own gear is back.
- [ ] Die in a raid: the loot drops. At respawn the own gear is back; with `keepInventory` on, the raid items are gone.
- [ ] With BSP-InventorySync on the network: log out mid-raid and join another server. You have your own gear there, not the raid inventory. Come back within the login time: you're back in the raid with what you carried.
- [ ] Log out mid-raid and stay away past the login time: what you carried is lost. Repeat with `/rg arena crashed <name>` while away: the found loot is in the stash.
- [ ] Try to open an ender chest in the raid: refused. Throw an item over the arena's edge: it vanishes.
- [ ] `/rg arena raid <arena> set auto on`, `set every 2m`: with enough signed up, the raid starts by itself.
- [ ] Kill the server during a raid and start it again: the raider logs in with their own gear back.
- [ ] After a raid with regrowth on: the terrain regrows once everyone is out.


## 2026-12-08: extraction mode, blocks, raid points and Raid Keys (X2)

Tested headless (`ArenaRaidGameTests`: grid blocks stand whole or not at all; chests, a gateway, doors in a structure and a dug tunnel, a cave door that doesn't fit; keys in loot and never in the stash; the gate and the stash). Untested in game: models, beams and textures need a look.
- [ ] Creative tab Functional Blocks: Raid Gate, Stash and Raid Key are there. Place a gate and a stash outside an arena (admin): they face you; as a player you can't. Inside an arena: refused.
- [ ] Look at the gate (2x2 terminal), the stash (two-tall cabinet) and the key (brass, purple name, three tooltip lines). Break a gate: one item drops.
- [ ] Right-click the gate with the wand: linked to the nearest extraction arena. As a player: signed up, with the warning. Sneak + right-click: cancelled.
- [ ] Stand in an extraction arena: `/rg arena point <arena> add chest`, `add gateway`, `add door hill`, `add door structure`, `add door cave`. GROW NOW (planner) or `/rg arena regen <arena>`. Then `/rg arena point <arena> list`: each grew or says why not.
- [ ] Look at them: the drop pod on the ground, the pad levelled with its pylons, the vault door in a wall or at the end of a tunnel with leaves at its mouth. Nothing is buried.
- [ ] Try to break a chest, a pad or a door: you can't, even in survival.
- [ ] Open a few Epic or Legendary chests after a growth with a door point: about one in four holds a Raid Key naming the arena.
- [ ] `/setblock` a chest or pad with `phase=1` (open) and `phase=2` (in use): a turquoise and a gold beam. The real opening comes in X3.


## 2026-12-08: extraction mode, getting loot and players out (X3)

Tested headless (`ArenaRaidGameTests`: opening all at once and at random; extracting with the kit refused, one raider per chest, moving away, dying; a gateway and stepping off; a secret door with the right key, the wrong key and none; 224 GameTests, three runs). Untested in game.
- [ ] An extraction arena with a chest, a gateway and a door point, grown. `/rg arena raid <arena> set open-after 1m`. Start a raid: the chest and pad are dark. After a minute: "EXTRACTION OPEN", turquoise beams from both.
- [ ] `set open-mode random` and a longer raid: they open one by one, each with a chat line, all before the last minute.
- [ ] Right-click the open chest: a one-row chest screen titled with how many stacks you can put in. Kit items and keys won't go in. Close it: a green boss bar fills for 10 seconds and the beam turns gold. Then: the stash has them, and chat says how many of your allowance are left.
- [ ] Start extracting and walk away: the stacks come back. Start again and get killed: they spill at the chest.
- [ ] A second raider right-clicks a chest in use: "In use by ...".
- [ ] Stand on an open pad: a boss bar for 10 seconds, then you're at the exit spot with your loot stashed and your own gear back. Step off halfway: it stops.
- [ ] Right-click a secret door without a key, then with a key from another arena: it stays shut. With this arena's key: it swings open, you're out, the key is gone, and the door shuts again after 3 seconds.
- [ ] Use every allowance stack, then try a chest: "You've used your whole allowance".

## 2026-12-08: extraction mode, the screens (X4)

Tested headless (`ArenaRaidGameTests`: the chest screen's EXTRACT, closing without it, the limit, kit items and keys refused; the gate screen's state, kit and pack, signed up here or elsewhere, starting and running; the stash pages, search, sort, a take that changed, a full inventory, TAKE ALL, too far away; the compass's points without doors and the gold in use; the EXTRACTION page's data and actions; the planner's raid points; 230 GameTests, three runs). **None of the screens has been seen in a game client.**
- [ ] **Raid Gate:** right-click a linked gate. The chips read "SIGN-UP OPEN", "0 of 16 signed up", "raid 20:00". YOUR KIT says "No kit", EXTRACTION PACK says "No pack" with a big 13. The red warning has two lines. SIGN UP: the button turns into CANCEL MY SIGN-UP and the count goes up. Cancel it again.
- [ ] Sign up at one arena's gate, then open another arena's gate: the button says which arena you're signed up for and cancels that.
- [ ] Turn auto start on: the first chip shows the time to the start, counting down. START from ARENA SETTINGS: "STARTING IN 0:10", then "RAID ON" with the time left.
- [ ] Hover over kit item icons (once BSP-Core has raid kits, X6): their tooltips show at normal size.
- [ ] **Extraction Chest:** right-click an open chest in a raid. Nine slots above your inventory; kit items and keys are dimmed and won't go in, even with shift-click. The bar shows your allowance. Put two stacks in: the button reads EXTRACT 2 STACKS. Press it: the screen closes and a boss bar fills under the compass strip.
- [ ] Put stacks in and press Esc instead: they come back to your inventory, and nothing starts.
- [ ] With one stack of allowance left, only one slot takes an item.
- [ ] **Stash:** right-click a Stash. Your stash fills the grid, newest first; the record on the right has your numbers. Type in the search box: the grid shows only matches. SORT cycles NEWEST, OLDEST, NAME. More than 54 stacks: < > and the mouse wheel change page. Click a stack: it's in your inventory. TAKE ALL with a full inventory: "Your inventory is full."
- [ ] **Compass strip:** in a raid, a strip at the top with W N E. When extraction opens, turquoise diamonds (chests) and arrows (gateways) with "Chest 1 · 62m". Turn around: they move along the strip; ones behind you sit at its ends, faded. Someone extracting turns theirs gold. Secret doors never show. The clock sits under the strip; "Extracted 0 of 13 stacks · 2 raiders left" bottom left. Boss bars sit below the strip, not on it. The strip goes when you're out.
- [ ] **EXTRACTION page:** ARENA SETTINGS of an extraction arena, EXTRACTION. PODIUM & SKY and INSURANCE are grey; INSURANCE says it isn't used. Change players with - and +, auto start ON with "every" and Enter, REGROW AFTER, SPAWN SPREAD, OPENS AFTER and Enter, ALL AT ONCE / AT RANDOM: each saves at once.
- [ ] The small map shows every point; a door point with CAVE where there's no cave is red after a growth, and POINTS says "1 didn't fit". PLANNER opens the planner.
- [ ] During a raid: LIVE has a red dot and the clock; the counts change as raiders get out or die; "Extracting now" names who and where; WATCH puts you in watch mode; STOP ends the raid.
- [ ] **MODE** on BATTLE: click EXTRACT once ("SURE?"), again to switch. Switch back the same way: sign-ups are cleared. A PvP arena's EXTRACTION page says to switch MODE.
- [ ] **Planner:** an extraction arena's planner lists RAID POINTS. + EXTRACT, click the map: a turquoise diamond appears. + GATEWAY: a gold square. + SECRET DOOR: a violet ring. Click a point: its card. A door's PLACE chips change where it goes. MOVE, then click: it moves. DELETE twice: gone. After GROW NOW, a point that didn't fit is red, and its card says why.

## 2026-12-09: extraction mode, the arenas api (X5)

Tested headless (`ArenaRaidGameTests`: reading an arena and its raid points; edits with the version check, a stale one, a position in an unknown world, sign-ups, START and STOP, MODE, a call from another thread; the stash tools; the events from sign-up to STOP; 234 GameTests). The api has no screen; it is tried in game through Server Utilities' staff panel once that tab exists.
- [ ] With Server Utilities' arena tab: change a setting in the panel while ARENA SETTINGS is open in game. The game screen shows it within a second.
- [ ] Change the same setting in game, then save the panel's older copy: the panel is told the arena changed, and nothing is overwritten.
- [ ] START and STOP a raid from the panel; the panel's live view follows sign-ups, extractions, deaths and exits.
- [ ] Give a stack back into a player's stash from the panel: it is in their Stash screen.

## 2026-12-09: graves with BSP-InventorySync 0.9.0 (RG-IS1)

BSP-InventorySync 0.9.0 asks Region Guard's `regions().gravesOpen` when it makes a grave. Region Guard's side is tested headless (`ArenaGraveGameTests`, including the world's floor and top under a running arena, D463). **The two mods have not run together.** Put both on a test server (and a second player):
- [ ] Start an arena battle. Die inside the arena to a fall or a mob: the grave is made, and the second player opens it at once ("Right-click to open").
- [ ] In the same battle, a PvP kill leaves no grave; the drops stay for the killer.
- [ ] During the battle, die outside the arena: the grave keeps its private hour.
- [ ] After the battle, die in the arena: the grave keeps its private hour.
- [ ] In an extraction raid the same: a raider who dies to a mob leaves a grave other raiders can open.
- [ ] Optional, a sky arena over the void: fall out of it during a battle. The grave (at the floor below) opens at once.

## 2026-12-09: after the extraction audit (X7, B37 to B41)

Tested headless (`ArenaRaidGameTests` `audit_x7_*`; 237 GameTests, three runs). Untested in game.
- [ ] **B37:** in a raid, put stacks into an open chest's slots and leave the screen open. Have an admin press STOP: the stacks are in your stash (up to your allowance), not in your inventory. Again, and let the timer run out: they're gone with the rest.
- [ ] **B37:** with stacks in an open chest screen, log out and back in within the login time: they're in your inventory in the raid, not on the ground.
- [ ] **B39:** on the EXTRACTION page, set OPENS AFTER to 0:00 and press Enter: it saves; a raid opens its chests at the start.
- [ ] **B41:** extract a shulker box full of written books, then open the Stash: the screen opens; the box shows (without its contents in the tooltip) and taking it gives the full box.

## 2026-12-09: BSP-Core's raid kits in raids (X6, BSP-Core 1.30.0)

Needs BSP-Core 1.30.0 on the server and the client. Tested headless against the real BSP-Core 1.30.0 (`raid_kits_come_from_bsp_core`, and the logout test with the 10-minute return; 238 GameTests, three runs). Buying from BSP-Core's shop was not driven by a test. **Untested in game.**
- [ ] Buy a raid kit and a pack at BSP-Core's Raid Kit Shop. Open a Raid Gate: YOUR KIT shows the kit's name and items (hover for tooltips), EXTRACTION PACK its name and slots.
- [ ] Without a pack the gate shows the same number of slots as the shop's NONE card (13 unless `raidKits.baseSlots` changed).
- [ ] Sign up and start: the kit is in your inventory, marked ("Raid kit: can't be extracted"); the shop shows nothing waiting. The chest screen dims the kit items and won't take them.
- [ ] Get out by a gateway: the kit gear is gone, your loot is stashed, your own gear is back.
- [ ] Die to another raider: your kit gear drops for them. They can use it but not extract it; it's gone when they leave.
- [ ] **D466:** log out mid-raid (or kill the client) and come back after 5 minutes: you're back in the raid with everything, kit included. Log out and stay away 11 minutes: the raid inventory is lost (found loot to the stash only if an admin marked you CRASHED).
- [ ] Join another server on the network mid-raid and come back within 10 minutes: back in the raid with your kit.

## 2026-12-09: after the X6 audit (B42 to B45)

Tested headless (238 GameTests, three runs; the leftovers in `raid_kits_come_from_bsp_core`). Untested in game.
- [ ] **B43:** with REGROW AFTER off, kill a raider so their gear drops, then let the raid end: nothing is left on the ground in the arena.
- [ ] **B44:** the BATTLE page of an extraction arena says under COMBAT LOG that raids give 10 minutes to come back.

## 2026-12-09: arena schedules and announcements (D470 to D483)

Tested headless (`ArenaScheduleGameTests`: warnings, starts, too few players, the busy wait, a restart, reach off, a raid's sign-ups, a start every 15 minutes, per-cell lengths, `/arenas` with another server, the toast and wording, the api; 242 GameTests, three runs). **Untested in game, and untested across real servers.** `arenas.timeZone` in the server config is Europe/London at first.
- [ ] ARENA SETTINGS → SCHEDULE: the week grid, Mon to Sun, a row every 15 minutes; the wheel scrolls through the day. Click a cell: it turns red (a start). Click it again: it's gone.
- [ ] Right-click a red cell: "Sat 15:30 · length" with a field; type 10m and Enter: the cell shows 10:00. REMOVE takes it away.
- [ ] Put a start 12 minutes ahead with 2 players inside a PvP arena. At 10 minutes before: a toast "ARENA · 10 MIN" with "PvP battle, starting on <server> in 10 minutes", and one chat line "[Arena] <arena> PvP battle, starting on <server> in 10 minutes." At 1 minute: the same. At the start: the battle starts; a red toast "· STARTED" and "started on <server> with 2 fighters".
- [ ] The same with 1 player inside: "[Arena] <arena> PvP battle on <server> didn't start: too few players: 1 of 2."
- [ ] An extraction arena: the warnings say "Sign up at a Raid Gate", and in the last 5 minutes "N of M signed up". The start needs the raid's minimum signed up and online.
- [ ] WARNINGS chips switch each warning; REACH OFF makes the arena silent; THIS SERVER keeps it to this server; WHOLE NETWORK reaches a player on another server (chat and toast).
- [ ] MINIMUM - and + change the number; a PvP arena's and a raid's (the raid's minimum) both.
- [ ] `/arenas` as a normal player: the next events on the network, "Today 20:00 · <arena> (battle) · <server> · in 1:59:00". From another server: after up to 5 minutes, this server's events show there too.
- [ ] Restart the server across a start time: nothing starts late.
- [ ] `/rg arena schedule <arena>` lists the times; `add 20:00 weekends 30m`, `del 1`, `warn 10,1,now`, `reach server`, `min 3` work.

## 2026-12-09: the no-totem server line (BSP Core's CR-5, look 22A)

Tested headless (`a_no_totem_server_is_known_to_the_world_default`; 244 GameTests). Untested in game.
- [ ] On a server with `restrictions.noTotemServers` listing it in BSP Core's server config: open any world's world default, BORDER tab. A red SERVER RULE card sits in the bottom-left corner: "No Shatter Totem placement anywhere on this server", and "BSP Core config: restrictions.noTotemServers".
- [ ] On a normal server the corner stays empty.

## 2026-12-17: BANNED after MESSAGE STAFF (Server Utilities' SU-RG2)

Built and tested headless (the row arithmetic in `BannedButtonRowGameTests`, 4 new tests, 248 GameTests). Untested in a game client. Client side only. Needs BSP Server Utilities 0.32.0 or later (PERKS and MESSAGE STAFF), a place where something is banned (so BANNED shows) and an open staff conversation (so MESSAGE STAFF shows: staff run `/su msg` to the player).
- [ ] A large window (1920 x 1080, GUI scale 3), survival inventory: TEAM, KITS, SUPPORT BSP, PERKS, MESSAGE STAFF, BANNED in one row, in that order, none overlapping.
- [ ] A window about 1000 x 600 at GUI scale 2: MESSAGE STAFF drops to the second row; BANNED stands right after it there, not on the first row after PERKS.
- [ ] 1366 x 768, GUI scale 3: BANNED is last, after MESSAGE STAFF, whichever row that is on.
- [ ] The smallest window (320 x 240, largest GUI scale): each key on its own row, BANNED below MESSAGE STAFF.
- [ ] The creative inventory: the same order, nothing over the tabs.
- [ ] Staff close the conversation while the inventory is open (MESSAGE STAFF goes): BANNED moves back right after PERKS. It may stand in the old place for one frame; say if the jump is visible.
- [ ] Without Server Utilities: BANNED right after KITS, as before.

## 2026-12-28: other mods' flags near a totem, and burning arrows (BSP-Weapons' WP-R6 and WP-R8)

Built and tested headless: 7 new GameTests (`TotemGameTests`, `BurningShotGameTests`), 255 in all. On a local Mohist server, summoned burning arrows primed TNT and lit a campfire and a candle, and did none of it with `lighter` denied on the world default. Not tried with a real player. Server side only.
- [ ] As a visitor (no admin bypass), shoot a Flame bow at TNT, an unlit campfire, a candle and a candle cake in a protected region: none lights, the "can't do that here" message shows, and the arrow sticks in the block. The same shots outside a region light all four.
- [ ] As a member of the region, and as a visitor where `lighter` is allowed: all four light.
- [ ] A Flame arrow still hurts and burns a mob in the region where mobs may be hurt.
- [ ] A skeleton whose arrow passes through lava or fire: nothing lights in a protected region.
- [ ] With the BSP-Weapons version that tests for it: a raider within the steal radius of someone else's totem, in a protecting region, uses an EMP on a machine there: it works. Outside the radius it's refused.

## 2026-12-28: desert pyramids and jungle temples over low natural land (B53)

Built and tested headless: 2 new GameTests in `ArenaStructureGameTests` (257 in all). One checks that both temples are made with the same box over natural land below and above sea level, where vanilla refuses the low land. The other grows a pinned pyramid and a random jungle temple. The tests bring their own land, so they check this in any world. All 257 passed in the dev world and in two new worlds. Untested in game. Server side only.
- [ ] An arena over an ocean, a lake or a deep valley: + PIN `minecraft:desert_pyramid`, then `minecraft:jungle_pyramid`, each where it has room. Neither pin is red with "can't be made here".
- [ ] GROW NOW: both stand on the arena's ground where the planner drew them, with loot in their chests.
- [ ] + RANDOM either temple on the arena's profile: it finds a spot too.
- [ ] A pin that is too big for its spot still shows red with the reason.
