package com.mrgregles.bsp_region_guard.client;

import com.mrgregles.bsp_region_guard.network.ArenaPlanActionPacket;
import com.mrgregles.bsp_region_guard.network.LootTiersPacket;
import com.mrgregles.bsp_region_guard.network.RegionNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * LOOT TIERS (E6, D345, D346, D353 look 8B "tier cards", D358): the server's five loot tiers side by side, each with
 * its name, LOOTR or SHARED chests, its loot tables (+ TABLE, × to remove) and its guards' scale. Opened from TERRAIN
 * PROFILES; every change goes to the server at once.
 */
public class LootTiersScreen extends HoloScreen {
    static final int W = 420, H = 236;
    private static final int BG = 0xF010151C, LINE = 0xFF2A2F3A, INSET = 0xFF0C0E12, TQ = 0xFF19D3B0, GOLD = 0xFFFFD23A, TEXT = 0xFFE6EAF2,
            MUTED = 0xFF9AA3B5, HINT = RegionScreen.HINT, BAD = 0xFFFF6B5C, WARN = RegionScreen.WARN;
    private static final int TOP = 20, CARD_H = 186;

    private LootTiersPacket msg;
    private long answerAt;
    @Nullable
    private final Screen parent;
    private final EditBox[] names = new EditBox[5], adds = new EditBox[5];
    private final List<Hit> hits = new ArrayList<>();

    private record Hit(int x, int y, int w, int h, Runnable action) {
        boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    LootTiersScreen(LootTiersPacket msg, @Nullable Screen parent) {
        super(Component.literal(Tr.t("loot.title")), W, H);
        this.msg = msg;
        this.parent = parent;
    }

