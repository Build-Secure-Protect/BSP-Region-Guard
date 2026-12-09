package com.mrgregles.bsp_region_guard.api.event;

import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraftforge.eventbus.api.Event;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * PvP arena and extraction raid events on the Forge bus (API 12, X5, D414), for Server Utilities' staff panel. Listen
 * to one kind ({@code ArenaEvent.Started}, ...) or to {@code ArenaEvent} for all. Fired by Region Guard on the server
 * thread after the change happened; none is cancellable.
 */
public abstract class ArenaEvent extends Event {
    private final ServerLevel level;
    private final String arenaId;
    private final String arenaName;
    private final boolean raid;

    protected ArenaEvent(ServerLevel level, String arenaId, String arenaName, boolean raid) {
        this.level = level;
        this.arenaId = arenaId;
        this.arenaName = arenaName;
        this.raid = raid;
    }

    public ServerLevel level() {
        return level;
    }

    public ResourceKey<Level> dimension() {
        return level.dimension();
    }

    /** The arena's region id. */
    public String arenaId() {
        return arenaId;
    }

    /** The name players see. */
    public String arenaName() {
        return arenaName;
    }

    /** True in an extraction arena (a raid), false for a PvP battle. */
    public boolean raid() {
        return raid;
    }

    /** A battle or raid started: its fighters (a raid's raiders, brought in) and its length. */
    public static class Started extends ArenaEvent {
        private final Set<UUID> fighters;
        private final int seconds;

        public Started(ServerLevel level, String arenaId, String arenaName, boolean raid, Set<UUID> fighters, int seconds) {
            super(level, arenaId, arenaName, raid);
            this.fighters = Set.copyOf(fighters);
            this.seconds = seconds;
        }

        public Set<UUID> fighters() {
            return fighters;
        }

        public int seconds() {
            return seconds;
        }
    }

    /** A battle or raid ended. */
    public static class Ended extends ArenaEvent {
        /** Why: the timer, one fighter left (PvP), nobody left inside (raids), STOP, the server stopping, the arena removed. */
        public enum Reason { TIMER, LAST_STANDING, NOBODY_LEFT, STOPPED, SERVER_STOP, ARENA_GONE }

        private final Reason reason;
        private final List<UUID> places;

        public Ended(ServerLevel level, String arenaId, String arenaName, boolean raid, Reason reason, List<UUID> places) {
            super(level, arenaId, arenaName, raid);
            this.reason = reason;
            this.places = List.copyOf(places);
        }

        public Reason reason() {
            return reason;
        }

        /** A PvP battle's places, first first (up to three); empty for raids, STOP and the rest (D263, D294). */
        public List<UUID> places() {
            return places;
        }
    }

    /** A fighter or raider died in the battle. */
    public static class Death extends ArenaEvent {
        private final UUID player;
        private final String playerName;
        @Nullable
        private final UUID killer;

        public Death(ServerLevel level, String arenaId, String arenaName, boolean raid, UUID player, String playerName, @Nullable UUID killer) {
            super(level, arenaId, arenaName, raid);
            this.player = player;
            this.playerName = playerName;
            this.killer = killer;
        }

        public UUID player() {
            return player;
        }

        public String playerName() {
            return playerName;
        }

        /** The player who killed them, or null (a mob, a fall, ...). */
        @Nullable
        public UUID killer() {
            return killer;
        }
    }

    /** A player signed up for the next raid, or came off the list. */
    public static class SignUp extends ArenaEvent {
        /** SIGNED_UP; CANCELLED (by them or an admin); LEFT_SERVER (D386). */
        public enum Change { SIGNED_UP, CANCELLED, LEFT_SERVER }

        private final UUID player;
        private final String playerName;
        private final Change change;
        private final int signedUp;

        public SignUp(ServerLevel level, String arenaId, String arenaName, UUID player, String playerName, Change change, int signedUp) {
            super(level, arenaId, arenaName, true);
            this.player = player;
            this.playerName = playerName;
            this.change = change;
            this.signedUp = signedUp;
        }

        public UUID player() {
            return player;
        }

        public String playerName() {
            return playerName;
        }

        public Change change() {
            return change;
        }

        /** How many are signed up now. */
        public int signedUp() {
            return signedUp;
        }
    }

    /** A raider's stacks reached their stash from an Extraction Chest (after the 10-second countdown). */
    public static class Extracted extends ArenaEvent {
        private final UUID player;
        private final String playerName;
        private final int stacks;
        private final int used;
        private final int slots;
        private final int point;

        public Extracted(ServerLevel level, String arenaId, String arenaName, UUID player, String playerName, int stacks, int used, int slots, int point) {
            super(level, arenaId, arenaName, true);
            this.player = player;
            this.playerName = playerName;
            this.stacks = stacks;
            this.used = used;
            this.slots = slots;
            this.point = point;
        }

        public UUID player() {
            return player;
        }

        public String playerName() {
            return playerName;
        }

        /** Stacks this time. */
        public int stacks() {
            return stacks;
        }

        /** Stacks of their allowance used so far, this time included. */
        public int used() {
            return used;
        }

        /** Their whole allowance (13, or their pack's). */
        public int slots() {
            return slots;
        }

        /** The chest's raid point number, from 1 (0 when unknown). */
        public int point() {
            return point;
        }
    }

    /** A raider's raid is over for them. */
    public static class Exit extends ArenaEvent {
        /**
         * GATEWAY and DOOR: got out alive; DIED; MISSING: the timer ran out on them, or they were away too long; CRASHED: away
         * too long but marked crashed (found loot kept); STOPPED: STOP, a server stop or the arena removed.
         */
        public enum How { GATEWAY, DOOR, DIED, MISSING, CRASHED, STOPPED }

        private final UUID player;
        private final String playerName;
        private final How how;
        private final int kept;
        private final int lost;

        public Exit(ServerLevel level, String arenaId, String arenaName, UUID player, String playerName, How how, int kept, int lost) {
            super(level, arenaId, arenaName, true);
            this.player = player;
            this.playerName = playerName;
            this.how = how;
            this.kept = kept;
            this.lost = lost;
        }

        public UUID player() {
            return player;
        }

        public String playerName() {
            return playerName;
        }

        public How how() {
            return how;
        }

        /** Stacks that went to the stash on the way out (not counting earlier chest extractions). */
        public int kept() {
            return kept;
        }

        /** Stacks lost on the way out (kit items, keys, over the allowance, or everything). */
        public int lost() {
            return lost;
        }
    }

    /**
     * An announcement went out from this server (API 13, D473 to D475): {@code stage} the minutes left as a number
     * (normally 30, 10, 5 or 1; fewer for a start added late), {@code now} (started) or {@code skip} (didn't start); the start time (ms, 0 for a skip);
     * the reach ({@code server} or {@code network}); and the line players read.
     */
    public static class Announced extends ArenaEvent {
        private final String stage, reach, text;
        private final long startMillis;

        public Announced(ServerLevel level, String arenaId, String arenaName, boolean raid, String stage, long startMillis, String reach, String text) {
            super(level, arenaId, arenaName, raid);
            this.stage = stage;
            this.startMillis = startMillis;
            this.reach = reach;
            this.text = text;
        }

        public String stage() {
            return stage;
        }

        public long startMillis() {
            return startMillis;
        }

        public String reach() {
            return reach;
        }

        public String text() {
            return text;
        }
    }
}
