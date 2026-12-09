package com.mrgregles.bsp_region_guard.network;

import com.mojang.authlib.GameProfile;
import com.mrgregles.bsp_region_guard.claim.ClaimData;
import com.mrgregles.bsp_region_guard.command.RegionEdits;
import com.mrgregles.bsp_region_guard.compat.BspCore;
import com.mrgregles.bsp_region_guard.compat.LuckPermsBridge;
import com.mrgregles.bsp_region_guard.flag.Flag;
import com.mrgregles.bsp_region_guard.flag.FlagContext;
import com.mrgregles.bsp_region_guard.flag.FlagRegistry;
import com.mrgregles.bsp_region_guard.region.Region;
import com.mrgregles.bsp_region_guard.region.RegionQuery;
import com.mrgregles.bsp_region_guard.region.RegionStore;
import com.mrgregles.bsp_region_guard.region.RegionType;
import com.mrgregles.bsp_region_guard.registry.ModItems;
import com.mrgregles.bsp_region_guard.selection.Selections;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.Heightmap;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * The server side of the screen: builds the list and detail packets and applies the actions the client sends.
 * Every action is checked against the same rule as the commands: the sender must be an operator or a BSP Core admin.
 */
public final class RegionSync {
    private RegionSync() {
    }

    public static boolean mayEdit(ServerPlayer player) {
        return player.hasPermissions(2) || BspCore.isAdmin(player);
    }

    /** Opens the screen for a player on the region they stand in (or the first one). */
    public static void open(ServerPlayer player) {
        open(player, true);
    }

    /** As {@link #open(ServerPlayer)}; with {@code screen} false the open screen is just refilled (back from another server). */
    static void open(ServerPlayer player, boolean screen) {
        if (screen) {
            RemoteViews.clear(player); // a fresh screen always starts on this server
        }
        if (!mayEdit(player)) {
            player.displayClientMessage(Component.literal("Only operators and BSP Core admins can open the region screen."), true);
            return;
        }
        ServerLevel level = player.serverLevel();
        RegionStore store = RegionStore.get(level);
        String select = null;
        for (Region r : store.at(player.blockPosition())) {
            if (!r.isGlobal()) {
                select = r.id();
                break;
            }
        }
        if (select == null && store.size() > 0) {
            select = store.all().iterator().next().id();
        }
        sendList(player, select, screen);
        if (select != null) {
            sendDetail(player, store.get(select));
        }
        if (screen && com.mrgregles.bsp_region_guard.storage.RegionMirror.active() != null) {
            String keep = select; // re-read which servers exist, so the server picker is current
            com.mrgregles.bsp_region_guard.protection.EdgeLinks.refresh(() -> {
                if (!player.hasDisconnected() && RemoteViews.of(player) == null) {
                    sendList(player, keep, false);
                }
            });
        }
    }

    /** Admins see every region; other players only the regions they belong to and the plots for sale, so the client can draw them. */
    public static List<RegionListPacket.Summary> listFor(ServerPlayer player) {
        RegionStore store = RegionStore.get(player.serverLevel());
        boolean all = mayEdit(player);
        List<RegionListPacket.Summary> list = new ArrayList<>();
        for (Region r : store.all()) {
            boolean visible = all || r.isMember(player.getUUID())
                    || r.type() == RegionType.PLOT_FOR_SALE || r.type() == RegionType.OPEN_FOR_BUYING;
            if (visible) {
                boolean forSale = r.type() == RegionType.PLOT_FOR_SALE || r.type() == RegionType.OPEN_FOR_BUYING;
                list.add(new RegionListPacket.Summary(r.id(), r.name(), r.type().key(), r.priority(), r.parentId(), r.bounds(),
                        r.owners().size(), r.members().size(), r.flags().size(),
                        forSale ? com.mrgregles.bsp_region_guard.claim.PlotLook.of(r) : null, forSale ? priceLine(r) : "", r.shape().key()));
            }
        }
        return list;
    }

    /** The price as the for sale sign shows it (D108): {@code 3 gold coins}, or {@code 2 gold coins a block} for an open area. */
    static String priceLine(Region r) {
        String tier = com.mrgregles.bsp_region_guard.claim.Prices.tier(r);
        return r.type() == RegionType.OPEN_FOR_BUYING
                ? com.mrgregles.bsp_region_guard.claim.Prices.text(tier, ClaimData.costPerBlock(r)) + " a block"
                : com.mrgregles.bsp_region_guard.claim.Prices.text(tier, ClaimData.price(r));
    }

    public static void sendList(ServerPlayer player, @Nullable String select, boolean open) {
        RemoteViews.View view = open ? null : RemoteViews.of(player);
        if (view != null) { // looking at another server: a change here does not pull them back
            sendRemoteList(player, view, select);
            return;
        }
        List<String> servers = mayEdit(player) ? RemoteViews.servers() : List.of();
        RegionNetwork.sendTo(player, new RegionListPacket(player.serverLevel().dimension().location(), listFor(player), select, open, "", servers, mayEdit(player)));
    }

    /** Another server's regions in this world, read-only (D44). */
    static void sendRemoteList(ServerPlayer player, RemoteViews.View view, @Nullable String select) {
        List<RegionListPacket.Summary> list = new ArrayList<>();
        for (Region r : view.regions().values()) {
            list.add(new RegionListPacket.Summary(r.id(), r.name(), r.type().key(), r.priority(), r.parentId(), r.bounds(),
                    r.owners().size(), r.members().size(), r.flags().size(), null, "", r.shape().key()));
        }
        RegionNetwork.sendTo(player, new RegionListPacket(player.serverLevel().dimension().location(), list, select, false, view.server(), RemoteViews.servers(), true));
    }

    /** Worlds whose regions changed during this tick; their players get one fresh list when it ends. */
    private static final java.util.Set<net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level>> CHANGED = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /**
     * Every player in the store's world gets a fresh list (after a region changed), once at the end of the tick: an
     * edit that touches several regions, or several edits in one tick, send one list rather than one each.
     */
    public static void broadcast(RegionStore store) {
        CHANGED.add(store.dimension());
    }

    public static void onServerTick(net.minecraftforge.event.TickEvent.ServerTickEvent event) {
        if (event.phase != net.minecraftforge.event.TickEvent.Phase.END || CHANGED.isEmpty()) {
            return;
        }
        for (var dimension : List.copyOf(CHANGED)) {
            CHANGED.remove(dimension);
            ServerLevel level = event.getServer().getLevel(dimension);
            if (level == null) {
                continue;
            }
            for (ServerPlayer p : level.players()) {
                sendList(p, null, false);
            }
        }
    }

