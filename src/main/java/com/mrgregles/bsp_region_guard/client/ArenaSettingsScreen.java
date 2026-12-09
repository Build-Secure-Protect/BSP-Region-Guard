package com.mrgregles.bsp_region_guard.client;

import com.mrgregles.bsp_region_guard.network.RegionActionPacket;
import com.mrgregles.bsp_region_guard.network.RegionDetailPacket;
import com.mrgregles.bsp_region_guard.network.RegionListPacket;
import com.mrgregles.bsp_region_guard.network.RegionNetwork;
import com.mrgregles.bsp_region_guard.api.Cuboid;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * ARENA SETTINGS (D291, D293, layout A "page list"): an arena's settings on pages down the left. BATTLE holds what
 * the ARENA tab used to (battle, fighters, shape and height, exit spot, combat log); PODIUM &amp; SKY the podium spots
 * and the winners' line (E1) and the sky timer (E2); CAMERAS the cameras, viewers and viewing signs with a small map
 * (E3, D321); INSURANCE the insurance tiers as cards, with the stands and who is covered (E4, D333); TERRAIN holds
 * REGENERATE, ROTATE / RANDOM and TERRAIN PROFILES. Every change goes to the server at once through the same actions
 * as the ARENA tab; the arena is asked for again every second.
 */
public class ArenaSettingsScreen extends HoloScreen {
    static final int W = 420, H = 236;
    private static final int BG = 0xF010151C, INSET = 0xFF0C0E12, LINE = 0xFF2A2F3A, TQ = 0xFF19D3B0, VIO = 0xFFB58CFF, GOLD = 0xFFFFD23A,
            BAD = 0xFFFF6B5C, TEXT = 0xFFE6EAF2, MUTED = 0xFF9AA3B5, RED = RegionScreen.RED, HINT = RegionScreen.HINT, WARN = RegionScreen.WARN,
            DIM = RegionScreen.DIM, DIM_LINE = RegionScreen.DIM_LINE;
    private static final String[] PAGES = {"battle", "extraction", "schedule", "podium", "cameras", "insurance", "terrain"};
    private static final int P_BATTLE = 0, P_EXTRACTION = 1, P_SCHEDULE = 2, P_PODIUM = 3, P_CAMERAS = 4, P_INSURANCE = 5;
    /** SCHEDULE (20B): the first quarter-hour row shown, the picked cell (day 0 to 6, minute) or -1, the mouse button of the click. */
    private int schedRow = 64, pickDay = -1, pickMinute = -1, clickButton;
    private EditBox schedLength;
    private static final int PAGE_W = 86, CX = 96, CW = W - CX - 6, TOP = 20, BOTTOM = H - 14;

    private final String arena;
    @Nullable
    private final Screen parent;
    private int page;
    private int ticks;
    private EditBox time, bottom, top, login, skyHeight, skyEast, skySouth, skySize, camName, raidEvery, raidOpenAfter;
    /** MODE (X4): the mode clicked once and when (switching asks twice). */
    @Nullable
    private String armedMode;
    private long armedModeAt;
    /** CAMERAS: the camera being renamed (-1 none), the one whose DEL was clicked once and when, the small map. */
    private int renaming = -1, armedDel = -1, mapHover = -1;
    private long armedAt;
    private final ArenaMiniMap miniMap = new ArenaMiniMap();
    private final List<ArenaMiniMap.Cam> mapCams = new ArrayList<>();
    /** INSURANCE: the four visible tier cards' name and price fields, the first card shown, the tier whose DELETE was clicked once. */
    private static final int INS_VISIBLE = 4;
    private final EditBox[] tierNames = new EditBox[INS_VISIBLE], tierPrices = new EditBox[INS_VISIBLE];
    private int insScroll, armedTier = -1;
    private long armedTierAt;
    private final List<Hit> hits = new ArrayList<>();
    /** What a right-click may do: only the SCHEDULE grid's cells (audit). */
    private final List<Hit> rightHits = new ArrayList<>();
    @Nullable
    private String answer;
    private boolean answerOk;
    private long answerAt;

    private record Hit(int x, int y, int w, int h, Runnable action) {
        boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    public ArenaSettingsScreen(String arena, @Nullable Screen parent) {
        super(Component.literal(Tr.t("settings.title")), W, H);
        this.arena = arena;
        this.parent = parent;
    }

    @Override
    protected float sizeFactor() {
        return 0.8f;
    }

    // ------------------------------------------------------------------ data

    @Nullable
    private RegionDetailPacket detail() {
        RegionDetailPacket d = RegionClient.detail();
        return d != null && d.id().equals(arena) ? d : null;
    }

    @Nullable
    private RegionListPacket.Summary summary() {
        RegionListPacket l = RegionClient.list();
        return l == null ? null : l.find(arena);
    }

    private void act(String action, String a) {
        RegionNetwork.CHANNEL.sendToServer(RegionActionPacket.of(action, arena, a));
    }

    void onDetail(RegionDetailPacket msg) {
        if (msg.id().equals(arena)) {
            fill(false);
            fillInsurance(false);
        }
    }

    void onAnswer(String text, boolean ok) {
        answer = text;
        answerOk = ok;
        answerAt = net.minecraft.Util.getMillis();
    }

    /** The fields from the arena's detail; a field being typed in keeps its text unless {@code force}. */
    private void fill(boolean force) {
        RegionDetailPacket d = detail();
        if (d == null || time == null) {
            return;
        }
        ArenaView a = ArenaView.of(d.data(), RegionClient.detailAt());
        if (force || !time.isFocused()) {
            time.setValue(ArenaView.clock(a.length()));
        }
        if (force || !login.isFocused()) {
            login.setValue(ArenaView.clock(a.loginTime()));
        }
        Map<String, String> data = d.data();
        if (force || !skyHeight.isFocused() && !skyEast.isFocused() && !skySouth.isFocused() && !skySize.isFocused()) {
            skyHeight.setValue(data.getOrDefault("arena.skyHeight", "8"));
            skyEast.setValue(data.getOrDefault("arena.skyEast", "0"));
            skySouth.setValue(data.getOrDefault("arena.skySouth", "0"));
            skySize.setValue(data.getOrDefault("arena.skySize", "1.0"));
        }
        if (force || !raidEvery.isFocused()) {
            raidEvery.setValue(ArenaView.clock(number(data.getOrDefault("arena.raidEvery", "1800"))));
        }
        if (force || !raidOpenAfter.isFocused()) {
            raidOpenAfter.setValue(ArenaView.clock(number(data.getOrDefault("arena.raidOpenAfter", "120"))));
        }
        RegionListPacket.Summary s = summary();
        Cuboid b = s == null ? null : s.bounds();
        if (b != null && (force || !bottom.isFocused() && !top.isFocused())) {
            bottom.setValue(String.valueOf(b.minY()));
            top.setValue(String.valueOf(b.maxY()));
        }
    }

    // ------------------------------------------------------------------ setup

    private int left() {
        return (width - W) / 2;
    }

    private int topY() {
        return (height - H) / 2;
    }

    private EditBox box(int w, int max, String filter) {
        EditBox b = new EditBox(font, 0, 0, w, 10, Component.empty());
        b.setBordered(false);
        b.setMaxLength(max);
        b.setFilter(t -> t.matches(filter));
        return addRenderableWidget(b);
    }

