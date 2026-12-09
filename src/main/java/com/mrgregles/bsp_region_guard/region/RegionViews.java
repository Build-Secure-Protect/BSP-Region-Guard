package com.mrgregles.bsp_region_guard.region;

import com.mojang.authlib.GameProfile;
import com.mrgregles.bsp_region_guard.api.FlagInfo;
import com.mrgregles.bsp_region_guard.api.RegionView;
import com.mrgregles.bsp_region_guard.claim.ClaimData;
import com.mrgregles.bsp_region_guard.claim.ClaimFlags;
import com.mrgregles.bsp_region_guard.claim.OwnerFlags;
import com.mrgregles.bsp_region_guard.claim.PlotLook;
import com.mrgregles.bsp_region_guard.flag.BooleanFlag;
import com.mrgregles.bsp_region_guard.flag.DoubleFlag;
import com.mrgregles.bsp_region_guard.flag.Flag;
import com.mrgregles.bsp_region_guard.flag.FlagLocation;
import com.mrgregles.bsp_region_guard.flag.FlagRegistry;
import com.mrgregles.bsp_region_guard.flag.GameModeFlag;
import com.mrgregles.bsp_region_guard.flag.IntFlag;
import com.mrgregles.bsp_region_guard.flag.LocationFlag;
import com.mrgregles.bsp_region_guard.flag.StateFlag;
import com.mrgregles.bsp_region_guard.flag.StringFlag;
import com.mrgregles.bsp_region_guard.flag.StringSetFlag;
import com.mrgregles.bsp_region_guard.mine.MineData;
import com.mrgregles.bsp_region_guard.protection.TotemRule;
import com.mrgregles.bsp_region_guard.protection.WorldBorders;
import com.mrgregles.bsp_region_guard.trigger.Trigger;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Builds the api's read-only {@link RegionView}s and {@link FlagInfo}s (SU-RG3). */
public final class RegionViews {
    private RegionViews() {
    }

    /** Every region of the world, the world default included, in the store's order. */
    public static List<RegionView> all(ServerLevel level) {
        serverThread(level);
        RegionStore store = RegionStore.get(level);
        List<RegionView> out = new ArrayList<>(store.size());
        for (Region r : store.all()) {
            out.add(of(level, store, r));
        }
        return Collections.unmodifiableList(out);
    }

    @Nullable
    public static RegionView view(ServerLevel level, String id) {
        serverThread(level);
        if (id == null) {
            return null;
        }
        RegionStore store = RegionStore.get(level);
        Region r = store.get(id);
        return r == null ? null : of(level, store, r);
    }

    /** The regions are not safe to read from another thread (a web server's): refuse plainly rather than fail at random. */
    private static void serverThread(ServerLevel level) {
        if (!level.getServer().isSameThread()) {
            throw new IllegalStateException("Region Guard's regions are read on the server thread only: call it inside server.execute(...)");
        }
    }

    /** The mine a shell belongs to: {@code <mine>_shell} next to a mine of that id; otherwise null. */
    @Nullable
    public static String shellOf(RegionStore store, Region r) {
        if (!r.id().endsWith("_shell") || r.id().length() <= 6) {
            return null;
        }
        Region mine = store.get(r.id().substring(0, r.id().length() - 6));
        return mine != null && mine.type() == RegionType.MINE ? mine.id() : null;
    }

