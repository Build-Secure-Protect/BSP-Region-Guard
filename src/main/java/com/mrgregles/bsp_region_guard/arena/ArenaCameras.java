package com.mrgregles.bsp_region_guard.arena;

import com.mrgregles.bsp_region_guard.command.RegionEdits;
import com.mrgregles.bsp_region_guard.flag.FlagLocation;
import com.mrgregles.bsp_region_guard.region.Region;
import com.mrgregles.bsp_region_guard.region.RegionStore;
import com.mrgregles.bsp_region_guard.region.RegionType;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * An arena's cameras (D270, D302): up to eight spots with a facing, placed where the admin stands and looks. Kept in
 * the arena's type data as {@code arenaCameras}, a list of {@code {name, spot}}. Players watch through them at an
 * Arena Viewer or a viewing sign ({@link ArenaWatch}).
 */
public final class ArenaCameras {
    public static final String CAMERAS = "arenaCameras";
    public static final int MAX = 8, MAX_NAME = 24;
    /** How far outside the arena's box a camera may stand (D308). */
    public static final int REACH = 64;

    public record Camera(String name, FlagLocation spot) {
        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putString("name", name);
            t.put("spot", spot.save());
            return t;
        }

        /** "south", "north-west", "down": the way the camera looks, as players read it. */
        public String facing() {
            return ArenaCameras.facing(spot.yaw(), spot.pitch());
        }

