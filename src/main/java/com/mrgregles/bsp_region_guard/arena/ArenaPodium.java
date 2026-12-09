package com.mrgregles.bsp_region_guard.arena;

import com.mrgregles.bsp_region_guard.BSPRegionGuard;
import com.mrgregles.bsp_region_guard.command.RegionEdits;
import com.mrgregles.bsp_region_guard.flag.FlagLocation;
import com.mrgregles.bsp_region_guard.protection.MovementTracker;
import com.mrgregles.bsp_region_guard.region.Region;
import com.mrgregles.bsp_region_guard.region.RegionStore;
import com.mrgregles.bsp_region_guard.region.RegionType;
import com.mrgregles.bsp_region_guard.storage.RegionMirror;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * The end of a battle with winners (D263 to D266, D281): places, the podium spots and the winners' line, on this
 * server or the whole network.
 */
public final class ArenaPodium {
    /** Type data keys: the podium spots (1 to 3) and where the winners' line goes. */
    public static final String SPOT = "arenaPodium", ANNOUNCE = "arenaAnnounce";
    /** The shared storage message that carries a winners' line to the other servers. */
    public static final String KIND_WINNERS = "arena-winners";
    private static final String[] PLACE = {"1st", "2nd", "3rd"};

    public enum Announce {
        OFF, SERVER, NETWORK;

        public String key() {
            return name().toLowerCase(Locale.ROOT);
        }

        @Nullable
        public static Announce byKey(String key) {
            for (Announce a : values()) {
                if (a.key().equalsIgnoreCase(key.trim()) || key.trim().equalsIgnoreCase("this_server") && a == SERVER || key.trim().equalsIgnoreCase("whole_network") && a == NETWORK) {
                    return a;
                }
            }
            return null;
        }
    }

    private ArenaPodium() {
    }

    @Nullable
    public static FlagLocation spot(Region r, int place) {
        String key = SPOT + place;
        return r.typeData().contains(key) ? FlagLocation.load(r.typeData().getCompound(key)) : null;
    }

    /** THIS SERVER unless set (D266). */
    public static Announce announce(Region r) {
        Announce a = Announce.byKey(r.typeData().getString(ANNOUNCE));
        return a == null ? Announce.SERVER : a;
    }

    /** Whether a winners' line can reach the other servers: shared storage is on (D281). */
    public static boolean networkOn() {
        return RegionMirror.active() != null;
    }

    /** {@code /rg arena podium <arena> <1|2|3> [clear]} and SET HERE / CLEAR. */
    public static RegionEdits.Result setSpot(RegionStore store, Region r, int place, @Nullable FlagLocation spot) {
        if (r.type() != RegionType.ARENA) {
            return new RegionEdits.Result(false, r.id() + " is not an arena.");
        }
        if (place < 1 || place > 3) {
            return new RegionEdits.Result(false, "Podium places are 1, 2 and 3.");
        }
        if (spot == null) {
            r.typeData().remove(SPOT + place);
            store.touch(r);
            return new RegionEdits.Result(true, PLACE[place - 1] + " place spot of " + r.id() + " cleared.");
        }
        r.typeData().put(SPOT + place, spot.save());
        store.touch(r);
        return new RegionEdits.Result(true, PLACE[place - 1] + " place spot of " + r.id() + " set to " + Math.round(spot.x()) + " " + Math.round(spot.y()) + " "
                + Math.round(spot.z()) + ".");
    }

    /** GO on a podium row: the admin to that spot. */
    public static RegionEdits.Result goTo(ServerPlayer admin, Region r, int place) {
        FlagLocation s = place >= 1 && place <= 3 ? spot(r, place) : null;
        ServerLevel dest = s == null ? null : admin.server.getLevel(s.dimension());
        if (dest == null) {
            return new RegionEdits.Result(false, "No " + (place >= 1 && place <= 3 ? PLACE[place - 1] : "such") + " place spot on this server.");
        }
        admin.teleportTo(dest, s.x(), s.y(), s.z(), s.yaw(), s.pitch());
        return new RegionEdits.Result(true, "At the " + PLACE[place - 1] + " place spot of " + r.id() + ".");
    }

