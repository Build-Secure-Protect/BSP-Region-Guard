package com.mrgregles.bsp_region_guard.arena;

import com.mrgregles.bsp_region_guard.api.Cuboid;
import com.mrgregles.bsp_region_guard.command.RegionEdits;
import com.mrgregles.bsp_region_guard.network.RegionNetwork;
import com.mrgregles.bsp_region_guard.network.SkyTimersPacket;
import com.mrgregles.bsp_region_guard.region.Region;
import com.mrgregles.bsp_region_guard.region.RegionStore;
import com.mrgregles.bsp_region_guard.region.RegionType;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The timer in the sky (D267, D268, D282, D283): every player in the arena's world sees the battle clock above the
 * arena. This class keeps the arena's settings and tells the players' games what to draw; the drawing is the client's.
 */
public final class ArenaSky {
    /** Type data keys. */
    public static final String ON = "arenaSky", STYLE = "arenaSkyStyle", HEIGHT = "arenaSkyHeight", EAST = "arenaSkyEast", SOUTH = "arenaSkySouth",
            SIZE = "arenaSkySize";
    public static final int DEFAULT_HEIGHT = 8, MAX_OFFSET = 256;
    public static final double MIN_SIZE = 0.25, MAX_SIZE = 4;
    /** Seconds between refreshes while a battle runs, so every game's clock stays in step. */
    private static final int REFRESH_TICKS = 100;
    /** How long "BATTLE OVER" hangs there after a battle (mock-up default 4). */
    public static final int OVER_SECONDS = 5;

    public enum Style {
        BLOCKY, NEON, SCOREBOARD, MINIMAL;

        public String key() {
            return name().toLowerCase(Locale.ROOT);
        }

        @Nullable
        public static Style byKey(String key) {
            for (Style s : values()) {
                if (s.key().equalsIgnoreCase(key.trim())) {
                    return s;
                }
            }
            return null;
        }
    }

    private ArenaSky() {
    }

    public static boolean on(Region r) {
        return !r.typeData().contains(ON) || r.typeData().getBoolean(ON);
    }

    public static Style style(Region r) {
        Style s = Style.byKey(r.typeData().getString(STYLE));
        return s == null ? Style.BLOCKY : s;
    }

    public static int height(Region r) {
        return r.typeData().contains(HEIGHT) ? r.typeData().getInt(HEIGHT) : DEFAULT_HEIGHT;
    }

    public static int east(Region r) {
        return r.typeData().getInt(EAST);
    }

    public static int south(Region r) {
        return r.typeData().getInt(SOUTH);
    }

    public static double size(Region r) {
        double s = r.typeData().contains(SIZE) ? r.typeData().getDouble(SIZE) : 1;
        return Math.max(MIN_SIZE, Math.min(MAX_SIZE, s));
    }

    /** How tall the digits are, in blocks: a tenth of the arena's width, at least 4, times the size (mock-up default 2). */
    public static double blocksTall(Region r) {
        Cuboid b = r.bounds();
        double base = b == null ? 4 : Math.max(4, Math.max(b.sizeX(), b.sizeZ()) / 10.0);
        return base * size(r);
    }

