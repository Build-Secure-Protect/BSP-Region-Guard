package com.mrgregles.bsp_region_guard.client;

import com.mrgregles.bsp_region_guard.network.ArenaMapPacket;
import com.mrgregles.bsp_region_guard.network.ArenaWatchPacket;
import com.mrgregles.bsp_region_guard.network.RegionNetwork;
import com.mrgregles.bsp_region_guard.network.WatchStatePacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.event.TickEvent;
import org.jetbrains.annotations.Nullable;

/**
 * The client side of watch mode (D285): while the server says this player watches, movement is held (the head stays
 * free), left and right click switch cameras, the map key opens the map, sneak or Esc leaves, and the hotbar and the
 * spectator menu are out of the way. {@link ArenaWatchOverlay} draws the broadcast look on top (D317), and
 * {@link ArenaMapScreens} the map (D316).
 */
public final class ArenaWatchClient {
    private static WatchStatePacket state = WatchStatePacket.NONE;
    private static long stateAt;
    @Nullable
    private static ArenaMapPacket map;
    private static long mapAt;
    private static boolean leaveSent;

    private ArenaWatchClient() {
    }

    public static boolean watching() {
        return state.watching();
    }

    public static WatchStatePacket state() {
        return state;
    }

    /** Seconds of battle left now, counted down from the packet's arrival; -1 without a battle. */
    public static int secondsLeft() {
        if (state.secondsLeft() < 0) {
            return -1;
        }
        return (int) Math.max(0, state.secondsLeft() - (System.currentTimeMillis() - stateAt) / 1000);
    }

    @Nullable
    public static ArenaMapPacket map() {
        return map;
    }

    public static long mapAt() {
        return mapAt;
    }

    public static void receive(WatchStatePacket msg) {
        state = msg;
        stateAt = System.currentTimeMillis();
        leaveSent = false;
    }

    /** The server sent an arena's map: the map screen opens on it. */
    public static void receive(ArenaMapPacket msg) {
        map = msg;
        mapAt = System.currentTimeMillis();
        ArenaMapScreens.open(msg);
    }

    public static void send(String action) {
        RegionNetwork.CHANNEL.sendToServer(ArenaWatchPacket.of(action));
    }

    /** Watches a camera of the map's arena (a click on the map). */
    public static void watch(ArenaMapPacket m, int camera) {
        RegionNetwork.CHANNEL.sendToServer(new ArenaWatchPacket(ArenaWatchPacket.WATCH, m.dimension(), m.arena(), camera));
    }

    private static void leave() {
        if (!leaveSent) {
            leaveSent = true;
            send(ArenaWatchPacket.LEAVE);
        }
    }

    public static void onLoggingOut() {
        state = WatchStatePacket.NONE;
        map = null;
    }

    // ------------------------------------------------------------------ input while watching

    /** Held in place: no walking, jumping or flying; sneaking leaves. */
    public static void onMovementInput(MovementInputUpdateEvent event) {
        if (!watching()) {
            return;
        }
        var in = event.getInput();
        if (in.shiftKeyDown) {
            leave();
        }
        in.forwardImpulse = 0;
        in.leftImpulse = 0;
        in.up = in.down = in.left = in.right = false;
        in.jumping = false;
        in.shiftKeyDown = false;
    }

    /** Left click: the previous camera; right click: the next (D285). Nothing else the hand would do. */
    public static void onInteractionKey(InputEvent.InteractionKeyMappingTriggered event) {
        if (!watching()) {
            return;
        }
        event.setCanceled(true);
        event.setSwingHand(false);
        if (event.isAttack()) {
            send(ArenaWatchPacket.PREV);
        } else if (event.isUseItem()) {
            send(ArenaWatchPacket.NEXT);
        }
    }

    /** Esc leaves instead of pausing (D285). */
    public static void onScreenOpening(ScreenEvent.Opening event) {
        if (watching() && event.getNewScreen() instanceof PauseScreen) {
            event.setCanceled(true);
            if (Minecraft.getInstance().isWindowActive()) { // audit: alt-tab pauses too; only a real Esc leaves
                leave();
            }
        }
    }

    /** No hotbar, item name or crosshair while watching: the broadcast overlay takes their place (D317). */
    public static void onOverlay(RenderGuiOverlayEvent.Pre event) {
        if (watching() && (event.getOverlay() == VanillaGuiOverlay.HOTBAR.type()
                || event.getOverlay() == VanillaGuiOverlay.ITEM_NAME.type() || event.getOverlay() == VanillaGuiOverlay.CROSSHAIR.type())) {
            event.setCanceled(true);
        }
    }

    /** No scrolling through the spectator menu. */
    public static void onScroll(InputEvent.MouseScrollingEvent event) {
        if (watching() && Minecraft.getInstance().screen == null) {
            event.setCanceled(true);
        }
    }

    /** The map key, and the hotbar keys kept from opening the spectator menu (it would teleport them off the camera). */
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.phase == TickEvent.Phase.START) {
            if (watching()) {
                mc.options.keySpectatorOutlines.setDown(false); // audit: no outlines of fighters through walls (D301)
            }
            if (watching()) { // before the game reads the keys this tick
                for (var key : mc.options.keyHotbarSlots) {
                    while (key.consumeClick()) {
                        // swallowed
                    }
                }
            }
            return;
        }
        while (ClientSetup.ARENA_MAP.consumeClick()) {
            if (watching() && mc.screen == null) {
                send(ArenaWatchPacket.MAP);
            }
        }
    }
}
