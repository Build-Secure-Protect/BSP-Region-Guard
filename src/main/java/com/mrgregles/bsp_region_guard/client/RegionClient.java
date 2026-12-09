package com.mrgregles.bsp_region_guard.client;

import java.util.List;

import com.mrgregles.bsp_region_guard.network.RegionDetailPacket;
import com.mrgregles.bsp_region_guard.network.RegionListPacket;
import net.minecraft.client.Minecraft;
import org.jetbrains.annotations.Nullable;

/** Client-side state for the region screen: the latest list and detail the server sent. Never referenced from common code. */
public final class RegionClient {
    @Nullable
    private static RegionListPacket list;
    /** The last list of this server's own regions, kept while the admin looks at another server (its "+ THIS SERVER" overlay). */
    @Nullable
    private static RegionListPacket ownList;
    @Nullable
    private static RegionDetailPacket detail;
    @Nullable
    private static com.mrgregles.bsp_region_guard.network.SelectionPacket selection;
    /** The region key (B): off at first for everyone and on every new connection (D121); the wand shows outlines anyway. */
    private static boolean showRegions;

    private RegionClient() {
    }

    @Nullable
    public static RegionListPacket list() {
        return list;
    }

    @Nullable
    public static RegionDetailPacket detail() {
        return detail;
    }

    @Nullable
    public static RegionListPacket ownList() {
        return ownList;
    }

    public static void receive(RegionListPacket msg) {
        list = msg;
        if (!msg.remote()) {
            ownList = msg;
        }
        Minecraft mc = Minecraft.getInstance();
        if (msg.open()) {
            mc.setScreen(new RegionScreen(msg.select()));
        } else if (mc.screen instanceof RegionScreen screen) {
            screen.onList(msg);
        } else if (mc.screen instanceof ClaimScreen screen) {
            screen.onList(msg);
        }
    }

    /** When the last detail arrived (the arena clock counts down from it). */
    private static long detailAt;

    public static long detailAt() {
        return detailAt;
    }

    public static void receive(RegionDetailPacket msg) {
        detail = msg;
        detailAt = net.minecraft.Util.getMillis();
        if (Minecraft.getInstance().screen instanceof BattlePanelScreen panel) {
            panel.onDetail(msg);
        } else if (Minecraft.getInstance().screen instanceof ArenaSettingsScreen settings) {
            settings.onDetail(msg);
        }
        if (Minecraft.getInstance().screen instanceof RegionScreen screen) {
            screen.onDetail(msg);
        } else if (Minecraft.getInstance().screen instanceof ClaimScreen screen) {
            screen.onDetail(msg);
        } else if (Minecraft.getInstance().screen instanceof MineFillScreen screen) {
            screen.onDetail(msg);
        }
    }

