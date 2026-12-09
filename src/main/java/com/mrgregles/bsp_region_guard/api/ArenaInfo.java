package com.mrgregles.bsp_region_guard.api;

import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/**
 * Everything about one arena on this server, for Server Utilities' staff panel (API 12, X5, D401, D414): its settings on
 * every page admins have in game (BATTLE, EXTRACTION, PODIUM &amp; SKY, CAMERAS, INSURANCE, TERRAIN, the planner) and what
 * is happening in it now. A snapshot: read it again for fresh values. Pass {@link #version()} to the edits of
 * {@link ArenaService}.
 *
 * @param id        the arena's region id
 * @param name      the name players see
 * @param version   the region's version: changes with every setting (and when a battle starts or ends)
 * @param dimension the world, as {@code minecraft:overworld}
 * @param shape     {@code box}, {@code circle} or {@code hexagon}
 * @param radius    a circle's or hexagon's radius in blocks, 0 for a box
 * @param box       its corners (null for an arena without corners)
 * @param mode      {@code pvp} (battles) or {@code extraction} (raids)
 * @param battle    BATTLE: time, PvP, exit spot, combat log
 * @param podium    the podium spots and the winners' line (PvP battles only)
 * @param sky       the sky timer
 * @param cameras   the cameras, in order (numbers count from 1)
 * @param viewers   how many Arena Viewers are linked
 * @param signs     how many viewing signs are linked
 * @param insurance the insurance tiers, in order (numbers count from 1); never used in extraction arenas
 * @param stands    how many Insurance Stands are linked
 * @param covered   who has cover now
 * @param terrain   the terrain profiles it grows and the last growth
 * @param pins      the planner's pinned structures, in order (indexes count from 0, as in the planner)
 * @param raid      the raid settings and points; null for a PvP arena
 * @param live      what is happening now
 * @param schedule  its start times, warnings, reach and minimum (API 13)
 */
