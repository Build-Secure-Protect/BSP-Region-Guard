package com.mrgregles.bsp_region_guard.arena;

import com.mrgregles.bsp_region_guard.BSPRegionGuard;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.LevelResource;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Extraction mode's per-player data on this server (D383, D396): the <b>locker</b> holding a raider's own gear while they
 * raid, their <b>stash</b> of extracted items, and their raid <b>record</b> (12C). One small file per player,
 * {@code <world>/data/bsp_region_guard/raiders/<uuid>.dat}, written at once on every change (through a temporary file),
 * so a crash never loses a locker or a stash. Not shared between servers (D396: one stash per player per server).
 */
public final class RaidStore {
    /** Record keys (12C). */
    public static final String RAIDS = "raids", GOT_OUT = "gotOut", EXTRACTED = "extracted", LOST = "lost", KILLS = "kills", LAST = "last";

    private static final Map<UUID, CompoundTag> CACHE = new HashMap<>();

    private RaidStore() {
    }

    private static Path dir(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("data").resolve(BSPRegionGuard.MODID).resolve("raiders");
    }

    private static CompoundTag data(MinecraftServer server, UUID id) {
        CompoundTag t = CACHE.get(id);
        if (t != null) {
            return t;
        }
        Path f = dir(server).resolve(id + ".dat");
        t = new CompoundTag();
        if (Files.isRegularFile(f)) {
            try {
                t = NbtIo.readCompressed(f.toFile());
            } catch (IOException e) {
                BSPRegionGuard.LOGGER.error("Could not read the raid data of {} ({}); it is left on disk untouched", id, e.toString());
                return new CompoundTag(); // not cached, and never written over by an empty one: see write()
            }
        }
        CACHE.put(id, t);
        return t;
    }

    private static void write(MinecraftServer server, UUID id) {
        CompoundTag t = CACHE.get(id);
        if (t == null) {
            return; // the file could not be read: keep it as it is
        }
        Path d = dir(server), f = d.resolve(id + ".dat");
        try {
            Files.createDirectories(d);
            if (t.isEmpty()) {
                Files.deleteIfExists(f);
                return;
            }
            Path tmp = d.resolve(id + ".dat.tmp");
            NbtIo.writeCompressed(t, tmp.toFile());
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            BSPRegionGuard.LOGGER.error("Could not save the raid data of {}: {}", id, e.toString());
        }
    }

    // ------------------------------------------------------------------ the locker (D383)

    /** The locker: the player's own gear while they raid, or null. Holds {@code inv} (inventory slots), {@code curios}, {@code arena}, {@code dim}, {@code slots}. */
    @Nullable
    public static CompoundTag locker(MinecraftServer server, UUID id) {
        CompoundTag t = data(server, id);
        return t.contains("locker") ? t.getCompound("locker") : null;
    }

    public static void setLocker(MinecraftServer server, UUID id, CompoundTag locker) {
        data(server, id).put("locker", locker);
        write(server, id);
    }

    public static void clearLocker(MinecraftServer server, UUID id) {
        CompoundTag t = data(server, id);
        if (t.contains("locker")) {
            t.remove("locker");
            write(server, id);
        }
    }

    // ------------------------------------------------------------------ the stash (D396)

    /** Copies of the stash's stacks, oldest first. */
    public static List<ItemStack> stash(MinecraftServer server, UUID id) {
        List<ItemStack> out = new ArrayList<>();
        for (Tag tag : data(server, id).getList("stash", Tag.TAG_COMPOUND)) {
            ItemStack s = ItemStack.of((CompoundTag) tag);
            if (!s.isEmpty()) {
                out.add(s);
            }
        }
        return out;
    }

    /**
     * The stash as saved, oldest first: one entry per saved stack at its own index, {@link ItemStack#EMPTY} for one that
     * can't be read (an item of a mod no longer installed; kept on disk). Takes use these indexes (audit X7).
     */
    public static List<ItemStack> stashAsSaved(MinecraftServer server, UUID id) {
        List<ItemStack> out = new ArrayList<>();
        for (Tag tag : data(server, id).getList("stash", Tag.TAG_COMPOUND)) {
            out.add(ItemStack.of((CompoundTag) tag));
        }
        return out;
    }

