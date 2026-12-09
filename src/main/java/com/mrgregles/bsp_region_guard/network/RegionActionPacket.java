package com.mrgregles.bsp_region_guard.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * Client to server: one edit or request from the screen. The server checks that the sender is an admin, applies it,
 * and answers with a fresh list and detail. Arguments are plain text, parsed by the same code the commands use.
 */
public record RegionActionPacket(String action, String regionId, String a, String b) {
    public static final String LIST = "list", SELECT = "select", FLAG = "flag", ADD_OWNER = "add-owner", REMOVE_OWNER = "remove-owner",
            ADD_MEMBER = "add-member", REMOVE_MEMBER = "remove-member", ADD_RANK = "add-rank", REMOVE_RANK = "remove-rank",
            PRIORITY = "priority", PARENT = "parent", TYPE = "type", RENAME = "rename", DELETE = "delete", CREATE = "create",
            REDEFINE = "redefine", TELEPORT = "teleport", WAND = "wand", SELECT_BOUNDS = "select-bounds", SET_DATA = "set-data",
            MINE_CREATE = "mine-create", MINE_ADD = "mine-add", MINE_INTERVAL = "mine-interval", MINE_SPAWN = "mine-spawn", MINE_SHELL = "mine-shell", MINE_RESET = "mine-reset",
            MINE_BACKWARP = "mine-backwarp",
            // PvP arenas (D245: every arena command has a control): START a = time ("" for the arena's last), PVP a = on|off,
            // EXIT a = set|clear|go, SHAPE a = box|circle|hexagon, HEIGHT a = "bottom top"
            ARENA_MAKE = "arena-make", ARENA_START = "arena-start", ARENA_STOP = "arena-stop", ARENA_PVP = "arena-pvp", ARENA_EXIT = "arena-exit",
            ARENA_SHAPE = "arena-shape", ARENA_HEIGHT = "arena-height",
            // combat logging (D242 to D245): COMBATLOG a = on|off, LOGINTIME a = time, CRASHED a = player name
            ARENA_COMBATLOG = "arena-combatlog", ARENA_LOGINTIME = "arena-logintime", ARENA_CRASHED = "arena-crashed",
            // terrain (D224): REGEN a = profile ("" for the next), PICK a = rotate|random, USE a = profile, b = on|off
            ARENA_REGEN = "arena-regen", ARENA_PICK = "arena-pick", ARENA_USE = "arena-use",
            // the profile screen (D262): PROFILES opens it (a = "open"); NEW a = name; COPY a = from, b = name; DELETE a = profile;
            // SET a = profile, b = setting as /rg arena profile set takes it
            ARENA_PROFILES = "arena-profiles", ARENA_PROFILE_NEW = "arena-profile-new", ARENA_PROFILE_COPY = "arena-profile-copy",
            ARENA_PROFILE_DELETE = "arena-profile-delete", ARENA_PROFILE_SET = "arena-profile-set",
            // podium (D265, D266): PODIUM a = "1 set|go|clear"; ANNOUNCE a = off|server|network
            ARENA_PODIUM = "arena-podium", ARENA_ANNOUNCE = "arena-announce",
            // the sky timer (E2): SKY a = on | off | style <s> | height <n> | offset <east> <south> | size <x>
            ARENA_SKY = "arena-sky",
            // extraction (X4, 13C): MODE a = pvp|extraction; RAID a = "setting value" as /rg arena raid <id> set takes it
            ARENA_MODE = "arena-mode", ARENA_RAID = "arena-raid",
            // schedules (D470 to D479): SCHEDULE a = "add HH:MM [days] [length]" | "edit n HH:MM days length" | "del n" | "cell day HH:MM" | "celllen day HH:MM length" | "warn 30,10,5,1,now" | "reach off|server|network" | "min n"
            ARENA_SCHEDULE = "arena-schedule",
            // cameras (E3, D270, D286): CAMERA a = "add [name]" | "del <n>" | "go <n>" | "rename <n>" with b = the new name (n counts from 1);
            // SIGN links the sign the admin looks at
            ARENA_CAMERA = "arena-camera", ARENA_SIGN = "arena-sign", ARENA_INSURANCE = "arena-insurance",
            TRIGGER_ADD = "trigger-add", TRIGGER_REMOVE = "trigger-remove", LIST_REMOTE = "list-remote",
            BORDER_SET = "border-set", BORDER_OFF = "border-off", EDGE_LINK = "edge-link", EDGE_UNLINK = "edge-unlink", EDGE_REFRESH = "edge-refresh",
            VIEW_SERVER = "view-server", WIPE_REQUEST = "wipe-request", WIPE_CONFIRM = "wipe-confirm", WIPE_RESTORE = "wipe-restore",
            RESIZE = "resize", VFILL = "vfill", CORNERS = "corners", PLOTS_PVP = "plots-pvp", MINE_FILL = "mine-fill",
            LIST_FLAG = "list-flag", BUYER_FLAG = "buyer-flag"; // D159, D163: a = flag; LIST_FLAG b = "owners allow", "members deny", "owners" (clear)

    public static RegionActionPacket of(String action, String regionId) {
        return new RegionActionPacket(action, regionId, "", "");
    }

    public static RegionActionPacket of(String action, String regionId, String a) {
        return new RegionActionPacket(action, regionId, a, "");
    }

    public static void encode(RegionActionPacket msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.action, 32);
        buf.writeUtf(msg.regionId, 64);
        buf.writeUtf(msg.a, 256);
        buf.writeUtf(msg.b, 32767);
    }

    public static RegionActionPacket decode(FriendlyByteBuf buf) {
        return new RegionActionPacket(buf.readUtf(32), buf.readUtf(64), buf.readUtf(256), buf.readUtf(32767));
    }

    public static void handle(RegionActionPacket msg, Supplier<NetworkEvent.Context> ctx) {
        ServerPlayer player = ctx.get().getSender();
        if (player != null) {
            RegionSync.handle(player, msg);
        }
        ctx.get().setPacketHandled(true);
    }
}
