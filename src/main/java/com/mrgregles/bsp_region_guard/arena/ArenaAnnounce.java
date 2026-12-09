package com.mrgregles.bsp_region_guard.arena;

import com.mrgregles.bsp_region_guard.BSPRegionGuard;
import com.mrgregles.bsp_region_guard.region.Region;
import com.mrgregles.bsp_region_guard.storage.RegionMirror;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * Arena event announcements (D473 to D475, look 21C, D481): a toast and one chat line, "Crimson Pit extraction raid,
 * starting on Frostwarf in 5 minutes", to every player on this server (reach THIS SERVER) or on the network (WHOLE
 * NETWORK, through the shared storage). Each one also posts {@code ArenaEvent.Announced} on this server.
 * Stages: {@code 30}, {@code 10}, {@code 5}, {@code 1} (minutes before), {@code now} (it started), {@code skip} (it didn't).
 */
public final class ArenaAnnounce {
    /** What the last announcements were, for tests: newest last. */
    private static final List<String> SENT = new ArrayList<>();

    private ArenaAnnounce() {
    }

    /** A warning {@code minutes} before a scheduled start. */
    static void warn(ServerLevel level, Region r, ArenaSchedule.Occurrence o, int minutes) {
        boolean raid = Raids.isExtraction(r);
        send(level, r, String.valueOf(minutes), o.startMillis(), raid ? Raids.signups(r).size() : 0, raid ? Raids.max(r) : 0, "");
    }

    /** A start that didn't happen, and why. */
    static void skipped(ServerLevel level, Region r, String why) {
        send(level, r, "skip", 0, 0, 0, why);
    }

    /** A battle or raid started (scheduled, AUTO START or START), with how many are in it (D474). */
    public static void started(ServerLevel level, Region r, int fighters) {
        if ((ArenaSchedule.warnings(r) & ArenaSchedule.NOW_BIT) == 0) {
            return;
        }
        send(level, r, "now", System.currentTimeMillis(), fighters, 0, "");
    }

    private static void send(ServerLevel level, Region r, String stage, long startMillis, int count, int max, String why) {
        ArenaSchedule.Reach reach = ArenaSchedule.reach(r);
        if (reach == ArenaSchedule.Reach.OFF) {
            return;
        }
        String mode = Raids.isExtraction(r) ? "raid" : "battle", server = ArenaSchedule.serverName();
        String payload = String.join("\t", stage, mode, clean(r.name()), clean(server), String.valueOf(startMillis), String.valueOf(count), String.valueOf(max), clean(why));
        MinecraftServer mc = level.getServer();
        Component line = line(payload, true);
        com.mrgregles.bsp_region_guard.network.ArenaToastPacket toast = toast(payload);
        for (ServerPlayer p : ArenaSchedule.localAudience(mc)) {
            p.sendSystemMessage(line);
            if (toast != null) {
                com.mrgregles.bsp_region_guard.network.RegionNetwork.sendTo(p, toast); // 21C: the toast in place of titles (D482)
            }
        }
        RegionMirror m = RegionMirror.active();
        if (reach == ArenaSchedule.Reach.NETWORK && m != null) {
            m.publish(ArenaSchedule.KIND_EVENT, r.dimension().location().toString(), r.id(), payload);
        }
        remember(line.getString());
        BSPRegionGuard.LOGGER.info("Arena {}: {}", r.id(), line.getString());
        ArenaEvents.post(new com.mrgregles.bsp_region_guard.api.event.ArenaEvent.Announced(level, r.id(), r.name(), mode.equals("raid"), stage, startMillis,
                reach.key(), line.getString()));
    }

    /** Another server's announcement, for the players here. */
    static void remote(String source, String payload) {
        MinecraftServer server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null || payload.isBlank() || payload.length() > 2048) {
            return;
        }
        Component line = line(payload, false);
        com.mrgregles.bsp_region_guard.network.ArenaToastPacket toast = toast(payload);
        server.execute(() -> {
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                p.sendSystemMessage(line);
                if (toast != null) {
                    com.mrgregles.bsp_region_guard.network.RegionNetwork.sendTo(p, toast);
                }
            }
            remember(line.getString());
        });
    }

    /** The fields of a payload, or null when it doesn't read. */
    private record Parts(String stage, boolean raid, String name, String server, long start, int count, int max, String why) {
        String mode() {
            return raid ? "extraction raid" : "PvP battle";
        }

        int minutes() {
            try {
                return Integer.parseInt(stage);
            } catch (NumberFormatException e) {
                return -1;
            }
        }

        /** "starting on Frostwarf in 5 minutes", "started on Frostwarf with 6 raiders", "on Frostwarf didn't start: why". */
        String what() {
            return switch (stage) {
                case "now" -> "started on " + server + " with " + count + (raid ? count == 1 ? " raider" : " raiders" : count == 1 ? " fighter" : " fighters");
                case "skip" -> "on " + server + " didn't start: " + why;
                default -> "starting on " + server + " in " + (minutes() == 1 ? "1 minute" : minutes() + " minutes");
            };
        }

        /** For a raid's warning: the sign-ups close to the start, else where to sign up. */
        String hint() {
            if (!raid || stage.equals("now") || stage.equals("skip")) {
                return "";
            }
            return minutes() <= 5 && max > 0 ? count + " of " + max + " signed up" : "Sign up at a Raid Gate";
        }
    }

    @Nullable
    private static Parts parts(String payload) {
        String[] f = payload.split("\t", -1);
        if (f.length < 8) {
            return null;
        }
        try {
            return new Parts(f[0], f[1].equals("raid"), f[2], f[3], Long.parseLong(f[4]), Integer.parseInt(f[5]), Integer.parseInt(f[6]), f[7]);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * The chat line from a payload ({@code stage, mode, name, server, start, count, max, why}), in the owner's words (D481):
     * "[Arena] Crimson Pit extraction raid, starting on Frostwarf in 5 minutes. 3 of 16 signed up." Public for tests.
     */
    public static Component line(String payload, boolean here) {
        Parts p = parts(payload);
        if (p == null) {
            return Component.literal(payload);
        }
        MutableComponent c = ArenaSchedule.lead(p.stage.equals("now"));
        c.append(Component.literal(p.name + " " + p.mode() + (p.stage.equals("skip") ? " " : ", ")).withStyle(ChatFormatting.WHITE));
        c.append(Component.literal(p.what() + ".").withStyle(p.stage.equals("skip") ? ChatFormatting.GRAY : ChatFormatting.WHITE));
        if (!p.hint().isEmpty()) {
            c.append(Component.literal(" " + p.hint() + ".").withStyle(ChatFormatting.AQUA));
        }
        return c;
    }

    /** The toast for a payload (21C): none for a skipped start. Public for tests. */
    @Nullable
    public static com.mrgregles.bsp_region_guard.network.ArenaToastPacket toast(String payload) {
        Parts p = parts(payload);
        if (p == null || p.stage.equals("skip")) {
            return null;
        }
        String name = p.name.toUpperCase(java.util.Locale.ROOT);
        String title = p.stage.equals("now") ? name + " · STARTED" : name + " · " + p.minutes() + " MIN";
        String line = p.mode() + ", " + p.what();
        return new com.mrgregles.bsp_region_guard.network.ArenaToastPacket(cap(title, 128), cap(line, 256), cap(p.hint(), 128), p.stage.equals("now"));
    }

    private static String cap(String s, int max) {
        return s.length() > max ? s.substring(0, max) : s;
    }

    private static String clean(String s) {
        return s.replace('\t', ' ').replace('\n', ' ');
    }

    private static void remember(String line) {
        SENT.add(line);
        if (SENT.size() > 64) {
            SENT.remove(0);
        }
    }

    /** For tests: the announcements made on this server (and received), newest last. */
    public static List<String> sent() {
        return List.copyOf(SENT);
    }

    public static void clearSent() {
        SENT.clear();
    }
}
