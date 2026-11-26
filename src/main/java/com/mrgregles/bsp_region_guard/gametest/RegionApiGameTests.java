package com.mrgregles.bsp_region_guard.gametest;

import com.mrgregles.bsp_region_guard.BSPRegionGuard;
import com.mrgregles.bsp_region_guard.RegionGuardConfig;
import com.mrgregles.bsp_region_guard.api.Border;
import com.mrgregles.bsp_region_guard.api.Cuboid;
import com.mrgregles.bsp_region_guard.api.FlagInfo;
import com.mrgregles.bsp_region_guard.api.RegionAdmin;
import com.mrgregles.bsp_region_guard.api.RegionGuardApi;
import com.mrgregles.bsp_region_guard.api.RegionView;
import com.mrgregles.bsp_region_guard.api.event.ClaimAbandonedEvent;
import com.mrgregles.bsp_region_guard.api.event.RegionChangedEvent;
import com.mrgregles.bsp_region_guard.claim.ClaimData;
import com.mrgregles.bsp_region_guard.claim.OwnerFlags;
import com.mrgregles.bsp_region_guard.command.RegionEdits;
import com.mrgregles.bsp_region_guard.compat.BspCore;
import com.mrgregles.bsp_region_guard.flag.FlagRegistry;
import com.mrgregles.bsp_region_guard.flag.Flags;
import com.mrgregles.bsp_region_guard.flag.IntFlag;
import com.mrgregles.bsp_region_guard.flag.State;
import com.mrgregles.bsp_region_guard.mine.MineData;
import com.mrgregles.bsp_region_guard.mine.Mines;
import com.mrgregles.bsp_region_guard.protection.WorldBorders;
import com.mrgregles.bsp_region_guard.region.Region;
import com.mrgregles.bsp_region_guard.region.RegionChanges;
import com.mrgregles.bsp_region_guard.region.RegionStore;
import com.mrgregles.bsp_region_guard.region.RegionType;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The regions api for Server Utilities' staff panel (SU-RG3 to SU-RG5, D180 to D196): reading every region, the flag
 * list, the change event, admin edits with a version check, and creating from two corners with a dry run. Tests that
 * switch {@code claims.allowInPvpWorlds} (the test world is a PvP world) each run in their own batch.
 */
@GameTestHolder(BSPRegionGuard.MODID)
@PrefixGameTestTemplate(false)
public class RegionApiGameTests {
    private static final String EMPTY = "empty";
    /** A flag "another mod" registered, for the flag list (SU-RG3). */
    static final IntFlag OTHER_MODS_FLAG = FlagRegistry.register(new IntFlag("rgapi-test-count", 3)).describe("Other mod", "a flag another mod registered");
    private static final List<RegionChangedEvent> EVENTS = new ArrayList<>();
    private static final List<ClaimAbandonedEvent> ABANDONED = new ArrayList<>();
    private static boolean listening;

    private static RegionStore store(GameTestHelper h) {
        return RegionStore.get(h.getLevel());
    }

    private static RegionAdmin admin() {
        return RegionGuardApi.get().admin();
    }

    private static Cuboid box(GameTestHelper h, int x1, int y1, int z1, int x2, int y2, int z2) {
        return Cuboid.of(h.absolutePos(new BlockPos(x1, y1, z1)), h.absolutePos(new BlockPos(x2, y2, z2)));
    }

    private static Region add(GameTestHelper h, String id, RegionType type, Cuboid box) {
        Region r = new Region(id, h.getLevel().dimension(), box, type);
        r.setPriority(1);
        store(h).add(r);
        return r;
    }

    private static synchronized void listen() {
        if (!listening) {
            listening = true;
            MinecraftForge.EVENT_BUS.addListener((RegionChangedEvent e) -> {
                synchronized (EVENTS) {
                    EVENTS.add(e);
                }
            });
            MinecraftForge.EVENT_BUS.addListener((ClaimAbandonedEvent e) -> {
                synchronized (ABANDONED) {
                    ABANDONED.add(e);
                }
            });
        }
    }

    /** The events posted for {@code id} once the pending changes are flushed now. */
    private static List<RegionChangedEvent> eventsFor(GameTestHelper h, String id) {
        RegionChanges.flush(h.getLevel().getServer());
        synchronized (EVENTS) {
            List<RegionChangedEvent> out = new ArrayList<>();
            EVENTS.removeIf(e -> {
                if (e.regionId().equals(id) && e.level() == h.getLevel()) {
                    out.add(e);
                    return true;
                }
                return false;
            });
            return out;
        }
    }

    private static void cleanUp(GameTestHelper h, String... ids) {
        for (String id : ids) {
            if (store(h).has(id)) {
                store(h).remove(id);
            }
        }
    }

    private static RegionView find(List<RegionView> all, String id) {
        return all.stream().filter(v -> v.id().equals(id)).findFirst().orElse(null);
    }

    // ------------------------------------------------------------------ SU-RG3: reading

