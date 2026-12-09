package com.mrgregles.bsp_region_guard.arena;

import com.mrgregles.bsp_region_guard.command.RegionEdits;
import com.mrgregles.bsp_region_guard.region.Region;
import com.mrgregles.bsp_region_guard.region.RegionStore;
import com.mrgregles.bsp_region_guard.region.RegionType;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Which terrain profiles an arena grows and in what order (D224): the ticked profiles, ROTATE or RANDOM, the next one
 * and the last one grown. Kept in the arena's type data, so it follows the arena to other servers' storage.
 */
public final class ArenaUse {
    public static final String PROFILES = "arenaProfiles", PICK = "arenaPick", NEXT = "arenaNext", GROWN = "arenaGrown", GROWN_AT = "arenaGrownAt";

    private ArenaUse() {
    }

    /** The ticked profiles' ids, in the order ticked; ids whose file is gone are kept, and skipped when growing. */
    public static List<String> ticked(Region r) {
        List<String> out = new ArrayList<>();
        for (Tag t : r.typeData().getList(PROFILES, Tag.TAG_STRING)) {
            out.add(t.getAsString());
        }
        return out;
    }

    public static boolean random(Region r) {
        return "random".equals(r.typeData().getString(PICK));
    }

    /** The ticked profiles that exist. */
    private static List<ArenaProfile> usable(Region r) {
        List<ArenaProfile> out = new ArrayList<>();
        for (String id : ticked(r)) {
            ArenaProfile p = ArenaProfiles.get(id);
            if (p != null) {
                out.add(p);
            }
        }
        return out;
    }

    /** The profile REGENERATE grows next, or null when none is ticked. Random picks again, never the last one twice running. */
    @Nullable
    public static ArenaProfile next(Region r) {
        List<ArenaProfile> all = usable(r);
        if (all.isEmpty()) {
            return null;
        }
        if (random(r)) {
            String last = r.typeData().getString(GROWN);
            List<ArenaProfile> pool = new ArrayList<>(all);
            if (pool.size() > 1) {
                pool.removeIf(p -> p.id().equals(last));
            }
            return pool.get(java.util.concurrent.ThreadLocalRandom.current().nextInt(pool.size()));
        }
        return all.get(Math.floorMod(r.typeData().getInt(NEXT), all.size()));
    }

    /** The name ROTATE grows next, for the screen ("" for random or none). */
    public static String nextName(Region r) {
        List<ArenaProfile> all = usable(r);
        return all.isEmpty() || random(r) ? "" : all.get(Math.floorMod(r.typeData().getInt(NEXT), all.size())).name();
    }

    /** The id ROTATE grows next, for the api ("" for random or none). */
    public static String nextId(Region r) {
        List<ArenaProfile> all = usable(r);
        return all.isEmpty() || random(r) ? "" : all.get(Math.floorMod(r.typeData().getInt(NEXT), all.size())).id();
    }

    /** After a rotation's profile started growing, the one after it is next. */
    static void advance(RegionStore store, Region r, ArenaProfile grown) {
        List<ArenaProfile> all = usable(r);
        int i = 0;
        for (int k = 0; k < all.size(); k++) {
            if (all.get(k).id().equals(grown.id())) {
                i = k;
            }
        }
        r.typeData().putInt(NEXT, all.isEmpty() ? 0 : (i + 1) % all.size());
        store.touchTimer(r);
    }

    /** Notes the profile just grown and when. */
    static void grown(RegionStore store, Region r, ArenaProfile p) {
        r.typeData().putString(GROWN, p.id());
        r.typeData().putLong(GROWN_AT, System.currentTimeMillis());
        store.touch(r);
    }

    /** {@code /rg arena use <arena> <profile> on|off} and the IN ROTATION tick. */
    public static RegionEdits.Result use(RegionStore store, Region r, String profile, boolean on) {
        if (r.type() != RegionType.ARENA) {
            return new RegionEdits.Result(false, r.id() + " is not an arena.");
        }
        ArenaProfile p = ArenaProfiles.get(profile);
        if (p == null && on) {
            return new RegionEdits.Result(false, "No profile called " + profile + ".");
        }
        String id = p == null ? com.mrgregles.bsp_region_guard.region.Region.idFor(profile) : p.id();
        List<String> now = ticked(r);
        boolean changed = on ? !now.contains(id) && now.add(id) : now.remove(id);
        if (!changed) {
            return new RegionEdits.Result(true, (p == null ? id : p.name()) + (on ? " is already" : " isn't") + " in " + r.id() + "'s rotation.");
        }
        ListTag list = new ListTag();
        now.forEach(s -> list.add(StringTag.valueOf(s)));
        r.typeData().put(PROFILES, list);
        store.touch(r);
        return new RegionEdits.Result(true, (p == null ? id : p.name()) + (on ? " added to " : " taken out of ") + r.id() + "'s rotation (" + now.size()
                + (now.size() == 1 ? " profile)." : " profiles)."));
    }

    /** A renamed profile stays ticked in every arena of this server, and stays the last one grown. */
    static void renamed(net.minecraft.server.MinecraftServer server, String oldId, String newId) {
        for (net.minecraft.server.level.ServerLevel level : server.getAllLevels()) {
            RegionStore store = RegionStore.get(level);
            for (Region r : List.copyOf(store.all())) {
                if (r.type() != RegionType.ARENA) {
                    continue;
                }
                boolean changed = false;
                ListTag list = r.typeData().getList(PROFILES, Tag.TAG_STRING);
                for (int i = 0; i < list.size(); i++) {
                    if (list.getString(i).equals(oldId)) {
                        list.set(i, StringTag.valueOf(newId));
                        changed = true;
                    }
                }
                if (oldId.equals(r.typeData().getString(GROWN))) {
                    r.typeData().putString(GROWN, newId);
                    changed = true;
                }
                if (changed) {
                    store.touch(r);
                }
            }
        }
    }

    /** {@code /rg arena pick <arena> rotate|random}. */
    public static RegionEdits.Result pick(RegionStore store, Region r, boolean random) {
        if (r.type() != RegionType.ARENA) {
            return new RegionEdits.Result(false, r.id() + " is not an arena.");
        }
        r.typeData().putString(PICK, random ? "random" : "rotate");
        store.touch(r);
        return new RegionEdits.Result(true, r.id() + " grows its profiles " + (random ? "at random." : "in turn."));
    }
}
