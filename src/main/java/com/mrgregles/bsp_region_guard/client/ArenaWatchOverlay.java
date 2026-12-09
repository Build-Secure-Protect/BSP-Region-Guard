package com.mrgregles.bsp_region_guard.client;

import com.mrgregles.bsp_region_guard.network.WatchStatePacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraftforge.client.gui.overlay.ForgeGui;

/**
 * What a watcher sees on top of the camera's view (D317, look 3B "broadcast"): viewfinder corners; top left a steady
 * red dot (D320), LIVE, the arena and the camera; top right the battle's time and fighters left (a count only, D301);
 * along the bottom the controls. Hidden with F1 and while a screen is open.
 */
final class ArenaWatchOverlay {
    private static final int WHITE = 0xFFFFFFFF, SOFT = 0xFFE6EAF2, MUTED = 0xFFB4BCCB, RED = 0xFFFF4B4B, CORNER = 0xCCFFFFFF;

    private ArenaWatchOverlay() {
    }

    static void render(ForgeGui gui, GuiGraphics g, float partial, int width, int height) {
        Minecraft mc = Minecraft.getInstance();
        if (!ArenaWatchClient.watching() || mc.options.hideGui || mc.screen != null) {
            return;
        }
        WatchStatePacket s = ArenaWatchClient.state();
        Font font = mc.font;
        corners(g, width, height);
        // top left: LIVE, the arena, the camera
        int x = 16, y = 14;
        g.fill(x, y + 1, x + 5, y + 6, RED);
        g.fill(x + 1, y, x + 4, y + 7, RED);
        x += 9;
        String live = Tr.t("watch.live");
        g.drawString(font, live, x, y, WHITE, true);
        x += font.width(live) + 6;
        g.drawString(font, s.arenaName(), x, y, SOFT, true);
        String cam = Tr.t("watch.camera", s.camera() + 1, s.cameras(), s.cameraName());
        g.drawString(font, cam, 25, y + 11, MUTED, true);
        // top right: the clock and fighters left
        int left = ArenaWatchClient.secondsLeft();
        if (left >= 0) {
            String clock = ArenaView.clock(left);
            g.pose().pushPose();
            g.pose().translate(width - 16 - font.width(clock) * 1.5f, y, 0);
            g.pose().scale(1.5f, 1.5f, 1);
            g.drawString(font, clock, 0, 0, left <= 30 ? RED : WHITE, true);
            g.pose().popPose();
            String fighters = Tr.t("watch.fighters", s.fightersLeft(), s.fighters());
            g.drawString(font, fighters, width - 16 - font.width(fighters), y + 15, SOFT, true);
        } else {
            String none = Tr.t("watch.no_battle");
            g.drawString(font, none, width - 16 - font.width(none), y, MUTED, true);
        }
        // the bottom: the controls, with the keys as set in Controls
        String hint = Tr.t("watch.hint", mc.options.keyAttack.getTranslatedKeyMessage().getString(), mc.options.keyUse.getTranslatedKeyMessage().getString(),
                ClientSetup.ARENA_MAP.getTranslatedKeyMessage().getString(), mc.options.keyShift.getTranslatedKeyMessage().getString());
        int hw = font.width(hint);
        g.fill(width / 2 - hw / 2 - 5, height - 27, width / 2 + hw / 2 + 5, height - 14, 0x80000000);
        g.drawString(font, hint, width / 2 - hw / 2, height - 24, SOFT, false);
    }

    /** The four viewfinder corners. */
    private static void corners(GuiGraphics g, int w, int h) {
        int in = 8, len = 16;
        int[][] at = {{in, in, 1, 1}, {w - in, in, -1, 1}, {in, h - in, 1, -1}, {w - in, h - in, -1, -1}};
        for (int[] c : at) {
            int x = c[0], y = c[1], dx = c[2], dy = c[3];
            g.fill(Math.min(x, x + dx * len), Math.min(y, y + dy), Math.max(x, x + dx * len), Math.max(y, y + dy), CORNER);
            g.fill(Math.min(x, x + dx), Math.min(y, y + dy * len), Math.max(x, x + dx), Math.max(y, y + dy * len), CORNER);
        }
    }
}