public record ArenaInfo(String id, String name, int version, String dimension, String shape, int radius, @Nullable Cuboid box, String mode,
                        Battle battle, Podium podium, Sky sky, List<Camera> cameras, int viewers, int signs, List<InsuranceTier> insurance, int stands,
                        List<Cover> covered, Terrain terrain, List<Pin> pins, @Nullable Raid raid, Live live, Schedule schedule) {

    /**
     * The SCHEDULE page (API 13, D470 to D479).
     *
     * @param times       the weekly start times, in order (numbers count from 1)
     * @param warnings    the warnings on, in minutes before the start: any of 30, 10, 5, 1
     * @param atStart     whether "starting now" is announced (every start, scheduled or not)
     * @param reach       {@code off}, {@code server} or {@code network}
     * @param minPlayers  the fewest players a scheduled start needs (for a raid, its sign-up minimum)
     * @param nextStart   the next scheduled start (ms), -1 for none in the next 8 days
     * @param zone        the network's time zone the times are in, as {@code Europe/London}
     */
    public record Schedule(List<Time> times, List<Integer> warnings, boolean atStart, String reach, int minPlayers, long nextStart, String zone) {
    }

    /** A weekly start: {@code HH:MM}, the days ({@code mon} to {@code sun}), the length in seconds (0: the arena's own). */
    public record Time(String time, List<String> days, int lengthSeconds) {
    }

    /** An event coming up on the network (API 13): its server, world, arena, {@code battle} or {@code raid}, and start (ms). */
    public record Upcoming(String server, String dimension, String arenaId, String arenaName, String mode, long startMillis) {
    }

    /**
     * @param seconds      the battle (or raid) time START uses
     * @param pvp          whether the {@code pvp} flag allows PvP between battles
     * @param exit         where players who die or leave a raid go, or null
     * @param combatLog    whether fighters who log out and come back late are penalised
     * @param loginSeconds how long a fighter who logged out has to come back, in PvP battles; raiders always get 10 minutes (D466)
     */
    public record Battle(int seconds, boolean pvp, @Nullable RegionView.Location exit, boolean combatLog, int loginSeconds) {
    }

    /** The podium spots for first, second and third (each null when not set), and the winners' line: {@code off}, {@code server} or {@code network}. */
    public record Podium(@Nullable RegionView.Location first, @Nullable RegionView.Location second, @Nullable RegionView.Location third, String announce) {
    }

    /** The sky timer: on, its style ({@code blocky}, {@code neon}, {@code scoreboard}, {@code minimal}), blocks above, east and south, size. */
    public record Sky(boolean on, String style, int height, int east, int south, double size) {
    }

    /** A camera: its name, where it stands and looks, and that as words ({@code north}, {@code down}, ...). */
    public record Camera(String name, RegionView.Location spot, String facing) {
    }

    /** An insurance tier: its name, each stack's chance in percent, its price, and whether the price is in coins (else pieces). */
    public record InsuranceTier(String name, int percent, long price, boolean coins) {
    }

    /** A player's cover: their tier, and whether it is in use in a running battle ({@code live}) or waits for the next. */
    public record Cover(UUID player, String name, String tier, boolean live) {
    }

    /**
     * @param profiles    the profiles it grows, by id, in order
     * @param random      true: the next is picked at random; false: in turn
     * @param next        the id grown next in turn ({@code ""} for random or none)
     * @param last        the id last grown ({@code ""} when never)
     * @param lastGrownAt when (ms), 0 when never
     * @param regrowing   0 to 100 while it regrows, -1 otherwise
     */
    public record Terrain(List<String> profiles, boolean random, String next, String last, long lastGrownAt, int regrowing) {
    }

    /**
     * A pinned structure (E6).
     *
     * @param turn     0 to 3 quarter turns, -1 for random
     * @param tier     the loot tier's key
     * @param profiles the profiles it grows in; empty for every profile
     */
    public record Pin(String structure, int x, int z, int turn, String tier, List<String> profiles, List<Guard> guards) {
    }

    /** A pin's guards: {@code boss} or {@code mob}, the entity or Apotheosis boss id ({@code random} for any boss), how many. */
    public record Guard(String kind, String id, int count) {
    }

    /**
     * Extraction settings (D382, D388, D395).
     *
     * @param openAfter    seconds into a raid before Extraction Chests and gateways open
     * @param openAtRandom true: the first opens then, the rest one by one at random; false: all at once
     * @param points       the raid points, in order (numbers count from 1)
     */
    public record Raid(int min, int max, boolean autoStart, int everySeconds, boolean regrow, int spread, int openAfter, boolean openAtRandom,
                       List<RaidPoint> points) {
    }

    /**
     * A raid point (D433).
     *
     * @param kind  {@code chest}, {@code gateway} or {@code door}
     * @param x     the column it was set at
     * @param z     the column it was set at
     * @param place a door's place: {@code any}, {@code cave}, {@code structure} or {@code hill}; empty for others
     * @param grown whether the last growth dealt with it
     * @param fits  false when the last growth could not place it ({@code why} says why)
     * @param at    where the last growth placed it, or null
     * @param state {@code closed}, {@code open} or {@code busy} (someone is using it) in a running raid; {@code closed} otherwise
     */
    public record RaidPoint(String kind, int x, int z, String place, boolean grown, boolean fits, String why, @Nullable RegionView.Location at, String state) {
    }

    /**
     * What is happening now.
     *
     * @param running     a battle or raid is on
     * @param secondsLeft its seconds left, 0 when none
     * @param startsIn    a raid is about to start: seconds until its raiders are brought in; -1 otherwise
     * @param autoStartIn an extraction arena with auto start: seconds to the next start; -1 otherwise
     * @param fighters    the fighters of the running battle (raiders too)
     * @param signedUp    who has signed up for the next raid
     * @param raiders     the running raid's raiders
     * @param extracting  who is extracting at a chest or leaving by a gateway now
     */
    public record Live(boolean running, int secondsLeft, int startsIn, int autoStartIn, List<Fighter> fighters, List<RegionView.Person> signedUp,
                       List<Raider> raiders, List<Extracting> extracting) {
    }

    /** A fighter: {@code in}, {@code died}, {@code out} (logged out), {@code late} (logged out and penalised if late) or {@code crashed}. */
    public record Fighter(UUID id, String name, String state) {
    }

    /**
     * A raider: {@code how} is {@code in}, {@code away} (logged out), {@code out} (got out alive), {@code died},
     * {@code missing} (the timer, or away too long), {@code crashed} or {@code stopped}; stacks got out of their allowance.
     */
    public record Raider(UUID id, String name, String how, int used, int slots) {
    }

    /** Someone extracting now: their name, {@code chest} or {@code gateway}, and its point number. */
    public record Extracting(String name, String kind, int number) {
    }

    /** A terrain profile (one file in {@code config/bsp_region_guard/arena_profiles/}): its id, name, and all its settings as that file's JSON. */
    public record Profile(String id, String name, String json) {
    }

    /** A loot tier (E6): its key, name, colour, whether it uses Lootr, its loot tables, and its guards' scale. */
    public record LootTier(String key, String name, int colour, boolean lootr, List<String> tables, double guardScale) {
    }

    /** A player's raid record on this server (12C), {@code lastRaid} in ms (0 for never). */
    public record RaidRecord(long raids, long gotOut, long extracted, long lost, long kills, long lastRaid) {
    }
}