    @GameTest(template = EMPTY)
    public void the_api_lists_one_region_of_each_kind(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        UUID owner = UUID.randomUUID();
        try {
            Region prot = add(h, "api_prot", RegionType.PROTECTED, box(h, 1, 1, 1, 2, 2, 2));
            prot.setFlag(Flags.TNT, State.DENY);
            prot.setFlag(Flags.ALLOWED_RANKS, java.util.Set.of("knight", "squire"));
            store(h).touch(prot);
            Region plot = add(h, "api_plot", RegionType.PLOT_FOR_SALE, box(h, 3, 1, 1, 4, 2, 2));
            ClaimData.set(plot, ClaimData.PRICE, 250);
            OwnerFlags.set(plot, OwnerFlags.OWNERS, Flags.LIGHTER, State.DENY);
            store(h).touch(plot);
            Region claim = add(h, "api_claim", RegionType.CLAIM, box(h, 5, 1, 1, 6, 2, 2));
            claim.addOwner(owner);
            ClaimData.set(claim, ClaimData.BOUGHT_FOR, 80);
            store(h).touch(claim);
            Region open = add(h, "api_open", RegionType.OPEN_FOR_BUYING, box(h, 1, 1, 4, 3, 2, 6));
            ClaimData.set(open, ClaimData.COST_PER_BLOCK, 2);
            store(h).touch(open);
            Region mine = add(h, "api_mine", RegionType.MINE, box(h, 5, 1, 4, 6, 2, 5));
            MineData.setFill(mine, List.of(new MineData.Entry(ResourceLocation.parse("minecraft:stone"), 1000)));
            MineData.setIntervalSeconds(mine, 600);
            store(h).touch(mine);
            Mines.makeShell(level, store(h), mine, 1);
            store(h).global();

            List<RegionView> all = RegionGuardApi.get().regions().all(level);
            RegionView p = find(all, "api_prot");
            h.assertTrue(p != null && p.type().equals("protected") && p.bounds() != null && p.hasCorners(), "the protected region is listed with its box");
            h.assertTrue("deny".equals(p.flags().get("tnt")), "a set flag as /rg flag prints it: " + p.flags());
            h.assertTrue(!p.flags().containsKey("pvp"), "an unset flag is absent");
            String ranks = p.flags().get("allowed-ranks");
            h.assertTrue(ranks != null && ranks.contains("knight") && ranks.contains(","), "a string set is comma-joined: " + ranks);
            h.assertTrue(p.claim() == null && p.mine() == null && p.world() == null && p.lists().isEmpty(), "a protected region has no per-kind part");

            RegionView s = find(all, "api_plot");
            h.assertTrue(s.claim() != null && s.claim().price() == 250, "a plot's price");
            h.assertTrue("deny".equals(s.lists().get("owners").get("lighter")), "a plot's OWNERS list: " + s.lists());
            RegionView c = find(all, "api_claim");
            h.assertTrue(c.type().equals("claim") && c.claim().boughtFor() == 80 && c.owners().size() == 1 && c.owners().get(0).id().equals(owner),
                    "a claim's owner and what was paid");
            h.assertTrue(c.lists().containsKey("memberSet"), "a claim has the owner's member choices");
            RegionView o = find(all, "api_open");
            h.assertTrue(o.claim() != null && o.claim().costPerBlock() == 2, "an open area's cost per block");
            RegionView m = find(all, "api_mine");
            h.assertTrue(m.mine() != null && m.mine().intervalSeconds() == 600 && m.mine().fill().size() == 1
                    && m.mine().fill().get(0).block().equals("minecraft:stone") && m.mine().fill().get(0).weight() == 1000, "a mine's fill and interval");
            h.assertTrue("api_mine_shell".equals(m.mine().shellId()), "the mine names its shell");
            RegionView sh = find(all, "api_mine_shell");
            h.assertTrue(sh != null && "api_mine".equals(sh.shellOf()), "the shell is listed, marked as the mine's");
            RegionView g = find(all, Region.GLOBAL_ID);
            h.assertTrue(g != null && g.type().equals("global") && g.bounds() == null && g.world() != null, "the world default has null bounds and its world part");
            h.assertTrue(RegionGuardApi.get().regions().view(level, "api_prot").version() == prot.editVersion(), "view gives the edit version");
            h.assertTrue(RegionGuardApi.get().regions().view(level, "api_nothing") == null, "an unknown id gives null");
            h.succeed();
        } finally {
            cleanUp(h, "api_prot", "api_plot", "api_claim", "api_open", "api_mine", "api_mine_shell");
        }
    }

    @GameTest(template = EMPTY)
    public void the_flag_list_has_every_flag_and_other_mods_flags(GameTestHelper h) {
        List<FlagInfo> flags = RegionGuardApi.get().regions().flags();
        FlagInfo build = flags.stream().filter(f -> f.name().equals("build")).findFirst().orElse(null);
        FlagInfo tnt = flags.stream().filter(f -> f.name().equals("tnt")).findFirst().orElse(null);
        FlagInfo ranks = flags.stream().filter(f -> f.name().equals("allowed-ranks")).findFirst().orElse(null);
        FlagInfo drop = flags.stream().filter(f -> f.name().equals("item-drop")).findFirst().orElse(null);
        FlagInfo pvp = flags.stream().filter(f -> f.name().equals("pvp")).findFirst().orElse(null);
        FlagInfo other = flags.stream().filter(f -> f.name().equals(OTHER_MODS_FLAG.name())).findFirst().orElse(null);
        h.assertTrue(flags.size() == FlagRegistry.all().size(), "every registered flag is listed");
        h.assertTrue(build != null && build.kind().equals("state") && build.def().equals("build") && build.lists() && build.group().equals(Flags.PROTECTION),
                "build: state, default build, lists, Protection");
        h.assertTrue(tnt != null && tnt.def().equals("allow") && !tnt.lists() && !tnt.about().isEmpty(), "tnt: default allow, one value, a description");
        h.assertTrue(ranks != null && ranks.kind().equals("string-set"), "allowed-ranks is a string set");
        h.assertTrue(drop != null && drop.lists() && pvp != null && !pvp.lists(), "item-drop has lists, pvp has one value (D164)");
        h.assertTrue(other != null && other.kind().equals("int") && other.def().equals("3") && other.group().equals("Other mod"), "another mod's flag is listed");
        h.succeed();
    }

