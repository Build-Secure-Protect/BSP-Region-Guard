package com.mrgregles.bsp_region_guard.arena;

import com.mrgregles.bsp_region_guard.BSPRegionGuard;
import com.mrgregles.bsp_region_guard.RegionGuardConfig;
import com.mrgregles.bsp_region_guard.command.RegionEdits;
import com.mrgregles.bsp_region_guard.region.Region;
import com.mrgregles.bsp_region_guard.region.RegionStore;
import com.mrgregles.bsp_region_guard.region.RegionType;
import com.mrgregles.bsp_region_guard.storage.RegionMirror;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;

import javax.annotation.Nullable;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Arena schedules and announcements (D470 to D483). Each arena has up to 200 weekly start times (a start every 15 minutes if wanted) (a time and its days, with
 * a battle or raid length or the arena's own) in the network's time zone ({@code arenas.timeZone}). Before each start,
 * warnings go out at 30, 10, 5 and 1 minute (each switchable), and "starting now" when it starts; a manual START and a
 * raid's AUTO START announce too. The reach is OFF, THIS SERVER or the WHOLE NETWORK (through the shared storage, as the
 * winners' line). A scheduled start needs the arena's minimum of players (inside for a PvP battle, signed up for a raid)
 * and is otherwise skipped and announced; a busy arena waits up to 5 minutes; times missed while the server was down are
 * skipped. Servers tell each other their upcoming events, for {@code /arenas}.
 */
public final class ArenaSchedule {
    public static final String TIMES = "arenaSchedule", WARN = "arenaWarn", REACH = "arenaReach", MIN_PVP = "arenaMinPlayers";
    /** Up to 200 start times: enough for a start every 15 minutes of every day with a few lengths (D480). */
    public static final int MAX_TIMES = 200, DEFAULT_MIN_PVP = 2, WAIT_SECONDS = 300;
    /** The week grid's rows (20B): one every 15 minutes (D480). */
    public static final int GRID_STEP = 15;
    /** The warnings, in minutes before the start: bits 0 to 3; bit 4 is "starting now". */
    public static final int[] WARN_MINUTES = {30, 10, 5, 1};
    public static final int NOW_BIT = 1 << 4, ALL_WARNINGS = 0b11111;
    public static final String KIND_EVENT = "arena-event", KIND_LIST = "arena-upcoming";
    public static final List<String> DAYS = List.of("mon", "tue", "wed", "thu", "fri", "sat", "sun");
    private static final long LIST_EVERY_MILLIS = 5 * 60_000L, LIST_KEEP_MILLIS = 15 * 60_000L;

    public enum Reach {
        OFF, SERVER, NETWORK;

        public String key() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /** One weekly start: minute of the day (0 to 1439), days (bit 0 Monday to bit 6 Sunday), length in seconds (0: the arena's). */
    public record Entry(int minute, int days, int length) {
        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putInt("minute", minute);
            t.putInt("days", days);
            t.putInt("length", length);
            return t;
        }

        static Entry load(CompoundTag t) {
            return new Entry(t.getInt("minute"), t.getInt("days"), t.getInt("length"));
        }

        public String time() {
            return String.format(Locale.ROOT, "%02d:%02d", minute / 60, minute % 60);
        }

        /** "every day", "weekdays", "weekends" or "mon, wed". */
        public String daysText() {
            return ArenaSchedule.daysText(days);
        }

        public List<String> dayKeys() {
            List<String> out = new ArrayList<>();
            for (int i = 0; i < 7; i++) {
                if ((days >> i & 1) != 0) {
                    out.add(DAYS.get(i));
                }
            }
            return out;
        }
    }

    /** A start of an arena at an instant. */
    public record Occurrence(Region region, Entry entry, long startMillis) {
    }

    /** An event on the network for {@code /arenas} and the api: which server, arena and mode, and when. */
    public record Upcoming(String server, String dimension, String arenaId, String arenaName, String mode, long startMillis) {
    }

    private ArenaSchedule() {
    }

    // ------------------------------------------------------------------ settings

    private static boolean zoneWarned;

    /** The network's time zone ({@code arenas.timeZone}, D471); UTC when the setting doesn't read. */
    public static ZoneId zone() {
        String z = RegionGuardConfig.getOr(RegionGuardConfig.ARENA_TIME_ZONE, "Europe/London");
        try {
            return ZoneId.of(z);
        } catch (RuntimeException e) {
            if (!zoneWarned) {
                zoneWarned = true;
                BSPRegionGuard.LOGGER.warn("arenas.timeZone '{}' is not a time zone; schedules use UTC", z);
            }
            return ZoneId.of("UTC");
        }
    }

    public static List<Entry> list(Region r) {
        List<Entry> out = new ArrayList<>();
        for (Tag t : r.typeData().getList(TIMES, Tag.TAG_COMPOUND)) {
            out.add(Entry.load((CompoundTag) t));
        }
        return out;
    }

    private static void save(RegionStore store, Region r, List<Entry> entries) {
        ListTag l = new ListTag();
        for (Entry e : entries) {
            l.add(e.save());
        }
        if (l.isEmpty()) {
            r.typeData().remove(TIMES);
        } else {
            r.typeData().put(TIMES, l);
        }
        store.touch(r);
        listChanged = true;
    }

    public static int warnings(Region r) {
        return r.typeData().contains(WARN) ? r.typeData().getInt(WARN) & ALL_WARNINGS : ALL_WARNINGS;
    }

    public static Reach reach(Region r) {
        String v = r.typeData().getString(REACH);
        for (Reach x : Reach.values()) {
            if (x.key().equals(v)) {
                return x;
            }
        }
        return Reach.NETWORK; // D474
    }

    /** The fewest players a scheduled start needs (D472): the raid's minimum in an extraction arena, else the arena's own. */
    public static int minPlayers(Region r) {
        if (Raids.isExtraction(r)) {
            return Raids.min(r);
        }
        int v = r.typeData().getInt(MIN_PVP);
        return v > 0 ? v : DEFAULT_MIN_PVP;
    }

    private static RegionEdits.Result ok(String m) {
        return new RegionEdits.Result(true, m);
    }

    private static RegionEdits.Result fail(String m) {
        return new RegionEdits.Result(false, m);
    }

    /** "20:00" or "9:30" to a minute of the day, or -1. */
    static int minuteOf(String text) {
        String[] p = text.trim().split(":");
        try {
            if (p.length != 2) {
                return -1;
            }
            int h = Integer.parseInt(p[0]), m = Integer.parseInt(p[1]);
            return h < 0 || h > 23 || m < 0 || m > 59 ? -1 : h * 60 + m;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** "every"/"daily", "weekdays", "weekends", or days as "mon,wed,sat" to bits; -1 when it doesn't read. Blank is every day. */
    static int daysOf(String text) {
        String t = text.trim().toLowerCase(Locale.ROOT);
        if (t.isEmpty() || t.equals("every") || t.equals("daily") || t.equals("everyday") || t.equals("all")) {
            return 0b1111111;
        }
        if (t.equals("weekdays")) {
            return 0b0011111;
        }
        if (t.equals("weekends")) {
            return 0b1100000;
        }
        int bits = 0;
        for (String d : t.split("[,\\s]+")) {
            String k = d.length() >= 3 ? d.substring(0, 3) : d;
            int i = DAYS.indexOf(k);
            if (i < 0) {
                return -1;
            }
            bits |= 1 << i;
        }
        return bits == 0 ? -1 : bits;
    }

    static String daysText(int days) {
        if (days == 0b1111111) {
            return "every day";
        }
        if (days == 0b0011111) {
            return "weekdays";
        }
        if (days == 0b1100000) {
            return "weekends";
        }
        List<String> out = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            if ((days >> i & 1) != 0) {
                out.add(DAYS.get(i));
            }
        }
        return String.join(", ", out);
    }

    private static Integer lengthOf(String text) {
        String t = text.trim();
        if (t.isEmpty() || t.equalsIgnoreCase("arena") || t.equals("-") || t.equals("0")) {
            return 0;
        }
        return Arenas.parseLength(t);
    }

    private static RegionEdits.Result notArena(Region r) {
        return r.type() != RegionType.ARENA ? fail(r.id() + " is not an arena.") : null;
    }

    /** + TIME: {@code time} "HH:MM", {@code days} as {@link #daysOf}, {@code length} a time or blank for the arena's. */
    public static RegionEdits.Result add(RegionStore store, Region r, String time, String days, String length) {
        RegionEdits.Result no = notArena(r);
        if (no != null) {
            return no;
        }
        List<Entry> entries = list(r);
        if (entries.size() >= MAX_TIMES) {
            return fail(r.name() + " has " + MAX_TIMES + " start times already.");
        }
        Entry e = entry(time, days, length);
        if (e == null) {
            return fail(entryProblem(time, days, length));
        }
        entries.add(e);
        save(store, r, entries);
        return ok(r.name() + " starts at " + e.time() + ", " + e.daysText() + (e.length > 0 ? ", for " + Arenas.clock(e.length) : "") + " (" + zone().getId() + ").");
    }

    /** Changes start time {@code number} (from 1). */
    public static RegionEdits.Result edit(RegionStore store, Region r, int number, String time, String days, String length) {
        List<Entry> entries = list(r);
        if (number < 1 || number > entries.size()) {
            return fail(r.name() + " has no start time " + number + ".");
        }
        Entry e = entry(time, days, length);
        if (e == null) {
            return fail(entryProblem(time, days, length));
        }
        entries.set(number - 1, e);
        save(store, r, entries);
        return ok("Start time " + number + " of " + r.name() + ": " + e.time() + ", " + e.daysText() + (e.length > 0 ? ", " + Arenas.clock(e.length) : "") + ".");
    }

    public static RegionEdits.Result delete(RegionStore store, Region r, int number) {
        List<Entry> entries = list(r);
        if (number < 1 || number > entries.size()) {
            return fail(r.name() + " has no start time " + number + ".");
        }
        Entry gone = entries.remove(number - 1);
        save(store, r, entries);
        return ok("Start time " + gone.time() + " (" + gone.daysText() + ") of " + r.name() + " deleted.");
    }

    @Nullable
    private static Entry entry(String time, String days, String length) {
        int m = minuteOf(time), d = daysOf(days);
        Integer len = lengthOf(length);
        return m < 0 || d < 0 || len == null ? null : new Entry(m, d, len);
    }

    private static String entryProblem(String time, String days, String length) {
        if (minuteOf(time) < 0) {
            return "A time is 24-hour, as 20:00 or 9:30.";
        }
        if (daysOf(days) < 0) {
            return "Days: every, weekdays, weekends, or names as mon,wed,sat.";
        }
        return "Length: a time as 20m or 1:30:00, or blank for the arena's own.";
    }

    // ------------------------------------------------------------------ the week grid (20B, D480)

    /**
     * Starts of the same time and length are kept as one entry with their days together; an entry with no days goes. A
     * grid cell is a (day, time) pair.
     */
    static List<Entry> tidy(List<Entry> entries) {
        java.util.LinkedHashMap<Long, Integer> days = new java.util.LinkedHashMap<>();
        for (Entry e : entries) {
            days.merge((long) e.minute << 32 | (e.length & 0xffffffffL), e.days, (x, y) -> x | y);
        }
        List<Entry> out = new ArrayList<>();
        days.forEach((k, d) -> {
            if (d != 0) {
                out.add(new Entry((int) (k >> 32), d, (int) (long) k));
            }
        });
        out.sort(Comparator.comparingInt(Entry::minute).thenComparingInt(Entry::length));
        return out;
    }

    /** The entry starting on {@code day} (0 Monday) at {@code minute}, or null. */
    @Nullable
    public static Entry at(Region r, int day, int minute) {
        for (Entry e : list(r)) {
            if (e.minute == minute && (e.days >> day & 1) != 0) {
                return e;
            }
        }
        return null;
    }

    /** A click on a grid cell: adds a start on that day at that time (the arena's length), or removes the one there. */
    public static RegionEdits.Result toggleCell(RegionStore store, Region r, String day, String time) {
        RegionEdits.Result no = notArena(r);
        if (no != null) {
            return no;
        }
        int d = DAYS.indexOf(day.toLowerCase(Locale.ROOT).length() >= 3 ? day.toLowerCase(Locale.ROOT).substring(0, 3) : day), m = minuteOf(time);
        if (d < 0 || m < 0) {
            return fail("A day (mon to sun) and a time (HH:MM).");
        }
        List<Entry> entries = new ArrayList<>();
        boolean removed = false;
        for (Entry e : list(r)) {
            if (e.minute == m && (e.days >> d & 1) != 0) {
                entries.add(new Entry(e.minute, e.days & ~(1 << d), e.length));
                removed = true;
            } else {
                entries.add(e);
            }
        }
        if (!removed) {
            entries.add(new Entry(m, 1 << d, 0));
        }
        entries = tidy(entries);
        if (entries.size() > MAX_TIMES) {
            return fail(r.name() + " has " + MAX_TIMES + " start times already.");
        }
        save(store, r, entries);
        String what = DAYS.get(d).substring(0, 1).toUpperCase(Locale.ROOT) + DAYS.get(d).substring(1) + " " + String.format(Locale.ROOT, "%02d:%02d", m / 60, m % 60);
        return ok(removed ? "No start on " + what + " any more." : r.name() + " starts on " + what + " each week.");
    }

    /** The length of the start on {@code day} at {@code time}: a time, or blank for the arena's own. Only that day's changes. */
    public static RegionEdits.Result cellLength(RegionStore store, Region r, String day, String time, String length) {
        int d = DAYS.indexOf(day.toLowerCase(Locale.ROOT).length() >= 3 ? day.toLowerCase(Locale.ROOT).substring(0, 3) : day), m = minuteOf(time);
        Integer len = lengthOf(length);
        if (d < 0 || m < 0) {
            return fail("A day (mon to sun) and a time (HH:MM).");
        }
        if (len == null) {
            return fail("Length: a time as 20m or 1:30:00, or blank for the arena's own.");
        }
        Entry here = at(r, d, m);
        if (here == null) {
            return fail("No start then. Click the cell first.");
        }
        List<Entry> entries = new ArrayList<>();
        for (Entry e : list(r)) {
            entries.add(e == here || e.equals(here) ? new Entry(e.minute, e.days & ~(1 << d), e.length) : e);
        }
        entries.add(new Entry(m, 1 << d, len));
        save(store, r, tidy(entries));
        return ok("That start lasts " + (len == 0 ? "the arena's own time." : Arenas.clock(len) + "."));
    }

    /** The warnings, as "30,10,5,1,now" (any of them) or "none" (D473). */
    public static RegionEdits.Result setWarnings(RegionStore store, Region r, String text) {
        RegionEdits.Result no = notArena(r);
        if (no != null) {
            return no;
        }
        int bits = 0;
        String t = text.trim().toLowerCase(Locale.ROOT);
        if (!t.equals("none") && !t.equals("off")) {
            for (String part : t.split("[,\\s]+")) {
                if (part.equals("now") || part.equals("start")) {
                    bits |= NOW_BIT;
                    continue;
                }
                int i = -1;
                for (int k = 0; k < WARN_MINUTES.length; k++) {
                    if (part.equals(String.valueOf(WARN_MINUTES[k])) || part.equals(WARN_MINUTES[k] + "m")) {
                        i = k;
                    }
                }
                if (i < 0) {
                    return fail("Warnings: any of 30, 10, 5, 1 and now, or none.");
                }
                bits |= 1 << i;
            }
        }
        r.typeData().putInt(WARN, bits);
        store.touch(r);
        return ok("Warnings for " + r.name() + ": " + warningsText(bits) + ".");
    }

    public static String warningsText(int bits) {
        List<String> out = new ArrayList<>();
        for (int k = 0; k < WARN_MINUTES.length; k++) {
            if ((bits >> k & 1) != 0) {
                out.add(WARN_MINUTES[k] + " min");
            }
        }
        if ((bits & NOW_BIT) != 0) {
            out.add("starting now");
        }
        return out.isEmpty() ? "none" : String.join(", ", out);
    }

    /** OFF, THIS SERVER or the WHOLE NETWORK (D474). */
    public static RegionEdits.Result setReach(RegionStore store, Region r, String value) {
        RegionEdits.Result no = notArena(r);
        if (no != null) {
            return no;
        }
        String v = value.trim().toLowerCase(Locale.ROOT);
        Reach reach = v.equals("off") ? Reach.OFF : v.equals("server") ? Reach.SERVER : v.equals("network") ? Reach.NETWORK : null;
        if (reach == null) {
            return fail("Reach: off, server or network.");
        }
        r.typeData().putString(REACH, reach.key());
        store.touch(r);
        listChanged = true;
        return ok("Announcements for " + r.name() + ": " + (reach == Reach.OFF ? "off." : reach == Reach.SERVER ? "this server." : "the whole network."));
    }

    /** The arena's minimum for a scheduled start (D472); an extraction arena's is its raid minimum. */
    public static RegionEdits.Result setMin(RegionStore store, Region r, int n) {
        RegionEdits.Result no = notArena(r);
        if (no != null) {
            return no;
        }
        if (Raids.isExtraction(r)) {
            return Raids.set(store, r, "min", String.valueOf(n));
        }
        if (n < 1 || n > Raids.MAX_PLAYERS) {
            return fail("Players: a number from 1 to " + Raids.MAX_PLAYERS + ".");
        }
        r.typeData().putInt(MIN_PVP, n);
        store.touch(r);
        return ok("A scheduled battle in " + r.name() + " needs at least " + n + (n == 1 ? " player" : " players") + " inside.");
    }

    // ------------------------------------------------------------------ when

    /** Every start of the arena between {@code from} and {@code to} (ms), earliest first. */
    public static List<Occurrence> between(Region r, long from, long to) {
        List<Occurrence> out = new ArrayList<>();
        ZoneId zone = zone();
        LocalDate day = Instant.ofEpochMilli(from).atZone(zone).toLocalDate().minusDays(1);
        LocalDate last = Instant.ofEpochMilli(to).atZone(zone).toLocalDate();
        for (; !day.isAfter(last); day = day.plusDays(1)) {
            int bit = 1 << (day.getDayOfWeek().getValue() - 1);
            for (Entry e : list(r)) {
                if ((e.days & bit) == 0) {
                    continue;
                }
                long at = ZonedDateTime.of(day, LocalTime.ofSecondOfDay(e.minute * 60L), zone).toInstant().toEpochMilli();
                if (at >= from && at <= to) {
                    out.add(new Occurrence(r, e, at));
                }
            }
        }
        out.sort(Comparator.comparingLong(Occurrence::startMillis));
        return out;
    }

    /** The arena's next start at or after {@code from} (ms), or -1 without one in the next 8 days. */
    public static long next(Region r, long from) {
        List<Occurrence> o = between(r, from, from + 8L * 24 * 3600_000L);
        return o.isEmpty() ? -1 : o.get(0).startMillis;
    }

    // ------------------------------------------------------------------ the clock

    /** Starts and warnings already dealt with: "dim|id|start|stage". In memory: a restart skips what it missed (D476). */
    private static final Map<String, Long> DONE = new HashMap<>();
    /** The arena's own length to put back when a start with its own length ends (audit). */
    private static final Map<String, Integer> LENGTH_BEFORE = new HashMap<>();
    private static long sinceMillis = -1;
    private static boolean listChanged = true;
    private static long listSentAt;

    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END && event.getServer().getTickCount() % 20 == 0) {
            tick(event.getServer(), System.currentTimeMillis());
        }
    }

    /** Public for tests, with a chosen time. */
    public static void tick(MinecraftServer server, long now) {
        if (sinceMillis < 0) {
            sinceMillis = now; // times before the server came up are skipped, never caught up (D476)
        }
        for (ServerLevel level : server.getAllLevels()) {
            for (Region r : List.copyOf(RegionStore.get(level).all())) {
                if (r.type() != RegionType.ARENA || !r.typeData().contains(TIMES)) {
                    continue;
                }
                for (Occurrence o : between(r, now - (WAIT_SECONDS + 60) * 1000L, now + (WARN_MINUTES[0] + 1) * 60_000L)) { // a minute past the wait, so a busy start is still seen to be skipped
                    if (o.startMillis >= sinceMillis) {
                        step(level, r, o, now);
                    }
                }
            }
        }
        if (DONE.size() > 512) { // audit: only marks of starts that left the window go, never one still in it
            long oldest = now - (WAIT_SECONDS + 120) * 1000L;
            DONE.values().removeIf(start -> start < oldest);
        }
        if (listChanged && now - listSentAt >= 10_000L || now - listSentAt >= LIST_EVERY_MILLIS) {
            publishUpcoming(server, now);
        }
        REMOTE.values().removeIf(l -> now - l.at > LIST_KEEP_MILLIS);
    }

    private static String key(Occurrence o, String stage) {
        return o.region.dimension().location() + "|" + o.region.id() + "|" + o.startMillis + "|" + stage;
    }

    private static void step(ServerLevel level, Region r, Occurrence o, long now) {
        String startKey = key(o, "start");
        if (DONE.containsKey(startKey)) {
            return;
        }
        if (now < o.startMillis) {
            // the most recent warning that is due; earlier ones missed (a restart) are dropped, not sent in a burst
            int due = -1;
            for (int k = 0; k < WARN_MINUTES.length; k++) {
                if (now >= o.startMillis - WARN_MINUTES[k] * 60_000L && !DONE.containsKey(key(o, "w" + WARN_MINUTES[k]))) {
                    DONE.put(key(o, "w" + WARN_MINUTES[k]), o.startMillis);
                    if ((warnings(r) >> k & 1) != 0) {
                        due = k;
                    }
                }
            }
            if (due >= 0) { // audit: the real minutes left, rounded up, not the warning's own (a start added late)
                int left = (int) Math.max(1, (o.startMillis - now + 59_999L) / 60_000L);
                ArenaAnnounce.warn(level, r, o, Math.min(WARN_MINUTES[due], left));
            }
            return;
        }
        String busy = Arenas.running(r) ? "a battle is running" : Raids.pending(r) ? "a raid is starting" : ArenaTerrain.regrowing(r) ? "it is regrowing" : null;
        if (busy != null) {
            if (now - o.startMillis >= WAIT_SECONDS * 1000L) {
                DONE.put(startKey, o.startMillis);
                ArenaAnnounce.skipped(level, r, busy);
            }
            return; // D476: a busy arena waits up to 5 minutes
        }
        DONE.put(startKey, o.startMillis);
        int have = Raids.isExtraction(r) ? Raids.onlineSignupCount(level.getServer(), r) : Arenas.fightersInside(level, r), need = minPlayers(r);
        if (have < need) {
            ArenaAnnounce.skipped(level, r, "too few players: " + have + " of " + need);
            return;
        }
        int before = Arenas.length(r);
        RegionEdits.Result res = Arenas.start(level, RegionStore.get(level), r, o.entry.length > 0 ? o.entry.length : null);
        if (res.ok() && o.entry.length > 0 && o.entry.length != before) {
            LENGTH_BEFORE.put(Arenas.key(r.dimension(), r.id()), before); // put back when it ends (audit)
        }
        BSPRegionGuard.LOGGER.info("Arena {}: scheduled start {}: {}", r.id(), o.entry.time(), res.message());
        if (!res.ok()) {
            ArenaAnnounce.skipped(level, r, res.message());
        }
    }

    /** A battle or raid ended (from {@code Arenas.end}): a scheduled start's own length gives way to the arena's again. */
    static void battleEnded(Region r) {
        Integer before = LENGTH_BEFORE.remove(Arenas.key(r.dimension(), r.id()));
        if (before != null) {
            r.typeData().putInt(Arenas.LENGTH, before);
        }
    }

    /** Any region change may change what this server tells the others (a rename, a removal, a mode): sent within 10 s. */
    public static void onRegionChanged(com.mrgregles.bsp_region_guard.api.event.RegionChangedEvent event) {
        listChanged = true;
    }

    /** For tests and server stops: forget what was done and when the server came up. */
    public static void clearAll() {
        DONE.clear();
        LENGTH_BEFORE.clear();
        sinceMillis = -1;
        REMOTE.clear();
        listChanged = true;
    }

    // ------------------------------------------------------------------ the network's upcoming events (D477)

    private record RemoteList(List<Upcoming> events, long at) {
    }

    private static final Map<String, RemoteList> REMOTE = new HashMap<>();

    static String serverName() {
        RegionMirror m = RegionMirror.active();
        return m != null ? m.serverId() : RegionGuardConfig.getOr(RegionGuardConfig.STORAGE_SERVER_ID, "server-1");
    }

    /** This server's events in the next 7 days, earliest first. */
    public static List<Upcoming> local(MinecraftServer server, long now) {
        List<Upcoming> out = new ArrayList<>();
        for (ServerLevel level : server.getAllLevels()) {
            for (Region r : RegionStore.get(level).all()) {
                if (r.type() != RegionType.ARENA || !r.typeData().contains(TIMES) || reach(r) == Reach.OFF) {
                    continue;
                }
                for (Occurrence o : between(r, now, now + 7L * 24 * 3600_000L)) {
                    out.add(new Upcoming(serverName(), r.dimension().location().toString(), r.id(), r.name(), Raids.isExtraction(r) ? "raid" : "battle", o.startMillis));
                }
            }
        }
        out.sort(Comparator.comparingLong(Upcoming::startMillis));
        return out;
    }

    /** Every server's events: this server's and what the others last told it, earliest first. */
    public static List<Upcoming> network(MinecraftServer server, long now) {
        List<Upcoming> out = new ArrayList<>(local(server, now));
        String me = serverName();
        REMOTE.forEach((srv, l) -> {
            if (!srv.equals(me)) {
                for (Upcoming u : l.events) {
                    if (u.startMillis >= now) {
                        out.add(u);
                    }
                }
            }
        });
        out.sort(Comparator.comparingLong(Upcoming::startMillis));
        return out;
    }

    private static void publishUpcoming(MinecraftServer server, long now) {
        listChanged = false;
        listSentAt = now;
        RegionMirror m = RegionMirror.active();
        if (m == null) {
            return;
        }
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (Upcoming u : local(server, now)) {
            if (n++ >= 40) {
                break;
            }
            sb.append(u.startMillis).append('\t').append(clean(u.dimension)).append('\t').append(clean(u.arenaId)).append('\t').append(clean(u.arenaName))
                    .append('\t').append(u.mode).append('\n');
        }
        m.publish(KIND_LIST, "", "", sb.toString());
    }

    private static String clean(String s) {
        return s.replace('\t', ' ').replace('\n', ' ');
    }

    /** Another server's message: its upcoming list, or an announcement for the players here. */
    public static void onRemoteMessage(com.mrgregles.bsp_region_guard.api.event.RemoteMessageEvent event) {
        if (KIND_EVENT.equals(event.kind())) {
            ArenaAnnounce.remote(event.source(), event.payload());
            return;
        }
        if (!KIND_LIST.equals(event.kind())) {
            return;
        }
        List<Upcoming> list = new ArrayList<>();
        for (String line : event.payload().split("\n")) {
            String[] f = line.split("\t");
            if (f.length == 5) {
                try {
                    list.add(new Upcoming(event.source(), f[1], f[2], f[3], f[4], Long.parseLong(f[0])));
                } catch (NumberFormatException ignored) {
                    // a line that doesn't read is left out
                }
            }
        }
        MinecraftServer server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        long now = System.currentTimeMillis();
        if (server != null) {
            server.execute(() -> REMOTE.put(event.source(), new RemoteList(list, now)));
        }
    }

    /** For tests: a list as another server would send it. */
    public static void rememberRemote(String server, List<Upcoming> events, long at) {
        REMOTE.put(server, new RemoteList(List.copyOf(events), at));
    }

    /** {@code /arenas}: the next events on the network, one per line (D477). */
    public static List<String> upcomingLines(MinecraftServer server, long now, int max) {
        List<String> out = new ArrayList<>();
        ZoneId zone = zone();
        LocalDate today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate();
        for (Upcoming u : network(server, now)) {
            if (out.size() >= max) {
                break;
            }
            ZonedDateTime at = Instant.ofEpochMilli(u.startMillis).atZone(zone);
            String day = at.toLocalDate().equals(today) ? "Today" : at.toLocalDate().equals(today.plusDays(1)) ? "Tomorrow"
                    : at.format(DateTimeFormatter.ofPattern("EEE d", Locale.ROOT));
            out.add(day + " " + at.format(DateTimeFormatter.ofPattern("HH:mm")) + " · " + u.arenaName + " (" + u.mode + ") · " + u.server + " · in "
                    + Arenas.clock((int) ((u.startMillis - now) / 1000)));
        }
        return out;
    }

    /** "20:00 (Europe/London)" for a start. */
    static String clockOf(long millis) {
        return Instant.ofEpochMilli(millis).atZone(zone()).format(DateTimeFormatter.ofPattern("HH:mm"));
    }

    /** A schedule's lines for {@code /rg arena schedule <arena>}. */
    public static String describe(Region r, long now) {
        List<Entry> entries = list(r);
        StringBuilder sb = new StringBuilder(r.name() + ": " + (entries.isEmpty() ? "no start times." : entries.size() + (entries.size() == 1 ? " start time" : " start times")
                + " (" + zone().getId() + ")"));
        for (int i = 0; i < entries.size(); i++) {
            Entry e = entries.get(i);
            sb.append("\n ").append(i + 1).append(". ").append(e.time()).append(", ").append(e.daysText()).append(e.length > 0 ? ", " + Arenas.clock(e.length) : "");
        }
        long next = next(r, now);
        sb.append("\nNext: ").append(next < 0 ? "none" : clockOf(next) + ", in " + Arenas.clock((int) ((next - now) / 1000)))
                .append(". Warnings: ").append(warningsText(warnings(r))).append(". Reach: ").append(reach(r).key())
                .append(". Minimum: ").append(minPlayers(r)).append('.');
        return sb.toString();
    }

    /** Players on this server who see an announcement of this arena at once (D474). */
    static List<ServerPlayer> localAudience(MinecraftServer server) {
        return server.getPlayerList().getPlayers();
    }

    /** Sends a title to a player. */
    static void title(ServerPlayer p, String title, String subtitle) {
        p.connection.send(new ClientboundSetTitlesAnimationPacket(5, 50, 10));
        p.connection.send(new ClientboundSetSubtitleTextPacket(Component.literal(subtitle)));
        p.connection.send(new ClientboundSetTitleTextPacket(Component.literal(title).withStyle(ChatFormatting.RED)));
    }

    /** The coloured "[Arena]" lead of a line. */
    static MutableComponent lead(boolean red) {
        return Component.literal("[Arena] ").withStyle(red ? ChatFormatting.RED : ChatFormatting.GOLD);
    }
}