    public static void onLogin(net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            sendList(p, null, false);
            com.mrgregles.bsp_region_guard.selection.Selections.sync(p);
        }
    }

    public static void onChangedDimension(net.minecraftforge.event.entity.player.PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            sendList(p, null, false);
        }
    }

    public static void onRespawn(net.minecraftforge.event.entity.player.PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            sendList(p, null, false);
        }
    }

    /** A type-data value as the screen shows it: numbers plain ("0.0", "500"), not NBT text ("0.0d", "500L", bug B2). */
    public static String dataText(net.minecraft.nbt.Tag tag) {
        return tag instanceof net.minecraft.nbt.NumericTag n ? n.getAsNumber().toString() : tag.getAsString();
    }

    public static void sendDetail(ServerPlayer player, @Nullable Region r) {
        sendDetail(player, r, null);
    }

    /** {@code view} non-null: {@code r} is one of another server's regions, inherited values come from its own parents there. */
    static void sendDetail(ServerPlayer player, @Nullable Region r, @Nullable RemoteViews.View view) {
        if (r == null) {
            return;
        }
        RegionStore store = RegionStore.get(player.serverLevel());
        Map<String, String> flags = new LinkedHashMap<>();
        for (Map.Entry<Flag<?>, Object> e : r.flags().entrySet()) {
            flags.put(e.getKey().name(), format(e.getKey(), e.getValue()));
        }
        Map<String, String> inherited = new LinkedHashMap<>();
        if (r.parentId() != null) {
            for (Flag<?> f : FlagRegistry.all()) {
                if (r.flag(f) == null) {
                    Object v = view == null ? RegionQuery.effective(store, r, f) : inheritedThere(view, r, f);
                    if (v != null) {
                        inherited.put(f.name(), format(f, v));
                    }
                }
            }
        }
        Map<String, String> data = new LinkedHashMap<>();
        for (String key : r.typeData().getAllKeys()) {
            if (!key.equals(com.mrgregles.bsp_region_guard.mine.MineData.FILL) && !key.equals(com.mrgregles.bsp_region_guard.mine.MineData.SPAWN)) {
                data.put(key, dataText(r.typeData().get(key)));
            }
        }
        data.remove(com.mrgregles.bsp_region_guard.claim.OwnerFlags.KEY);
        if (com.mrgregles.bsp_region_guard.claim.OwnerFlags.hasLists(r)) {
            ownerFlagData(store, r, data, view == null);
        }
        var triggers = com.mrgregles.bsp_region_guard.trigger.Trigger.of(r.typeData());
        for (int i = 0; i < triggers.size() && i < 20; i++) {
            data.put("trigger." + (i + 1), triggers.get(i).describe());
        }
        data.remove(com.mrgregles.bsp_region_guard.trigger.Trigger.KEY);
        if (view == null && (r.type() == RegionType.MINE || r.typeData().contains(com.mrgregles.bsp_region_guard.mine.MineData.FILL))) {
            mineDetail(store, r, data);
        }
        if (view == null) { // another server's arena: its battle is not this server's (audit 2026-12-06)
            arenaDetail(player.server, r, data);
        } else {
            data.keySet().removeIf(k -> k.startsWith("arena") || k.startsWith("ins") || k.startsWith("raid")); // audit: insurance (players' carried items) never goes out
        }
        if (!r.isGlobal() && view == null) {
            String tier = com.mrgregles.bsp_region_guard.claim.Prices.tier(r);
            data.put("currency", tier == null ? "pieces" : tier);
            if (com.mrgregles.bsp_region_guard.claim.Prices.coins()) {
                data.put("coinTiers", String.join(",", BspCore.coinTiers()));
            }
        }
        if (r.isGlobal() && view == null) {
            worldDefaultData(player.serverLevel(), data);
        }
        if (view != null) {
            data.put("remote", view.server());
        }
        RegionNetwork.sendTo(player, new RegionDetailPacket(r.id(), r.name(), r.type().key(), r.priority(), r.parentId(), r.bounds(),
                people(player, r.owners()), people(player, r.members()), new ArrayList<>(r.ranks()),
                flags, inherited, LuckPermsBridge.groupNames(), r.version(), r.updatedAt(), data));
    }

    /**
     * Plot owner flags for the FLAGS tab and the claim card (D159 to D163), as "flag=allow,flag=deny" lists:
     * {@code lists.owners}, {@code lists.members} (the admin's starting values) and {@code lists.memberSet} (the
     * owner's own), the same lists from the parents ({@code lists.*.inherited}), the flags that have three values
     * ({@code lists.flags}), the flags owners can't change for members ({@code lists.locked}) and the BUYER chips
     * ({@code buyerFlags}).
     */
    static void ownerFlagData(RegionStore store, Region r, Map<String, String> data, boolean local) {
        List<String> names = new ArrayList<>();
        List<String> locked = new ArrayList<>();
        Map<String, String> ownersUp = new LinkedHashMap<>(), membersUp = new LinkedHashMap<>();
        Region parent = local ? store.parentOf(r) : null;
        for (com.mrgregles.bsp_region_guard.flag.StateFlag f : com.mrgregles.bsp_region_guard.claim.OwnerFlags.playerFlags()) {
            names.add(f.name());
            if (local && !com.mrgregles.bsp_region_guard.claim.OwnerFlags.ownerMaySetForMembers(store, r, f)) {
                locked.add(f.name());
            }
            if (parent != null) {
                var o = com.mrgregles.bsp_region_guard.claim.OwnerFlags.inherited(store, parent, com.mrgregles.bsp_region_guard.claim.OwnerFlags.OWNERS, f);
                var m = com.mrgregles.bsp_region_guard.claim.OwnerFlags.inherited(store, parent, com.mrgregles.bsp_region_guard.claim.OwnerFlags.MEMBERS, f);
                if (o != null) {
                    ownersUp.put(f.name(), o.name().toLowerCase());
                }
                if (m != null) {
                    membersUp.put(f.name(), m.name().toLowerCase());
                }
            }
        }
        data.put("lists.flags", String.join(",", names));
        data.put("lists.locked", String.join(",", locked));
        data.put("lists.owners", joinValues(com.mrgregles.bsp_region_guard.claim.OwnerFlags.values(r, com.mrgregles.bsp_region_guard.claim.OwnerFlags.OWNERS)));
        data.put("lists.members", joinValues(com.mrgregles.bsp_region_guard.claim.OwnerFlags.values(r, com.mrgregles.bsp_region_guard.claim.OwnerFlags.MEMBERS)));
        data.put("lists.memberSet", joinValues(com.mrgregles.bsp_region_guard.claim.OwnerFlags.values(r, com.mrgregles.bsp_region_guard.claim.OwnerFlags.MEMBER_SET)));
        data.put("lists.owners.inherited", joinValues(ownersUp));
        data.put("lists.members.inherited", joinValues(membersUp));
        if (local) {
            data.put("buyerFlags", String.join(",", com.mrgregles.bsp_region_guard.claim.ClaimFlags.allowedFor(store, r)));
        }
    }

    private static String joinValues(Map<String, String> values) {
        StringBuilder out = new StringBuilder();
        values.forEach((k, v) -> out.append(out.length() == 0 ? "" : ",").append(k).append('=').append(v));
        return out.toString();
    }

    /**
     * A mine's settings for the screen. A region that stopped being a mine keeps them, so they are sent then too and
     * the MINE tab can say so (B19); only a running mine has a countdown.
     */
    public static void mineDetail(RegionStore store, Region r, Map<String, String> data) {
        StringBuilder fill = new StringBuilder();
        for (var e : com.mrgregles.bsp_region_guard.mine.MineData.fill(r)) {
            fill.append(fill.length() == 0 ? "" : ";").append(e.block()).append('=').append(e.weight());
        }
        data.put("fill", fill.toString());
        if (r.type() == RegionType.MINE) {
            data.put("secondsToReset", String.valueOf(com.mrgregles.bsp_region_guard.mine.Mines.secondsToReset(r)));
        }
        data.put("hasSpawn", String.valueOf(com.mrgregles.bsp_region_guard.mine.MineData.spawn(r) != null));
        data.put("backWarp", com.mrgregles.bsp_region_guard.mine.MineData.backWarp(r));
        data.put("hasShell", String.valueOf(store.has(r.id() + "_shell")));
    }

    /**
     * An arena's settings and battle for the ARENA tab and the battle panel: {@code arena.shape}, {@code arena.radius},
     * {@code arena.exit} ("x y z", empty for none), {@code arena.length} and {@code arena.left} (seconds; left is 0
     * without a battle), {@code arena.pvp}, {@code arena.combatlog} (on/off), {@code arena.logintime} (seconds) and
     * {@code arena.fighters} ("name:status:seconds" joined by ';'; status in, died, out, late or crashed; seconds left to
     * come back for late, else -1). The raw type data keys are left out.
     */
    private static int parseIntOr(String s, int or) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return or;
        }
    }

    public static void arenaDetail(net.minecraft.server.MinecraftServer server, Region r, Map<String, String> data) {
        data.remove(com.mrgregles.bsp_region_guard.arena.Arenas.EXIT);
        data.remove(com.mrgregles.bsp_region_guard.arena.Arenas.LENGTH);
        data.remove(com.mrgregles.bsp_region_guard.arena.Arenas.RUNNING);
        data.remove(com.mrgregles.bsp_region_guard.arena.Arenas.BEFORE);
        data.remove(com.mrgregles.bsp_region_guard.arena.Arenas.COMBAT_LOG);
        data.remove(com.mrgregles.bsp_region_guard.arena.Arenas.LOGIN_TIME);
        data.remove(com.mrgregles.bsp_region_guard.arena.ArenaCameras.CAMERAS);
        data.remove(com.mrgregles.bsp_region_guard.arena.ArenaViewers.VIEWERS);
        data.remove(com.mrgregles.bsp_region_guard.arena.ArenaViewers.SIGNS);
        data.remove(com.mrgregles.bsp_region_guard.arena.ArenaInsurance.TIERS);
        data.remove(com.mrgregles.bsp_region_guard.arena.ArenaInsurance.COVER); // holds what players carried: never to clients
        data.remove(com.mrgregles.bsp_region_guard.arena.ArenaInsurance.STANDS);
        data.remove(com.mrgregles.bsp_region_guard.arena.ArenaStructures.PINS); // E6: the planner has its own packet
        data.remove(com.mrgregles.bsp_region_guard.arena.ArenaTerrain.NEXT_SEED);
        for (String k : List.of(com.mrgregles.bsp_region_guard.arena.ArenaUse.PROFILES, com.mrgregles.bsp_region_guard.arena.ArenaUse.PICK,
                com.mrgregles.bsp_region_guard.arena.ArenaUse.NEXT, com.mrgregles.bsp_region_guard.arena.ArenaUse.GROWN, com.mrgregles.bsp_region_guard.arena.ArenaUse.GROWN_AT)) {
            data.remove(k);
        }
        if (r.type() != RegionType.ARENA) {
            return;
        }
        data.put("arena.shape", r.shape().key());
        data.put("arena.radius", r.hasCorners() ? String.valueOf(com.mrgregles.bsp_region_guard.region.RegionShape.radiusOf(r.bounds())) : "0");
        var exit = com.mrgregles.bsp_region_guard.arena.Arenas.exit(r);
        data.put("arena.exit", exit == null ? "" : Math.round(exit.x()) + " " + Math.round(exit.y()) + " " + Math.round(exit.z()));
        data.put("arena.length", String.valueOf(com.mrgregles.bsp_region_guard.arena.Arenas.length(r)));
        data.put("arena.left", String.valueOf(com.mrgregles.bsp_region_guard.arena.Arenas.secondsLeft(server, r)));
        data.put("arena.pvp", r.flag(com.mrgregles.bsp_region_guard.flag.Flags.PVP) == com.mrgregles.bsp_region_guard.flag.State.ALLOW ? "on" : "off");
        data.put("arena.combatlog", com.mrgregles.bsp_region_guard.arena.Arenas.combatLog(r) ? "on" : "off");
        data.put("arena.logintime", String.valueOf(com.mrgregles.bsp_region_guard.arena.Arenas.loginTime(r)));
        // terrain (D224): the ticked profiles, rotate or random, the next and the last grown, and progress while regrowing
        List<String> tickedNames = new ArrayList<>();
        for (String id : com.mrgregles.bsp_region_guard.arena.ArenaUse.ticked(r)) {
            var p = com.mrgregles.bsp_region_guard.arena.ArenaProfiles.get(id);
            tickedNames.add(p == null ? id + " (missing)" : p.name());
        }
        data.put("arena.ticked", String.join(", ", tickedNames));
        data.put("arena.pick", com.mrgregles.bsp_region_guard.arena.ArenaUse.random(r) ? "random" : "rotate");
        data.put("arena.next", com.mrgregles.bsp_region_guard.arena.ArenaUse.nextName(r));
        String grownId = r.typeData().getString(com.mrgregles.bsp_region_guard.arena.ArenaUse.GROWN);
        var grown = grownId.isEmpty() ? null : com.mrgregles.bsp_region_guard.arena.ArenaProfiles.get(grownId);
        data.put("arena.grown", grown != null ? grown.name() : grownId);
        long at = r.typeData().getLong(com.mrgregles.bsp_region_guard.arena.ArenaUse.GROWN_AT);
        data.put("arena.grownAgo", at == 0 ? "-1" : String.valueOf(Math.max(0, (System.currentTimeMillis() - at) / 60000)));
        data.put("arena.regrow", String.valueOf(com.mrgregles.bsp_region_guard.arena.ArenaTerrain.progress(r)));
        // podium and winners' line (D265, D266, D281)
        for (int i = 1; i <= 3; i++) {
            var spot = com.mrgregles.bsp_region_guard.arena.ArenaPodium.spot(r, i);
            data.put("arena.podium" + i, spot == null ? "" : Math.round(spot.x()) + " " + Math.round(spot.y()) + " " + Math.round(spot.z()));
            data.remove(com.mrgregles.bsp_region_guard.arena.ArenaPodium.SPOT + i);
        }
        data.put("arena.announce", com.mrgregles.bsp_region_guard.arena.ArenaPodium.announce(r).key());
        data.put("arena.network", String.valueOf(com.mrgregles.bsp_region_guard.arena.ArenaPodium.networkOn()));
        data.remove(com.mrgregles.bsp_region_guard.arena.ArenaPodium.ANNOUNCE);
        // the sky timer (E2)
        data.put("arena.sky", com.mrgregles.bsp_region_guard.arena.ArenaSky.on(r) ? "on" : "off");
        data.put("arena.skyStyle", com.mrgregles.bsp_region_guard.arena.ArenaSky.style(r).key());
        data.put("arena.skyHeight", String.valueOf(com.mrgregles.bsp_region_guard.arena.ArenaSky.height(r)));
        data.put("arena.skyEast", String.valueOf(com.mrgregles.bsp_region_guard.arena.ArenaSky.east(r)));
        data.put("arena.skySouth", String.valueOf(com.mrgregles.bsp_region_guard.arena.ArenaSky.south(r)));
        data.put("arena.skySize", String.valueOf(com.mrgregles.bsp_region_guard.arena.ArenaSky.size(r)));
        for (String k : List.of(com.mrgregles.bsp_region_guard.arena.ArenaSky.ON, com.mrgregles.bsp_region_guard.arena.ArenaSky.STYLE,
                com.mrgregles.bsp_region_guard.arena.ArenaSky.HEIGHT, com.mrgregles.bsp_region_guard.arena.ArenaSky.EAST,
                com.mrgregles.bsp_region_guard.arena.ArenaSky.SOUTH, com.mrgregles.bsp_region_guard.arena.ArenaSky.SIZE)) {
            data.remove(k);
        }
        // cameras, viewers and signs (E3): "name|x y z|facing|yaw" joined by ';' (names hold neither), and the linked line
        StringBuilder cams = new StringBuilder();
        for (var c : com.mrgregles.bsp_region_guard.arena.ArenaCameras.list(r)) {
            cams.append(cams.length() == 0 ? "" : ";").append(c.name()).append('|').append(c.where()).append('|').append(c.facing())
                    .append('|').append(Math.round(c.spot().yaw()));
        }
        data.put("arena.cameras", cams.toString());
        data.put("arena.viewers", String.valueOf(com.mrgregles.bsp_region_guard.arena.ArenaViewers.spots(r, com.mrgregles.bsp_region_guard.arena.ArenaViewers.VIEWERS).size()));
        data.put("arena.signs", String.valueOf(com.mrgregles.bsp_region_guard.arena.ArenaViewers.spots(r, com.mrgregles.bsp_region_guard.arena.ArenaViewers.SIGNS).size()));
        // insurance (E4): "name|percent|price|pieces or coins" joined by ';' (names hold neither), stands, and who is covered as "name:tier:next or live"
        StringBuilder tiers = new StringBuilder();
        for (var t : com.mrgregles.bsp_region_guard.arena.ArenaInsurance.tiers(r)) {
            tiers.append(tiers.length() == 0 ? "" : ";").append(t.name()).append('|').append(t.percent()).append('|').append(t.price()).append('|').append(t.coins() ? "coins" : "pieces");
        }
        data.put("arena.insTiers", tiers.toString());
        data.put("arena.insStands", String.valueOf(com.mrgregles.bsp_region_guard.arena.ArenaViewers.spots(r, com.mrgregles.bsp_region_guard.arena.ArenaInsurance.STANDS).size()));
        StringBuilder covered = new StringBuilder();
        for (var c : com.mrgregles.bsp_region_guard.arena.ArenaInsurance.covers(r)) {
            covered.append(covered.length() == 0 ? "" : ";").append(c.name()).append(':').append(c.tier().name()).append(':').append(c.active() ? "live" : "next");
        }
        data.put("arena.insCovered", covered.toString());
        var battle = com.mrgregles.bsp_region_guard.arena.Arenas.battle(r);
        StringBuilder fighters = new StringBuilder();
        if (battle != null) {
            for (UUID u : battle.fighters()) {
                ServerPlayer p = com.mrgregles.bsp_region_guard.arena.Arenas.online(server, u);
                var away = p == null ? com.mrgregles.bsp_region_guard.arena.Arenas.away(u) : null;
                String name = p != null ? p.getGameProfile().getName() : away != null ? away.name()
                        : server.getProfileCache() == null ? u.toString().substring(0, 8)
                        : server.getProfileCache().get(u).map(com.mojang.authlib.GameProfile::getName).orElse(u.toString().substring(0, 8));
                // in, died, out (logged out, nothing due), late:<seconds left to come back> (D243), crashed (D244)
                String status = battle.dead().contains(u) ? "died" : p != null ? "in" : "out";
                int back = -1;
                if (away != null && away.crashed()) {
                    status = "crashed";
                } else if (away != null && away.penalty()) {
                    status = "late";
                    back = (int) Math.max(0, com.mrgregles.bsp_region_guard.arena.Arenas.loginTime(r) - (System.currentTimeMillis() - away.outAt()) / 1000);
                }
                fighters.append(fighters.length() == 0 ? "" : ";").append(name).append(':').append(status).append(':').append(back);
            }
        }
        data.put("arena.fighters", fighters.toString());
        raidDetail(server, r, data);
        scheduleDetail(r, data); // D470
    }

    /** A SCHEDULE page action (D470 to D479), as {@link RegionActionPacket#ARENA_SCHEDULE} describes it. */
    private static RegionEdits.Result scheduleEdit(RegionStore store, Region r, String a) {
        String[] p = a.trim().split("\\s+");
        String what = p.length > 0 ? p[0] : "";
        try {
            return switch (what) {
                case "add" -> com.mrgregles.bsp_region_guard.arena.ArenaSchedule.add(store, r, p.length > 1 ? p[1] : "", p.length > 2 ? p[2] : "", p.length > 3 ? p[3] : "");
                case "edit" -> com.mrgregles.bsp_region_guard.arena.ArenaSchedule.edit(store, r, Integer.parseInt(p[1]), p.length > 2 ? p[2] : "", p.length > 3 ? p[3] : "",
                        p.length > 4 ? p[4] : "");
                case "del" -> com.mrgregles.bsp_region_guard.arena.ArenaSchedule.delete(store, r, Integer.parseInt(p[1]));
                case "cell" -> com.mrgregles.bsp_region_guard.arena.ArenaSchedule.toggleCell(store, r, p[1], p[2]); // 20B: "cell <day> <HH:MM>"
                case "celllen" -> com.mrgregles.bsp_region_guard.arena.ArenaSchedule.cellLength(store, r, p[1], p[2], p.length > 3 ? p[3] : "");
                case "warn" -> com.mrgregles.bsp_region_guard.arena.ArenaSchedule.setWarnings(store, r, a.trim().substring(4));
                case "reach" -> com.mrgregles.bsp_region_guard.arena.ArenaSchedule.setReach(store, r, p.length > 1 ? p[1] : "");
                case "min" -> com.mrgregles.bsp_region_guard.arena.ArenaSchedule.setMin(store, r, Integer.parseInt(p[1]));
                default -> new RegionEdits.Result(false, "Schedule: add, edit, del, warn, reach or min.");
            };
        } catch (NumberFormatException | ArrayIndexOutOfBoundsException e) {
            return new RegionEdits.Result(false, "Give the start time's number.");
        }
    }

    /**
     * The SCHEDULE page (D470 to D479): {@code arena.schedTimes} as "HH:MM|days bits|length seconds" joined by ';',
     * {@code arena.schedWarn} (bits: 30, 10, 5, 1 minute, now), {@code arena.schedReach}, {@code arena.minPlayers},
     * {@code arena.schedNext} (ms, -1 for none) and {@code arena.schedZone}. The raw keys stay out.
     */
    static void scheduleDetail(Region r, Map<String, String> data) {
        for (String k : List.of(com.mrgregles.bsp_region_guard.arena.ArenaSchedule.TIMES, com.mrgregles.bsp_region_guard.arena.ArenaSchedule.WARN,
                com.mrgregles.bsp_region_guard.arena.ArenaSchedule.REACH, com.mrgregles.bsp_region_guard.arena.ArenaSchedule.MIN_PVP)) {
            data.remove(k);
        }
        StringBuilder t = new StringBuilder();
        for (var e : com.mrgregles.bsp_region_guard.arena.ArenaSchedule.list(r)) {
            t.append(t.length() == 0 ? "" : ";").append(e.time()).append('|').append(e.days()).append('|').append(e.length());
        }
        data.put("arena.schedTimes", t.toString());
        data.put("arena.schedWarn", String.valueOf(com.mrgregles.bsp_region_guard.arena.ArenaSchedule.warnings(r)));
        data.put("arena.schedReach", com.mrgregles.bsp_region_guard.arena.ArenaSchedule.reach(r).key());
        data.put("arena.minPlayers", String.valueOf(com.mrgregles.bsp_region_guard.arena.ArenaSchedule.minPlayers(r)));
        data.put("arena.schedNext", String.valueOf(com.mrgregles.bsp_region_guard.arena.ArenaSchedule.next(r, System.currentTimeMillis())));
        data.put("arena.schedZone", com.mrgregles.bsp_region_guard.arena.ArenaSchedule.zone().getId());
    }

    /**
     * Extraction mode for the EXTRACTION page (13C, X4): {@code arena.mode} (pvp or extraction); for extraction arenas the
     * settings ({@code arena.raidMin}, {@code raidMax}, {@code raidAuto}, {@code raidEvery}, {@code raidRegrow},
     * {@code raidSpread}, {@code raidOpenAfter}, {@code raidOpenMode}), the points ({@code arena.raidPoints} as
     * "kind|number|x|z|state" joined by ';', state closed, open, busy or bad for one the last growth couldn't place), the
     * sign-ups, the starts ({@code raidStartsIn}, {@code raidAutoIn}: seconds or -1), the raiders as "name:how:used:slots"
     * (how: in, away, out, died, missing, crashed, stopped) and who is extracting as "name|kind|number". Raw keys stay out.
     */
    public static void raidDetail(net.minecraft.server.MinecraftServer server, Region r, Map<String, String> data) {
        for (String k : List.of(com.mrgregles.bsp_region_guard.arena.Raids.MODE, com.mrgregles.bsp_region_guard.arena.Raids.MIN, com.mrgregles.bsp_region_guard.arena.Raids.MAX,
                com.mrgregles.bsp_region_guard.arena.Raids.AUTO, com.mrgregles.bsp_region_guard.arena.Raids.EVERY, com.mrgregles.bsp_region_guard.arena.Raids.REGROW,
                com.mrgregles.bsp_region_guard.arena.Raids.SPREAD, com.mrgregles.bsp_region_guard.arena.Extraction.OPEN_AFTER, com.mrgregles.bsp_region_guard.arena.Extraction.OPEN_MODE,
                com.mrgregles.bsp_region_guard.arena.RaidPoints.POINTS, com.mrgregles.bsp_region_guard.arena.RaidPoints.PLACED)) {
            data.remove(k);
        }
        boolean extraction = com.mrgregles.bsp_region_guard.arena.Raids.isExtraction(r);
        data.put("arena.mode", extraction ? "extraction" : "pvp");
        if (!extraction) {
            return;
        }
        data.put("arena.raidMin", String.valueOf(com.mrgregles.bsp_region_guard.arena.Raids.min(r)));
        data.put("arena.raidMax", String.valueOf(com.mrgregles.bsp_region_guard.arena.Raids.max(r)));
        data.put("arena.raidAuto", com.mrgregles.bsp_region_guard.arena.Raids.auto(r) ? "on" : "off");
        data.put("arena.raidEvery", String.valueOf(com.mrgregles.bsp_region_guard.arena.Raids.every(r)));
        data.put("arena.raidRegrow", com.mrgregles.bsp_region_guard.arena.Raids.regrow(r) ? "on" : "off");
        data.put("arena.raidSpread", String.valueOf(com.mrgregles.bsp_region_guard.arena.Raids.spread(r)));
        data.put("arena.raidOpenAfter", String.valueOf(com.mrgregles.bsp_region_guard.arena.Extraction.openAfter(r)));
        data.put("arena.raidOpenMode", com.mrgregles.bsp_region_guard.arena.Extraction.random(r) ? "random" : "all");
        // the points: as set, with how the last growth placed them and how the running raid has them
        var points = com.mrgregles.bsp_region_guard.arena.RaidPoints.list(r);
        var placed = com.mrgregles.bsp_region_guard.arena.RaidPoints.placed(r);
        var openings = com.mrgregles.bsp_region_guard.arena.Extraction.openings(r);
        StringBuilder pts = new StringBuilder();
        for (int i = 0; i < points.size(); i++) {
            var p = points.get(i);
            int x = p.x(), z = p.z();
            String state = "closed";
            for (var d : placed) {
                if (d.point() == i && d.kind().equals(p.kind())) { // audit X7: as the planner matches them
                    if (!d.fits()) {
                        state = "bad";
                    } else {
                        x = d.pos().getX();
                        z = d.pos().getZ();
                    }
                }
            }
            for (var o : openings) {
                if (o.at().point() == i && o.isOpen() && !state.equals("bad")) {
                    state = com.mrgregles.bsp_region_guard.arena.Extraction.busy(r, o) ? "busy" : "open";
                }
            }
            pts.append(pts.length() == 0 ? "" : ";").append(p.kind()).append('|').append(i + 1).append('|').append(x).append('|').append(z).append('|').append(state);
        }
        data.put("arena.raidPoints", pts.toString());
        data.put("arena.raidSignups", String.join(",", com.mrgregles.bsp_region_guard.arena.Raids.signups(r)));
        data.put("arena.raidStartsIn", String.valueOf(com.mrgregles.bsp_region_guard.arena.Raids.secondsToStart(server, r)));
        data.put("arena.raidAutoIn", String.valueOf(com.mrgregles.bsp_region_guard.arena.Raids.secondsToAutoStart(server, r)));
        StringBuilder raiders = new StringBuilder();
        for (var rd : com.mrgregles.bsp_region_guard.arena.Raids.raidersOf(r)) {
            String how = !rd.how().isEmpty() ? rd.how() : rd.away() ? "away" : "in";
            raiders.append(raiders.length() == 0 ? "" : ";").append(rd.name()).append(':').append(how).append(':').append(rd.used()).append(':').append(rd.slots());
        }
        data.put("arena.raiders", raiders.toString());
        data.put("arena.raidExtracting", String.join(";", com.mrgregles.bsp_region_guard.arena.Extraction.extracting(server, r)));
    }

    /**
     * The claim wipe from the admin screen (D45): the same two steps as {@code /rg claims wipe} (ClaimWipe checks the
     * admin, the code and its minute), then the screen gets the new state and the server's answer.
     */
    private static void wipe(ServerPlayer player, ServerLevel level, String action, String a) {
        String message = switch (action) {
            case RegionActionPacket.WIPE_REQUEST -> com.mrgregles.bsp_region_guard.claim.ClaimWipe.request(player, level);
            case RegionActionPacket.WIPE_CONFIRM -> com.mrgregles.bsp_region_guard.claim.ClaimWipe.confirm(player, level, a);
            default -> com.mrgregles.bsp_region_guard.claim.ClaimWipe.restore(player, a);
        };
        sendWipe(player, level, message);
        if (!action.equals(RegionActionPacket.WIPE_REQUEST)) {
            sendList(player, null, false);
        }
    }

    static void sendWipe(ServerPlayer player, ServerLevel level, String message) {
        var st = com.mrgregles.bsp_region_guard.claim.ClaimWipe.state(player, level);
        RegionNetwork.sendTo(player, new ClaimWipePacket(st.claims(), st.owners(), st.code(), (int) st.secondsLeft(), st.backups(), message));
    }

    /** A flag's value from a remote region's parents, as that server would resolve it (parents only, at most 8 deep). */
    @Nullable
    private static Object inheritedThere(RemoteViews.View view, Region r, Flag<?> f) {
        Region p = r.parentId() == null ? null : view.regions().get(r.parentId());
        for (int i = 0; i < 8 && p != null; i++) {
            Object v = p.flag(f);
            if (v != null) {
                return v;
            }
            p = p.parentId() == null ? null : view.regions().get(p.parentId());
        }
        return null;
    }

    /**
     * For the BORDER tab: {@code storage} (this server's id, or "off"), {@code edge.<side>} = "server|world|their side|their
     * width|own or theirs" for each linked edge, and {@code net.<n>} = "server|world|width|free sides" for every other
     * server's world (width 0 when it has no border).
     */
    /** The world default's own data on this server: the BORDER tab's, and BSP Core's no-totem server rule (CR-5, read only). */
    public static void worldDefaultData(ServerLevel level, Map<String, String> data) {
        borderData(level, data);
        data.put("noTotemServer", String.valueOf(BspCore.isNoTotemServer()));
    }

    public static void borderData(ServerLevel level, Map<String, String> data) {
        data.put("plots.rule", com.mrgregles.bsp_region_guard.protection.TotemRule.plotRule(level).name().toLowerCase(java.util.Locale.ROOT));
        data.remove(com.mrgregles.bsp_region_guard.protection.EdgeLinks.KEY);
        String me = com.mrgregles.bsp_region_guard.protection.EdgeLinks.thisServer();
        data.put("storage", me.isEmpty() ? "off" : me);
        var network = com.mrgregles.bsp_region_guard.protection.EdgeLinks.network();
        var own = com.mrgregles.bsp_region_guard.protection.EdgeLinks.own(level);
        com.mrgregles.bsp_region_guard.protection.EdgeLinks.effective(level).forEach((side, p) -> {
            int width = network.stream().filter(w -> w.server().equals(p.server()) && w.dimension().equals(p.dimension()) && w.border() != null)
                    .mapToInt(w -> w.border().size()).findFirst().orElse(0);
            data.put("edge." + side.key(), p.server() + "|" + p.dimension() + "|" + p.side().key() + "|" + width + "|" + (own.containsKey(side) ? "own" : "theirs"));
        });
        int n = 0;
        for (var w : network) {
            if (w.border() == null) {
                continue; // only worlds with a border can be linked (bug B5: 55 worlds overflowed the screen's list)
            }
            StringBuilder free = new StringBuilder();
            for (var s : com.mrgregles.bsp_region_guard.protection.EdgeLinks.freeSides(level, w)) {
                free.append(free.length() == 0 ? "" : ",").append(s.key());
            }
            data.put("net." + (++n), w.server() + "|" + w.dimension() + "|" + (w.border() == null ? 0 : w.border().size()) + "|" + free);
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> String format(Flag<T> flag, Object value) {
        return flag.format((T) value);
    }

    private static List<RegionDetailPacket.Person> people(ServerPlayer viewer, java.util.Set<UUID> uuids) {
        List<RegionDetailPacket.Person> out = new ArrayList<>();
        for (UUID u : uuids) {
            String name = viewer.server.getProfileCache() == null ? null
                    : viewer.server.getProfileCache().get(u).map(GameProfile::getName).orElse(null);
            if (name == null) {
                ServerPlayer online = viewer.server.getPlayerList().getPlayer(u);
                name = online != null ? online.getGameProfile().getName() : u.toString().substring(0, 8);
            }
            out.add(new RegionDetailPacket.Person(u, name));
        }
        return out;
    }

    // ------------------------------------------------------------------ actions

    /** Whether the last {@link #apply} on the server thread failed; colours its answer in the screen. */
    private static boolean lastFailed;

    public static void handle(ServerPlayer player, RegionActionPacket msg) {
        if (!mayEdit(player)) {
            return;
        }
        lastFailed = false;
        String outcome = apply(player, msg);
        if (outcome != null && !outcome.isEmpty()) {
            RegionNetwork.sendTo(player, new ActionAnswerPacket(outcome, !lastFailed)); // B14: shown in the open screen
        }
    }

    /**
     * Applies one action and answers with fresh packets. Returns a message for the player, or null. Package-visible
     * for tests, which skip the permission check.
     */
    @Nullable
    public static String apply(ServerPlayer player, RegionActionPacket msg) {
        ServerLevel level = player.serverLevel();
        RegionStore store = RegionStore.get(level);
        String id = msg.regionId();
        Region r = id.isEmpty() ? null : id.equals(Region.GLOBAL_ID) ? store.global() : store.get(id);
        String a = msg.a().trim(), b = msg.b().trim();
        RemoteViews.View view = RemoteViews.of(player);
        if (view != null) { // looking at another server: only reading and switching back are allowed (D44)
            switch (msg.action()) {
                case RegionActionPacket.VIEW_SERVER -> {
                    return RemoteViews.view(player, a);
                }
                case RegionActionPacket.LIST -> {
                    sendRemoteList(player, view, id.isEmpty() ? null : id);
                    return null;
                }
                case RegionActionPacket.SELECT -> {
                    sendDetail(player, view.regions().get(id), view);
                    return null;
                }
                default -> {
                    return "Read-only: these are " + view.server() + "'s regions. Switch back to " + com.mrgregles.bsp_region_guard.protection.EdgeLinks.thisServer()
                            + " to change anything.";
                }
            }
        }
        try {
            switch (msg.action()) {
                case RegionActionPacket.VIEW_SERVER -> {
                    return RemoteViews.view(player, a);
                }
                case RegionActionPacket.WIPE_REQUEST, RegionActionPacket.WIPE_CONFIRM, RegionActionPacket.WIPE_RESTORE -> {
                    wipe(player, level, msg.action(), a);
                    return null;
                }
                case RegionActionPacket.LIST -> {
                    sendList(player, r == null ? null : r.id(), false);
                    return null;
                }
                case RegionActionPacket.SELECT -> {
                    if (r != null) {
                        sendDetail(player, r);
                    }
                    return null;
                }
                case RegionActionPacket.LIST_REMOTE -> {
                    var mirror = com.mrgregles.bsp_region_guard.storage.RegionMirror.active();
                    if (mirror == null) {
                        return "Shared storage is off; no other servers to show.";
                    }
                    String select = r == null ? null : r.id();
                    mirror.fetchOthers(level, remote -> {
                        List<RegionListPacket.Summary> list = listFor(player);
                        list.addAll(remote);
                        RegionNetwork.sendTo(player, new RegionListPacket(level.dimension().location(), list, select, false));
                    });
                    return null;
                }
                case RegionActionPacket.WAND -> {
                    ItemStack wand = new ItemStack(ModItems.REGION_WAND.get());
                    if (!player.getInventory().add(wand)) {
                        player.drop(wand, false);
                    }
                    return "Region wand given.";
                }
                case RegionActionPacket.CREATE -> {
                    RegionEdits.Result made = RegionEdits.create(player, a, 0, false);
                    Region created = made.ok() ? store.get(Region.validateId(a)) : null;
                    if (created != null) {
                        sendList(player, created.id(), false);
                        sendDetail(player, created);
                        if (!created.hasCorners()) { // no wand selection: click the corners on the plot map (D71, D74)
                            PlotMapSync.openCorners(player, created.id(), "Click the first corner of " + created.id() + ".");
                            return null;
                        }
                    }
                    return made.message();
                }
                default -> {
                    if (r == null) {
                        return "No region named '" + id + "'.";
                    }
                }
            }
            String message = edit(player, level, store, r, msg.action(), a, b);
            Region after = store.get(r.id());
            if (after != null && after.type() == RegionType.ARENA && (msg.action().startsWith("arena-profile-")
                    || msg.action().equals(RegionActionPacket.ARENA_USE) || msg.action().equals(RegionActionPacket.ARENA_PICK))) {
                ArenaProfilesPacket.send(player, after, false, false); // the profile screen shows the change
            }
            if (after == null && msg.action().equals(RegionActionPacket.RENAME)) {
                after = store.get(Region.idFor(a)); // B16: renamed along with its id; the screen follows it
            }
            sendList(player, after == null ? null : after.id(), false);
            if (after != null) {
                sendDetail(player, after);
            }
            return message;
        } catch (IllegalArgumentException | IllegalStateException e) {
            return e.getMessage();
        }
    }

    /** Edits that answer only when they fail: the screen redraws to show the change, so success needs no words. */
    private static final java.util.Set<String> QUIET = java.util.Set.of(RegionActionPacket.FLAG, RegionActionPacket.ADD_OWNER, RegionActionPacket.REMOVE_OWNER,
            RegionActionPacket.ADD_MEMBER, RegionActionPacket.REMOVE_MEMBER, RegionActionPacket.ADD_RANK, RegionActionPacket.REMOVE_RANK,
            RegionActionPacket.PRIORITY, RegionActionPacket.PARENT, RegionActionPacket.TYPE, RegionActionPacket.RENAME, RegionActionPacket.MINE_ADD,
            RegionActionPacket.MINE_INTERVAL, RegionActionPacket.TRIGGER_REMOVE, RegionActionPacket.SET_DATA, RegionActionPacket.EDGE_REFRESH,
            RegionActionPacket.RESIZE, RegionActionPacket.VFILL, RegionActionPacket.CORNERS, RegionActionPacket.PLOTS_PVP,
            RegionActionPacket.LIST_FLAG, RegionActionPacket.BUYER_FLAG, RegionActionPacket.ARENA_USE, RegionActionPacket.ARENA_PICK);

    /** One edit from the screen, through the same {@link RegionEdits} the commands use. */
    @Nullable
    private static String edit(ServerPlayer player, ServerLevel level, RegionStore store, Region r, String action, String a, String b) {
        RegionEdits.Result result = switch (action) {
            case RegionActionPacket.FLAG -> {
                Flag<?> flag = FlagRegistry.get(a);
                yield flag == null ? new RegionEdits.Result(false, "No flag named '" + a + "'.") : RegionEdits.flag(store, r, flag, b, new FlagContext(level, player));
            }
            case RegionActionPacket.ADD_OWNER, RegionActionPacket.REMOVE_OWNER, RegionActionPacket.ADD_MEMBER, RegionActionPacket.REMOVE_MEMBER -> {
                UUID who = resolvePlayer(player, a);
                if (who == null) {
                    yield new RegionEdits.Result(false, "No player called '" + a + "' is known to this server.");
                }
                boolean owner = action.equals(RegionActionPacket.ADD_OWNER) || action.equals(RegionActionPacket.REMOVE_OWNER);
                boolean add = action.equals(RegionActionPacket.ADD_OWNER) || action.equals(RegionActionPacket.ADD_MEMBER);
                RegionEdits.person(store, r, who, owner, add);
                yield new RegionEdits.Result(true, "");
            }
            case RegionActionPacket.ADD_RANK -> RegionEdits.rank(store, r, a, true);
            case RegionActionPacket.REMOVE_RANK -> RegionEdits.rank(store, r, a, false);
            case RegionActionPacket.PRIORITY -> RegionEdits.priority(store, r, Integer.parseInt(a));
            case RegionActionPacket.PARENT -> RegionEdits.parent(store, r, a);
            case RegionActionPacket.TYPE -> RegionEdits.type(level, store, r, a);
            case RegionActionPacket.RENAME -> RegionEdits.rename(store, r, a);
            case RegionActionPacket.DELETE -> RegionEdits.remove(store, r);
            case RegionActionPacket.REDEFINE -> RegionEdits.redefine(player, r);
            case RegionActionPacket.RESIZE -> RegionEdits.resize(level, store, r, a);
            case RegionActionPacket.VFILL -> RegionEdits.verticalFill(level, store, r);
            case RegionActionPacket.CORNERS -> {
                if (r.isGlobal()) {
                    yield new RegionEdits.Result(false, "The world default has no corners.");
                }
                PlotMapSync.openCorners(player, r.id(), "Click the first corner of " + r.id() + ".");
                yield new RegionEdits.Result(true, "");
            }
            case RegionActionPacket.SELECT_BOUNDS -> RegionEdits.selectBounds(player, r);
            case RegionActionPacket.TELEPORT -> RegionEdits.teleport(player, store, r);
            case RegionActionPacket.MINE_CREATE -> RegionEdits.makeMine(store, r);
            case RegionActionPacket.MINE_ADD -> RegionEdits.mineBlock(store, r, RegionEdits.blockId(a), b.isEmpty() ? 0 : Integer.parseInt(b));
            case RegionActionPacket.MINE_INTERVAL -> RegionEdits.mineInterval(store, r, a.isEmpty() ? 0 : Integer.parseInt(a));
            case RegionActionPacket.MINE_SPAWN -> RegionEdits.mineSpawn(player, store, r, a.equals("clear"));
            case RegionActionPacket.MINE_SHELL -> RegionEdits.mineShell(level, store, r, a.isEmpty() ? 5 : Integer.parseInt(a));
            case RegionActionPacket.MINE_RESET -> RegionEdits.mineReset(level, store, r);
            case RegionActionPacket.MINE_BACKWARP -> RegionEdits.mineBackWarp(store, r, a);
            case RegionActionPacket.MINE_FILL -> RegionEdits.mineFill(store, r, b, a);
            case RegionActionPacket.ARENA_MAKE -> RegionEdits.type(level, store, r, "arena");
            case RegionActionPacket.ARENA_START -> {
                Integer seconds = a.isBlank() ? null : com.mrgregles.bsp_region_guard.arena.Arenas.parseLength(a);
                yield !a.isBlank() && seconds == null ? new RegionEdits.Result(false, "Battle time: 10m, 90s, 5:30 or minutes, up to 24 hours.")
                        : com.mrgregles.bsp_region_guard.arena.Arenas.start(level, store, r, seconds);
            }
            case RegionActionPacket.ARENA_STOP -> com.mrgregles.bsp_region_guard.arena.Arenas.stop(level, store, r);
            case RegionActionPacket.ARENA_PVP -> com.mrgregles.bsp_region_guard.arena.Arenas.pvp(store, r, a.equalsIgnoreCase("on"));
            case RegionActionPacket.ARENA_EXIT -> switch (a) {
                case "clear" -> com.mrgregles.bsp_region_guard.arena.Arenas.setExit(store, r, null);
                case "go" -> com.mrgregles.bsp_region_guard.arena.Arenas.goToExit(player, r);
                default -> com.mrgregles.bsp_region_guard.arena.Arenas.setExit(store, r,
                        com.mrgregles.bsp_region_guard.flag.FlagLocation.of(player.serverLevel(), player.getX(), player.getY(), player.getZ(), player.getYRot(), player.getXRot()));
            };
            case RegionActionPacket.ARENA_SHAPE -> RegionEdits.arenaShape(store, r, a);
            case RegionActionPacket.ARENA_COMBATLOG -> com.mrgregles.bsp_region_guard.arena.Arenas.setCombatLog(store, r, a.equalsIgnoreCase("on"));
            case RegionActionPacket.ARENA_LOGINTIME -> {
                Integer seconds = com.mrgregles.bsp_region_guard.arena.Arenas.parseLength(a);
                yield seconds == null ? new RegionEdits.Result(false, "Login time: 3:00, 3m, 90s or minutes, up to 24 hours.")
                        : com.mrgregles.bsp_region_guard.arena.Arenas.setLoginTime(store, r, seconds);
            }
            case RegionActionPacket.ARENA_CRASHED -> com.mrgregles.bsp_region_guard.arena.Arenas.markCrashed(a);
            case RegionActionPacket.ARENA_REGEN -> {
                RegionEdits.Result done = com.mrgregles.bsp_region_guard.arena.ArenaTerrain.regen(level, store, r, a.isBlank() ? null : a, player);
                if (!done.ok() && r.type() == RegionType.ARENA && com.mrgregles.bsp_region_guard.arena.ArenaUse.ticked(r).isEmpty()) {
                    ArenaProfilesPacket.send(player, r, true, true); // mock-up default 7: nothing ticked opens PROFILES
                }
                yield done;
            }
            case RegionActionPacket.ARENA_PROFILES -> {
                if (r.type() != RegionType.ARENA) {
                    yield new RegionEdits.Result(false, r.id() + " is not an arena.");
                }
                ArenaProfilesPacket.send(player, r, a.equals("open"), a.equals("open"));
                yield new RegionEdits.Result(true, "");
            }
            case RegionActionPacket.ARENA_PODIUM -> {
                String[] parts = a.trim().split("\\s+");
                int place;
                try {
                    place = Integer.parseInt(parts[0]);
                } catch (NumberFormatException e) {
                    yield new RegionEdits.Result(false, "Podium places are 1, 2 and 3.");
                }
                String what = parts.length > 1 ? parts[1] : "set";
                yield switch (what) {
                    case "clear" -> com.mrgregles.bsp_region_guard.arena.ArenaPodium.setSpot(store, r, place, null);
                    case "go" -> com.mrgregles.bsp_region_guard.arena.ArenaPodium.goTo(player, r, place);
                    default -> com.mrgregles.bsp_region_guard.arena.ArenaPodium.setSpot(store, r, place,
                            com.mrgregles.bsp_region_guard.flag.FlagLocation.of(player.serverLevel(), player.getX(), player.getY(), player.getZ(), player.getYRot(), player.getXRot()));
                };
            }
            case RegionActionPacket.ARENA_ANNOUNCE -> com.mrgregles.bsp_region_guard.arena.ArenaPodium.setAnnounce(store, r, a);
            case RegionActionPacket.ARENA_SKY -> com.mrgregles.bsp_region_guard.arena.ArenaSky.set(store, r, a);
            case RegionActionPacket.ARENA_SCHEDULE -> scheduleEdit(store, r, a);
            case RegionActionPacket.ARENA_MODE -> com.mrgregles.bsp_region_guard.arena.Raids.setMode(level, store, r, a.equalsIgnoreCase("extraction"));
            case RegionActionPacket.ARENA_RAID -> {
                String[] parts = a.trim().split("\\s+", 2);
                yield parts.length < 2 ? new RegionEdits.Result(false, "A setting and a value.") : com.mrgregles.bsp_region_guard.arena.Raids.set(store, r, parts[0], parts[1]);
            }
            case RegionActionPacket.ARENA_CAMERA -> {
                String[] parts = a.trim().split("\\s+", 2);
                String rest = parts.length > 1 ? parts[1] : "";
                yield switch (parts[0]) {
                    case "add" -> com.mrgregles.bsp_region_guard.arena.ArenaCameras.add(level, store, r,
                            com.mrgregles.bsp_region_guard.flag.FlagLocation.of(player.serverLevel(), player.getX(), player.getY(), player.getZ(), player.getYRot(), player.getXRot()),
                            rest.isBlank() ? null : rest);
                    case "del" -> com.mrgregles.bsp_region_guard.arena.ArenaCameras.delete(level, store, r, rest);
                    case "go" -> com.mrgregles.bsp_region_guard.arena.ArenaCameras.goTo(player, r, rest);
                    case "rename" -> com.mrgregles.bsp_region_guard.arena.ArenaCameras.rename(store, r, rest, b);
                    default -> new RegionEdits.Result(false, "Cameras: add, del, go or rename.");
                };
            }
            case RegionActionPacket.ARENA_SIGN -> com.mrgregles.bsp_region_guard.arena.ArenaViewers.linkSign(player, store, r);
            case RegionActionPacket.ARENA_INSURANCE -> {
                String[] parts = a.trim().split("\\s+");
                int n = parts.length > 1 ? parseIntOr(parts[1], -1) : -1;
                yield switch (parts[0]) {
                    case "add" -> com.mrgregles.bsp_region_guard.arena.ArenaInsurance.addTier(level, store, r);
                    case "del" -> com.mrgregles.bsp_region_guard.arena.ArenaInsurance.deleteTier(level, store, r, n);
                    case "name" -> com.mrgregles.bsp_region_guard.arena.ArenaInsurance.setTier(level, store, r, n, "name", b);
                    case "percent", "price", "currency" -> com.mrgregles.bsp_region_guard.arena.ArenaInsurance.setTier(level, store, r, n, parts[0],
                            parts.length > 2 ? parts[2] : "");
                    default -> new RegionEdits.Result(false, "Insurance: add, del, name, percent, price or currency.");
                };
            }
            case RegionActionPacket.ARENA_PROFILE_NEW -> com.mrgregles.bsp_region_guard.arena.ArenaProfileEdits.create(a);
            case RegionActionPacket.ARENA_PROFILE_COPY -> com.mrgregles.bsp_region_guard.arena.ArenaProfileEdits.copy(a, b);
            case RegionActionPacket.ARENA_PROFILE_DELETE -> com.mrgregles.bsp_region_guard.arena.ArenaProfileEdits.delete(a);
            case RegionActionPacket.ARENA_PROFILE_SET -> com.mrgregles.bsp_region_guard.arena.ArenaProfileEdits.set(player.server, a, b);
            case RegionActionPacket.ARENA_PICK -> com.mrgregles.bsp_region_guard.arena.ArenaUse.pick(store, r, a.equalsIgnoreCase("random"));
            case RegionActionPacket.ARENA_USE -> com.mrgregles.bsp_region_guard.arena.ArenaUse.use(store, r, a, b.equalsIgnoreCase("on"));
            case RegionActionPacket.ARENA_HEIGHT -> {
                String[] parts = a.trim().split("[\\s,]+");
                if (parts.length != 2) {
                    yield new RegionEdits.Result(false, "Give the bottom and the top: two whole numbers.");
                }
                try {
                    yield RegionEdits.height(level, store, r, Integer.parseInt(parts[0]), Integer.parseInt(parts[1]));
                } catch (NumberFormatException e) {
                    yield new RegionEdits.Result(false, "Heights are whole numbers.");
                }
            }
            case RegionActionPacket.TRIGGER_ADD -> RegionEdits.addTrigger(player, store, r, a, b);
            case RegionActionPacket.TRIGGER_REMOVE -> RegionEdits.removeTrigger(store, r, Integer.parseInt(a));
            case RegionActionPacket.SET_DATA -> setData(level, store, r, a, b);
            case RegionActionPacket.LIST_FLAG, RegionActionPacket.BUYER_FLAG -> {
                Flag<?> flag = FlagRegistry.get(a);
                if (flag == null) {
                    yield new RegionEdits.Result(false, "No flag named '" + a + "'.");
                }
                if (action.equals(RegionActionPacket.BUYER_FLAG)) {
                    yield RegionEdits.buyerFlag(store, r, flag);
                }
                String[] parts = b.trim().split("\\s+", 2);
                yield RegionEdits.listFlag(store, r, parts[0], flag, parts.length > 1 ? parts[1] : null, new FlagContext(level, player));
            }
            case RegionActionPacket.PLOTS_PVP -> r.isGlobal() ? RegionEdits.plotsInPvp(level, a) : new RegionEdits.Result(false, "Plots in a PvP world are set on the world default.");
            case RegionActionPacket.BORDER_SET, RegionActionPacket.BORDER_OFF, RegionActionPacket.EDGE_LINK, RegionActionPacket.EDGE_UNLINK,
                 RegionActionPacket.EDGE_REFRESH -> border(player, level, r, action, a, b);
            default -> new RegionEdits.Result(false, "Unknown action " + action);
        };
        lastFailed = !result.ok();
        return result.ok() && QUIET.contains(action) || result.message().isEmpty() ? null : result.message();
    }

    /** The BORDER tab of the world default: the border, the edge links, and a fresh read of the other servers' worlds. */
    private static RegionEdits.Result border(ServerPlayer player, ServerLevel level, Region r, String action, String a, String b) {
        if (!r.isGlobal()) {
            return new RegionEdits.Result(false, "The border belongs to the world default.");
        }
        switch (action) {
            case RegionActionPacket.BORDER_SET -> {
                String[] centre = b.isBlank() ? new String[0] : b.trim().split("\\s+");
                return RegionEdits.border(level, Integer.parseInt(a), centre.length == 2 ? Double.parseDouble(centre[0]) : 0, centre.length == 2 ? Double.parseDouble(centre[1]) : 0);
            }
            case RegionActionPacket.BORDER_OFF -> {
                return RegionEdits.borderOff(level);
            }
            case RegionActionPacket.EDGE_LINK -> {
                String[] t = b.split("\\|");
                return t.length == 3 ? RegionEdits.edgeLink(level, a, t[0], t[1], t[2]) : new RegionEdits.Result(false, "Pick a world to link to.");
            }
            case RegionActionPacket.EDGE_UNLINK -> {
                return RegionEdits.edgeUnlink(level, a);
            }
            default -> { // EDGE_REFRESH: re-read the network, then show it
                String id = r.id();
                com.mrgregles.bsp_region_guard.protection.EdgeLinks.refresh(() -> {
                    Region now = RegionStore.get(level).get(id);
                    if (now != null && !player.hasDisconnected()) {
                        sendDetail(player, now);
                    }
                });
                return new RegionEdits.Result(true, "");
            }
        }
    }

    /** The SALE tab's fields: price, cost per block, plot sizes, the flags buyers may set. */
    private static RegionEdits.Result setData(ServerLevel level, RegionStore store, Region r, String key, String value) {
        if (key.equals(ClaimData.PLAYER_FLAGS)) {
            return RegionEdits.plotFlags(store, r, value);
        }
        if (key.equals(com.mrgregles.bsp_region_guard.claim.Prices.COIN_TIER)) {
            return RegionEdits.coinTier(store, r, value);
        }
        if (key.equals("look")) {
            return RegionEdits.plotLook(store, r, value);
        }
        if (key.equals(ClaimData.PLOT_LIMIT)) {
            return RegionEdits.plotLimit(store, r, value);
        }
        long n = value.isEmpty() ? 0 : Long.parseLong(value);
        return switch (key) {
            case ClaimData.PRICE -> RegionEdits.sale(level, store, r, n);
            case ClaimData.COST_PER_BLOCK -> RegionEdits.open(level, store, r, n);
            case ClaimData.MIN_SIZE -> RegionEdits.plotSizes(store, r, (int) n, ClaimData.maxSize(r));
            case ClaimData.MAX_SIZE -> RegionEdits.plotSizes(store, r, ClaimData.minSize(r), (int) n);
            default -> new RegionEdits.Result(false, "Unknown field " + key);
        };
    }

    @Nullable
    public static UUID resolvePlayer(ServerPlayer viewer, String nameOrUuid) {
        try {
            return UUID.fromString(nameOrUuid);
        } catch (IllegalArgumentException ignored) {
            // a name
        }
        ServerPlayer online = viewer.server.getPlayerList().getPlayerByName(nameOrUuid);
        if (online != null) {
            return online.getUUID();
        }
        if (viewer.server.getProfileCache() != null) {
            Optional<GameProfile> cached = viewer.server.getProfileCache().get(nameOrUuid);
            if (cached.isPresent()) {
                return cached.get().getId();
            }
        }
        return null;
    }

    /** For the claim screen's TELEPORT HOME button. */
    static String teleport(ServerPlayer p, ServerLevel level, RegionStore store, Region r) {
        return RegionEdits.teleport(p, store, r).message();
    }

    /** For the map: the surface height at a column, or {@code Integer.MIN_VALUE} when the chunk is not loaded. */
    public static int surface(ServerLevel level, BlockPos pos) {
        return level.hasChunk(pos.getX() >> 4, pos.getZ() >> 4) ? level.getHeight(Heightmap.Types.WORLD_SURFACE, pos.getX(), pos.getZ()) : Integer.MIN_VALUE;
    }
}