    @GameTest(template = EMPTY, batch = "rg-api-world")
    public void the_world_view_gives_heights_pvp_and_the_plot_rule(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        boolean claimsWere = RegionGuardConfig.CLAIMS_IN_PVP_WORLDS.get();
        try {
            RegionGuardConfig.CLAIMS_IN_PVP_WORLDS.set(false);
            var w = RegionGuardApi.get().regions().world(level);
            h.assertTrue(w.dimension().equals(level.dimension().location().toString()) && w.minY() == level.getMinBuildHeight()
                    && w.maxY() == level.getMaxBuildHeight() - 1, "the world's heights, both inclusive");
            h.assertTrue(w.pvpWorld() == com.mrgregles.bsp_region_guard.protection.TotemRule.isPvpWorld(level), "whether it is a PvP world");
            h.assertTrue(w.plotsAllowed() == RegionGuardApi.get().claims().claimsAllowedIn(level), "plots allowed as the claim api says: " + w.plotRule());
            if (w.pvpWorld() && !w.plotsAllowed()) {
                RegionGuardConfig.CLAIMS_IN_PVP_WORLDS.set(true);
                var after = RegionGuardApi.get().regions().world(level);
                h.assertTrue(after.plotsAllowed() && after.plotRule().equals("config_allows"), "the config switch allows plots: " + after.plotRule());
            }
            h.succeed();
        } finally {
            RegionGuardConfig.CLAIMS_IN_PVP_WORLDS.set(claimsWere);
        }
    }

    @GameTest(template = EMPTY)
    public void the_change_event_fires_once_per_change(GameTestHelper h) {
        listen();
        try {
            eventsFor(h, "api_ev");
            Region r = add(h, "api_ev", RegionType.PROTECTED, box(h, 1, 1, 1, 3, 3, 3));
            r.setFlag(Flags.TNT, State.DENY);
            store(h).touch(r); // the same tick: still one CREATED
            List<RegionChangedEvent> made = eventsFor(h, "api_ev");
            h.assertTrue(made.size() == 1 && made.get(0).change() == RegionChangedEvent.Change.CREATED && made.get(0).version() == r.editVersion(),
                    "one CREATED for a create and a flag set in the same tick: " + made.size());

            var res = admin().setFlag(h.getLevel(), "api_ev", r.editVersion(), "test", "pvp", "deny", null);
            h.assertTrue(res.ok(), "flag set: " + res.message());
            RegionEdits.flag(store(h), r, Flags.FIRE_SPREAD, "deny", new com.mrgregles.bsp_region_guard.flag.FlagContext(h.getLevel(), null));
            List<RegionChangedEvent> changed = eventsFor(h, "api_ev");
            h.assertTrue(changed.size() == 1 && changed.get(0).change() == RegionChangedEvent.Change.CHANGED && !changed.get(0).timerOnly(),
                    "one CHANGED for two flag changes in a tick, from the api and from /rg");

            var renamed = admin().rename(h.getLevel(), "api_ev", r.editVersion(), "test", "api_ev2");
            h.assertTrue(renamed.ok() && "api_ev2".equals(renamed.regionId()), "renamed: " + renamed.message());
            List<RegionChangedEvent> gone = eventsFor(h, "api_ev"), came = eventsFor(h, "api_ev2");
            h.assertTrue(gone.size() == 1 && gone.get(0).change() == RegionChangedEvent.Change.REMOVED, "the old id is REMOVED");
            h.assertTrue(came.size() == 1 && came.get(0).change() == RegionChangedEvent.Change.CREATED && "api_ev".equals(came.get(0).renamedFrom()),
                    "the new id is CREATED, renamed from the old one");

            Region now = store(h).get("api_ev2");
            var removed = admin().remove(h.getLevel(), "api_ev2", now.editVersion(), "test");
            h.assertTrue(removed.ok() && removed.regionId() == null, "removed: " + removed.message());
            List<RegionChangedEvent> rem = eventsFor(h, "api_ev2");
            h.assertTrue(rem.size() == 1 && rem.get(0).change() == RegionChangedEvent.Change.REMOVED, "one REMOVED");
            h.succeed();
        } finally {
            cleanUp(h, "api_ev", "api_ev2");
        }
    }