    /** GameTests only: a saved entry as given, readable or not. */
    public static void addRawForTests(MinecraftServer server, UUID id, CompoundTag entry) {
        CompoundTag t = data(server, id);
        ListTag list = t.getList("stash", Tag.TAG_COMPOUND);
        list.add(entry);
        t.put("stash", list);
        write(server, id);
    }

    public static int stashSize(MinecraftServer server, UUID id) {
        return data(server, id).getList("stash", Tag.TAG_COMPOUND).size();
    }

    /** Adds stacks to the stash (copies), as one write. */
    public static void addToStash(MinecraftServer server, UUID id, List<ItemStack> stacks) {
        if (stacks.isEmpty()) {
            return;
        }
        CompoundTag t = data(server, id);
        ListTag list = t.getList("stash", Tag.TAG_COMPOUND);
        for (ItemStack s : stacks) {
            if (!s.isEmpty()) {
                list.add(s.copy().save(new CompoundTag()));
            }
        }
        t.put("stash", list);
        write(server, id);
    }

    /** Takes stack {@code index} out of the stash; empty when there is none. Take only (D396). */
    public static ItemStack takeFromStash(MinecraftServer server, UUID id, int index) {
        CompoundTag t = data(server, id);
        ListTag list = t.getList("stash", Tag.TAG_COMPOUND);
        if (index < 0 || index >= list.size()) {
            return ItemStack.EMPTY;
        }
        ItemStack s = ItemStack.of(list.getCompound(index));
        list.remove(index);
        t.put("stash", list);
        write(server, id);
        return s;
    }

    /** Puts a stack back at the front of the stash: what a take couldn't fit in the inventory. */
    public static void putBackInStash(MinecraftServer server, UUID id, int index, ItemStack s) {
        if (s.isEmpty()) {
            return;
        }
        CompoundTag t = data(server, id);
        ListTag list = t.getList("stash", Tag.TAG_COMPOUND);
        list.add(Math.max(0, Math.min(index, list.size())), s.save(new CompoundTag()));
        t.put("stash", list);
        write(server, id);
    }

    /** Empties the stash (the staff panel's CLEAR, X5); returns how many stacks were in it. */
    public static int clearStash(MinecraftServer server, UUID id) {
        CompoundTag t = data(server, id);
        int n = t.getList("stash", Tag.TAG_COMPOUND).size();
        if (n > 0) {
            t.remove("stash");
            write(server, id);
        }
        return n;
    }

    // ------------------------------------------------------------------ the record (12C)

    public static CompoundTag record(MinecraftServer server, UUID id) {
        return data(server, id).getCompound("record").copy();
    }

    public static void count(MinecraftServer server, UUID id, String key, long by) {
        if (by == 0) {
            return;
        }
        CompoundTag t = data(server, id);
        CompoundTag rec = t.getCompound("record");
        rec.putLong(key, rec.getLong(key) + by);
        t.put("record", rec);
        write(server, id);
    }

    public static void stamp(MinecraftServer server, UUID id, long millis) {
        CompoundTag t = data(server, id);
        CompoundTag rec = t.getCompound("record");
        rec.putLong(LAST, millis);
        t.put("record", rec);
        write(server, id);
    }

    // ------------------------------------------------------------------ resets

    /** BSP-Core's player reset (PR16): the player's locker, stash and record go. */
    public static void forget(MinecraftServer server, UUID id) {
        CACHE.put(id, new CompoundTag());
        write(server, id);
        CACHE.remove(id);
    }

    /** BSP-Core's season reset (SR11, D396): every stash, locker and record on this server goes. Returns how many players had data. */
    public static int forgetAll(MinecraftServer server) {
        CACHE.clear();
        int n = 0;
        Path d = dir(server);
        if (!Files.isDirectory(d)) {
            return 0;
        }
        try (var files = Files.list(d)) {
            for (Path f : files.toList()) {
                if (f.getFileName().toString().endsWith(".dat")) {
                    Files.deleteIfExists(f);
                    n++;
                }
            }
        } catch (IOException e) {
            BSPRegionGuard.LOGGER.error("Season reset: could not clear the raid stashes: {}", e.toString());
        }
        return n;
    }

    /** Drops what is held in memory, so the next read comes from disk (tests, server stop). */
    public static void dropCache() {
        CACHE.clear();
    }
}