    /**
     * {@code /rg arena sky <arena> ...} and the SKY TIMER card: {@code on}, {@code off}, {@code style <s>},
     * {@code height <n>}, {@code offset <east> <south>}, {@code size <x>}.
     */
    public static RegionEdits.Result set(RegionStore store, Region r, String setting) {
        if (r.type() != RegionType.ARENA) {
            return new RegionEdits.Result(false, r.id() + " is not an arena.");
        }
        String[] p = setting.trim().toLowerCase(Locale.ROOT).split("\\s+");
        String msg;
        try {
            switch (p[0]) {
                case "on", "off" -> {
                    r.typeData().putBoolean(ON, p[0].equals("on"));
                    msg = "The sky timer of " + r.id() + " is " + p[0] + ".";
                }
                case "style" -> {
                    Style s = p.length > 1 ? Style.byKey(p[1]) : null;
                    if (s == null) {
                        return new RegionEdits.Result(false, "Styles: blocky, neon, scoreboard, minimal.");
                    }
                    r.typeData().putString(STYLE, s.key());
                    msg = "The sky timer of " + r.id() + " is " + s.key() + ".";
                }
                case "height" -> {
                    int h = Integer.parseInt(p[1]);
                    if (h < 0 || h > MAX_OFFSET) {
                        return new RegionEdits.Result(false, "Height is 0 to " + MAX_OFFSET + " blocks above the arena's top.");
                    }
                    r.typeData().putInt(HEIGHT, h);
                    msg = "The sky timer of " + r.id() + " hangs " + h + " blocks above its top.";
                }
                case "offset" -> {
                    int e = Integer.parseInt(p[1]), s = Integer.parseInt(p[2]);
                    if (Math.abs(e) > MAX_OFFSET || Math.abs(s) > MAX_OFFSET) {
                        return new RegionEdits.Result(false, "Offsets are -" + MAX_OFFSET + " to " + MAX_OFFSET + " blocks.");
                    }
                    r.typeData().putInt(EAST, e);
                    r.typeData().putInt(SOUTH, s);
                    msg = "The sky timer of " + r.id() + " is " + e + " east and " + s + " south of the centre.";
                }
                case "size" -> {
                    double s = Double.parseDouble(p[1]);
                    if (s < MIN_SIZE || s > MAX_SIZE) {
                        return new RegionEdits.Result(false, "Size is " + MIN_SIZE + " to " + MAX_SIZE + ".");
                    }
                    r.typeData().putDouble(SIZE, s);
                    msg = "The sky timer of " + r.id() + " is size " + s + ".";
                }
                default -> {
                    return new RegionEdits.Result(false, "Sky timer: on, off, style <s>, height <n>, offset <east> <south>, size <x>.");
                }
            }
        } catch (NumberFormatException | ArrayIndexOutOfBoundsException e) {
            return new RegionEdits.Result(false, "Sky timer: on, off, style <s>, height <n>, offset <east> <south>, size <x>.");
        }
        store.touch(r);
        sendSoon(r);
        return new RegionEdits.Result(true, msg);
    }

    // ------------------------------------------------------------------ what the players' games draw

    private static boolean dirty;

    /** Something changed: everyone gets the timers at the end of this tick. */
    static void sendSoon(@Nullable Region ignored) {
        dirty = true;
    }

    /** The timers of one world: every arena with a battle (or one just over) and its sky timer on. */
    public static List<SkyTimersPacket.Timer> timers(ServerLevel level) {
        List<SkyTimersPacket.Timer> out = new ArrayList<>();
        MinecraftServer server = level.getServer();
        for (Region r : RegionStore.get(level).all()) {
            if (r.type() != RegionType.ARENA || !r.hasCorners() || !on(r)) {
                continue;
            }
            Arenas.Battle b = Arenas.battle(r);
            int over = Arenas.secondsSinceEnd(server, r);
            if (b == null && (over < 0 || over > OVER_SECONDS)) {
                continue;
            }
            Cuboid box = r.bounds();
            double x = (box.minX() + box.maxX() + 1) / 2.0 + east(r), z = (box.minZ() + box.maxZ() + 1) / 2.0 + south(r);
            double y = box.maxY() + 1 + height(r);
            out.add(new SkyTimersPacket.Timer(r.id(), r.name(), x, y, z, (float) blocksTall(r), style(r).key(),
                    b == null ? 0 : Arenas.secondsLeft(server, r), b == null ? 0 : b.length(), b == null ? 0 : b.alive(), b == null ? 0 : b.fighters().size(),
                    b == null));
        }
        return out;
    }

    public static void send(ServerPlayer p) {
        RegionNetwork.sendTo(p, new SkyTimersPacket(p.serverLevel().dimension().location(), timers(p.serverLevel())));
    }

    private static void sendAll(MinecraftServer server) {
        for (ServerLevel level : server.getAllLevels()) {
            if (level.players().isEmpty()) {
                continue;
            }
            SkyTimersPacket msg = new SkyTimersPacket(level.dimension().location(), timers(level));
            for (ServerPlayer p : level.players()) {
                RegionNetwork.sendTo(p, msg);
            }
        }
    }

    /** At the end of a tick: after a change, and every 5 seconds while a battle runs or "BATTLE OVER" shows. */
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        MinecraftServer server = event.getServer();
        if (dirty || server.getTickCount() % REFRESH_TICKS == 0 && Arenas.anyShowing(server)) {
            dirty = false;
            sendAll(server);
        }
    }

    public static void onLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            send(p);
        }
    }

    public static void onChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            send(p);
        }
    }
}