    @GameTest(template = EMPTY)
    public void a_mine_timer_keeps_the_edit_version(GameTestHelper h) {
        listen();
        ServerLevel level = h.getLevel();
        try {
            Region mine = add(h, "api_timer", RegionType.MINE, box(h, 2, 1, 2, 3, 2, 3));
            MineData.setFill(mine, List.of(new MineData.Entry(ResourceLocation.parse("minecraft:stone"), 1000)));
            Mines.schedule(store(h), mine, 300);
            eventsFor(h, "api_timer");
            int edit = mine.editVersion(), stored = mine.version();
            Mines.resetQuietly(level, store(h), mine);
            h.assertTrue(mine.editVersion() == edit && mine.version() > stored, "a reset moves the storage version, not the edit version (D180)");
            List<RegionChangedEvent> ev = eventsFor(h, "api_timer");
            h.assertTrue(ev.size() == 1 && ev.get(0).timerOnly() && ev.get(0).version() == edit, "CHANGED, marked timer only");
            h.assertTrue(admin().mineInterval(level, "api_timer", edit, "test", 120).ok(), "an edit with the version read before the reset still goes through");
            h.succeed();
        } finally {
            Mines.flush();
            cleanUp(h, "api_timer");
        }
    }

    // ------------------------------------------------------------------ SU-RG4: editing

    @GameTest(template = EMPTY)
    public void admin_edits_check_the_version_and_the_rules(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        try {
            Region a = add(h, "api_a", RegionType.PROTECTED, box(h, 1, 1, 1, 3, 3, 3));
            Region b = add(h, "api_b", RegionType.PROTECTED, box(h, 4, 1, 1, 6, 3, 3));
            int v = a.editVersion();
            var set = admin().setFlag(level, "api_a", v, "test", "tnt", "deny", null);
            h.assertTrue(set.ok() && set.version() == v + 1 && a.flag(Flags.TNT) == State.DENY, "flag set, version raised: " + set.message());
            var stale = admin().setFlag(level, "api_a", v, "test", "tnt", "allow", null);
            h.assertTrue(!stale.ok() && stale.stale() && a.flag(Flags.TNT) == State.DENY, "a stale version is refused and nothing changes");
            var cleared = admin().setFlag(level, "api_a", set.version(), "test", "tnt", null, null);
            h.assertTrue(cleared.ok() && a.flag(Flags.TNT) == null, "flag cleared");
            h.assertTrue(admin().setFlag(level, "api_a", a.editVersion(), "test", "greeting", "Hello there", null).ok(), "a text flag");
            h.assertTrue(!admin().setFlag(level, "api_a", a.editVersion(), "test", "no-such-flag", "allow", null).ok(), "an unknown flag is refused");
            h.assertTrue(!admin().setFlag(level, "api_a", a.editVersion(), "test", "build", "allow", "members").ok(), "a protected region has no members list");

            h.assertTrue(admin().setParent(level, "api_a", a.editVersion(), "test", "api_b").ok(), "a's parent is b");
            var loop = admin().setParent(level, "api_b", b.editVersion(), "test", "api_a");
            h.assertTrue(!loop.ok() && b.parentId() == null, "a parent loop is refused: " + loop.message());
            h.assertTrue(!admin().setParent(level, "api_b", b.editVersion(), "test", Region.GLOBAL_ID).ok(), "the world default can't be a parent (D189)");
            h.assertTrue(!admin().rename(level, "api_b", b.editVersion(), "test", Region.GLOBAL_ID).ok(), "nothing is renamed to the world default (D189)");
            h.assertTrue(!RegionEdits.rename(store(h), b, Region.GLOBAL_ID).ok(), "nor by /rg rename");

            h.assertTrue(admin().setName(level, "api_b", b.editVersion(), "test", "Market Square").ok() && b.id().equals("api_b") && b.name().equals("Market Square"),
                    "setName keeps the id (D188)");
            h.assertTrue(admin().setPriority(level, "api_b", b.editVersion(), "test", 7).ok() && b.priority() == 7, "priority");
            int top = level.getMaxBuildHeight();
            Cuboid tall = new Cuboid(b.bounds().minX(), b.bounds().minY(), b.bounds().minZ(), b.bounds().maxX(), top + 5, b.bounds().maxZ());
            h.assertTrue(!admin().redefine(level, "api_b", b.editVersion(), "test", tall).ok() && b.bounds().maxY() < top, "a box beyond the world's height is refused");
            h.assertTrue(!admin().setType(level, "api_b", b.editVersion(), "test", "mine").ok(), "protected can't become a mine through setType (D190)");
            h.assertTrue(!admin().setType(level, "api_b", b.editVersion(), "test", "plot_for_sale").ok(), "a plot for sale needs a price first");

            RegionView g = RegionGuardApi.get().regions().view(level, Region.GLOBAL_ID);
            int gv = g == null ? store(h).global().editVersion() : g.version();
            h.assertTrue(!admin().remove(level, Region.GLOBAL_ID, gv, "test").ok() && store(h).hasGlobal(), "the world default is never removed (D184)");
            h.assertTrue(!RegionEdits.remove(store(h), store(h).global()).ok(), "nor by /rg remove");
            h.assertTrue(!admin().setType(level, Region.GLOBAL_ID, gv, "test", "protected").ok(), "the world default keeps its kind");
            Border before = WorldBorders.of(level);
            var border = admin().border(level, store(h).global().editVersion(), "test", new Border(0, 0, 4000));
            h.assertTrue(border.ok() && WorldBorders.of(level) != null && WorldBorders.of(level).size() == 4000, "the border is set: " + border.message());
            WorldBorders.set(level, before);
            h.succeed();
        } finally {
            cleanUp(h, "api_a", "api_b");
        }
    }

