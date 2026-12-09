package com.mrgregles.bsp_region_guard.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * An arena's settings and battle as the server sent them in the region detail ({@code arena.*}, see
 * {@code RegionSync.arenaDetail}), read once for the ARENA tab and the battle panel. {@code receivedAt} is when the
 * detail arrived, so the clock counts down between updates.
 */
record ArenaView(String shape, int radius, String exit, int length, int left, boolean pvp, boolean combatLog, int loginTime, List<Fighter> fighters,
                 long receivedAt, Terrain terrain) {
    /** The TERRAIN card (D224): ticked profiles, rotate or random, next, last grown and minutes ago (-1 never), regrowth percent (-1 none). */
    record Terrain(String ticked, boolean random, String next, String grown, int grownAgo, int regrow) {
    }
    /**
     * A fighter and their state: {@code in}, {@code died}, {@code out} (logged out, nothing due), {@code late} (logged
     * out, penalised unless back within {@code back} seconds, counted from when the detail arrived) or {@code crashed}.
     */
    record Fighter(String name, String state, int back) {
        boolean away() {
            return state.equals("out") || state.equals("late") || state.equals("crashed");
        }
    }

    /** Seconds a late fighter has left to come back, now. */
    int backNow(Fighter f) {
        return (int) Math.max(0, f.back() - (net.minecraft.Util.getMillis() - receivedAt) / 1000);
    }

    static ArenaView of(Map<String, String> data, long receivedAt) {
        List<Fighter> fighters = new ArrayList<>();
        String f = data.getOrDefault("arena.fighters", "");
        if (!f.isEmpty()) {
            for (String part : f.split(";")) {
                String[] bits = part.split(":");
                if (bits.length >= 2) {
                    fighters.add(new Fighter(bits[0], bits[1], bits.length > 2 ? number(bits[2]) : -1));
                }
            }
        }
        return new ArenaView(data.getOrDefault("arena.shape", "box"), number(data.get("arena.radius")), data.getOrDefault("arena.exit", ""),
                number(data.get("arena.length")), number(data.get("arena.left")), "on".equals(data.get("arena.pvp")),
                !"off".equals(data.get("arena.combatlog")), data.containsKey("arena.logintime") ? number(data.get("arena.logintime")) : 180, List.copyOf(fighters), receivedAt,
                new Terrain(data.getOrDefault("arena.ticked", ""), "random".equals(data.get("arena.pick")), data.getOrDefault("arena.next", ""),
                        data.getOrDefault("arena.grown", ""), data.containsKey("arena.grownAgo") ? number(data.get("arena.grownAgo")) : -1,
                        data.containsKey("arena.regrow") ? number(data.get("arena.regrow")) : -1));
    }

    private static int number(String s) {
        try {
            return s == null ? 0 : Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    boolean running() {
        return left > 0;
    }

    /** Seconds left now, counted down from when the detail arrived. */
    int leftNow() {
        if (left <= 0) {
            return 0;
        }
        long gone = (net.minecraft.Util.getMillis() - receivedAt) / 1000;
        return (int) Math.max(0, left - gone);
    }

    long alive() {
        return fighters.stream().filter(x -> !x.state().equals("died")).count();
    }

    /** "7:42", "1:05:00". */
    static String clock(int seconds) {
        int s = Math.max(0, seconds);
        return s >= 3600 ? String.format(java.util.Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
                : String.format(java.util.Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }
}