    public static void receive(LootTiersPacket msg) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof LootTiersScreen s) {
            s.msg = msg;
            s.answerAt = System.currentTimeMillis();
            s.fill(false);
            return;
        }
        if (msg.open()) {
            mc.setScreen(new LootTiersScreen(msg, mc.screen));
        }
    }

    /** Asks the server for the tiers; the page opens when they come. */
    static void open() {
        RegionNetwork.CHANNEL.sendToServer(new ArenaPlanActionPacket("loot-open", "", "", "", ""));
    }

    private void edit(String key, String whatValue) {
        RegionNetwork.CHANNEL.sendToServer(new ArenaPlanActionPacket("loot", "", "", key, whatValue));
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

    private int cardW() {
        return (W - 12 - 4 * 5) / 5;
    }

    @Override
    protected void layout() {
        int cw = cardW();
        for (int i = 0; i < 5; i++) {
            int cx = left() + 6 + i * (cw + 5);
            names[i] = box(cw - 10, 20, "[\\p{L}\\p{N} '\\-]*");
            names[i].setPosition(cx + 5, top() + TOP + 6);
            adds[i] = box(cw - 10, 128, "[a-z0-9_.:/\\-]*");
            adds[i].setPosition(cx + 5, top() + TOP + CARD_H - 40);
            adds[i].setHint(Component.literal(Tr.t("loot.add_hint")));
        }
        fill(true);
    }

    private EditBox box(int w, int max, String filter) {
        EditBox b = new EditBox(font, 0, 0, w, 10, Component.empty());
        b.setBordered(false);
        b.setMaxLength(max);
        b.setFilter(t -> t.matches(filter));
        return addRenderableWidget(b);
    }

    private void fill(boolean force) {
        for (int i = 0; i < 5 && names[i] != null; i++) {
            boolean has = i < msg.tiers().size();
            names[i].setVisible(has);
            adds[i].setVisible(has);
            if (has && (force || !names[i].isFocused())) {
                names[i].setValue(msg.tiers().get(i).name());
            }
        }
    }

    @Override
    public void onClose() {
        if (minecraft != null) {
            minecraft.setScreen(parent);
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        boolean enter = keyCode == 257 || keyCode == 335;
        for (int i = 0; i < 5 && i < msg.tiers().size(); i++) {
            String key = msg.tiers().get(i).key();
            if (enter && names[i].isFocused()) {
                edit(key, "name " + names[i].getValue().trim());
                setFocused(null);
                return true;
            }
            if (enter && adds[i].isFocused()) {
                if (!adds[i].getValue().isBlank()) {
                    edit(key, "add " + adds[i].getValue().trim());
                }
                adds[i].setValue("");
                setFocused(null);
                return true;
            }
            if (keyCode == 256 && (names[i].isFocused() || adds[i].isFocused())) {
                adds[i].setValue("");
                fill(true);
                setFocused(null);
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    // ------------------------------------------------------------------ drawing

    private void text(GuiGraphics g, String s, int x, int y, int colour, float scale) {
        RegionScreen.text(g, font, s, x, y, colour, scale);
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

    private void chip(GuiGraphics g, int x, int y, int w, int h, String label, boolean on, int colour, @Nullable Runnable action) {
        g.fill(x, y, x + w, y + h, on ? (colour & 0xFFFFFF) | 0x22000000 : INSET);
        frame(g, x, y, w, h, on ? colour : LINE);
        int tw = (int) (font.width(label) * 0.5f);
        text(g, label, x + (w - tw) / 2, y + (int) ((h - 4) / 2f), on ? colour : MUTED, 0.5f);
        if (action != null) {
            hits.add(new Hit(x, y, w, h, action));
        }
    }

    private static void field(GuiGraphics g, EditBox b) {
        g.fill(b.getX() - 2, b.getY() - 2, b.getX() + b.getWidth() + 2, b.getY() + 10, 0xFF050608);
        frame(g, b.getX() - 2, b.getY() - 2, b.getWidth() + 4, 12, b.isFocused() ? TQ : LINE);
    }

    @Override
    protected void draw(GuiGraphics g, int mouseX, int mouseY, float partial) {
        hits.clear();
        int x = left(), y = top();
        g.fill(x, y, x + W, y + H, BG);
        frame(g, x, y, W, H, LINE);
        text(g, Tr.t("loot.title"), x + 6, y + 6, GOLD, 0.75f);
        text(g, Tr.t("loot.every_arena"), x + 70, y + 8, HINT, 0.5f);
        int cw = cardW();
        for (int i = 0; i < msg.tiers().size() && i < 5; i++) {
            LootTiersPacket.Tier t = msg.tiers().get(i);
            int colour = 0xFF000000 | t.colour(), cx = x + 6 + i * (cw + 5), cy = y + TOP;
            g.fill(cx, cy, cx + cw, cy + CARD_H, i == 4 ? (colour & 0xFFFFFF) | 0x14000000 : 0xCC0C0E12);
            frame(g, cx, cy, cw, CARD_H, (colour & 0xFFFFFF) | 0xB0000000);
            g.fill(cx, cy, cx + cw, cy + 2, colour);
            String key = t.key();
            text(g, Tr.t("loot.chest"), cx + 5, cy + 22, HINT, 0.45f);
            int half = (cw - 12) / 2;
            chip(g, cx + 5, cy + 28, half, 10, Tr.t("loot.lootr"), t.lootr(), TQ, () -> edit(key, "chest lootr"));
            chip(g, cx + 7 + half, cy + 28, half, 10, Tr.t("loot.shared"), !t.lootr(), GOLD, () -> edit(key, "chest shared"));
            text(g, fit(t.lootr() ? Tr.t("loot.lootr_hint") : Tr.t("loot.shared_hint"), cw - 10, 0.4f), cx + 5, cy + 41, HINT, 0.4f);
            text(g, Tr.t("loot.tables"), cx + 5, cy + 50, HINT, 0.45f);
            int ty = cy + 57;
            if (t.tables().isEmpty()) {
                text(g, fit(Tr.t("loot.no_tables"), cw - 10, 0.45f), cx + 5, ty, WARN, 0.45f);
            }
            for (String table : t.tables()) {
                if (ty > cy + CARD_H - 56) {
                    break;
                }
                int colon = table.indexOf(':');
                text(g, fit(table.substring(0, Math.max(0, colon + 1)), cw - 20, 0.4f), cx + 5, ty, HINT, 0.4f);
                text(g, fit(table.substring(colon + 1).replace("chests/", ""), cw - 20, 0.45f), cx + 5, ty + 5, TEXT, 0.45f);
                chip(g, cx + cw - 13, ty + 1, 9, 9, "x", true, BAD, () -> edit(key, "remove " + table));
                ty += 13;
            }
            if (key.equals("champion") && t.tables().size() == 1 && t.tables().get(0).endsWith("arena_champion")) {
                text(g, fit(Tr.t("loot.champion_empty"), cw - 10, 0.4f), cx + 5, ty, WARN, 0.4f);
            }
            text(g, Tr.t("loot.guards"), cx + 5, cy + CARD_H - 24, HINT, 0.45f);
            text(g, "x" + trim(t.guardScale()), cx + 5, cy + CARD_H - 17, TEXT, 0.8f);
            double s = t.guardScale();
            chip(g, cx + cw - 30, cy + CARD_H - 18, 11, 10, "-", true, TEXT, () -> edit(key, "scale " + Math.max(1, s - 0.5)));
            chip(g, cx + cw - 17, cy + CARD_H - 18, 11, 10, "+", true, TEXT, () -> edit(key, "scale " + Math.min(10, s + 0.5)));
        }
        if (!msg.answer().isEmpty() && System.currentTimeMillis() - answerAt < 6000) {
            text(g, fit(msg.answer(), W - 60, 0.5f), x + 6, y + H - 10, msg.ok() ? TQ : BAD, 0.5f);
        } else {
            text(g, Tr.t("loot.hint"), x + 6, y + H - 10, HINT, 0.45f);
        }
        chip(g, x + W - 40, y + H - 14, 34, 11, Tr.t("settings.back"), false, TEXT, this::onClose);
        for (int i = 0; i < 5; i++) {
            if (names[i] != null && names[i].isVisible()) {
                field(g, names[i]);
                field(g, adds[i]);
            }
        }
        super.draw(g, mouseX, mouseY, partial);
    }

    static String trim(double d) {
        return d == Math.rint(d) ? String.valueOf((long) d) : String.format(Locale.ROOT, "%.1f", d);
    }

    @Override
    protected boolean onClick(double mx, double my, int button) {
        for (Hit h : List.copyOf(hits)) {
            if (h.contains(mx, my)) {
                h.action().run();
                return true;
            }
        }
        return super.onClick(mx, my, button);
    }
}