    @GameTest(template = EMPTY)
    public void admin_sets_a_claims_lists_and_people_offline(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        UUID owner = UUID.randomUUID(), friend = UUID.randomUUID(), second = UUID.randomUUID();
        try {
            Region claim = add(h, "api_cl", RegionType.CLAIM, box(h, 1, 1, 1, 4, 3, 4));
            claim.addOwner(owner);
            store(h).touch(claim);
            var members = admin().setFlag(level, "api_cl", claim.editVersion(), "test", "chest-access", "deny", "members");
            h.assertTrue(members.ok() && "deny".equals(OwnerFlags.values(claim, OwnerFlags.MEMBERS).get("chest-access")), "a claim's members value: " + members.message());
            h.assertTrue(admin().setFlag(level, "api_cl", claim.editVersion(), "test", "lighter", "deny", "owners").ok(), "a claim's owners value");
            h.assertTrue(!admin().setFlag(level, "api_cl", claim.editVersion(), "test", "pvp", "deny", "members").ok(), "pvp has one value (D164)");

            h.assertTrue(admin().addMember(level, "api_cl", claim.editVersion(), "test", friend).ok() && claim.members().contains(friend), "an offline member added by UUID");
            var last = admin().removeOwner(level, "api_cl", claim.editVersion(), "test", owner);
            h.assertTrue(!last.ok() && claim.isOwner(owner), "the last owner of a claim stays (D186): " + last.message());
            h.assertTrue(admin().addOwner(level, "api_cl", claim.editVersion(), "test", second).ok(), "a second owner");
            h.assertTrue(admin().removeOwner(level, "api_cl", claim.editVersion(), "test", owner).ok() && !claim.isOwner(owner), "then the first may go");
            h.assertTrue(!admin().setType(level, "api_cl", claim.editVersion(), "test", "protected").ok(), "a claim keeps its kind (D190)");
            h.assertTrue(!admin().sale(level, "api_cl", claim.editVersion(), "test", 50).ok(), "a claim is not put up for sale by staff");
            h.succeed();
        } finally {
            cleanUp(h, "api_cl");
        }
    }

    @GameTest(template = EMPTY, timeoutTicks = 200)
    public void admin_changes_a_mines_fill_interval_and_shell(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        try {
            Region mine = add(h, "api_mn", RegionType.MINE, box(h, 3, 1, 3, 5, 3, 5));
            var fill = admin().mineFill(level, "api_mn", mine.editVersion(), "test",
                    List.of(new RegionView.Fill("minecraft:stone", 900), new RegionView.Fill("minecraft:iron_ore", 100)), "minecraft:stone");
            h.assertTrue(fill.ok() && MineData.fill(mine).size() == 2, "fill set: " + fill.message());
            h.assertTrue(!admin().mineFill(level, "api_mn", mine.editVersion(), "test", List.of(new RegionView.Fill("minecraft:stone", 500)), null).ok(), "50% is refused");
            var every = admin().mineInterval(level, "api_mn", mine.editVersion(), "test", 300);
            h.assertTrue(every.ok() && MineData.intervalSeconds(mine) == 300 && MineData.nextResetAt(mine) > 0, "interval set");
            h.assertTrue(admin().mineSpawn(level, "api_mn", mine.editVersion(), "test",
                    new RegionView.Location(level.dimension().location().toString(), 1.5, 80, 2.5, 0, 0)).ok() && MineData.spawn(mine) != null, "reset spawn set");
            h.assertTrue(admin().mineShell(level, "api_mn", mine.editVersion(), "test", 2).ok() && store(h).has("api_mn_shell"), "a shell made");
            h.assertTrue(admin().resetMine(level, "api_mn", "test").ok(), "reset now");
            Region shell = store(h).get("api_mn_shell");
            h.assertTrue(!admin().remove(level, "api_mn_shell", shell.editVersion(), "test").ok() && store(h).has("api_mn_shell"), "a shell alone is not removed (D184)");
            h.assertTrue(!admin().rename(level, "api_mn_shell", shell.editVersion(), "test", "other").ok(), "a shell is not renamed alone");
            h.assertTrue(admin().remove(level, "api_mn", mine.editVersion(), "test").ok() && !store(h).has("api_mn") && !store(h).has("api_mn_shell"),
                    "removing the mine takes its shell");
            h.succeed();
        } finally {
            Mines.flush();
            cleanUp(h, "api_mn", "api_mn_shell");
        }
    }