    public static void receive(com.mrgregles.bsp_region_guard.network.ClaimOpenPacket msg) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof ClaimScreen screen) {
            screen.onOpen(msg);
        } else {
            mc.setScreen(new ClaimScreen(msg));
        }
    }

    /** The travel pop-up at a linked world edge; it replaces any screen but the player's own typing. */
    public static void receive(com.mrgregles.bsp_region_guard.network.EdgePromptPacket msg) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && !(mc.screen instanceof net.minecraft.client.gui.screens.ChatScreen)) {
            mc.setScreen(new EdgePromptScreen(msg));
        }
    }

    /** The server's answer to an action (B14): in the open screen's bottom line, else on the action bar. */
    public static void receive(com.mrgregles.bsp_region_guard.network.ActionAnswerPacket msg) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof RegionScreen screen) {
            screen.onAnswer(msg.text(), msg.ok());
        } else if (mc.screen instanceof BattlePanelScreen panel) {
            panel.onAnswer(msg.text(), msg.ok());
        } else if (mc.screen instanceof ArenaProfilesScreen profiles) {
            profiles.onAnswer(msg.text(), msg.ok());
        } else if (mc.screen instanceof ArenaSettingsScreen settings) {
            settings.onAnswer(msg.text(), msg.ok());
        } else if (mc.player != null) {
            mc.player.displayClientMessage(net.minecraft.network.chat.Component.literal(msg.text()), true);
        }
    }

    /** Just bought a plot: offer to teleport there (D113). It replaces the Land Office, not the player's own typing. */
    public static void receive(com.mrgregles.bsp_region_guard.network.PlotBoughtPacket msg) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && !(mc.screen instanceof net.minecraft.client.gui.screens.ChatScreen)) {
            if (mc.screen instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>) {
                mc.player.closeContainer(); // the Land Office is a container: tell the server it closed
            }
            mc.setScreen(new PlotBoughtScreen(msg));
        }
    }

    /** The banned items pop-up (D54): turned away from a region for carrying banned things. */
    public static void receive(com.mrgregles.bsp_region_guard.network.BannedPopupPacket msg) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && !(mc.screen instanceof net.minecraft.client.gui.screens.ChatScreen) && !(mc.screen instanceof BannedPopupScreen)) {
            mc.setScreen(new BannedPopupScreen(msg));
        }
    }

    /** The claim wipe's state and the server's answer, for the admin screen (D45). */
    public static void receive(com.mrgregles.bsp_region_guard.network.ClaimWipePacket msg) {
        if (Minecraft.getInstance().screen instanceof RegionScreen screen) {
            screen.onWipe(msg);
        }
    }

    /** The sky timers of this world (E2) and when they arrived, for the renderer's countdown. */
    private static com.mrgregles.bsp_region_guard.network.SkyTimersPacket skyTimers;
    private static long skyTimersAt;

    public static void receive(com.mrgregles.bsp_region_guard.network.SkyTimersPacket msg) {
        skyTimers = msg;
        skyTimersAt = net.minecraft.Util.getMillis();
    }

    @org.jetbrains.annotations.Nullable
    public static com.mrgregles.bsp_region_guard.network.SkyTimersPacket skyTimers() {
        return skyTimers;
    }

    public static long skyTimersAt() {
        return skyTimersAt;
    }

    /** Every loaded biome, for the profile screen's picker; sent when the screen opens. */
    private static List<String> biomes = List.of();

    public static List<String> biomes() {
        return biomes;
    }

    /** The terrain profile screen's state (D262): opens it, or updates the open one. */
    public static void receive(com.mrgregles.bsp_region_guard.network.ArenaProfilesPacket msg) {
        if (!msg.biomes().isEmpty()) {
            biomes = List.copyOf(msg.biomes());
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof ArenaProfilesScreen screen) {
            screen.onState(msg);
        } else if (msg.open() && mc.player != null && !(mc.screen instanceof net.minecraft.client.gui.screens.ChatScreen)) {
            mc.setScreen(new ArenaProfilesScreen(msg, mc.screen instanceof RegionScreen || mc.screen instanceof ArenaSettingsScreen ? mc.screen : null));
        }
    }

    /** {@code /rg arena panel}: the battle panel, over anything but the player's own typing. */
    public static void receive(com.mrgregles.bsp_region_guard.network.ArenaPanelPacket msg) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && !(mc.screen instanceof net.minecraft.client.gui.screens.ChatScreen)) {
            mc.setScreen(new BattlePanelScreen(msg.arena().isEmpty() ? null : msg.arena(), null));
        }
    }

    public static void receive(com.mrgregles.bsp_region_guard.network.SelectionPacket msg) {
        selection = msg;
    }

    @Nullable
    public static com.mrgregles.bsp_region_guard.network.SelectionPacket selection() {
        return selection;
    }

    public static boolean showRegions() {
        return showRegions;
    }

    public static boolean toggleShowRegions() {
        showRegions = !showRegions;
        return showRegions;
    }

    public static void clear() {
        showRegions = false;
        list = null;
        ownList = null;
        detail = null;
        selection = null;
        skyTimers = null;
    }
}
