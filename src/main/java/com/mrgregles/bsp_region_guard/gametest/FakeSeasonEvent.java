package com.mrgregles.bsp_region_guard.gametest;

import net.minecraft.server.MinecraftServer;
import net.minecraftforge.eventbus.api.Event;

/**
 * For tests: an event with the getters of BSP-Core's {@code SeasonEvent$Ended} as it is from the season reset on, which the
 * BSP-Core jar Region Guard builds against may not have, so {@code BspCore.listenForSeasonEnd} can be tested by class name.
 * {@link Old} is the event as older BSP-Core jars have it, without {@code isSeasonReset} and {@code isOrigin}.
 */
public class FakeSeasonEvent extends Event {
    private final MinecraftServer server;
    private final int endedNumber;
    private final boolean seasonReset;
    private final boolean origin;

    public FakeSeasonEvent(MinecraftServer server, int endedNumber, boolean seasonReset, boolean origin) {
        this.server = server;
        this.endedNumber = endedNumber;
        this.seasonReset = seasonReset;
        this.origin = origin;
    }

    public MinecraftServer getServer() {
        return server;
    }

    public int getEndedNumber() {
        return endedNumber;
    }

    public boolean isSeasonReset() {
        return seasonReset;
    }

    public boolean isOrigin() {
        return origin;
    }

    /**
     * Its own class name for the test that registers the real handler, so it never shares a listener with the recording test
     * (which posts season resets). Only ever posted with {@code seasonReset} false.
     */
    public static class Plain extends FakeSeasonEvent {
        public Plain(MinecraftServer server, int endedNumber) {
            super(server, endedNumber, false, true);
        }
    }

    /** {@link Old} under its own class name, for the same reason as {@link Plain}. */
    public static class OldPlain extends Old {
        public OldPlain(MinecraftServer server, int endedNumber) {
            super(server, endedNumber);
        }
    }

    /** The season-end event of a BSP-Core from before the season reset. */
    public static class Old extends Event {
        private final MinecraftServer server;
        private final int endedNumber;

        public Old(MinecraftServer server, int endedNumber) {
            this.server = server;
            this.endedNumber = endedNumber;
        }

        public MinecraftServer getServer() {
            return server;
        }

        public int getEndedNumber() {
            return endedNumber;
        }
    }
}