    public static RegionView of(ServerLevel level, RegionStore store, Region r) {
        Map<String, String> flags = new LinkedHashMap<>();
        for (Map.Entry<Flag<?>, Object> e : r.flags().entrySet()) {
            flags.put(e.getKey().name(), format(e.getKey(), e.getValue()));
        }
        Map<String, Map<String, String>> lists = new LinkedHashMap<>();
        if (OwnerFlags.hasLists(r)) {
            lists.put(OwnerFlags.OWNERS, Map.copyOf(OwnerFlags.values(r, OwnerFlags.OWNERS)));
            lists.put(OwnerFlags.MEMBERS, Map.copyOf(OwnerFlags.values(r, OwnerFlags.MEMBERS)));
            if (r.type() == RegionType.CLAIM) {
                lists.put(OwnerFlags.MEMBER_SET, Map.copyOf(OwnerFlags.values(r, OwnerFlags.MEMBER_SET)));
            }
        }
        RegionView.Claim claim = null;
        if (OwnerFlags.hasLists(r)) {
            String tier = r.typeData().contains(com.mrgregles.bsp_region_guard.claim.Prices.COIN_TIER)
                    ? r.typeData().getString(com.mrgregles.bsp_region_guard.claim.Prices.COIN_TIER) : null;
            claim = new RegionView.Claim(ClaimData.price(r), ClaimData.costPerBlock(r), ClaimData.minSize(r), ClaimData.maxSize(r), tier,
                    List.copyOf(ClaimFlags.allowedFor(store, r)), PlotLook.of(r).line(), ClaimData.boughtFor(r), ClaimData.boughtCoins(r),
                    ClaimData.boughtAt(r), ClaimData.origin(r));
        }
        RegionView.Mine mine = null;
        if (r.type() == RegionType.MINE) {
            List<RegionView.Fill> fill = new ArrayList<>();
            for (MineData.Entry e : MineData.fill(r)) {
                fill.add(new RegionView.Fill(e.block().toString(), e.weight()));
            }
            var filler = MineData.filler(r);
            Region shell = store.get(r.id() + "_shell");
            mine = new RegionView.Mine(List.copyOf(fill), filler == null ? null : filler.toString(), MineData.intervalSeconds(r), MineData.nextResetAt(r),
                    location(MineData.spawn(r)), shell == null ? null : shell.id(), MineData.backWarp(r));
        }
        RegionView.World world = null;
        if (r.isGlobal()) {
            String pvp = r.typeData().getString(TotemRule.PLOTS_IN_PVP);
            world = new RegionView.World(WorldBorders.of(store), pvp.isEmpty() ? "default" : pvp);
        }
        List<RegionView.TriggerView> triggers = new ArrayList<>();
        for (Trigger t : Trigger.of(r.typeData())) {
            triggers.add(new RegionView.TriggerView(t.cause().name().toLowerCase(java.util.Locale.ROOT), t.server(), t.world(), t.x(), t.y(), t.z(),
                    t.intervalSeconds(), t.message(), t.describe()));
        }
        RegionView.Arena arena = null;
        if (r.type() == RegionType.ARENA) {
            var battle = com.mrgregles.bsp_region_guard.arena.Arenas.battle(r);
            int fighters = battle == null ? 0 : battle.fighters().size();
            int left = battle == null ? 0 : (int) battle.fighters().stream().filter(battle::fighting).count();
            var grown = r.typeData().getString(com.mrgregles.bsp_region_guard.arena.ArenaUse.GROWN);
            arena = new RegionView.Arena(r.shape() == RegionShape.BOX || !r.hasCorners() ? 0 : RegionShape.radiusOf(r.bounds()),
                    location(com.mrgregles.bsp_region_guard.arena.Arenas.exit(r)), com.mrgregles.bsp_region_guard.arena.Arenas.length(r),
                    com.mrgregles.bsp_region_guard.arena.Arenas.secondsLeft(level.getServer(), r), fighters, left,
                    r.flag(com.mrgregles.bsp_region_guard.flag.Flags.PVP) == com.mrgregles.bsp_region_guard.flag.State.ALLOW,
                    com.mrgregles.bsp_region_guard.arena.Arenas.combatLog(r), com.mrgregles.bsp_region_guard.arena.Arenas.loginTime(r),
                    List.copyOf(com.mrgregles.bsp_region_guard.arena.ArenaUse.ticked(r)), com.mrgregles.bsp_region_guard.arena.ArenaUse.random(r),
                    com.mrgregles.bsp_region_guard.arena.ArenaUse.nextId(r), grown, r.typeData().getLong(com.mrgregles.bsp_region_guard.arena.ArenaUse.GROWN_AT),
                    com.mrgregles.bsp_region_guard.arena.ArenaTerrain.progress(r));
        }
        return new RegionView(r.id(), r.name(), r.type().key(), r.dimension().location().toString(), r.isGlobal() || !r.hasCorners() ? null : r.bounds(),
                r.hasCorners(), r.priority(), r.parentId(), people(level, r.owners()), people(level, r.members()), Collections.unmodifiableMap(flags),
                Collections.unmodifiableMap(lists), shellOf(store, r), ClaimData.plotLimit(r), claim, mine, world, List.copyOf(triggers),
                r.editVersion(), r.updatedAt(), r.shape().key(), arena);
    }

    private static List<RegionView.Person> people(ServerLevel level, java.util.Set<UUID> ids) {
        List<RegionView.Person> out = new ArrayList<>(ids.size());
        var cache = level.getServer().getProfileCache();
        for (UUID u : ids) {
            var online = level.getServer().getPlayerList().getPlayer(u);
            String name = online != null ? online.getGameProfile().getName()
                    : cache == null ? "" : cache.get(u).map(GameProfile::getName).orElse("");
            out.add(new RegionView.Person(u, name));
        }
        return List.copyOf(out);
    }

    @Nullable
    private static RegionView.Location location(@Nullable FlagLocation l) {
        return l == null ? null : new RegionView.Location(l.dimension().location().toString(), l.x(), l.y(), l.z(), l.yaw(), l.pitch());
    }

    @SuppressWarnings("unchecked")
    private static <T> String format(Flag<T> flag, Object value) {
        return flag.format((T) value);
    }

    /** The world's heights, PvP and plot rule, and border. */
    public static com.mrgregles.bsp_region_guard.api.WorldView world(ServerLevel level) {
        TotemRule.PlotRule rule = TotemRule.plotRule(level);
        return new com.mrgregles.bsp_region_guard.api.WorldView(level.dimension().location().toString(), level.getMinBuildHeight(), level.getMaxBuildHeight() - 1,
                TotemRule.isPvpWorld(level), rule.allowed, rule.name().toLowerCase(java.util.Locale.ROOT), WorldBorders.of(level));
    }

    // ------------------------------------------------------------------ the flag catalogue (D192)

    public static List<FlagInfo> flags() {
        List<FlagInfo> out = new ArrayList<>();
        for (Flag<?> f : FlagRegistry.all()) {
            out.add(info(f));
        }
        return Collections.unmodifiableList(out);
    }

    public static FlagInfo info(Flag<?> f) {
        String def;
        if (f instanceof StateFlag sf && sf.memberBypass() && sf.defaultValue() == null) {
            def = "build";
        } else {
            def = f.defaultValue() == null ? "" : format(f, f.defaultValue());
        }
        return new FlagInfo(f.name(), kind(f), def, f.category(), f.hint(), OwnerFlags.isPlayerFlag(f));
    }

    public static String kind(Flag<?> f) {
        if (f instanceof StateFlag) {
            return "state";
        } else if (f instanceof BooleanFlag) {
            return "boolean";
        } else if (f instanceof StringSetFlag) {
            return "string-set";
        } else if (f instanceof StringFlag) {
            return "string";
        } else if (f instanceof IntFlag) {
            return "int";
        } else if (f instanceof DoubleFlag) {
            return "double";
        } else if (f instanceof LocationFlag) {
            return "location";
        } else if (f instanceof GameModeFlag) {
            return "game-mode";
        }
        return "other";
    }
}