    @GameTest(template = EMPTY, batch = "rg-api-claim-removal")
    public void staff_removing_a_claim_refunds_the_owner(GameTestHelper h) {
        listen();
        ServerLevel level = h.getLevel();
        ServerPlayer owner = TestPlayers.mockServerPlayer(h);
        try {
            Region claim = add(h, "api_rf", RegionType.CLAIM, box(h, 1, 1, 1, 4, 3, 4));
            claim.addOwner(owner.getUUID());
            claim.typeData().putString(ClaimData.ORIGIN, ClaimData.ORIGIN_PLOT);
            ClaimData.set(claim, ClaimData.ORIGINAL_PRICE, 100);
            ClaimData.set(claim, ClaimData.BOUGHT_FOR, 100);
            store(h).touch(claim);
            long before = BspCore.balance(owner);
            synchronized (ABANDONED) {
                ABANDONED.clear();
            }
            var gone = admin().remove(level, "api_rf", claim.editVersion(), "test");
            h.assertTrue(gone.ok(), "removed: " + gone.message());
            h.assertTrue(BspCore.balance(owner) == before + 50, "half the price back to the owner's bank (D183): " + (BspCore.balance(owner) - before));
            h.assertTrue(claim.type() == RegionType.PLOT_FOR_SALE && claim.owners().isEmpty() && ClaimData.price(claim) == 100, "an admin plot goes back on sale");
            h.assertTrue("api_rf".equals(gone.regionId()) && gone.version() == claim.editVersion(), "the plot is still there, with its new version");
            synchronized (ABANDONED) {
                h.assertTrue(ABANDONED.stream().anyMatch(e -> e.claimId().equals("api_rf") && e.system() && e.refund() == 50
                        && e.getEntity().getUUID().equals(owner.getUUID())), "ClaimAbandonedEvent: system, the refund, the owner");
            }
            h.succeed();
        } finally {
            cleanUp(h, "api_rf");
            owner.discard();
        }
    }

    // ------------------------------------------------------------------ audit fixes (2026-11-26)

    @GameTest(template = EMPTY)
    public void renames_keep_shells_names_and_the_world_default_safe(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        try {
            Region mine = add(h, "api_rn", RegionType.MINE, box(h, 2, 1, 2, 3, 2, 3));
            Mines.makeShell(level, store(h), mine, 1);
            String tooLong = "a".repeat(28);
            var refused = admin().rename(level, "api_rn", mine.editVersion(), "test", tooLong);
            h.assertTrue(!refused.ok() && store(h).has("api_rn") && store(h).has("api_rn_shell"), "an id too long for the shell's is refused, nothing half done: " + refused.message());
            h.assertTrue(!RegionEdits.rename(store(h), mine, "B".repeat(30)).ok() && store(h).has("api_rn_shell"), "/rg rename refuses it too");
            h.assertTrue(!admin().create(level, new RegionAdmin.NewRegion("m".repeat(27), box(h, 5, 1, 5, 6, 2, 6), "mine", 0, null, null, 0, 0, 0, 0, List.of(), 0), "test").ok(),
                    "a mine id too long for a shell is refused at create");

            Region plain = add(h, "api_rn_plain", RegionType.PROTECTED, box(h, 5, 1, 5, 6, 2, 6));
            var moved = admin().rename(level, "api_rn_plain", plain.editVersion(), "test", "api_rn_moved");
            Region now = store(h).get("api_rn_moved");
            h.assertTrue(moved.ok() && now != null && now.name().equals("api_rn_moved"), "a name that was the id follows the new id: " + (now == null ? "-" : now.name()));

            h.assertTrue(!RegionEdits.create(level, Region.GLOBAL_ID, box(h, 1, 3, 1, 2, 4, 2), 0).ok(), "/rg define __global__ is refused (D189)");
            h.succeed();
        } finally {
            cleanUp(h, "api_rn", "api_rn_shell", "api_rn_plain", "api_rn_moved");
        }
    }

    @GameTest(template = EMPTY)
    public void plot_and_mine_priorities_keep_their_order(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        try {
            Region outer = add(h, "api_pr_out", RegionType.OPEN_FOR_BUYING, box(h, 1, 1, 1, 6, 3, 6));
            Region inner = add(h, "api_pr_in", RegionType.PLOT_FOR_SALE, box(h, 2, 1, 2, 3, 2, 3));
            inner.setPriority(5);
            store(h).touch(inner);
            h.assertTrue(!admin().setPriority(level, "api_pr_in", inner.editVersion(), "test", outer.priority()).ok() && inner.priority() == 5,
                    "a plot inside another can't drop to its priority (D59)");
            h.assertTrue(admin().setPriority(level, "api_pr_in", inner.editVersion(), "test", 9).ok(), "higher is fine");
            Region mine = add(h, "api_pr_mine", RegionType.MINE, box(h, 1, 5, 1, 2, 6, 2));
            Mines.makeShell(level, store(h), mine, 1);
            Region shell = store(h).get("api_pr_mine_shell");
            h.assertTrue(!admin().setPriority(level, "api_pr_mine", mine.editVersion(), "test", shell.priority()).ok(), "a mine stays above its shell");
            h.assertTrue(!admin().setPriority(level, "api_pr_mine_shell", shell.editVersion(), "test", mine.priority()).ok(), "a shell stays below its mine");
            h.succeed();
        } finally {
            cleanUp(h, "api_pr_in", "api_pr_out", "api_pr_mine", "api_pr_mine_shell");
        }
    }

