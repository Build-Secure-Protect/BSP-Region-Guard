package com.mrgregles.bsp_region_guard.gametest;

import net.minecraft.server.MinecraftServer;
import net.minecraftforge.eventbus.api.Event;

import java.util.UUID;

/**
 * For tests: an event with the getters of BSP-Core's {@code PlayerResetEvent$Forgotten}, which the BSP-Core jar Region Guard
 * builds against may not have, so {@code BspCore.listenForPlayerReset} can be tested by class name.
 */
public class FakeResetEvent extends Event {
    private final MinecraftServer server;
    private final UUID player;
    private final String name;
    private final long resetMs;
    private final boolean origin;

    public FakeResetEvent(MinecraftServer server, UUID player, String name, long resetMs, boolean origin) {
        this.server = server;
        this.player = player;
        this.name = name;
        this.resetMs = resetMs;
        this.origin = origin;
    }

    public MinecraftServer getServer() {
        return server;
    }

    public UUID getPlayer() {
        return player;
    }

    public String getName() {
        return name;
    }

    public long getResetMs() {
        return resetMs;
    }

    public boolean isOrigin() {
        return origin;
    }
}
