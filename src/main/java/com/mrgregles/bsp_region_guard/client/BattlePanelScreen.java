package com.mrgregles.bsp_region_guard.client;

import com.mrgregles.bsp_region_guard.api.Cuboid;
import com.mrgregles.bsp_region_guard.network.RegionActionPacket;
import com.mrgregles.bsp_region_guard.network.RegionDetailPacket;
import com.mrgregles.bsp_region_guard.network.RegionListPacket;
import com.mrgregles.bsp_region_guard.network.RegionNetwork;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The battle panel (D245, D254 layout A): a small card on the right of the game view for running one arena's battle
 * without the full admin screen. Opens with a key (none set at first), {@code /rg arena panel} or OPEN BATTLE PANEL on
 * the ARENA tab. Shows the arena the admin stands in, else the nearest; the name at the top switches to the next one.
 * The game stays in view; the server is asked for the arena again every second.
 */
public class BattlePanelScreen extends HoloScreen {
    private static final int W = 150, H = 196;
    private static final int BG = 0xF010151C, INSET = 0xFF0C0E12, LINE = 0xFF2A2F3A, TQ = 0xFF19D3B0, VIO = 0xFFB58CFF, GOLD = 0xFFFFD23A,
            BAD = 0xFFFF6B5C, TEXT = 0xFFE6EAF2, MUTED = 0xFF9AA3B5, RED = RegionScreen.RED, WARN = RegionScreen.WARN, HINT = RegionScreen.HINT,
            DIM = RegionScreen.DIM, DIM_LINE = RegionScreen.DIM_LINE;

    @Nullable
    private String arena;
    @Nullable
    private final Screen parent;
    private EditBox time;
    private final List<Hit> hits = new ArrayList<>();
    private int ticks;
    @Nullable
    private String answer;
    private boolean answerOk;
    private long answerAt;
    /** The length shown in the time field, so a new detail only refills it when the arena's own time changed. */
    private int shownLength = -1;

    private record Hit(int x, int y, int w, int h, Runnable action) {
        boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    /** {@code arena} null picks the one the admin stands in, else the nearest; {@code parent} is where FULL SETTINGS and Esc go back to. */
    public BattlePanelScreen(@Nullable String arena, @Nullable Screen parent) {
        super(Component.literal(Tr.t("arena.panel_title")), W, H);
        this.arena = arena != null ? arena : nearest();
        this.parent = parent;
    }

    // ------------------------------------------------------------------ data

    /** The arenas of this world, nearest first. */
    private static List<RegionListPacket.Summary> arenas() {
        RegionListPacket l = RegionClient.list();
        List<RegionListPacket.Summary> out = new ArrayList<>();
        if (l == null || l.remote()) {
            return out;
        }
        for (RegionListPacket.Summary s : l.regions()) {
            if (s.type().equals("arena") && s.bounds() != null) {
                out.add(s);
            }
        }
        var mc = net.minecraft.client.Minecraft.getInstance();
        if (mc.player != null) {
            double px = mc.player.getX(), pz = mc.player.getZ();
            out.sort(Comparator.comparingDouble(s -> distance(s.bounds(), px, pz)));
        }
        return out;
    }

    /** 0 inside the box (of any shape), else the flat distance to it. */
    private static double distance(Cuboid b, double x, double z) {
        double dx = Math.max(Math.max(b.minX() - x, 0), x - (b.maxX() + 1)), dz = Math.max(Math.max(b.minZ() - z, 0), z - (b.maxZ() + 1));
        return Math.hypot(dx, dz);
    }

    @Nullable
    private static String nearest() {
        List<RegionListPacket.Summary> all = arenas();
        return all.isEmpty() ? null : all.get(0).id();
    }

    @Nullable
    private RegionDetailPacket detail() {
        RegionDetailPacket d = RegionClient.detail();
        return d != null && d.id().equals(arena) ? d : null;
    }

    private void ask() {
        if (arena != null) {
            RegionNetwork.CHANNEL.sendToServer(RegionActionPacket.of(RegionActionPacket.SELECT, arena));
        }
    }

    private void act(String action, String a) {
        if (arena != null) {
            RegionNetwork.CHANNEL.sendToServer(RegionActionPacket.of(action, arena, a));
        }
    }