    @GameTest(template = EMPTY)
    public void events_follow_rename_chains_and_storage_replacing_a_region(GameTestHelper h) {
        listen();
        try {
            Region r = add(h, "api_ch_a", RegionType.PROTECTED, box(h, 1, 1, 1, 2, 2, 2));
            eventsFor(h, "api_ch_a");
            Region b = RegionEdits.moveId(store(h), r, "api_ch_b");
            RegionEdits.moveId(store(h), b, "api_ch_c");
            List<RegionChangedEvent> c = eventsFor(h, "api_ch_c");
            h.assertTrue(eventsFor(h, "api_ch_b").isEmpty(), "the id between is never told");
            h.assertTrue(c.size() == 1 && c.get(0).change() == RegionChangedEvent.Change.CREATED && "api_ch_a".equals(c.get(0).renamedFrom()),
                    "A to B to C in a tick is C renamed from A");

            // shared storage replacing a region: removed and added in one tick is one CHANGED, and the edit version only goes up
            Region now = store(h).get("api_ch_c");
            int seen = now.editVersion();
            net.minecraft.nbt.CompoundTag older = now.save();
            older.putInt("editVersion", 1);
            Region fromDb = Region.load(older);
            fromDb.keepEditVersionAtLeast(now.editVersion());
            store(h).remove("api_ch_c");
            store(h).add(fromDb);
            List<RegionChangedEvent> replaced = eventsFor(h, "api_ch_c");
            h.assertTrue(replaced.size() == 1 && replaced.get(0).change() == RegionChangedEvent.Change.CHANGED, "remove and add in a tick is CHANGED");
            h.assertTrue(fromDb.editVersion() > seen, "the replaced region's edit version is above the one callers saw");
            h.succeed();
        } finally {
            cleanUp(h, "api_ch_a", "api_ch_b", "api_ch_c");
        }
    }

    @GameTest(template = EMPTY)
    public void the_admin_api_refuses_other_threads_and_empty_ids(GameTestHelper h) throws InterruptedException {
        try {
            Region r = add(h, "api_th", RegionType.PROTECTED, box(h, 1, 1, 1, 2, 2, 2));
            int v = r.editVersion();
            RegionAdmin.Result[] out = new RegionAdmin.Result[1];
            Thread t = new Thread(() -> out[0] = admin().setFlag(h.getLevel(), "api_th", v, "test", "tnt", "deny", null));
            t.start();
            t.join(5000);
            h.assertTrue(out[0] != null && !out[0].ok() && r.flag(Flags.TNT) == null, "a call from another thread is refused: " + (out[0] == null ? "-" : out[0].message()));
            h.assertTrue(!admin().setFlag(h.getLevel(), null, v, "test", "tnt", "deny", null).ok(), "a null id is refused, not thrown");
            h.assertTrue(RegionGuardApi.get().regions().view(h.getLevel(), null) == null, "view(null) is null");
            List<RegionView.Fill> withNull = new ArrayList<>();
            withNull.add(null);
            h.assertTrue(!admin().preview(h.getLevel(), new RegionAdmin.NewRegion("api_th_m", box(h, 3, 1, 3, 4, 2, 4), "mine", 0, null, null, 0, 0, 0, 0, withNull, 0)).ok(),
                    "an empty fill row is refused, not thrown");
            h.succeed();
        } finally {
            cleanUp(h, "api_th");
        }
    }

    @GameTest(template = EMPTY, batch = "rg-api-claim-removal-2")
    public void an_ownerless_claim_removed_by_staff_still_tells_listeners(GameTestHelper h) {
        listen();
        try {
            Region claim = add(h, "api_no_owner", RegionType.CLAIM, box(h, 1, 1, 1, 3, 2, 3));
            synchronized (ABANDONED) {
                ABANDONED.clear();
            }
            h.assertTrue(admin().remove(h.getLevel(), "api_no_owner", claim.editVersion(), "test").ok() && !store(h).has("api_no_owner"), "an outlined claim with no owner is removed");
            synchronized (ABANDONED) {
                h.assertTrue(ABANDONED.stream().anyMatch(e -> e.claimId().equals("api_no_owner") && e.system()), "ClaimAbandonedEvent still posted, so Land Offices refresh");
            }
            h.succeed();
        } finally {
            cleanUp(h, "api_no_owner");
        }
    }

    // ------------------------------------------------------------------ SU-RG5: creating