    @Override
    protected void layout() {
        int x = left() + CX, y = topY() + TOP;
        int colW = (CW - 4) / 2;
        time = box(26, 9, "[0-9:hms ]*");
        time.setPosition(x + 6, y + 38);
        bottom = box(22, 5, "-?\\d*");
        bottom.setPosition(x + colW + 4 + 40, y + 20);
        top = box(22, 5, "-?\\d*");
        top.setPosition(x + colW + 4 + 74, y + 20);
        login = box(24, 9, "[0-9:hms ]*");
        login.setPosition(x + colW + 4 + 50, y + 85);
        int sy = y + 80 + 28; // the SKY TIMER card's field row on PODIUM & SKY
        skyHeight = box(20, 3, "\\d*");
        skyHeight.setPosition(x + 32, sy);
        skyEast = box(22, 4, "-?\\d*");
        skyEast.setPosition(x + 82, sy);
        skySouth = box(22, 4, "-?\\d*");
        skySouth.setPosition(x + 136, sy);
        skySize = box(22, 4, "[0-9.]*");
        skySize.setPosition(x + 182, sy);
        raidEvery = box(28, 9, "[0-9:hms ]*");
        raidEvery.setPosition(x + 118, y + 40);
        raidOpenAfter = box(28, 9, "[0-9:hms ]*");
        raidOpenAfter.setPosition(x + 62, y + 95);
        schedLength = box(34, 9, "[0-9:hms ]*");
        schedLength.setHint(Component.literal(Tr.t("schedule.arenas_length")));
        camName = box(84, com.mrgregles.bsp_region_guard.arena.ArenaCameras.MAX_NAME, "[\\p{L}\\p{N} _'\\-]*");
        camName.setPosition(x + 6, y + 118);
        camName.setHint(Component.literal(Tr.t("cameras.name_hint")));
        for (int k = 0; k < INS_VISIBLE; k++) {
            tierNames[k] = box(64, com.mrgregles.bsp_region_guard.arena.ArenaInsurance.MAX_NAME, "[\\p{L}\\p{N} _'\\-]*");
            tierPrices[k] = box(56, 13, "[0-9,]*");
        }
        fill(true);
        fillInsurance(true);
        act(RegionActionPacket.SELECT, "");
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void tick() {
        super.tick();
        if (++ticks % 20 == 0) {
            act(RegionActionPacket.SELECT, "");
        }
    }

    @Override
    public void onClose() {
        if (minecraft != null) {
            minecraft.setScreen(parent);
        }
    }

    @Override
    public void removed() {
        miniMap.release();
        super.removed();
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        boolean enter = keyCode == 257 || keyCode == 335;
        boolean sky = skyHeight.isFocused() || skyEast.isFocused() || skySouth.isFocused() || skySize.isFocused();
        if (enter && sky) {
            if (skyHeight.isFocused()) {
                act(RegionActionPacket.ARENA_SKY, "height " + skyHeight.getValue().trim());
            } else if (skySize.isFocused()) {
                act(RegionActionPacket.ARENA_SKY, "size " + skySize.getValue().trim());
            } else {
                act(RegionActionPacket.ARENA_SKY, "offset " + skyEast.getValue().trim() + " " + skySouth.getValue().trim());
            }
            setFocused(null);
            return true;
        }
        if (enter && schedLength.isFocused() && pickDay >= 0) {
            act(RegionActionPacket.ARENA_SCHEDULE, "celllen " + com.mrgregles.bsp_region_guard.arena.ArenaSchedule.DAYS.get(pickDay) + " " + hhmm(pickMinute) + " "
                    + schedLength.getValue().trim());
            setFocused(null);
            return true;
        }
        if (enter && raidEvery.isFocused()) {
            act(RegionActionPacket.ARENA_RAID, "every " + raidEvery.getValue().trim());
            setFocused(null);
            return true;
        }
        if (enter && raidOpenAfter.isFocused()) {
            act(RegionActionPacket.ARENA_RAID, "open-after " + raidOpenAfter.getValue().trim());
            setFocused(null);
            return true;
        }
        if (keyCode == 256 && (raidEvery.isFocused() || raidOpenAfter.isFocused())) {
            fill(true);
            setFocused(null);
            return true;
        }
        if (enter && insuranceEnter()) {
            return true;
        }
        if (keyCode == 256 && insuranceFocused()) {
            fillInsurance(true);
            setFocused(null);
            return true;
        }
        if (enter && camName.isFocused()) {
            cameraName();
            return true;
        }
        if (keyCode == 256 && camName.isFocused()) {
            renaming = -1;
            camName.setValue("");
            setFocused(null);
            return true;
        }
        if (keyCode == 256 && (sky || time.isFocused() || bottom.isFocused() || top.isFocused() || login.isFocused())) {
            fill(true);
            setFocused(null);
            return true;
        }
        if (enter && time.isFocused()) {
            act(RegionActionPacket.ARENA_START, time.getValue().trim()); // Enter starts the battle with the time typed
            setFocused(null);
            return true;
        }
        if (enter && (bottom.isFocused() || top.isFocused())) {
            act(RegionActionPacket.ARENA_HEIGHT, bottom.getValue().trim() + " " + top.getValue().trim());
            setFocused(null);
            return true;
        }
        if (enter && login.isFocused()) {
            act(RegionActionPacket.ARENA_LOGINTIME, login.getValue().trim());
            setFocused(null);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    // ------------------------------------------------------------------ helpers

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

    private static void card(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, 0xCC0C0E12);
        frame(g, x, y, w, h, LINE);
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

    // ------------------------------------------------------------------ drawing

    @Override
    protected void draw(GuiGraphics g, int mouseX, int mouseY, float partial) {
        hits.clear();
        rightHits.clear();
        int x = left(), y = topY();
        g.fill(x, y, x + W, y + H, BG);
        frame(g, x, y, W, H, LINE);
        text(g, Tr.t("settings.title"), x + 6, y + 6, GOLD, 0.75f);
        RegionListPacket.Summary s = summary();
        RegionDetailPacket d = detail();
        String what = s == null ? arena : arena + "  " + s.shape() + (s.bounds() == null ? "" : ", y " + s.bounds().minY() + " to " + s.bounds().maxY());
        text(g, fit(what, 200, 0.5f), x + 96, y + 8, HINT, 0.5f);
        // the page list; in an extraction arena PODIUM & SKY and INSURANCE are greyed (no podium in raids, D394; no insurance, D397)
        int py = y + TOP;
        boolean extraction = d != null && "extraction".equals(d.data().get("arena.mode"));
        for (int i = 0; i < PAGES.length; i++) {
            int ry = py + i * 14, pi = i;
            boolean on = page == i, grey = extraction && (i == P_PODIUM || i == P_INSURANCE);
            g.fill(x + 4, ry, x + 4 + PAGE_W, ry + 13, on ? 0x22FF5A5A : INSET);
            if (on) {
                g.fill(x + 4, ry, x + 5, ry + 13, RED);
            }
            text(g, Tr.t("settings_page." + PAGES[i]), x + 9, ry + 4, on ? grey ? MUTED : TEXT : grey ? DIM : MUTED, 0.6f);
            hits.add(new Hit(x + 4, ry, PAGE_W, 13, () -> {
                page = pi;
                setFocused(null);
            }));
        }
        chip(g, x + 4, y + BOTTOM - 12, 40, 11, Tr.t("settings.back"), false, TEXT, this::onClose);
        boolean battle = page == P_BATTLE && d != null && s != null;
        time.setVisible(battle);
        bottom.setVisible(battle);
        top.setVisible(battle);
        login.setVisible(battle);
        boolean raid = page == P_EXTRACTION && d != null && s != null && s.type().equals("arena") && extraction;
        raidEvery.setVisible(raid);
        raidOpenAfter.setVisible(raid);
        boolean sched = page == P_SCHEDULE && d != null && s != null && s.type().equals("arena") && pickDay >= 0;
        schedLength.setVisible(sched);
        boolean podium = page == P_PODIUM && d != null && s != null && s.type().equals("arena");
        skyHeight.setVisible(podium);
        skyEast.setVisible(podium);
        skySouth.setVisible(podium);
        skySize.setVisible(podium);
        boolean cameras = page == P_CAMERAS && d != null && s != null && s.type().equals("arena");
        camName.setVisible(cameras);
        boolean insurance = page == P_INSURANCE && d != null && s != null && s.type().equals("arena") && !extraction;
        if (!insurance) {
            for (int k = 0; k < INS_VISIBLE; k++) {
                tierNames[k].setVisible(false);
                tierPrices[k].setVisible(false);
            }
        }
        if (d == null || s == null) {
            text(g, "...", x + CX, y + TOP + 4, MUTED, 0.75f);
        } else if (!s.type().equals("arena")) {
            text(g, Tr.t("arena.not"), x + CX, y + TOP + 4, MUTED, 0.6f);
        } else {
            ArenaView a = ArenaView.of(d.data(), RegionClient.detailAt());
            int cx = x + CX, cy = y + TOP;
            switch (page) {
                case P_BATTLE -> drawBattle(g, cx, cy, a, s, d.data());
                case P_EXTRACTION -> drawExtraction(g, cx, cy, a, s, d.data(), mouseX, mouseY);
                case P_SCHEDULE -> drawSchedule(g, cx, cy, d.data(), mouseX, mouseY);
                case P_PODIUM -> drawPodium(g, cx, cy, d.data());
                case P_CAMERAS -> drawCameras(g, cx, cy, d.data(), s, a, mouseX, mouseY);
                case P_INSURANCE -> {
                    if (extraction) {
                        card(g, cx, cy, CW, 30);
                        text(g, Tr.t("settings_page.insurance"), cx + 4, cy + 4, GOLD, 0.6f);
                        text(g, fit(Tr.t("extraction.no_insurance"), CW - 8, 0.5f), cx + 4, cy + 17, MUTED, 0.5f);
                    } else {
                        drawInsurance(g, cx, cy, d.data(), insurance);
                    }
                }
                default -> drawTerrain(g, cx, cy, a);
            }
        }
        if (answer != null && net.minecraft.Util.getMillis() - answerAt < 6000) {
            text(g, fit(answer, CW, 0.55f), x + CX, y + H - 10, answerOk ? TQ : BAD, 0.55f);
        } else {
            text(g, Tr.t("settings.saves_at_once"), x + CX, y + H - 10, HINT, 0.5f);
        }
        if (podium) {
            field(g, skyHeight);
            field(g, skyEast);
            field(g, skySouth);
            field(g, skySize);
        }
        if (cameras) {
            field(g, camName);
        }
        for (int k = 0; k < INS_VISIBLE; k++) {
            if (tierNames[k].isVisible()) {
                field(g, tierNames[k]);
                field(g, tierPrices[k]);
            }
        }
        if (sched) {
            field(g, schedLength);
        }
        if (raid) {
            field(g, raidEvery);
            field(g, raidOpenAfter);
        }
        if (battle) {
            field(g, time);
            field(g, bottom);
            field(g, top);
            field(g, login);
        }
        super.draw(g, mouseX, mouseY, partial);
    }

    /** BATTLE: the cards the ARENA tab used to have. */
    private void drawBattle(GuiGraphics g, int x, int y, ArenaView a, RegionListPacket.Summary s, Map<String, String> data) {
        int colW = (CW - 4) / 2, rx = x + colW + 4, rw = CW - colW - 4;
        // BATTLE
        card(g, x, y, colW, 70);
        text(g, Tr.t("arena.battle"), x + 4, y + 4, GOLD, 0.6f);
        text(g, fit(a.running() ? Tr.n("arena.running", a.fighters().size()) : Tr.t("arena.ready"), colW - 40, 0.5f), x + 36, y + 5, a.running() ? RED : HINT, 0.5f);
        int left = a.leftNow();
        String clock = ArenaView.clock(a.running() ? left : a.length());
        text(g, clock, x + 4, y + 14, a.running() ? RED : MUTED, 1.4f);
        g.fill(x + 4, y + 29, x + colW - 4, y + 32, 0xFF1A1F28);
        if (a.running() && a.length() > 0) {
            g.fill(x + 4, y + 29, x + 4 + (int) ((colW - 8) * Math.min(1.0, left / (double) a.length())), y + 32, RED);
        }
        chip(g, x + 36, y + 36, 30, 11, Tr.t("arena.start"), true, TQ, () -> act(RegionActionPacket.ARENA_START, time.getValue().trim()));
        chip(g, x + 69, y + 36, 28, 11, Tr.t("arena.stop"), true, BAD, () -> act(RegionActionPacket.ARENA_STOP, ""));
        text(g, Tr.t("arena.pvp"), x + 4, y + 55, GOLD, 0.5f);
        chip(g, x + 22, y + 53, 20, 10, Tr.t("arena.on"), a.pvp(), RED, () -> act(RegionActionPacket.ARENA_PVP, "on"));
        chip(g, x + 44, y + 53, 20, 10, Tr.t("arena.off"), !a.pvp(), TEXT, () -> act(RegionActionPacket.ARENA_PVP, "off"));
        modeChips(g, x + 70, y + 53, colW - 74, data); // X4 (D381)
        // FIGHTERS
        int fy = y + 73, fh = BOTTOM - TOP - 73;
        card(g, x, fy, colW, fh);
        text(g, Tr.t("arena.fighters"), x + 4, fy + 4, GOLD, 0.6f);
        int ry = fy + 13, rows = Math.max(0, (fh - 14) / 8);
        if (a.fighters().isEmpty()) {
            text(g, fit(a.running() ? Tr.t("arena.no_fighters") : Tr.t("arena.no_battle"), colW - 8, 0.5f), x + 4, ry, HINT, 0.5f);
        }
        for (int i = 0; i < a.fighters().size() && i < rows; i++) {
            ArenaView.Fighter f = a.fighters().get(i);
            text(g, fit(f.name(), colW / 2, 0.5f), x + 4, ry, TEXT, 0.5f);
            String st = RegionScreen.fighterState(a, f);
            boolean late = f.state().equals("late");
            text(g, st, x + colW - 4 - (int) (font.width(st) * 0.5f) - (late ? 32 : 0), ry, RegionScreen.fighterColour(f), 0.5f);
            if (late) {
                String who = f.name();
                chip(g, x + colW - 34, ry - 2, 30, 8, Tr.t("arena.crashed"), false, WARN, () -> act(RegionActionPacket.ARENA_CRASHED, who));
            }
            ry += 8;
        }
        // SHAPE and HEIGHT
        card(g, rx, y, rw, 34);
        text(g, Tr.t("arena.shape"), rx + 4, y + 4, GOLD, 0.6f);
        String[][] shapes = {{"box", Tr.t("arena.box")}, {"circle", Tr.t("arena.circle")}, {"hexagon", Tr.t("arena.hexagon")}};
        for (int i = 0; i < shapes.length; i++) {
            String key = shapes[i][0];
            chip(g, rx + 34 + i * 28, y + 3, 26, 9, shapes[i][1], a.shape().equals(key), TQ, () -> act(RegionActionPacket.ARENA_SHAPE, key));
        }
        text(g, Tr.t("arena.height"), rx + 4, y + 21, GOLD, 0.5f);
        text(g, Tr.t("settings.to"), rx + 66, y + 21, HINT, 0.5f);
        chip(g, rx + rw - 28, y + 19, 24, 10, Tr.t("set"), true, TQ, () -> act(RegionActionPacket.ARENA_HEIGHT, bottom.getValue().trim() + " " + top.getValue().trim()));
        // EXIT SPOT
        int ey = y + 37;
        card(g, rx, ey, rw, 26);
        text(g, Tr.t("arena.exit"), rx + 4, ey + 4, GOLD, 0.6f);
        text(g, fit(a.exit().isEmpty() ? Tr.t("arena.exit_none") : a.exit(), rw - 50, 0.5f), rx + 46, ey + 5, a.exit().isEmpty() ? HINT : TEXT, 0.5f);
        chip(g, rx + 4, ey + 14, 36, 9, Tr.t("arena.set_here"), true, TQ, () -> act(RegionActionPacket.ARENA_EXIT, "set"));
        if (!a.exit().isEmpty()) {
            chip(g, rx + 43, ey + 14, 36, 9, Tr.t("arena.go_there"), false, TEXT, () -> act(RegionActionPacket.ARENA_EXIT, "go"));
            chip(g, rx + 82, ey + 14, 26, 9, Tr.t("clear"), true, BAD, () -> act(RegionActionPacket.ARENA_EXIT, "clear"));
        }
        // COMBAT LOG
        int ly = ey + 29;
        card(g, rx, ly, rw, 30);
        text(g, Tr.t("arena.combat_log"), rx + 4, ly + 4, GOLD, 0.6f);
        chip(g, rx + 56, ly + 3, 18, 9, Tr.t("arena.on"), a.combatLog(), WARN, () -> act(RegionActionPacket.ARENA_COMBATLOG, "on"));
        chip(g, rx + 76, ly + 3, 18, 9, Tr.t("arena.off"), !a.combatLog(), TEXT, () -> act(RegionActionPacket.ARENA_COMBATLOG, "off"));
        text(g, Tr.t("arena.login_time"), rx + 4, ly + 19, MUTED, 0.5f);
        text(g, Tr.t("arena.login_after"), rx + 80, ly + 19, HINT, 0.5f);
        if ("extraction".equals(data.get("arena.mode"))) { // audit X6: raids give 10 minutes to come back (D466), not this login time
            text(g, fit(Tr.t("extraction.raid_return"), rw - 8, 0.45f), rx + 4, ly + 34, WARN, 0.45f);
        } else {
            text(g, fit(Tr.t("settings.time_hint"), rw - 8, 0.45f), rx + 4, ly + 34, HINT, 0.45f);
        }
    }

    // ------------------------------------------------------------------ SCHEDULE (20B "week grid", D470 to D481)

    private static final int GRID_ROWS = 11;

    private static String hhmm(int minute) {
        return String.format(java.util.Locale.ROOT, "%02d:%02d", minute / 60, minute % 60);
    }

    @Override
    protected boolean onScroll(double mx, double my, double delta) {
        if (page == P_SCHEDULE) {
            schedRow = Math.max(0, Math.min(96 - GRID_ROWS, schedRow - (int) Math.signum(delta) * 2));
            return true;
        }
        return super.onScroll(mx, my, delta);
    }

    /** The week as a grid: a row every 15 minutes (D480), a column a day; red cells start an event. Then warnings, reach, minimum. */
    private void drawSchedule(GuiGraphics g, int x, int y, Map<String, String> data, int mouseX, int mouseY) {
        // the starts, by day and minute, with their lengths
        java.util.Map<Long, int[]> cells = new java.util.HashMap<>(); // (day, quarter) -> {exact minute, length}
        String all = data.getOrDefault("arena.schedTimes", "");
        for (String part : all.isEmpty() ? new String[0] : all.split(";")) {
            String[] b = part.split("\\|");
            if (b.length == 3) {
                String[] hm = b[0].split(":");
                int minute = number(hm[0]) * 60 + (hm.length > 1 ? number(hm[1]) : 0), days = number(b[1]), len = number(b[2]);
                int quarter = minute - minute % com.mrgregles.bsp_region_guard.arena.ArenaSchedule.GRID_STEP; // audit: 19:47 shows in 19:45's row
                for (int dd = 0; dd < 7; dd++) {
                    if ((days >> dd & 1) != 0) {
                        cells.put((long) dd << 32 | quarter, new int[]{minute, len});
                    }
                }
            }
        }
        int gh = 132;
        card(g, x, y, CW, gh);
        text(g, Tr.t("schedule.week"), x + 4, y + 4, GOLD, 0.6f);
        long next = Long.parseLong(data.getOrDefault("arena.schedNext", "-1").trim().isEmpty() ? "-1" : data.getOrDefault("arena.schedNext", "-1"));
        String nextText = next < 0 ? Tr.t("schedule.no_next") : Tr.t("schedule.next", ArenaView.clock((int) Math.max(0, (next - System.currentTimeMillis()) / 1000)));
        text(g, fit(nextText + " · " + data.getOrDefault("arena.schedZone", ""), CW - 70, 0.45f), x + 52, y + 5, HINT, 0.45f);
        int gx = x + 30, gy = y + 16, cw = (CW - 36) / 7, rh = 9;
        String[] dayNames = {Tr.t("schedule.mon"), Tr.t("schedule.tue"), Tr.t("schedule.wed"), Tr.t("schedule.thu"), Tr.t("schedule.fri"), Tr.t("schedule.sat"), Tr.t("schedule.sun")};
        for (int dd = 0; dd < 7; dd++) {
            text(g, dayNames[dd], gx + dd * cw + (cw - (int) (font.width(dayNames[dd]) * 0.5f)) / 2, gy, GOLD, 0.5f);
        }
        for (int row = 0; row < GRID_ROWS; row++) {
            int minute = (schedRow + row) * com.mrgregles.bsp_region_guard.arena.ArenaSchedule.GRID_STEP, ry = gy + 8 + row * rh;
            String t = hhmm(minute);
            text(g, t, gx - 3 - (int) (font.width(t) * 0.45f), ry + 2, minute % 60 == 0 ? MUTED : DIM, 0.45f);
            for (int dd = 0; dd < 7; dd++) {
                int cx = gx + dd * cw + 1, day = dd;
                int[] cell = cells.get((long) dd << 32 | minute);
                Integer len = cell == null ? null : cell[1];
                int exact = cell == null ? minute : cell[0]; // a start off the quarter keeps its own minute
                boolean picked = dd == pickDay && exact == pickMinute;
                g.fill(cx, ry, cx + cw - 2, ry + rh - 1, len != null ? 0x55FF5A5A : 0xFF0D1016);
                if (len != null) {
                    frame(g, cx, ry, cw - 2, rh - 1, RED);
                    String label = (exact != minute ? ":" + String.format(java.util.Locale.ROOT, "%02d", exact % 60) + " " : "") + (len > 0 ? ArenaView.clock(len) : "");
                    if (!label.isBlank()) {
                        text(g, label.trim(), cx + 2, ry + 2, TEXT, 0.4f);
                    }
                }
                if (picked) {
                    frame(g, cx, ry, cw - 2, rh - 1, GOLD);
                }
                Hit cellHit = new Hit(cx, ry, cw - 2, rh - 1, () -> {
                    if (clickButton == 1) { // right-click picks a start to set its length
                        if (len != null) {
                            pickDay = day;
                            pickMinute = exact;
                            schedLength.setValue(len == 0 ? "" : ArenaView.clock(len));
                        }
                        return;
                    }
                    act(RegionActionPacket.ARENA_SCHEDULE, "cell " + com.mrgregles.bsp_region_guard.arena.ArenaSchedule.DAYS.get(day) + " " + hhmm(exact));
                    pickDay = len == null ? day : -1; // a new start is picked, so its length can be set at once
                    pickMinute = len == null ? exact : -1;
                    schedLength.setValue("");
                });
                hits.add(cellHit);
                rightHits.add(cellHit);
            }
        }
        int ly = gy + 8 + GRID_ROWS * rh + 2;
        if (pickDay >= 0) {
            text(g, Tr.t("schedule.picked", dayNames[pickDay], hhmm(pickMinute)), x + 4, ly + 2, GOLD, 0.5f);
            schedLength.setPosition(x + 110, ly + 1);
            chip(g, x + 150, ly, 40, 10, Tr.t("schedule.remove"), true, BAD, () -> {
                act(RegionActionPacket.ARENA_SCHEDULE, "cell " + com.mrgregles.bsp_region_guard.arena.ArenaSchedule.DAYS.get(pickDay) + " " + hhmm(pickMinute));
                pickDay = -1;
            });
        } else {
            text(g, fit(Tr.t("schedule.hint"), CW - 8, 0.45f), x + 4, ly + 2, HINT, 0.45f);
        }
        // warnings, reach, minimum
        int ry = y + gh + 3, rh2 = BOTTOM - TOP - gh - 3;
        card(g, x, ry, CW, rh2);
        int warn = number(data.getOrDefault("arena.schedWarn", "31"));
        text(g, Tr.t("schedule.warnings"), x + 4, ry + 5, GOLD, 0.5f);
        String[] labels = {"30", "10", "5", "1", Tr.t("schedule.now")};
        int wx = x + 54;
        for (int k = 0; k < 5; k++) {
            int bit = 1 << k, w = k == 4 ? 40 : 22;
            chip(g, wx, ry + 3, w, 10, k == 4 ? labels[k] : labels[k] + " " + Tr.t("schedule.min"), (warn & bit) != 0, TQ, () -> act(RegionActionPacket.ARENA_SCHEDULE, "warn " + warnText(warn ^ bit)));
            wx += w + 2;
        }
        String reach = data.getOrDefault("arena.schedReach", "network");
        text(g, Tr.t("schedule.reach"), x + 4, ry + 18, GOLD, 0.5f);
        chip(g, x + 54, ry + 16, 24, 10, Tr.t("arena.off"), reach.equals("off"), TEXT, () -> act(RegionActionPacket.ARENA_SCHEDULE, "reach off"));
        chip(g, x + 80, ry + 16, 50, 10, Tr.t("settings.this_server"), reach.equals("server"), TQ, () -> act(RegionActionPacket.ARENA_SCHEDULE, "reach server"));
        chip(g, x + 132, ry + 16, 60, 10, Tr.t("settings.whole_network"), reach.equals("network"), TQ, () -> act(RegionActionPacket.ARENA_SCHEDULE, "reach network"));
        int min = number(data.getOrDefault("arena.minPlayers", "2"));
        text(g, Tr.t("schedule.minimum"), x + 4, ry + 31, GOLD, 0.5f);
        chip(g, x + 54, ry + 29, 10, 10, "-", false, TEXT, min > 1 ? () -> act(RegionActionPacket.ARENA_SCHEDULE, "min " + (min - 1)) : null);
        text(g, Tr.n("schedule.players", min), x + 67, ry + 31, TEXT, 0.5f);
        chip(g, x + 104, ry + 29, 10, 10, "+", false, TEXT, () -> act(RegionActionPacket.ARENA_SCHEDULE, "min " + (min + 1)));
        text(g, fit(Tr.t("schedule.min_hint"), CW - 124, 0.45f), x + 118, ry + 31, HINT, 0.45f);
    }

    private static String warnText(int bits) {
        List<String> out = new ArrayList<>();
        int[] mins = {30, 10, 5, 1};
        for (int k = 0; k < 4; k++) {
            if ((bits >> k & 1) != 0) {
                out.add(String.valueOf(mins[k]));
            }
        }
        if ((bits & 16) != 0) {
            out.add("now");
        }
        return out.isEmpty() ? "none" : String.join(",", out);
    }

    // ------------------------------------------------------------------ EXTRACTION (X4, 13C "settings and live")

    private static int number(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** MODE: PVP and EXTRACT chips (D381). Switching asks twice: it refunds insurance or clears sign-ups. */
    private void modeChips(GuiGraphics g, int x, int y, int room, Map<String, String> data) {
        boolean extraction = "extraction".equals(data.get("arena.mode"));
        if (armedMode != null && net.minecraft.Util.getMillis() - armedModeAt > 3000) {
            armedMode = null;
        }
        text(g, Tr.t("extraction.mode"), x, y + 2, GOLD, 0.5f);
        int cw = Math.max(26, (room - 24) / 2);
        String[][] modes = {{"pvp", Tr.t("extraction.mode_pvp")}, {"extraction", Tr.t("extraction.mode_extraction")}};
        for (int i = 0; i < 2; i++) {
            String key = modes[i][0];
            boolean on = extraction == key.equals("extraction"), armed = key.equals(armedMode);
            chip(g, x + 22 + i * (cw + 2), y, cw, 10, armed ? Tr.t("cameras.sure") : modes[i][1], on || armed, armed ? WARN : key.equals("pvp") ? RED : TQ, on ? null : () -> {
                if (key.equals(armedMode)) {
                    act(RegionActionPacket.ARENA_MODE, key);
                    armedMode = null;
                } else {
                    armedMode = key;
                    armedModeAt = net.minecraft.Util.getMillis();
                }
            });
        }
    }

    /** One raid point as the detail gives it: "kind|number|x|z|state". */
    private record PointRow(String kind, int number, int x, int z, String state) {
        static List<PointRow> of(Map<String, String> data) {
            List<PointRow> out = new ArrayList<>();
            String all = data.getOrDefault("arena.raidPoints", "");
            for (String part : all.isEmpty() ? new String[0] : all.split(";")) {
                String[] b = part.split("\\|");
                if (b.length == 5) {
                    out.add(new PointRow(b[0], ArenaSettingsScreen.number(b[1]), ArenaSettingsScreen.number(b[2]), ArenaSettingsScreen.number(b[3]), b[4]));
                }
            }
            return out;
        }
    }

    /** A setting's row: label on the left, value or chips from {@code at}. */
    private void label(GuiGraphics g, String s, int x, int y) {
        text(g, s, x + 4, y + 2, MUTED, 0.5f);
    }

    /** The EXTRACTION page: settings on the left (RAID, EXTRACTION, KITS), the live raid on the right (13C). */
    private void drawExtraction(GuiGraphics g, int x, int y, ArenaView a, RegionListPacket.Summary s, Map<String, String> data, int mouseX, int mouseY) {
        if (!"extraction".equals(data.get("arena.mode"))) {
            card(g, x, y, CW, 44);
            text(g, Tr.t("settings_page.extraction"), x + 4, y + 4, GOLD, 0.6f);
            text(g, fit(Tr.t("extraction.is_pvp"), CW - 8, 0.5f), x + 4, y + 16, MUTED, 0.5f);
            modeChips(g, x + 4, y + 28, 110, data);
            return;
        }
        int lw = 150, rx = x + lw + 4, rw = CW - lw - 4, bottom = BOTTOM - TOP;
        int min = number(data.getOrDefault("arena.raidMin", "2")), max = number(data.getOrDefault("arena.raidMax", "16"));
        int spread = number(data.getOrDefault("arena.raidSpread", "24"));
        boolean auto = "on".equals(data.get("arena.raidAuto")), regrow = !"off".equals(data.get("arena.raidRegrow"));
        // RAID
        card(g, x, y, lw, 76);
        text(g, Tr.t("extraction.raid"), x + 4, y + 4, GOLD, 0.6f);
        label(g, Tr.t("extraction.length"), x, y + 14);
        text(g, ArenaView.clock(a.length()), x + 60, y + 16, TEXT, 0.5f);
        text(g, Tr.t("extraction.length_hint"), x + 86, y + 16, HINT, 0.4f);
        label(g, Tr.t("extraction.players"), x, y + 26);
        chip(g, x + 60, y + 26, 10, 9, "-", false, TEXT, min > 1 ? () -> act(RegionActionPacket.ARENA_RAID, "min " + (min - 1)) : null);
        text(g, String.valueOf(min), x + 73, y + 28, TEXT, 0.5f);
        chip(g, x + 82, y + 26, 10, 9, "+", false, TEXT, min < max ? () -> act(RegionActionPacket.ARENA_RAID, "min " + (min + 1)) : null);
        text(g, Tr.t("settings.to"), x + 95, y + 28, HINT, 0.5f);
        chip(g, x + 106, y + 26, 10, 9, "-", false, TEXT, max > min ? () -> act(RegionActionPacket.ARENA_RAID, "max " + (max - 1)) : null);
        text(g, String.valueOf(max), x + 119, y + 28, TEXT, 0.5f);
        chip(g, x + 130, y + 26, 10, 9, "+", false, TEXT, max < 64 ? () -> act(RegionActionPacket.ARENA_RAID, "max " + (max + 1)) : null);
        label(g, Tr.t("extraction.auto"), x, y + 38);
        chip(g, x + 60, y + 38, 20, 9, Tr.t("arena.on"), auto, TQ, () -> act(RegionActionPacket.ARENA_RAID, "auto on"));
        chip(g, x + 82, y + 38, 20, 9, Tr.t("arena.off"), !auto, TEXT, () -> act(RegionActionPacket.ARENA_RAID, "auto off"));
        text(g, Tr.t("extraction.every"), x + 105, y + 40, HINT, 0.4f);
        label(g, Tr.t("extraction.regrow"), x, y + 50);
        chip(g, x + 60, y + 50, 20, 9, Tr.t("arena.on"), regrow, TQ, () -> act(RegionActionPacket.ARENA_RAID, "regrow on"));
        chip(g, x + 82, y + 50, 20, 9, Tr.t("arena.off"), !regrow, TEXT, () -> act(RegionActionPacket.ARENA_RAID, "regrow off"));
        label(g, Tr.t("extraction.spread"), x, y + 62);
        chip(g, x + 60, y + 62, 10, 9, "-", false, TEXT, spread > 0 ? () -> act(RegionActionPacket.ARENA_RAID, "spread " + Math.max(0, spread - 4)) : null);
        text(g, Tr.t("extraction.blocks", spread), x + 73, y + 64, TEXT, 0.5f);
        chip(g, x + 112, y + 62, 10, 9, "+", false, TEXT, spread < 64 ? () -> act(RegionActionPacket.ARENA_RAID, "spread " + Math.min(64, spread + 4)) : null);
        // EXTRACTION
        int ey = y + 79;
        List<PointRow> points = PointRow.of(data);
        long bad = points.stream().filter(p -> p.state().equals("bad")).count();
        boolean random = "random".equals(data.get("arena.raidOpenMode"));
        card(g, x, ey, lw, 64);
        text(g, Tr.t("extraction.extraction"), x + 4, ey + 4, GOLD, 0.6f);
        label(g, Tr.t("extraction.opens_after"), x, ey + 15);
        text(g, Tr.t("extraction.enter"), x + 96, ey + 17, HINT, 0.4f);
        label(g, Tr.t("extraction.open"), x, ey + 27);
        chip(g, x + 60, ey + 27, 38, 9, Tr.t("extraction.all_at_once"), !random, TQ, () -> act(RegionActionPacket.ARENA_RAID, "open-mode all"));
        chip(g, x + 100, ey + 27, 40, 9, Tr.t("extraction.random"), random, TQ, () -> act(RegionActionPacket.ARENA_RAID, "open-mode random"));
        label(g, Tr.t("extraction.countdown"), x, ey + 39);
        text(g, Tr.t("extraction.countdown_value"), x + 60, ey + 41, TEXT, 0.5f);
        label(g, Tr.t("extraction.points"), x, ey + 51);
        text(g, bad > 0 ? Tr.t("extraction.points_bad", points.size(), bad) : String.valueOf(points.size()), x + 60, ey + 53, bad > 0 ? RED : TEXT, 0.45f);
        chip(g, x + lw - 38, ey + 51, 34, 10, Tr.t("plan.planner"), true, TQ, () -> ArenaPlannerScreen.open(arena));
        // KITS (BSP-Core's, D404)
        int ky = ey + 67, kh = bottom - 67 - 79;
        card(g, x, ky, lw, kh);
        text(g, Tr.t("extraction.kits"), x + 4, ky + 4, GOLD, 0.6f);
        int ly = ky + 14;
        for (String line : wrap(Tr.t("extraction.kits_hint"), lw - 8, 0.45f)) {
            if (ly > ky + kh - 6) {
                break;
            }
            text(g, line, x + 4, ly, HINT, 0.45f);
            ly += 6;
        }
        drawLive(g, rx, y, rw, bottom, a, s, data, points, mouseX, mouseY);
    }

    private List<String> wrap(String s, int room, float scale) {
        List<String> out = new ArrayList<>();
        for (var line : font.getSplitter().splitLines(s, (int) (room / scale), net.minecraft.network.chat.Style.EMPTY)) {
            out.add(line.getString());
        }
        return out;
    }

    /** LIVE: the raid's clock, a small map with its points, who is in and out, who is extracting; START or STOP and WATCH. */
    private void drawLive(GuiGraphics g, int x, int y, int w, int h, ArenaView a, RegionListPacket.Summary s, Map<String, String> data, List<PointRow> points,
                          int mouseX, int mouseY) {
        card(g, x, y, w, h);
        boolean running = a.running();
        int startsIn = number(data.getOrDefault("arena.raidStartsIn", "-1")), autoIn = number(data.getOrDefault("arena.raidAutoIn", "-1"));
        text(g, Tr.t("extraction.live"), x + 4, y + 4, GOLD, 0.6f);
        if (running) {
            g.fill(x + 30, y + 5, x + 34, y + 9, RED);
        }
        String clock = running ? ArenaView.clock(a.leftNow()) : startsIn >= 0 ? ArenaView.clock(startsIn) : "";
        if (!clock.isEmpty()) {
            text(g, clock, x + w - 4 - (int) (font.width(clock) * 0.9f), y + 3, running ? TQ : GOLD, 0.9f);
        }
        String state = running ? Tr.t("extraction.state_running") : startsIn >= 0 ? Tr.t("extraction.state_starting")
                : autoIn >= 0 ? Tr.t("extraction.state_auto", ArenaView.clock(autoIn)) : Tr.t("extraction.state_waiting");
        text(g, fit(state, w - 80, 0.45f), x + 38, y + 6, running ? RED : HINT, 0.45f);
        // the small map: the arena and its points (grey closed, turquoise open, gold in use, red didn't fit; doors violet)
        int mx = x + 4, my = y + 15, mw = w - 8, mh = 74;
        RegionListPacket list = RegionClient.list();
        Cuboid b = s.bounds();
        g.fill(mx, my, mx + mw, my + mh, INSET);
        if (list != null && b != null && !com.mrgregles.bsp_region_guard.region.Region.noCorners(b)) {
            var shape = com.mrgregles.bsp_region_guard.region.RegionShape.byKey(a.shape());
            miniMap.show(list.dimension().toString(), b, shape == null ? com.mrgregles.bsp_region_guard.region.RegionShape.BOX : shape);
            miniMap.draw(g, font, mx, my, mw, mh, List.of(), -1, false, mouseX, mouseY);
            HoloScreen.scissor(g, mx, my, mx + mw, my + mh);
            for (PointRow p : points) {
                float[] at = miniMap.at(mx, my, mw, mh, p.x() + 0.5, p.z() + 0.5);
                if (at == null) {
                    continue;
                }
                int colour = switch (p.state()) {
                    case "bad" -> RED;
                    case "busy" -> GOLD;
                    case "open" -> TQ;
                    default -> p.kind().equals("door") ? VIO : MUTED;
                };
                int px = Math.round(at[0]), pz = Math.round(at[1]);
                g.fill(px - 2, pz - 2, px + 3, pz + 3, 0xFF000000);
                g.fill(px - 1, pz - 1, px + 2, pz + 2, colour);
                text(g, (p.kind().equals("chest") ? "C" : p.kind().equals("gateway") ? "G" : "D") + p.number(), px + 4, pz - 2, colour, 0.45f);
            }
            g.disableScissor();
        }
        frame(g, mx, my, mw, mh, LINE);
        // who is where
        int ry = my + mh + 4;
        List<String[]> raiders = new ArrayList<>();
        String all = data.getOrDefault("arena.raiders", "");
        for (String part : all.isEmpty() ? new String[0] : all.split(";")) {
            String[] bits = part.split(":");
            if (bits.length == 4) {
                raiders.add(bits);
            }
        }
        if (running || !raiders.isEmpty()) {
            int in = 0, out = 0, died = 0, missing = 0, extracted = 0;
            for (String[] r : raiders) {
                extracted += number(r[2]);
                switch (r[1]) {
                    case "in", "away" -> in++;
                    case "out" -> out++;
                    case "died" -> died++;
                    default -> missing++;
                }
            }
            String[][] rows = {{Tr.t("extraction.in_raid"), String.valueOf(in)}, {Tr.t("extraction.out_loot"), String.valueOf(out)},
                    {Tr.t("extraction.died"), String.valueOf(died)}, {Tr.t("extraction.missing"), String.valueOf(missing)},
                    {Tr.t("extraction.stacks_out"), String.valueOf(extracted)}};
            int[] colours = {TQ, TEXT, BAD, WARN, TEXT};
            for (int i = 0; i < rows.length; i++, ry += 9) {
                text(g, rows[i][0], x + 4, ry, MUTED, 0.5f);
                text(g, rows[i][1], x + w - 4 - (int) (font.width(rows[i][1]) * 0.5f), ry, colours[i], 0.5f);
            }
            String now = data.getOrDefault("arena.raidExtracting", "");
            text(g, Tr.t("extraction.now"), x + 4, ry, MUTED, 0.5f);
            ry += 7;
            if (now.isEmpty()) {
                text(g, Tr.t("extraction.nobody"), x + 8, ry, HINT, 0.45f);
                ry += 6;
            }
            for (String part : now.isEmpty() ? new String[0] : now.split(";")) {
                String[] bits = part.split("\\|");
                if (bits.length == 3 && ry < y + h - 20) {
                    text(g, fit(bits[1].equals("gateway") ? Tr.t("extraction.at_gateway", bits[0], bits[2]) : Tr.t("extraction.at_chest", bits[0], bits[2]), w - 12, 0.45f), x + 8, ry, GOLD, 0.45f);
                    ry += 6;
                }
            }
        } else {
            String names = data.getOrDefault("arena.raidSignups", "");
            int n = names.isEmpty() ? 0 : names.split(",").length;
            text(g, Tr.t("extraction.signed_up", n, data.getOrDefault("arena.raidMax", "16")), x + 4, ry, MUTED, 0.5f);
            ry += 8;
            for (String line : wrap(names.isEmpty() ? Tr.t("extraction.nobody_signed") : names.replace(",", ", "), w - 8, 0.45f)) {
                if (ry > y + h - 22) {
                    break;
                }
                text(g, line, x + 4, ry, names.isEmpty() ? HINT : TEXT, 0.45f);
                ry += 6;
            }
        }
        // START or STOP, WATCH
        int by = y + h - 14;
        if (running || startsIn >= 0) {
            chip(g, x + 4, by, 40, 11, Tr.t("arena.stop"), true, BAD, () -> act(RegionActionPacket.ARENA_STOP, ""));
        } else {
            chip(g, x + 4, by, 40, 11, Tr.t("arena.start"), true, TQ, () -> act(RegionActionPacket.ARENA_START, ""));
        }
        chip(g, x + 47, by, 40, 11, Tr.t("extraction.watch"), false, TEXT, running ? () -> watch() : null);
    }

    /** WATCH: an admin watches the raid from its first camera (E3). */
    private void watch() {
        var mc = net.minecraft.client.Minecraft.getInstance();
        if (mc.level != null) {
            RegionNetwork.CHANNEL.sendToServer(new com.mrgregles.bsp_region_guard.network.ArenaWatchPacket(com.mrgregles.bsp_region_guard.network.ArenaWatchPacket.WATCH,
                    mc.level.dimension().location().toString(), arena, 0));
        }
    }

    /** PODIUM & SKY: the three podium spots and the winners' line (E1); the sky timer comes in E2. */
    private void drawPodium(GuiGraphics g, int x, int y, Map<String, String> data) {
        card(g, x, y, CW, 76);
        text(g, Tr.t("settings.podium"), x + 4, y + 4, GOLD, 0.6f);
        text(g, Tr.t("settings.podium_hint"), x + 44, y + 5, HINT, 0.5f);
        int[] colours = {GOLD, 0xFFC8C8C8, 0xFFD98A4A};
        for (int i = 1; i <= 3; i++) {
            int ry = y + 4 + i * 12, place = i;
            String spot = data.getOrDefault("arena.podium" + i, "");
            text(g, Tr.t("settings_place." + i), x + 4, ry + 2, colours[i - 1], 0.6f);
            text(g, spot.isEmpty() ? Tr.t("settings.not_set") : spot, x + 28, ry + 2, spot.isEmpty() ? HINT : TEXT, 0.5f);
            chip(g, x + 110, ry, 36, 10, Tr.t("arena.set_here"), true, TQ, () -> act(RegionActionPacket.ARENA_PODIUM, place + " set"));
            if (!spot.isEmpty()) {
                chip(g, x + 149, ry, 20, 10, Tr.t("settings.go"), false, TEXT, () -> act(RegionActionPacket.ARENA_PODIUM, place + " go"));
                chip(g, x + 172, ry, 26, 10, Tr.t("clear"), true, BAD, () -> act(RegionActionPacket.ARENA_PODIUM, place + " clear"));
            }
        }
        int ay = y + 56;
        String announce = data.getOrDefault("arena.announce", "server");
        text(g, Tr.t("settings.announce"), x + 4, ay + 2, GOLD, 0.5f);
        chip(g, x + 50, ay, 24, 10, Tr.t("arena.off"), announce.equals("off"), TEXT, () -> act(RegionActionPacket.ARENA_ANNOUNCE, "off"));
        chip(g, x + 77, ay, 50, 10, Tr.t("settings.this_server"), announce.equals("server"), TQ, () -> act(RegionActionPacket.ARENA_ANNOUNCE, "server"));
        chip(g, x + 130, ay, 60, 10, Tr.t("settings.whole_network"), announce.equals("network"), TQ, () -> act(RegionActionPacket.ARENA_ANNOUNCE, "network"));
        if (announce.equals("network") && !"true".equals(data.get("arena.network"))) {
            text(g, fit(Tr.t("settings.network_off"), CW - 196, 0.45f), x + 194, ay + 3, WARN, 0.45f); // D281
        }
        // SKY TIMER (E2): everyone in the world sees it (D267)
        int ky = y + 80;
        card(g, x, ky, CW, 44);
        text(g, Tr.t("settings.sky"), x + 4, ky + 4, GOLD, 0.6f);
        boolean skyOn = !"off".equals(data.get("arena.sky"));
        chip(g, x + 50, ky + 3, 20, 9, Tr.t("arena.on"), skyOn, TQ, () -> act(RegionActionPacket.ARENA_SKY, "on"));
        chip(g, x + 72, ky + 3, 20, 9, Tr.t("arena.off"), !skyOn, TEXT, () -> act(RegionActionPacket.ARENA_SKY, "off"));
        text(g, Tr.t("settings.sky_everyone"), x + 98, ky + 5, HINT, 0.45f);
        String style = data.getOrDefault("arena.skyStyle", "blocky");
        text(g, Tr.t("settings.style"), x + 4, ky + 17, GOLD, 0.5f);
        int sx = x + 30;
        for (String st : new String[]{"blocky", "neon", "scoreboard", "minimal"}) {
            String label = Tr.t("sky_style." + st);
            int w = (int) (font.width(label) * 0.5f) + 8;
            chip(g, sx, ky + 15, w, 9, label, style.equals(st), TQ, () -> act(RegionActionPacket.ARENA_SKY, "style " + st));
            sx += w + 2;
        }
        text(g, Tr.t("settings.sky_height"), x + 4, ky + 30, MUTED, 0.45f);
        text(g, Tr.t("settings.sky_east"), x + 60, ky + 30, MUTED, 0.45f);
        text(g, Tr.t("settings.sky_south"), x + 110, ky + 30, MUTED, 0.45f);
        text(g, Tr.t("settings.sky_size"), x + 164, ky + 30, MUTED, 0.45f);
        text(g, fit(Tr.t("settings.sky_hint"), CW - 214, 0.45f), x + 210, ky + 30, HINT, 0.45f);
    }

    /** TERRAIN: REGENERATE, ROTATE / RANDOM, next up, and TERRAIN PROFILES. */
    private void drawTerrain(GuiGraphics g, int x, int y, ArenaView a) {
        ArenaView.Terrain t = a.terrain();
        card(g, x, y, CW, 64);
        text(g, Tr.t("arena.terrain"), x + 4, y + 4, GOLD, 0.6f);
        String last = t.grown().isEmpty() ? Tr.t("arena.never_grown") : t.grownAgo() < 1 ? Tr.t("arena.grown_now", t.grown()) : Tr.t("arena.grown_ago", t.grown(), t.grownAgo());
        text(g, fit(last, CW - 50, 0.5f), x + 44, y + 5, HINT, 0.5f);
        if (t.regrow() >= 0) {
            text(g, Tr.t("arena.regrowing", t.regrow() + "%"), x + 4, y + 17, GOLD, 0.5f);
            g.fill(x + 64, y + 18, x + CW - 4, y + 21, 0xFF1A1F28);
            g.fill(x + 64, y + 18, x + 64 + (CW - 68) * t.regrow() / 100, y + 21, GOLD);
        } else {
            chip(g, x + 4, y + 15, 54, 10, Tr.t("arena.regenerate"), true, GOLD, () -> act(RegionActionPacket.ARENA_REGEN, ""));
            chip(g, x + 61, y + 15, 70, 10, Tr.t("settings.profiles"), true, TQ, () -> act(RegionActionPacket.ARENA_PROFILES, "open"));
        }
        chip(g, x + 134, y + 15, 44, 10, Tr.t("plan.planner"), true, TQ, () -> ArenaPlannerScreen.open(arena)); // E6 (D351)
        chip(g, x + 181, y + 15, 48, 10, Tr.t("loot.title"), true, GOLD, LootTiersScreen::open);
        text(g, Tr.t("arena.next"), x + 4, y + 32, MUTED, 0.5f);
        chip(g, x + 26, y + 30, 32, 10, Tr.t("arena.rotate"), !t.random(), TQ, () -> act(RegionActionPacket.ARENA_PICK, "rotate"));
        chip(g, x + 61, y + 30, 32, 10, Tr.t("arena.random"), t.random(), TQ, () -> act(RegionActionPacket.ARENA_PICK, "random"));
        if (!t.next().isEmpty()) {
            text(g, fit(Tr.t("profiles.next_up", t.next()), CW - 100, 0.5f), x + 98, y + 32, TEXT, 0.5f);
        }
        String line = t.ticked().isEmpty() ? Tr.t("arena.none_ticked") : Tr.t("arena.ticked", t.ticked());
        text(g, fit(line, CW - 8, 0.5f), x + 4, y + 46, HINT, 0.5f);
        text(g, fit(Tr.t("settings.terrain_hint"), CW - 8, 0.45f), x + 4, y + 55, HINT, 0.45f);
    }

    // ------------------------------------------------------------------ CAMERAS (E3)

    /** One camera as the arena's detail gives it: "name|x y z|facing|yaw". */
    private record CamRow(String name, String where, String facing, double x, double z, float yaw) {
        static List<CamRow> of(Map<String, String> data) {
            List<CamRow> out = new ArrayList<>();
            String all = data.getOrDefault("arena.cameras", "");
            if (all.isEmpty()) {
                return out;
            }
            for (String part : all.split(";")) {
                String[] bits = part.split("\\|");
                if (bits.length < 3) {
                    continue;
                }
                String[] xyz = bits[1].split(" ");
                double x = xyz.length == 3 ? number(xyz[0]) + 0.5 : 0, z = xyz.length == 3 ? number(xyz[2]) + 0.5 : 0;
                out.add(new CamRow(bits[0], bits[1], bits[2], x, z, bits.length > 3 ? (float) number(bits[3]) : 0));
            }
            return out;
        }

        static double number(String s) {
            try {
                return Double.parseDouble(s.trim());
            } catch (NumberFormatException e) {
                return 0;
            }
        }
    }

    /** Enter in the name field, ADD HERE or RENAME: adds a camera where the admin stands, or renames one. */
    private void cameraName() {
        String name = camName.getValue().trim();
        if (renaming >= 0) {
            if (!name.isEmpty()) {
                RegionNetwork.CHANNEL.sendToServer(new RegionActionPacket(RegionActionPacket.ARENA_CAMERA, arena, "rename " + (renaming + 1), name));
            }
            renaming = -1;
        } else {
            act(RegionActionPacket.ARENA_CAMERA, name.isEmpty() ? "add" : "add " + name);
        }
        camName.setValue("");
        setFocused(null);
    }

    /**
     * CAMERAS (D302, D321): the cameras with GO, RENAME and DEL (clicked twice), ADD HERE with an optional name, the
     * viewers and signs linked to the arena with LINK SIGN, and a small map with the camera arrows (a click on one goes
     * there).
     */
    private void drawCameras(GuiGraphics g, int x, int y, Map<String, String> data, RegionListPacket.Summary s, ArenaView a, int mouseX, int mouseY) {
        List<CamRow> cams = CamRow.of(data);
        int max = com.mrgregles.bsp_region_guard.arena.ArenaCameras.MAX;
        if (renaming >= cams.size()) {
            renaming = -1;
        }
        if (armedDel >= 0 && net.minecraft.Util.getMillis() - armedAt > 3000) {
            armedDel = -1;
        }
        int lw = 178, ch = 140;
        card(g, x, y, lw, ch);
        text(g, Tr.t("cameras.title"), x + 4, y + 4, GOLD, 0.6f);
        text(g, Tr.t("cameras.count", cams.size(), max), x + 46, y + 5, HINT, 0.5f);
        int ry = y + 15;
        if (cams.isEmpty()) {
            for (var line : font.getSplitter().splitLines(Tr.t("cameras.none"), (int) ((lw - 8) / 0.5f), net.minecraft.network.chat.Style.EMPTY)) {
                text(g, line.getString(), x + 4, ry, HINT, 0.5f);
                ry += 6;
            }
        }
        for (int i = 0; i < cams.size(); i++, ry += 12) {
            CamRow c = cams.get(i);
            int n = i + 1, idx = i;
            boolean hot = i == mapHover || i == renaming;
            if (hot) {
                g.fill(x + 2, ry - 1, x + lw - 2, ry + 10, 0x22FFD23A);
            }
            text(g, String.valueOf(n), x + 4, ry + 2, hot ? GOLD : MUTED, 0.55f);
            text(g, fit(c.name(), 52, 0.5f), x + 12, ry + 2, TEXT, 0.5f);
            text(g, fit(ArenaMapScreens.facing(c.facing()), 34, 0.45f), x + 66, ry + 3, HINT, 0.45f);
            int bx = x + lw - 4;
            boolean armed = armedDel == i;
            bx -= armed ? 24 : 18;
            chip(g, bx, ry, armed ? 24 : 18, 9, armed ? Tr.t("cameras.sure") : Tr.t("cameras.del"), true, BAD, () -> {
                if (armedDel == idx) {
                    act(RegionActionPacket.ARENA_CAMERA, "del " + n);
                    armedDel = -1;
                    renaming = -1;
                } else {
                    armedDel = idx;
                    armedAt = net.minecraft.Util.getMillis();
                }
            });
            bx -= 32;
            chip(g, bx, ry, 30, 9, Tr.t("cameras.rename"), renaming == i, TQ, () -> {
                renaming = idx;
                camName.setValue(c.name());
                setFocused(camName);
            });
            bx -= 18;
            chip(g, bx, ry, 16, 9, Tr.t("settings.go"), false, TEXT, () -> act(RegionActionPacket.ARENA_CAMERA, "go " + n));
        }
        // the name field, with ADD HERE, or with RENAME and CANCEL
        int fy = y + 116;
        if (renaming >= 0) {
            chip(g, x + 96, fy, 36, 11, Tr.t("cameras.rename"), true, TQ, this::cameraName);
            chip(g, x + 135, fy, 36, 11, Tr.t("cancel"), false, TEXT, () -> {
                renaming = -1;
                camName.setValue("");
                setFocused(null);
            });
            text(g, fit(Tr.t("cameras.rename_hint", cams.get(renaming).name()), lw - 8, 0.45f), x + 4, fy + 15, HINT, 0.45f);
        } else if (cams.size() >= max) {
            chip(g, x + 96, fy, 46, 11, Tr.t("cameras.add_here"), false, DIM, null);
            text(g, fit(Tr.t("cameras.full", max), lw - 8, 0.45f), x + 4, fy + 15, WARN, 0.45f);
        } else {
            chip(g, x + 96, fy, 46, 11, Tr.t("cameras.add_here"), true, TQ, this::cameraName);
            text(g, fit(Tr.t("cameras.add_hint"), lw - 8, 0.45f), x + 4, fy + 15, HINT, 0.45f);
        }
        // VIEWERS & SIGNS
        int vy = y + ch + 4, vh = BOTTOM - TOP - ch - 4;
        card(g, x, vy, lw, vh);
        text(g, Tr.t("cameras.linked"), x + 4, vy + 4, GOLD, 0.6f);
        int viewers = (int) CamRow.number(data.getOrDefault("arena.viewers", "0")), signs = (int) CamRow.number(data.getOrDefault("arena.signs", "0"));
        text(g, fit(Tr.n("cameras.viewers", viewers) + ", " + Tr.n("cameras.signs", signs), lw - 8, 0.5f), x + 4, vy + 15, TEXT, 0.5f);
        chip(g, x + 4, vy + 24, 44, 10, Tr.t("cameras.link_sign"), true, TQ, () -> act(RegionActionPacket.ARENA_SIGN, ""));
        text(g, fit(Tr.t("cameras.sign_hint"), lw - 56, 0.45f), x + 52, vy + 27, HINT, 0.45f);
        text(g, fit(Tr.t("cameras.viewer_hint"), lw - 8, 0.45f), x + 4, vy + 39, HINT, 0.45f);
        // the small map (D321): a click on an arrow goes to that camera
        int mx = x + lw + 4, mw = CW - lw - 4, mh = BOTTOM - TOP;
        card(g, mx, y, mw, mh);
        text(g, Tr.t("cameras.map"), mx + 4, y + 4, GOLD, 0.6f);
        mapCams.clear();
        for (CamRow c : cams) {
            mapCams.add(new ArenaMiniMap.Cam(c.name(), c.x(), c.z(), c.yaw(), c.facing().equals("down") || c.facing().equals("up")));
        }
        RegionListPacket list = RegionClient.list();
        Cuboid b = s.bounds();
        mapHover = -1;
        if (list != null && b != null && !com.mrgregles.bsp_region_guard.region.Region.noCorners(b)) {
            var shape = com.mrgregles.bsp_region_guard.region.RegionShape.byKey(a.shape());
            miniMap.show(list.dimension().toString(), b, shape == null ? com.mrgregles.bsp_region_guard.region.RegionShape.BOX : shape);
            int mapX = mx + 4, mapY = y + 13, mapW = mw - 8, mapH = mh - 28;
            mapHover = miniMap.draw(g, font, mapX, mapY, mapW, mapH, mapCams, renaming, false, mouseX, mouseY);
            frame(g, mapX, mapY, mapW, mapH, LINE);
            if (mapHover >= 0) {
                int n = mapHover + 1;
                hits.add(new Hit(mapX, mapY, mapW, mapH, () -> act(RegionActionPacket.ARENA_CAMERA, "go " + n)));
                CamRow c = cams.get(mapHover);
                text(g, fit(n + ". " + c.name() + ", " + ArenaMapScreens.facing(c.facing()) + ", " + c.where(), mw - 8, 0.45f), mx + 4, y + mh - 12, TEXT, 0.45f);
            } else {
                text(g, fit(Tr.t("cameras.map_hint"), mw - 8, 0.45f), mx + 4, y + mh - 12, HINT, 0.45f);
            }
        }
    }

    // ------------------------------------------------------------------ INSURANCE (E4)

    /** One tier as the arena's detail gives it: "name|percent|price|pieces or coins". */
    private record TierRow(String name, int percent, long price, boolean coins) {
        static List<TierRow> of(Map<String, String> data) {
            List<TierRow> out = new ArrayList<>();
            String all = data.getOrDefault("arena.insTiers", "");
            if (all.isEmpty()) {
                return out;
            }
            for (String part : all.split(";")) {
                String[] bits = part.split("\\|");
                if (bits.length == 4) {
                    out.add(new TierRow(bits[0], (int) CamRow.number(bits[1]), (long) CamRow.number(bits[2]), bits[3].equals("coins")));
                }
            }
            return out;
        }
    }

    /** The edit boxes of the visible tier cards take the tiers' values, except one being typed in (unless {@code force}). */
    private void fillInsurance(boolean force) {
        RegionDetailPacket d = detail();
        if (d == null || tierNames[0] == null) {
            return;
        }
        List<TierRow> tiers = TierRow.of(d.data());
        insScroll = Math.max(0, Math.min(insScroll, slots(tiers) - INS_VISIBLE));
        for (int k = 0; k < INS_VISIBLE; k++) {
            int i = insScroll + k;
            if (i < tiers.size()) {
                if (force || !tierNames[k].isFocused()) {
                    tierNames[k].setValue(tiers.get(i).name());
                }
                if (force || !tierPrices[k].isFocused()) {
                    tierPrices[k].setValue(String.valueOf(tiers.get(i).price()));
                }
            }
        }
    }

    /** The cards: one per tier, and + TIER while there is room for another. */
    private static int slots(List<TierRow> tiers) {
        return tiers.size() + (tiers.size() < com.mrgregles.bsp_region_guard.arena.ArenaInsurance.MAX_TIERS ? 1 : 0);
    }

    private void insurance(String a, String b) {
        RegionNetwork.CHANNEL.sendToServer(new RegionActionPacket(RegionActionPacket.ARENA_INSURANCE, arena, a, b));
    }

    /** Enter in a tier card's name or price field. */
    private boolean insuranceEnter() {
        for (int k = 0; k < INS_VISIBLE; k++) {
            int n = insScroll + k + 1;
            if (tierNames[k].isFocused()) {
                insurance("name " + n, tierNames[k].getValue().trim());
                setFocused(null);
                return true;
            }
            if (tierPrices[k].isFocused()) {
                insurance("price " + n + " " + tierPrices[k].getValue().trim(), "");
                setFocused(null);
                return true;
            }
        }
        return false;
    }

    private boolean insuranceFocused() {
        for (int k = 0; k < INS_VISIBLE; k++) {
            if (tierNames[k].isFocused() || tierPrices[k].isFocused()) {
                return true;
            }
        }
        return false;
    }

    /**
     * INSURANCE (D290, look 6B "tier cards", D333): one card per tier with its name, chance (− and + by 5), price,
     * PIECES or COINS and DELETE (clicked twice); a + TIER card; STANDS AND COVER below with who is covered.
     */
    private void drawInsurance(GuiGraphics g, int x, int y, Map<String, String> data, boolean shown) {
        List<TierRow> tiers = TierRow.of(data);
        int slots = slots(tiers);
        insScroll = Math.max(0, Math.min(insScroll, slots - INS_VISIBLE));
        if (armedTier >= 0 && net.minecraft.Util.getMillis() - armedTierAt > 3000) {
            armedTier = -1;
        }
        int gap = 4, cw = (CW - gap * (INS_VISIBLE - 1)) / INS_VISIBLE, chH = 132;
        for (int k = 0; k < INS_VISIBLE; k++) {
            int i = insScroll + k, cx = x + k * (cw + gap);
            boolean tier = i < tiers.size();
            tierNames[k].setVisible(shown && tier);
            tierPrices[k].setVisible(shown && tier);
            tierNames[k].setPosition(cx + 6, y + 7);
            tierPrices[k].setPosition(cx + 6, y + 68);
            if (i >= slots) {
                continue;
            }
            if (!tier) { // + TIER
                g.fill(cx, y, cx + cw, y + chH, INSET);
                for (int d = 0; d < cw; d += 6) { // a dashed frame
                    g.fill(cx + d, y, cx + Math.min(cw, d + 3), y + 1, LINE);
                    g.fill(cx + d, y + chH - 1, cx + Math.min(cw, d + 3), y + chH, LINE);
                }
                for (int d = 0; d < chH; d += 6) {
                    g.fill(cx, y + d, cx + 1, y + Math.min(chH, d + 3), LINE);
                    g.fill(cx + cw - 1, y + d, cx + cw, y + Math.min(chH, d + 3), LINE);
                }
                chip(g, cx + (cw - 40) / 2, y + chH / 2 - 6, 40, 12, Tr.t("insurance.add"), true, TQ, () -> insurance("add", ""));
                continue;
            }
            TierRow t = tiers.get(i);
            int n = i + 1, colour = InsuranceShopScreen.tierColour(i), idx = i;
            card(g, cx, y, cw, chH);
            g.fill(cx, y, cx + cw, y + 2, colour);
            String pct = t.percent() + "%";
            text(g, pct, cx + 5, y + 20, colour, 1.8f);
            chip(g, cx + 5, y + 38, 14, 10, "-", true, TEXT, () -> insurance("percent " + n + " " + Math.max(1, t.percent() <= 5 ? 1 : t.percent() - 5), ""));
            chip(g, cx + 22, y + 38, 14, 10, "+", true, TEXT, () -> insurance("percent " + n + " " + Math.min(100, t.percent() == 1 ? 5 : t.percent() + 5), ""));
            text(g, Tr.t("insurance.chance"), cx + 40, y + 41, HINT, 0.45f);
            text(g, Tr.t("insurance.price"), cx + 5, y + 57, GOLD, 0.5f);
            chip(g, cx + 4, y + 82, (cw - 10) / 2, 10, Tr.t("insurance.pieces"), !t.coins(), TQ, () -> insurance("currency " + n + " pieces", ""));
            chip(g, cx + 6 + (cw - 10) / 2, y + 82, (cw - 10) / 2, 10, Tr.t("insurance.coins"), t.coins(), TQ, () -> insurance("currency " + n + " coins", ""));
            boolean armed = armedTier == i;
            chip(g, cx + 4, y + 98, armed ? 30 : 32, 10, armed ? Tr.t("cameras.sure") : Tr.t("insurance.delete"), true, BAD, () -> {
                if (armedTier == idx) {
                    insurance("del " + n, "");
                    armedTier = -1;
                    setFocused(null);
                } else {
                    armedTier = idx;
                    armedTierAt = net.minecraft.Util.getMillis();
                }
            });
            text(g, fit(Tr.t("insurance.enter_saves"), cw - 8, 0.4f), cx + 5, y + chH - 10, HINT, 0.4f);
        }
        if (slots > INS_VISIBLE) { // more than four cards: scroll sideways
            if (insScroll > 0) {
                chip(g, x - 9, y + chH / 2 - 8, 7, 16, "<", true, TEXT, () -> {
                    insScroll--;
                    setFocused(null);
                    fillInsurance(true);
                });
            }
            if (insScroll + INS_VISIBLE < slots) {
                chip(g, x + CW + 1, y + chH / 2 - 8, 5, 16, ">", true, TEXT, () -> {
                    insScroll++;
                    setFocused(null);
                    fillInsurance(true);
                });
            }
        }
        // STANDS AND COVER
        int sy = y + chH + 4, sh = BOTTOM - TOP - chH - 4;
        card(g, x, sy, CW, sh);
        text(g, Tr.t("insurance.stands_title"), x + 4, sy + 4, GOLD, 0.6f);
        int stands = (int) CamRow.number(data.getOrDefault("arena.insStands", "0"));
        String covered = data.getOrDefault("arena.insCovered", "");
        String[] who = covered.isEmpty() ? new String[0] : covered.split(";");
        text(g, fit(Tr.n("insurance.stands", stands) + "  ·  " + Tr.n("insurance.covered", who.length), CW - 90, 0.5f), x + 80, sy + 5, TEXT, 0.5f);
        int col = 0, row = 0;
        for (String w : who) {
            String[] bits = w.split(":");
            if (bits.length < 3 || row >= 4) {
                continue;
            }
            int wx = x + 4 + col * (CW / 3), wy = sy + 16 + row * 7;
            text(g, fit(bits[0], CW / 3 - 50, 0.45f), wx, wy, TEXT, 0.45f);
            String what = bits[1] + (bits[2].equals("live") ? " " + Tr.t("insurance.live") : "");
            text(g, fit(what, 44, 0.45f), wx + CW / 3 - 50, wy, bits[2].equals("live") ? WARN : GOLD, 0.45f);
            if (++col == 3) {
                col = 0;
                row++;
            }
        }
        if (who.length == 0) {
            text(g, Tr.t("insurance.nobody"), x + 4, sy + 16, HINT, 0.45f);
        }
        text(g, fit(Tr.t("insurance.link_hint"), CW - 8, 0.45f), x + 4, sy + sh - 9, HINT, 0.45f);
    }

    @Override
    protected boolean onClick(double mx, double my, int button) {
        clickButton = button;
        if (button != 0) { // audit: a right-click never presses START, STOP, DEL or the rest
            for (Hit h : List.copyOf(rightHits)) {
                if (button == 1 && h.contains(mx, my)) {
                    h.action().run();
                    return true;
                }
            }
            return super.onClick(mx, my, button);
        }
        for (Hit h : List.copyOf(hits)) {
            if (h.contains(mx, my)) {
                h.action().run();
                return true;
            }
        }
        return super.onClick(mx, my, button);
    }
}