    void onDetail(RegionDetailPacket msg) {
        if (msg.id().equals(arena) && time != null && !time.isFocused()) {
            ArenaView a = ArenaView.of(msg.data(), RegionClient.detailAt());
            if (a.length() != shownLength) {
                shownLength = a.length();
                time.setValue(ArenaView.clock(a.length()));
            }
        }
    }

    void onAnswer(String text, boolean ok) {
        answer = text;
        answerOk = ok;
        answerAt = net.minecraft.Util.getMillis();
    }

    // ------------------------------------------------------------------ setup

    private int left() {
        return width - W - 8;
    }

    private int top() {
        return Math.max(4, (height - H) / 2 - 20);
    }

    @Override
    protected void layout() {
        time = new EditBox(font, left() + 7, top() + 63, 30, 10, Component.literal(Tr.t("arena.time_hint")));
        time.setBordered(false);
        time.setMaxLength(9);
        time.setFilter(t -> t.matches("[0-9:hms ]*"));
        addRenderableWidget(time);
        shownLength = -1;
        RegionDetailPacket d = detail();
        if (d != null) {
            onDetail(d);
        }
        ask();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void tick() {
        super.tick();
        time.tick();
        if (++ticks % 20 == 0) {
            ask();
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
        if (time.isFocused() && (keyCode == 257 || keyCode == 335)) { // Enter starts with the time typed
            act(RegionActionPacket.ARENA_START, time.getValue().trim());
            time.setFocused(false);
            setFocused(null);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    // ------------------------------------------------------------------ drawing

    private void text(GuiGraphics g, String s, int x, int y, int colour, float scale) {
        RegionScreen.text(g, font, s, x, y, colour, scale);
    }

    private String fit(String s, int room, float scale) {
        int px = (int) (room / scale);
        return font.width(s) <= px ? s : font.plainSubstrByWidth(s, px - font.width("...")) + "...";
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
        int tw = (int) (font.width(label) * 0.6f);
        text(g, label, x + (w - tw) / 2, y + (int) ((h - 5) / 2f), on ? colour : MUTED, 0.6f);
        if (action != null) {
            hits.add(new Hit(x, y, w, h, action));
        }
    }

    @Override
    protected void draw(GuiGraphics g, int mouseX, int mouseY, float partial) {
        hits.clear();
        int x = left(), y = top();
        g.fill(x, y, x + W, y + H, BG);
        frame(g, x, y, W, H, LINE);
        text(g, Tr.t("arena.panel_title"), x + 6, y + 6, GOLD, 0.75f);
        List<RegionListPacket.Summary> all = arenas();
        if (arena == null || all.stream().noneMatch(s -> s.id().equals(arena))) {
            arena = all.isEmpty() ? null : all.get(0).id();
        }
        if (arena == null) {
            text(g, Tr.t("arena.no_arenas"), x + 6, y + 22, MUTED, 0.6f);
            time.setVisible(false);
            super.draw(g, mouseX, mouseY, partial);
            return;
        }
        String name = arena;
        chip(g, x + W - 76, y + 4, 70, 11, fit(name, 60, 0.6f) + (all.size() > 1 ? " >" : ""), false, TEXT, all.size() > 1 ? () -> {
            int i = 0;
            for (int k = 0; k < all.size(); k++) {
                if (all.get(k).id().equals(arena)) {
                    i = k;
                }
            }
            arena = all.get((i + 1) % all.size()).id();
            shownLength = -1;
            ask();
        } : null);
        RegionDetailPacket d = detail();
        if (d == null) {
            text(g, "...", x + 6, y + 24, MUTED, 0.75f);
            time.setVisible(false);
            super.draw(g, mouseX, mouseY, partial);
            return;
        }
        time.setVisible(true);
        ArenaView a = ArenaView.of(d.data(), RegionClient.detailAt());
        int left = a.leftNow();
        String clock = ArenaView.clock(a.running() ? left : a.length());
        text(g, clock, x + 6, y + 22, a.running() ? RED : MUTED, 2f);
        String sub = a.running() ? Tr.t("arena.of", ArenaView.clock(a.length())) + ", " + (a.pvp() ? Tr.t("arena.pvp_on") : Tr.t("arena.pvp_off")) : Tr.t("arena.ready");
        text(g, fit(sub, W - 12 - (int) (font.width(clock) * 2f), 0.5f), x + 12 + (int) (font.width(clock) * 2f), y + 32, HINT, 0.5f);
        int barW = W - 12;
        g.fill(x + 6, y + 42, x + 6 + barW, y + 45, 0xFF1A1F28);
        if (a.running() && a.length() > 0) {
            g.fill(x + 6, y + 42, x + 6 + (int) (barW * Math.min(1.0, left / (double) a.length())), y + 45, RED);
        }
        // the time field, START, STOP, PVP
        g.fill(x + 5, y + 60, x + 40, y + 73, 0xFF050608);
        frame(g, x + 5, y + 60, 35, 13, time.isFocused() ? TQ : LINE);
        chip(g, x + 43, y + 60, 32, 13, Tr.t("arena.start"), true, TQ, () -> act(RegionActionPacket.ARENA_START, time.getValue().trim()));
        chip(g, x + 78, y + 60, 30, 13, Tr.t("arena.stop"), true, BAD, () -> act(RegionActionPacket.ARENA_STOP, ""));
        chip(g, x + 111, y + 60, 33, 13, a.pvp() ? Tr.t("arena.pvp_on") : Tr.t("arena.pvp_off"), a.pvp(), RED, () -> act(RegionActionPacket.ARENA_PVP, a.pvp() ? "off" : "on"));
        // FIGHTERS
        text(g, Tr.t("arena.fighters"), x + 6, y + 80, GOLD, 0.6f);
        if (a.running()) {
            text(g, Tr.t("arena.alive", a.alive(), a.fighters().size()), x + 50, y + 81, HINT, 0.5f);
        }
        int ry = y + 90, rows = 10;
        if (a.fighters().isEmpty()) {
            text(g, fit(a.running() ? Tr.t("arena.no_fighters") : Tr.t("arena.no_battle"), W - 12, 0.5f), x + 6, ry, HINT, 0.5f);
        }
        for (int i = 0; i < a.fighters().size() && i < rows; i++) {
            ArenaView.Fighter f = a.fighters().get(i);
            if (i == rows - 1 && a.fighters().size() > rows) {
                text(g, Tr.t("arena.more", a.fighters().size() - i), x + 6, ry, HINT, 0.5f);
                break;
            }
            boolean late = f.state().equals("late");
            text(g, fit(f.name(), late ? 52 : 70, 0.6f), x + 6, ry, TEXT, 0.6f);
            text(g, fit(RegionScreen.fighterState(a, f), late ? 44 : 62, 0.5f), x + (late ? 60 : 80), ry + 1, RegionScreen.fighterColour(f), 0.5f);
            if (late) { // D244: no penalty for a crash
                String who = f.name();
                g.fill(x + W - 36, ry - 1, x + W - 6, ry + 8, INSET);
                frame(g, x + W - 36, ry - 1, 30, 9, WARN);
                text(g, Tr.t("arena.crashed"), x + W - 33, ry + 1, WARN, 0.45f);
                hits.add(new Hit(x + W - 36, ry - 1, 30, 9, () -> act(RegionActionPacket.ARENA_CRASHED, who)));
            }
            ry += 9;
        }
        // FULL SETTINGS, the answer line
        chip(g, x + 6, y + H - 26, 64, 11, Tr.t("arena.full_settings"), false, TEXT, () -> {
            if (minecraft == null) {
                return;
            }
            if (parent instanceof RegionScreen) {
                minecraft.setScreen(parent);
            } else {
                minecraft.setScreen(new RegionScreen(arena, RegionScreen.ARENA_TAB, false));
                RegionNetwork.CHANNEL.sendToServer(RegionActionPacket.of(RegionActionPacket.SELECT, arena));
            }
        });
        text(g, Tr.t("arena.esc_closes"), x + 76, y + H - 23, HINT, 0.5f);
        if (answer != null && net.minecraft.Util.getMillis() - answerAt < 6000) {
            text(g, fit(answer, W - 12, 0.5f), x + 6, y + H - 11, answerOk ? TQ : BAD, 0.5f);
        }
        super.draw(g, mouseX, mouseY, partial);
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
