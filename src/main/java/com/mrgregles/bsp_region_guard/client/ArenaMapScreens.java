package com.mrgregles.bsp_region_guard.client;

import com.mrgregles.bsp_region_guard.api.Cuboid;
import com.mrgregles.bsp_region_guard.arena.ArenaCameras;
import com.mrgregles.bsp_region_guard.network.ArenaMapPacket;
import com.mrgregles.bsp_region_guard.network.ArenaWatchPacket;
import com.mrgregles.bsp_region_guard.region.RegionShape;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * The arena map (D285, D316 look 2A "big map, camera list"): opened by an Arena Viewer, a viewing sign or the map key
 * while watching. The arena from above with its cameras as arrows, a list of the cameras on the right, and the
 * battle's time and fighters left on top (a count only, never where they are, D301). A click on an arrow or a name
 * watches through that camera; while watching, it switches.
 */
final class ArenaMapScreens {
    private ArenaMapScreens() {
    }

    /** A new map from the server: the open map of the same arena takes it, else the map opens. */
    static void open(ArenaMapPacket msg) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof Screen s && s.msg.dimension().equals(msg.dimension()) && s.msg.arena().equals(msg.arena())) {
            s.msg = msg;
            return;
        }
        if (mc.screen instanceof Screen old) {
            old.picked = true; // another arena's map takes over: the server already allows the new one's tiles
        }
        mc.setScreen(new Screen(msg));
    }

    /** "south", "north-west" or "down" as the player reads it. */
    static String facing(String word) {
        return Tr.t("facing." + word.replace('-', '_'));
    }

    static final class Screen extends HoloScreen {
        static final int W = 420, H = 236;
        private static final int BG = 0xF010151C, LINE = 0xFF2A2F3A, TQ = 0xFF19D3B0, GOLD = 0xFFFFD23A, TEXT = 0xFFE6EAF2,
                MUTED = 0xFF9AA3B5, HINT = RegionScreen.HINT, RED = RegionScreen.RED, INSET = 0xFF0C0E12;
        private static final int MAP_W = 290, LIST_X = 302;
        private final ArenaMiniMap map = new ArenaMiniMap();
        private ArenaMapPacket msg;
        /** Set once a camera was picked: closing then sends nothing (watching keeps the tiles allowed). */
        private boolean picked;
        /** The camera under the mouse in the list and on the map, from the last frame drawn. */
        private int listHover = -1, mapHover = -1;

        Screen(ArenaMapPacket msg) {
            super(Component.literal(Tr.t("watch_map.title", msg.name())), W, H);
            this.msg = msg;
        }

        @Override
        protected float sizeFactor() {
            return 0.8f;
        }

        @Override
        public boolean isPauseScreen() {
            return false;
        }

        private int left() {
            return (width - W) / 2;
        }

        private int top() {
            return (height - H) / 2;
        }

        private List<ArenaMiniMap.Cam> cams() {
            List<ArenaMiniMap.Cam> out = new ArrayList<>();
            for (ArenaMapPacket.Cam c : msg.cameras()) {
                out.add(new ArenaMiniMap.Cam(c.name(), c.x(), c.z(), c.yaw(), Math.abs(c.pitch()) >= 60));
            }
            return out;
        }

        /** Seconds of battle left now, counted down from the map's arrival; -1 without a battle. */
        private int secondsLeft() {
            if (msg.secondsLeft() < 0) {
                return -1;
            }
            return (int) Math.max(0, msg.secondsLeft() - (System.currentTimeMillis() - ArenaWatchClient.mapAt()) / 1000);
        }

        /** The camera of this arena being watched now, or -1. */
        private int watchingHere() {
            var w = ArenaWatchClient.state();
            return w.watching() && w.dimension().equals(msg.dimension()) && w.arena().equals(msg.arena()) ? w.camera() : -1;
        }

        @Override
        protected void draw(GuiGraphics g, int mouseX, int mouseY, float partial) {
            int x = left(), y = top();
            g.fill(x, y, x + W, y + H, BG);
            frame(g, x, y, W, H, LINE);
            // the top line: the arena, the battle and what's left of it
            String title = Tr.t("watch_map.title", msg.name());
            RegionScreen.text(g, font, title, x + 6, y + 6, GOLD, 0.75f);
            int cx = x + 10 + (int) (font.width(title) * 0.75f);
            int left = secondsLeft();
            if (left >= 0) {
                cx = chip(g, cx, y + 5, Tr.t("watch_map.battle", ArenaView.clock(left)), RED, true);
                cx = chip(g, cx, y + 5, Tr.t("watch_map.fighters", msg.fightersLeft(), msg.fighters()), TEXT, false);
            } else {
                cx = chip(g, cx, y + 5, Tr.t("watch_map.no_battle"), MUTED, false);
            }
            if (msg.regrow() >= 0) {
                chip(g, cx, y + 5, Tr.t("watch_map.regrowing", msg.regrow() + "%"), GOLD, false);
            }
            // the map
            int my = y + 20, mh = H - 26;
            Cuboid box = new Cuboid(msg.minX(), msg.minY(), msg.minZ(), msg.maxX(), msg.maxY(), msg.maxZ());
            RegionShape shape = RegionShape.byKey(msg.shape());
            map.show(msg.dimension(), box, shape == null ? RegionShape.BOX : shape);
            List<ArenaMiniMap.Cam> cams = cams();
            int watching = watchingHere();
            int hover = map.draw(g, font, x + 6, my, MAP_W, mh, cams, listHover >= 0 ? listHover : watching, true, mouseX, mouseY);
            frame(g, x + 6, my, MAP_W, mh, LINE);
            if (cams.isEmpty()) {
                String none = Tr.t("watch_map.none_long");
                int tw = (int) (font.width(none) * 0.6f);
                g.fill(x + 6 + (MAP_W - tw) / 2 - 4, my + mh / 2 - 6, x + 6 + (MAP_W + tw) / 2 + 4, my + mh / 2 + 7, 0xC0050608);
                RegionScreen.text(g, font, none, x + 6 + (MAP_W - tw) / 2, my + mh / 2 - 2, MUTED, 0.6f);
            }
            if (hover >= 0) {
                ArenaMapPacket.Cam c = msg.cameras().get(hover);
                String tip = Tr.t("watch_map.looking", c.name(), facing(ArenaCameras.facing(c.yaw(), c.pitch())));
                int tw = (int) (font.width(tip) * 0.55f);
                int tx = Math.min(mouseX + 8, x + 6 + MAP_W - tw - 6), ty = mouseY - 12;
                g.fill(tx - 3, ty - 3, tx + tw + 3, ty + 8, 0xE0050608);
                RegionScreen.text(g, font, tip, tx, ty, TEXT, 0.55f);
            }
            // the camera list
            int lx = x + LIST_X, lw = W - LIST_X - 6;
            g.fill(lx, my, lx + lw, my + mh, 0xCC0C0E12);
            frame(g, lx, my, lw, mh, LINE);
            RegionScreen.text(g, font, Tr.t("watch_map.cameras"), lx + 5, my + 5, GOLD, 0.6f);
            listHover = -1;
            int ry = my + 16;
            if (cams.isEmpty()) {
                RegionScreen.text(g, font, Tr.t("watch_map.none"), lx + 5, ry + 2, HINT, 0.5f);
            }
            for (int i = 0; i < msg.cameras().size(); i++, ry += 14) {
                ArenaMapPacket.Cam c = msg.cameras().get(i);
                boolean over = mouseX >= lx + 3 && mouseX < lx + lw - 3 && mouseY >= ry && mouseY < ry + 13;
                if (over) {
                    listHover = i;
                }
                boolean on = i == watching;
                g.fill(lx + 3, ry, lx + lw - 3, ry + 13, over ? 0x33FFD23A : on ? 0x33FF5A5A : INSET);
                if (on || over) {
                    g.fill(lx + 3, ry, lx + 4, ry + 13, on ? RED : GOLD);
                }
                g.fill(lx + 6, ry + 2, lx + 15, ry + 11, on ? RED : over ? GOLD : LINE);
                String n = String.valueOf(i + 1);
                RegionScreen.text(g, font, n, lx + 11 - (int) (font.width(n) * 0.3f), ry + 4, on || over ? 0xFF000000 : TEXT, 0.6f);
                String face = facing(ArenaCameras.facing(c.yaw(), c.pitch()));
                int fw = (int) (font.width(face) * 0.45f);
                RegionScreen.text(g, font, fit(c.name(), lw - 30 - fw, 0.55f), lx + 18, ry + 4, TEXT, 0.55f);
                RegionScreen.text(g, font, face, lx + lw - 6 - fw, ry + 5, HINT, 0.45f);
            }
            if (!cams.isEmpty()) {
                String hint = watching >= 0 ? Tr.t("watch_map.switch") : Tr.t("watch_map.click");
                for (String line : font.getSplitter().splitLines(hint, (int) ((lw - 10) / 0.5f), net.minecraft.network.chat.Style.EMPTY).stream()
                        .map(net.minecraft.network.chat.FormattedText::getString).toList()) {
                    RegionScreen.text(g, font, line, lx + 5, ry + 4, HINT, 0.5f);
                    ry += 6;
                }
            }
            int by = my + mh - 16;
            boolean overClose = mouseX >= lx + 5 && mouseX < lx + lw - 5 && mouseY >= by && mouseY < by + 12;
            g.fill(lx + 5, by, lx + lw - 5, by + 12, overClose ? 0x3319D3B0 : INSET);
            frame(g, lx + 5, by, lw - 10, 12, overClose ? TQ : LINE);
            String close = Tr.t("watch_map.close");
            RegionScreen.text(g, font, close, lx + (lw - (int) (font.width(close) * 0.6f)) / 2, by + 4, overClose ? TQ : TEXT, 0.6f);
            mapHover = hover;
        }

        private int chip(GuiGraphics g, int x, int y, String label, int colour, boolean dot) {
            int tw = (int) (font.width(label) * 0.5f), w = tw + 8 + (dot ? 6 : 0);
            g.fill(x, y, x + w, y + 10, INSET);
            frame(g, x, y, w, 10, colour & 0x80FFFFFF);
            int tx = x + 4;
            if (dot) {
                g.fill(tx, y + 3, tx + 4, y + 7, RED); // a steady red dot (D320)
                tx += 6;
            }
            RegionScreen.text(g, font, label, tx, y + 3, colour, 0.5f);
            return x + w + 3;
        }

        private String fit(String s, int room, float scale) {
            int px = (int) (room / scale);
            return font.width(s) <= px ? s : font.plainSubstrByWidth(s, Math.max(0, px - font.width("..."))) + "...";
        }

        private static void frame(GuiGraphics g, int x, int y, int w, int h, int colour) {
            g.fill(x, y, x + w, y + 1, colour);
            g.fill(x, y + h - 1, x + w, y + h, colour);
            g.fill(x, y, x + 1, y + h, colour);
            g.fill(x + w - 1, y, x + w, y + h, colour);
        }

        @Override
        protected boolean onClick(double mx, double my, int button) {
            int pick = listHover >= 0 ? listHover : mapHover;
            if (button == 0 && pick >= 0 && pick < msg.cameras().size()) {
                picked = true;
                ArenaWatchClient.watch(msg, pick);
                if (minecraft != null) {
                    minecraft.setScreen(null);
                }
                return true;
            }
            int lx = left() + LIST_X, lw = W - LIST_X - 6, by = top() + 20 + H - 26 - 16;
            if (button == 0 && mx >= lx + 5 && mx < lx + lw - 5 && my >= by && my < by + 12) {
                onClose();
                return true;
            }
            return super.onClick(mx, my, button);
        }

        @Override
        public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
            if (ClientSetup.ARENA_MAP.matches(keyCode, scanCode)) { // the map key closes it again
                onClose();
                return true;
            }
            return super.keyPressed(keyCode, scanCode, modifiers);
        }

        @Override
        public void removed() {
            map.release();
            if (!picked && !ArenaWatchClient.watching()) {
                ArenaWatchClient.send(ArenaWatchPacket.CLOSED);
            }
            super.removed();
        }
    }
}