        public String where() {
            return Math.round(Math.floor(spot.x())) + " " + Math.round(Math.floor(spot.y())) + " " + Math.round(Math.floor(spot.z()));
        }
    }

    private ArenaCameras() {
    }

    public static List<Camera> list(Region r) {
        List<Camera> out = new ArrayList<>();
        ListTag list = r.typeData().getList(CAMERAS, Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag t = list.getCompound(i);
            if (t.contains("spot")) {
                out.add(new Camera(t.getString("name"), FlagLocation.load(t.getCompound("spot"))));
            }
        }
        return out;
    }

    private static void save(RegionStore store, Region r, List<Camera> cams) {
        ListTag list = new ListTag();
        for (Camera c : cams) {
            list.add(c.save());
        }
        if (list.isEmpty()) {
            r.typeData().remove(CAMERAS);
        } else {
            r.typeData().put(CAMERAS, list);
        }
        store.touch(r);
    }

    /** "south", "north-east" ... from a yaw; "down" or "up" when the camera looks steeply. */
    public static String facing(float yaw, float pitch) {
        if (pitch >= 60) {
            return "down";
        }
        if (pitch <= -60) {
            return "up";
        }
        String[] eight = {"south", "south-west", "west", "north-west", "north", "north-east", "east", "south-east"};
        int i = Math.floorMod(Math.round(Mth.wrapDegrees(yaw) / 45f), 8);
        return eight[i];
    }

    /** Why a camera may not stand at {@code spot} for this arena (another world, too far), or null. */
    @Nullable
    public static String spotProblem(Region r, FlagLocation spot) {
        if (!spot.dimension().equals(r.dimension())) {
            return "Cameras stand in the arena's own world.";
        }
        if (!r.hasCorners()) {
            return r.id() + " has no corners yet.";
        }
        var b = r.bounds();
        double dx = Math.max(0, Math.max(b.minX() - spot.x(), spot.x() - (b.maxX() + 1)));
        double dy = Math.max(0, Math.max(b.minY() - spot.y(), spot.y() - (b.maxY() + 1)));
        double dz = Math.max(0, Math.max(b.minZ() - spot.z(), spot.z() - (b.maxZ() + 1)));
        if (dx > REACH || dy > REACH || dz > REACH) {
            return "That is too far from " + r.name() + ": cameras stand at most " + REACH + " blocks outside it.";
        }
        return null;
    }

    /** Why a camera name can't be used: empty is fine (the next "Camera N"). */
    @Nullable
    static String nameProblem(String name) {
        if (name.length() > MAX_NAME) {
            return "Camera names have at most " + MAX_NAME + " characters.";
        }
        if (!name.isEmpty() && name.chars().allMatch(Character::isDigit)) {
            return "A camera name needs a letter: plain numbers pick cameras by number.";
        }
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (!(Character.isLetterOrDigit(c) || c == ' ' || c == '_' || c == '-' || c == '\'')) {
                return "Camera names use letters, digits, spaces, _ and -.";
            }
        }
        return null;
    }

    /** The first free "Camera N" (D302). */
    static String nextName(List<Camera> cams) {
        for (int n = 1; ; n++) {
            String name = "Camera " + n;
            if (find(cams, name) < 0) {
                return name;
            }
        }
    }

    /** The index of a camera by name (any capitals) or by its number from 1; -1 when none. */
    public static int find(List<Camera> cams, String nameOrNumber) {
        String s = nameOrNumber.trim();
        for (int i = 0; i < cams.size(); i++) {
            if (cams.get(i).name().equalsIgnoreCase(s)) {
                return i;
            }
        }
        try {
            int n = Integer.parseInt(s);
            return n >= 1 && n <= cams.size() ? n - 1 : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static RegionEdits.Result notArena(Region r) {
        return r.type() != RegionType.ARENA ? new RegionEdits.Result(false, r.id() + " is not an arena.") : null;
    }

    /** {@code /rg arena camera add <arena> [name]} and ADD HERE: a camera where the admin stands, facing where they look. */
    public static RegionEdits.Result add(ServerLevel level, RegionStore store, Region r, FlagLocation spot, @Nullable String name) {
        RegionEdits.Result no = notArena(r);
        if (no != null) {
            return no;
        }
        List<Camera> cams = list(r);
        if (cams.size() >= MAX) {
            return new RegionEdits.Result(false, r.name() + " has " + MAX + " cameras already. Delete one first.");
        }
        String problem = spotProblem(r, spot);
        if (problem != null) {
            return new RegionEdits.Result(false, problem);
        }
        String n = name == null ? "" : name.trim();
        problem = nameProblem(n);
        if (problem != null) {
            return new RegionEdits.Result(false, problem);
        }
        if (n.isEmpty()) {
            n = nextName(cams);
        } else {
            String taken = n;
            if (cams.stream().anyMatch(c -> c.name().equalsIgnoreCase(taken))) {
                return new RegionEdits.Result(false, r.name() + " already has a camera called " + n + ".");
            }
        }
        Camera c = new Camera(n, spot);
        cams.add(c);
        save(store, r, cams);
        ArenaViewers.refreshSigns(level, r);
        return new RegionEdits.Result(true, "Camera \"" + n + "\" added to " + r.name() + " at " + c.where() + ", looking " + c.facing() + " (" + cams.size() + " of " + MAX + ").");
    }

    /** DEL and {@code /rg arena camera del <arena> <camera>}. Players watching it move to another camera or leave. */
    public static RegionEdits.Result delete(ServerLevel level, RegionStore store, Region r, String which) {
        RegionEdits.Result no = notArena(r);
        if (no != null) {
            return no;
        }
        List<Camera> cams = list(r);
        int i = find(cams, which);
        if (i < 0) {
            return new RegionEdits.Result(false, r.name() + " has no camera " + which + ".");
        }
        Camera gone = cams.remove(i);
        save(store, r, cams);
        ArenaViewers.refreshSigns(level, r);
        ArenaWatch.camerasChanged(level.getServer(), r, i);
        return new RegionEdits.Result(true, "Camera \"" + gone.name() + "\" deleted from " + r.name() + ".");
    }

    /** RENAME on the CAMERAS page and {@code /rg arena camera rename <arena> <camera> <name>}. */
    public static RegionEdits.Result rename(RegionStore store, Region r, String which, String name) {
        RegionEdits.Result no = notArena(r);
        if (no != null) {
            return no;
        }
        List<Camera> cams = list(r);
        int i = find(cams, which);
        if (i < 0) {
            return new RegionEdits.Result(false, r.name() + " has no camera " + which + ".");
        }
        String n = name.trim();
        String problem = n.isEmpty() ? "Give the camera a name." : nameProblem(n);
        if (problem != null) {
            return new RegionEdits.Result(false, problem);
        }
        for (int k = 0; k < cams.size(); k++) {
            if (k != i && cams.get(k).name().equalsIgnoreCase(n)) {
                return new RegionEdits.Result(false, r.name() + " already has a camera called " + n + ".");
            }
        }
        String old = cams.get(i).name();
        cams.set(i, new Camera(n, cams.get(i).spot()));
        save(store, r, cams);
        return new RegionEdits.Result(true, "Camera \"" + old + "\" of " + r.name() + " is now \"" + n + "\".");
    }

    /** GO on a camera row: the admin to the camera's spot, looking its way. */
    public static RegionEdits.Result goTo(ServerPlayer admin, Region r, String which) {
        List<Camera> cams = list(r);
        int i = find(cams, which);
        if (i < 0) {
            return new RegionEdits.Result(false, r.name() + " has no camera " + which + ".");
        }
        FlagLocation s = cams.get(i).spot();
        ServerLevel dest = admin.server.getLevel(s.dimension());
        if (dest == null) {
            return new RegionEdits.Result(false, "That camera's world isn't on this server.");
        }
        admin.teleportTo(dest, s.x(), s.y(), s.z(), s.yaw(), s.pitch());
        return new RegionEdits.Result(true, "At camera \"" + cams.get(i).name() + "\" of " + r.name() + ".");
    }

    /** One line per camera for {@code /rg arena camera list}. */
    public static String describe(Region r) {
        List<Camera> cams = list(r);
        if (cams.isEmpty()) {
            return r.name() + " has no cameras yet: stand and look, then /rg arena camera add " + r.id() + ".";
        }
        StringBuilder sb = new StringBuilder(r.name() + ": " + cams.size() + (cams.size() == 1 ? " camera" : " cameras"));
        for (int i = 0; i < cams.size(); i++) {
            Camera c = cams.get(i);
            sb.append("\n  ").append(i + 1).append(". ").append(c.name()).append(" at ").append(c.where()).append(", looking ").append(c.facing());
        }
        return sb.toString();
    }

    /** "N cameras" as the sign and the map say it. */
    public static String count(int n) {
        return n == 1 ? "1 camera" : n + " cameras";
    }
}