    /** {@code /rg arena announce <arena> off|server|network}. */
    public static RegionEdits.Result setAnnounce(RegionStore store, Region r, String value) {
        if (r.type() != RegionType.ARENA) {
            return new RegionEdits.Result(false, r.id() + " is not an arena.");
        }
        Announce a = Announce.byKey(value);
        if (a == null) {
            return new RegionEdits.Result(false, "Announce: off, server or network.");
        }
        r.typeData().putString(ANNOUNCE, a.key());
        store.touch(r);
        String warn = a == Announce.NETWORK && !networkOn() ? " Shared storage is off here, so it goes to this server only until it is on." : "";
        return new RegionEdits.Result(true, "Winners of " + r.id() + " are announced " + switch (a) {
            case OFF -> "nowhere.";
            case SERVER -> "on this server.";
            case NETWORK -> "on the whole network.";
        } + warn);
    }

    /**
     * The places (D264): fighters still alive first, by PvP kills in the battle and then health left; then the dead,
     * the last to die first. Logged-out fighters count as alive with no health.
     */
    public static List<UUID> places(MinecraftServer server, Arenas.Battle b) {
        List<UUID> alive = new ArrayList<>();
        for (UUID u : b.fighters()) {
            if (!b.dead().contains(u)) {
                alive.add(u);
            }
        }
        alive.sort(Comparator.<UUID>comparingInt(u -> -b.kills(u)).thenComparing(u -> {
            ServerPlayer p = Arenas.online(server, u);
            return p == null ? 0f : -p.getHealth();
        }));
        List<UUID> out = new ArrayList<>(alive);
        List<UUID> deaths = new ArrayList<>(b.deathOrder());
        java.util.Collections.reverse(deaths);
        for (UUID u : deaths) {
            if (!out.contains(u)) {
                out.add(u);
            }
        }
        return out;
    }

    /** A battle ended with winners (timer or last one standing, D263): podium, titles and the winners' line. */
    static void crown(ServerLevel level, Region r, Arenas.Battle b) {
        MinecraftServer server = level.getServer();
        List<UUID> order = places(server, b);
        if (order.isEmpty()) {
            return;
        }
        List<String> names = new ArrayList<>();
        for (int i = 0; i < order.size() && i < 3; i++) {
            UUID u = order.get(i);
            ServerPlayer p = Arenas.online(server, u);
            names.add(p != null ? p.getGameProfile().getName() : Arenas.nameOf(server, u));
            if (p == null) {
                continue;
            }
            FlagLocation s = spot(r, i + 1);
            ServerLevel dest = s == null ? null : server.getLevel(s.dimension());
            if (dest != null && p.isAlive()) { // D265: to the podium; a spot not set is skipped
                p.teleportTo(dest, s.x(), s.y(), s.z(), s.yaw(), s.pitch());
                MovementTracker.resetTracking(p);
            }
            p.connection.send(new ClientboundSetTitlesAnimationPacket(5, 60, 15));
            p.connection.send(new ClientboundSetSubtitleTextPacket(Component.literal(r.name())));
            p.connection.send(new ClientboundSetTitleTextPacket(Component.literal(PLACE[i].toUpperCase(Locale.ROOT) + " PLACE")));
        }
        String line = names.get(0) + " won the battle in " + r.name() + (names.size() > 1 ? " (2nd: " + names.get(1) + (names.size() > 2 ? ", 3rd: " + names.get(2) : "") + ")" : "") + ".";
        BSPRegionGuard.LOGGER.info("Arena {}: {}", r.id(), line);
        Announce a = announce(r);
        if (a == Announce.OFF) {
            return;
        }
        server.getPlayerList().broadcastSystemMessage(Component.literal(line), false);
        RegionMirror mirror = RegionMirror.active();
        if (a == Announce.NETWORK && mirror != null) {
            mirror.publish(KIND_WINNERS, r.dimension().location().toString(), r.id(), line); // D281
        }
    }

    /** Another server's winners' line (D281): to every player here. */
    public static void onRemoteMessage(com.mrgregles.bsp_region_guard.api.event.RemoteMessageEvent event) {
        if (!KIND_WINNERS.equals(event.kind())) {
            return;
        }
        MinecraftServer server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server != null && !event.payload().isBlank()) {
            String line = event.payload().length() > 256 ? event.payload().substring(0, 256) : event.payload();
            server.execute(() -> server.getPlayerList().broadcastSystemMessage(Component.literal(line), false));
        }
    }
}