    @GameTest(template = EMPTY, batch = "rg-api-create")
    public void admin_creates_each_kind_from_two_corners(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        boolean claimsWere = RegionGuardConfig.CLAIMS_IN_PVP_WORLDS.get();
        RegionGuardConfig.CLAIMS_IN_PVP_WORLDS.set(true); // the test world counts as a PvP world
        try {
            var prot = admin().create(level, new RegionAdmin.NewRegion("api_new_p", box(h, 1, 1, 1, 2, 2, 2), "protected", 3, null, "Town hall", 0, 0, 0, 0, List.of(), 0), "test");
            Region p = store(h).get("api_new_p");
            h.assertTrue(prot.ok() && p != null && p.type() == RegionType.PROTECTED && p.priority() == 3 && p.name().equals("Town hall"), "protected: " + prot.message());
            h.assertTrue(prot.version() == p.editVersion(), "the result carries the version");

            var mine = admin().create(level, new RegionAdmin.NewRegion("api_new_m", box(h, 3, 1, 1, 4, 2, 2), "mine", 2, "api_new_p", null, 0, 0, 0, 0,
                    List.of(new RegionView.Fill("minecraft:stone", 1000)), 600), "test");
            Region m = store(h).get("api_new_m");
            h.assertTrue(mine.ok() && m.type() == RegionType.MINE && MineData.fill(m).size() == 1 && MineData.intervalSeconds(m) == 600
                    && "api_new_p".equals(m.parentId()) && m.flag(Flags.BLOCK_BREAK) == State.ALLOW, "mine with fill, interval, parent: " + mine.message());
            h.assertTrue(!store(h).has("api_new_m_shell"), "no shell unless asked for (D191)");

            var plot = admin().create(level, new RegionAdmin.NewRegion("api_new_s", box(h, 5, 1, 1, 6, 2, 2), "plot_for_sale", 1, null, null, 120, 0, 0, 0, List.of(), 0), "test");
            Region s = store(h).get("api_new_s");
            h.assertTrue(plot.ok() && s.type() == RegionType.PLOT_FOR_SALE && ClaimData.price(s) == 120, "plot for sale: " + plot.message());

            var open = admin().create(level, new RegionAdmin.NewRegion("api_new_o", box(h, 1, 1, 4, 6, 2, 6), "open_for_buying", 1, null, null, 0, 3, 2, 5, List.of(), 0), "test");
            Region o = store(h).get("api_new_o");
            h.assertTrue(open.ok() && o.type() == RegionType.OPEN_FOR_BUYING && ClaimData.costPerBlock(o) == 3 && ClaimData.minSize(o) == 2 && ClaimData.maxSize(o) == 5,
                    "open area: " + open.message());

            h.assertTrue(!admin().create(level, new RegionAdmin.NewRegion("api_new_c", box(h, 1, 3, 1, 2, 4, 2), "claim", 1, null, null, 0, 0, 0, 0, List.of(), 0), "test").ok()
                    && !store(h).has("api_new_c"), "a claim is refused");
            h.assertTrue(!admin().create(level, new RegionAdmin.NewRegion(Region.GLOBAL_ID, box(h, 1, 3, 1, 2, 4, 2), "global", 0, null, null, 0, 0, 0, 0, List.of(), 0), "test").ok(),
                    "a second world default is refused");
            h.assertTrue(!admin().create(level, RegionAdmin.NewRegion.protectedRegion("api_new_p", box(h, 1, 3, 1, 2, 4, 2), 0), "test").ok(), "a taken id is refused");
            h.succeed();
        } finally {
            RegionGuardConfig.CLAIMS_IN_PVP_WORLDS.set(claimsWere);
            cleanUp(h, "api_new_p", "api_new_m", "api_new_s", "api_new_o", "api_new_c");
        }
    }

    @GameTest(template = EMPTY, batch = "rg-api-preview")
    public void preview_refuses_and_makes_nothing(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        boolean claimsWere = RegionGuardConfig.CLAIMS_IN_PVP_WORLDS.get();
        RegionGuardConfig.CLAIMS_IN_PVP_WORLDS.set(true);
        try {
            add(h, "api_pv_market", RegionType.PLOT_FOR_SALE, box(h, 1, 1, 1, 4, 3, 4));
            RegionAdmin.NewRegion across = new RegionAdmin.NewRegion("api_pv_new", box(h, 3, 1, 3, 6, 3, 6), "plot_for_sale", 5, null, null, 10, 0, 0, 0, List.of(), 0);
            var check = admin().preview(level, across);
            h.assertTrue(!check.ok() && check.message().contains("api_pv_market") && !store(h).has("api_pv_new"), "a plot across another is refused: " + check.message());
            h.assertTrue(!admin().create(level, across, "test").ok() && !store(h).has("api_pv_new"), "create refuses it the same way");

            RegionAdmin.NewRegion inside = new RegionAdmin.NewRegion("api_pv_new", box(h, 2, 1, 2, 3, 2, 3), "plot_for_sale", 0, null, null, 10, 0, 0, 0, List.of(), 0);
            h.assertTrue(!admin().preview(level, inside).ok(), "inside a plot, the priority must be above it (D59)");

            int top = level.getMaxBuildHeight();
            Cuboid tall = new Cuboid(h.absolutePos(new BlockPos(1, 1, 1)).getX(), 0, h.absolutePos(new BlockPos(1, 1, 1)).getZ(),
                    h.absolutePos(new BlockPos(2, 1, 2)).getX(), top + 10, h.absolutePos(new BlockPos(2, 1, 2)).getZ());
            h.assertTrue(!admin().preview(level, RegionAdmin.NewRegion.protectedRegion("api_pv_tall", tall, 0)).ok(), "a box beyond the world's height is refused");
            h.assertTrue(!RegionEdits.create(level, "api_pv_tall", tall, 0).ok() && !store(h).has("api_pv_tall"), "/rg define checks the height too (D185)");

            RegionAdmin.NewRegion good = RegionAdmin.NewRegion.protectedRegion("api_pv_good", box(h, 5, 1, 5, 6, 2, 6), 0);
            var fine = admin().preview(level, good);
            h.assertTrue(fine.ok() && !store(h).has("api_pv_good"), "a good preview says yes and makes nothing: " + fine.message());
            h.succeed();
        } finally {
            RegionGuardConfig.CLAIMS_IN_PVP_WORLDS.set(claimsWere);
            cleanUp(h, "api_pv_market", "api_pv_new", "api_pv_tall", "api_pv_good");
        }
    }
}
