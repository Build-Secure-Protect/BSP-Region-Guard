package com.mrgregles.bsp_region_guard.arena;

import com.mrgregles.bsp_region_guard.network.RaidHudPacket;
import com.mrgregles.bsp_region_guard.network.RegionNetwork;
import com.mrgregles.bsp_region_guard.region.Region;
import com.mrgregles.bsp_region_guard.region.RegionStore;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * The raiders' compass strip (14B, X4): once a second each raider in a running raid gets the raid's time, their stacks out
 * and the open Extraction Chests and gateways (never secret doors, D410). A raider who is out gets one last "off".
 */
public final class RaidHud {
    private static final Set<UUID> SHOWN = new HashSet<>();

    private RaidHud() {
    }

    /** What a raider's strip shows now (public for tests); {@link RaidHudPacket#OFF} when they aren't in a running raid. */
    public static RaidHudPacket of(MinecraftServer server, UUID player) {
        Raids.Raider rd = Raids.raider(player);
        if (rd == null || rd.done() || rd.away()) {
            return RaidHudPacket.OFF;
        }
        ServerLevel level = server.getLevel(rd.dimension);
        Region r = level == null ? null : RegionStore.get(level).get(rd.arena());
        if (r == null || !Arenas.running(r)) {
            return RaidHudPacket.OFF;
        }
        List<RaidHudPacket.Point> points = new ArrayList<>();
        for (Extraction.Opening o : Extraction.openings(r)) {
            if (o.isOpen() && !o.at().kind().equals("door")) {
                points.add(new RaidHudPacket.Point(o.at().kind(), o.at().point() + 1, o.at().pos().getX(), o.at().pos().getY(), o.at().pos().getZ(),
                        Extraction.busy(r, o)));
            }
        }
        int left = 0;
        for (Raids.Raider other : Raids.raidersOf(r)) {
            if (!other.done()) {
                left++;
            }
        }
        return new RaidHudPacket(true, Arenas.secondsLeft(server, r), rd.used(), rd.slots(), left, points);
    }

    /** Once a second, from {@link Raids#tick}. */
    static void tick(MinecraftServer server) {
        Set<UUID> now = new HashSet<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            RaidHudPacket m = of(server, p.getUUID());
            if (m.on()) {
                now.add(p.getUUID());
                RegionNetwork.sendTo(p, m);
            } else if (SHOWN.contains(p.getUUID())) {
                RegionNetwork.sendTo(p, RaidHudPacket.OFF);
            }
        }
        SHOWN.clear();
        SHOWN.addAll(now);
    }

    static void clear() {
        SHOWN.clear();
    }
}
