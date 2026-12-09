package com.mrgregles.bsp_region_guard.client;

import com.mrgregles.bsp_region_guard.network.RaidHudPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;

import static com.mrgregles.bsp_region_guard.client.RaidUi.*;

/**
 * The raiders' compass strip (14B, X4): a band across the top of the screen with the compass letters, turquoise diamonds
 * for open Extraction Chests and arrows for open gateways (gold while in use) with their number and distance, the raid's
 * clock under it, and "Extracted N stacks · M raiders left" in the bottom left. Points behind the player sit at the strip's
 * ends. Secret doors are never shown (D410). Boss bars (the extraction countdown) move down under the strip while it shows.
 */
public final class RaidCompass {
    /** Degrees the strip spans: a little more than the view, as in the mock-up (W to E). */
    private static final float SPAN = 200;
    private static final int STRIP_W = 240, STRIP_H = 16, TOP = 3, SHIFT = 30;
    private static RaidHudPacket state = RaidHudPacket.OFF;
    private static long receivedAt;
    private static boolean shifted;

    private RaidCompass() {
    }

    public static void receive(RaidHudPacket msg) {
        state = msg;
        receivedAt = System.currentTimeMillis();
    }

    public static void clear() {
        state = RaidHudPacket.OFF;
    }

    static boolean showing() {
        return state.on() && System.currentTimeMillis() - receivedAt < 5000; // a lost "off" can't leave it up
    }

    /** "N", "NE", ... for the letters on the strip, every 45 degrees from south (Minecraft's yaw 0). */
    private static final String[] LETTERS = {"S", "SW", "W", "NW", "N", "NE", "E", "SE"};

    /** Draws the strip (a GUI overlay, registered above everything). */
    public static void render(ForgeGui gui, GuiGraphics g, float partial, int screenW, int screenH) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (!showing() || p == null || mc.options.hideGui) {
            return;
        }
        var font = mc.font;
        float yaw = Mth.wrapDegrees(p.getViewYRot(partial));
        int x0 = (screenW - STRIP_W) / 2, mid = screenW / 2;
        g.fill(x0, TOP, x0 + STRIP_W, TOP + STRIP_H, 0xA605070A);
        frame(g, x0, TOP, STRIP_W, STRIP_H, LINE);
        // the letters and ticks
        for (int i = 0; i < 8; i++) {
            float at = Mth.wrapDegrees(i * 45f - yaw);
            if (Math.abs(at) > SPAN / 2) {
                continue;
            }
            int sx = mid + (int) (at / (SPAN / 2) * (STRIP_W / 2f - 6));
            String l = LETTERS[i];
            boolean main = l.length() == 1;
            text(g, font, l, sx - (int) (font.width(l) * (main ? 0.35f : 0.25f)), TOP + (main ? 5 : 6), main ? MUTED : DIM, main ? 0.7f : 0.5f);
        }
        g.fill(mid, TOP + STRIP_H - 3, mid + 1, TOP + STRIP_H, TEXT);
        // the open chests and gateways
        for (RaidHudPacket.Point pt : state.points()) {
            double dx = pt.x() + 0.5 - p.getX(), dz = pt.z() + 0.5 - p.getZ();
            float bearing = (float) (Mth.atan2(dz, dx) * Mth.RAD_TO_DEG) - 90f; // Minecraft's yaw for that direction
            float at = Mth.wrapDegrees(bearing - yaw);
            boolean behind = Math.abs(at) > SPAN / 2;
            float clamped = Mth.clamp(at, -SPAN / 2, SPAN / 2);
            int sx = mid + (int) (clamped / (SPAN / 2) * (STRIP_W / 2f - 6));
            int colour = pt.busy() ? GOLD : TQ;
            if (behind) {
                colour = (colour & 0xFFFFFF) | 0x80000000;
            }
            int cy = TOP + 8;
            if (pt.kind().equals("gateway")) {
                g.fill(sx - 1, cy - 4, sx + 2, cy + 1, colour); // an arrow pointing up
                g.fill(sx - 3, cy - 2, sx + 4, cy - 1, colour);
                g.fill(sx - 2, cy - 3, sx + 3, cy - 2, colour);
                g.fill(sx, cy + 1, sx + 1, cy + 4, colour);
            } else {
                for (int k = 0; k <= 3; k++) { // a diamond
                    g.fill(sx - k, cy - 3 + k, sx + k + 1, cy - 2 + k, colour);
                    g.fill(sx - k, cy + 3 - k, sx + k + 1, cy + 4 - k, colour);
                }
            }
            int dist = (int) Math.round(Math.sqrt(dx * dx + dz * dz));
            String label = pt.kind().equals("gateway") ? Tr.t("compass.gateway", pt.number(), dist) : Tr.t("compass.chest", pt.number(), dist);
            int lw = (int) (font.width(label) * 0.5f);
            int lx = Mth.clamp(sx - lw / 2, x0, x0 + STRIP_W - lw);
            text(g, font, label, lx, TOP + STRIP_H + 2, colour, 0.5f);
        }
        // the clock under the strip
        int left = (int) Math.max(0, state.secondsLeft() - (System.currentTimeMillis() - receivedAt) / 1000);
        String clock = ArenaView.clock(left);
        int cw = (int) (font.width(clock) * 0.9f);
        text(g, font, clock, mid - cw / 2, TOP + STRIP_H + 9, left <= 60 ? RED : TEXT, 0.9f);
        // the line in the bottom left
        String line = Tr.t("compass.line", state.used(), state.slots(), state.left());
        text(g, font, line, 6, screenH - 44, HINT, 0.7f);
    }

    /** Moves the boss bars (the extraction countdown) down under the strip while it shows. */
    public static void onOverlayPre(RenderGuiOverlayEvent.Pre event) {
        if (event.getOverlay().id().equals(VanillaGuiOverlay.BOSS_EVENT_PROGRESS.id()) && showing()) {
            event.getGuiGraphics().pose().pushPose();
            event.getGuiGraphics().pose().translate(0, SHIFT, 0);
            shifted = true;
        }
    }

    public static void onOverlayPost(RenderGuiOverlayEvent.Post event) {
        if (shifted && event.getOverlay().id().equals(VanillaGuiOverlay.BOSS_EVENT_PROGRESS.id())) {
            event.getGuiGraphics().pose().popPose();
            shifted = false;
        }
    }
}
