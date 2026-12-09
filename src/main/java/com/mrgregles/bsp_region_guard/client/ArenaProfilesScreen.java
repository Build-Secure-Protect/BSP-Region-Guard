package com.mrgregles.bsp_region_guard.client;

import com.mrgregles.bsp_region_guard.network.ArenaProfilesPacket;
import com.mrgregles.bsp_region_guard.network.RegionActionPacket;
import com.mrgregles.bsp_region_guard.network.RegionNetwork;
import com.mrgregles.bsp_region_guard.region.Region;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The terrain profile screen (D262, layout A "workbench"): the server's profiles on the left, marked IN ROTATION for
 * the arena it was opened for, with + NEW, COPY, DELETE and this arena's ROTATE / RANDOM under them; the open
 * profile's form on the right (name, biomes with a searchable pop-out picker grouped by mod, layout, hills, depth,
 * deepslate, caves, plants, the cave tip) and a side view of the layers at the arena's real height (D235).
 * Every change goes to the server at once, through the same edits as {@code /rg arena profile set}.
 */
public class ArenaProfilesScreen extends HoloScreen {
    static final int W = 420, H = 236;
    private static final int BG = 0xF010151C, INSET = 0xFF0C0E12, LINE = 0xFF2A2F3A, TQ = 0xFF19D3B0, VIO = 0xFFB58CFF, GOLD = 0xFFFFD23A,
            BAD = 0xFFFF6B5C, TEXT = 0xFFE6EAF2, MUTED = 0xFF9AA3B5, HINT = RegionScreen.HINT, WARN = RegionScreen.WARN;
    private static final String[] HILLS = {"flat", "gentle", "rolling", "hilly", "extreme", "plateaus", "canyons"};
    private static final int CAVE_DEPTH = 24;
    private static final int LIST_X = 4, LIST_Y = 20, LIST_W = 98, ROW = 11, FORM_X = 108, FORM_W = 308;

    @Nullable
    private final Screen parent;
    private ArenaProfilesPacket state;
    @Nullable
    private String selected;
    @Nullable
    private String pendingSelect;
    private boolean picker, confirmDelete;
    private int listScroll, pickScroll;
    private EditBox name, depth, deepslate, search;
    private final List<Hit> hits = new ArrayList<>();
    @Nullable
    private String answer;
    private boolean answerOk;
    private long answerAt;

    private record Hit(int x, int y, int w, int h, Runnable action) {
        boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    public ArenaProfilesScreen(ArenaProfilesPacket state, @Nullable Screen parent) {
        super(Component.literal(Tr.t("profiles.title")), W, H);
        this.state = state;
        this.parent = parent;
        if (!state.profiles().isEmpty()) {
            selected = state.profiles().get(0).id();
        }
    }

    @Override
    protected float sizeFactor() {
        return 0.8f;
    }

    // ------------------------------------------------------------------ data

    void onState(ArenaProfilesPacket msg) {
        state = msg;
        if (pendingSelect != null && profile(pendingSelect) != null) {
            selected = pendingSelect;
            pendingSelect = null;
        }
        if (selected == null || profile(selected) == null) {
            selected = state.profiles().isEmpty() ? null : state.profiles().get(0).id();
        }
        fillFields(false);
    }

    void onAnswer(String text, boolean ok) {
        answer = text;
        answerOk = ok;
        answerAt = net.minecraft.Util.getMillis();
    }

    @Nullable
    private ArenaProfilesPacket.Profile profile(@Nullable String id) {
        if (id == null) {
            return null;
        }
        for (ArenaProfilesPacket.Profile p : state.profiles()) {
            if (p.id().equals(id)) {
                return p;
            }
        }
        return null;
    }

    private void send(String action, String a, String b) {
        RegionNetwork.CHANNEL.sendToServer(new RegionActionPacket(action, state.arena(), a, b));
    }

    private void set(String setting) {
        ArenaProfilesPacket.Profile p = profile(selected);
        if (p != null) {
            send(RegionActionPacket.ARENA_PROFILE_SET, p.id(), setting);
        }
    }

    /** A name no profile has yet: "Profile 1", "Profile 2", ... or "<name> copy". */
    private String freeName(String base) {
        String n = base;
        for (int i = 2; profile(Region.idFor(n)) != null; i++) {
            n = base + " " + i;
        }
        return n;
    }

    private void fillFields(boolean force) {
        ArenaProfilesPacket.Profile p = profile(selected);
        if (name == null || p == null) {
            return;
        }
        if (force || !name.isFocused()) {
            name.setValue(p.name());
        }
        if (force || !depth.isFocused()) {
            depth.setValue(String.valueOf(p.depth()));
        }
        if (force || !deepslate.isFocused()) {
            deepslate.setValue(String.valueOf(p.deepslate()));
        }
    }

    // ------------------------------------------------------------------ setup

    private int left() {
        return (width - W) / 2;
    }

    private int top() {
        return (height - H) / 2;
    }

    private EditBox box(int w, int max, String hint) {
        EditBox b = new EditBox(font, 0, 0, w, 10, Component.literal(hint));
        b.setBordered(false);
        b.setMaxLength(max);
        return addRenderableWidget(b);
    }

    @Override
    protected void layout() {
        int x = left(), y = top();
        name = box(110, 64, Tr.t("profiles.name"));
        name.setPosition(x + FORM_X + 30, y + 21);
        depth = box(22, 3, Tr.t("profiles.depth"));
        depth.setFilter(t -> t.matches("\\d*"));
        depth.setPosition(x + FORM_X + 30, y + 109);
        deepslate = box(18, 3, Tr.t("profiles.deepslate"));
        deepslate.setFilter(t -> t.matches("\\d*"));
        deepslate.setPosition(x + FORM_X + 126, y + 109);
        search = box(150, 64, Tr.t("profiles.search"));
        search.setHint(Component.literal(Tr.t("profiles.search")).withStyle(s -> s.withColor(0x6F7788)));
        search.setResponder(t -> pickScroll = 0);
        search.setPosition(x + FORM_X + 110, y + 50);
        search.setVisible(false);
        fillFields(true);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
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
        if (keyCode == 256 && picker) { // Esc closes the picker first
            closePicker();
            return true;
        }
        if (keyCode == 256 && (name.isFocused() || depth.isFocused() || deepslate.isFocused())) {
            fillFields(true);
            setFocused(null);
            return true;
        }
        if (enter && name.isFocused()) {
            set("name " + name.getValue().trim());
            setFocused(null);
            return true;
        }
        if (enter && depth.isFocused()) {
            set("depth " + depth.getValue().trim());
            setFocused(null);
            return true;
        }
        if (enter && deepslate.isFocused()) {
            set("deepslate " + deepslate.getValue().trim());
            setFocused(null);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private void closePicker() {
        picker = false;
        search.setVisible(false);
        search.setFocused(false);
        setFocused(null);
    }

    // ------------------------------------------------------------------ drawing helpers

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

    /** A text field's frame; the EditBox draws inside it. */
    private static void field(GuiGraphics g, EditBox b) {
        g.fill(b.getX() - 2, b.getY() - 2, b.getX() + b.getWidth() + 2, b.getY() + 10, 0xFF050608);
        frame(g, b.getX() - 2, b.getY() - 2, b.getWidth() + 4, 12, b.isFocused() ? TQ : LINE);
    }

    // ------------------------------------------------------------------ drawing

    @Override
    protected void draw(GuiGraphics g, int mouseX, int mouseY, float partial) {
        hits.clear();
        int x = left(), y = top();
        g.fill(x, y, x + W, y + H, BG);
        frame(g, x, y, W, H, LINE);
        text(g, Tr.t("profiles.title"), x + 6, y + 6, GOLD, 0.75f);
        String heights = state.maxY() > state.minY() ? Tr.t("profiles.for", state.arena(), state.shape(), state.minY(), state.maxY()) : state.arena();
        text(g, fit(heights, 110, 0.5f), x + 92, y + 8, HINT, 0.5f);
        // E6: the arena's planner and the server's loot tiers (D351, D353)
        if (!state.arena().isEmpty()) {
            chip(g, x + 206, y + 5, 40, 10, Tr.t("plan.planner"), false, TQ, () -> ArenaPlannerScreen.open(state.arena()));
        }
        chip(g, x + 249, y + 5, 46, 10, Tr.t("loot.title"), false, GOLD, LootTiersScreen::open);
        if (answer != null && net.minecraft.Util.getMillis() - answerAt < 6000) {
            text(g, fit(answer, 118, 0.5f), x + W - 122, y + 8, answerOk ? TQ : BAD, 0.5f);
        }
        drawList(g, x, y);
        ArenaProfilesPacket.Profile p = profile(selected);
        boolean has = p != null;
        name.setVisible(has);
        depth.setVisible(has);
        deepslate.setVisible(has);
        if (!has) {
            text(g, Tr.t("profiles.none"), x + FORM_X, y + 24, MUTED, 0.6f);
        } else {
            drawForm(g, x, y, p);
        }
        super.draw(g, mouseX, mouseY, partial);
        if (has && picker) {
            drawPicker(g, x, y, p, mouseX, mouseY, partial);
        }
    }

    private void drawList(GuiGraphics g, int x, int y) {
        int lx = x + LIST_X, ly = y + LIST_Y, rows = 15;
        g.fill(lx, ly, lx + LIST_W, ly + rows * ROW, INSET);
        frame(g, lx, ly, LIST_W, rows * ROW, LINE);
        List<ArenaProfilesPacket.Profile> all = state.profiles();
        listScroll = Math.max(0, Math.min(listScroll, Math.max(0, all.size() - rows)));
        for (int i = 0; i < rows && i + listScroll < all.size(); i++) {
            ArenaProfilesPacket.Profile p = all.get(i + listScroll);
            int ry = ly + i * ROW;
            boolean on = p.id().equals(selected);
            if (on) {
                g.fill(lx + 1, ry, lx + LIST_W - 1, ry + ROW, 0x2219D3B0);
                g.fill(lx + 1, ry, lx + 2, ry + ROW, TQ);
            }
            boolean ticked = state.ticked().contains(p.id());
            text(g, fit(p.name(), 58, 0.55f), lx + 4, ry + 3, on ? TEXT : MUTED, 0.55f);
            String mark = ticked ? Tr.t("profiles.in_rotation_short") : Tr.t("profiles.not_used");
            text(g, mark, lx + LIST_W - 4 - (int) (font.width(mark) * 0.4f), ry + 4, ticked ? TQ : HINT, 0.4f);
            String id = p.id();
            hits.add(new Hit(lx, ry, LIST_W, ROW, () -> {
                selected = id;
                confirmDelete = false;
                closePicker();
                fillFields(true);
            }));
        }
        if (all.isEmpty()) {
            text(g, fit(Tr.t("profiles.empty"), LIST_W - 8, 0.5f), lx + 4, ly + 4, HINT, 0.5f);
        }
        int by = ly + rows * ROW + 4;
        chip(g, lx, by, 30, 10, Tr.t("profiles.new"), true, TQ, () -> {
            String n = freeName(Tr.t("profiles.new_name"));
            pendingSelect = Region.idFor(n);
            send(RegionActionPacket.ARENA_PROFILE_NEW, n, "");
        });
        ArenaProfilesPacket.Profile sel = profile(selected);
        if (sel != null) {
            chip(g, lx + 33, by, 30, 10, Tr.t("profiles.copy"), false, TEXT, () -> {
                String n = freeName(sel.name() + " copy");
                pendingSelect = Region.idFor(n);
                send(RegionActionPacket.ARENA_PROFILE_COPY, sel.id(), n);
            });
            chip(g, lx + 66, by, 32, 10, confirmDelete ? Tr.t("profiles.sure") : Tr.t("profiles.delete"), true, BAD, () -> {
                if (confirmDelete) {
                    send(RegionActionPacket.ARENA_PROFILE_DELETE, sel.id(), "");
                    confirmDelete = false;
                } else {
                    confirmDelete = true;
                }
            });
        }
        int ty = by + 15;
        text(g, Tr.t("profiles.this_arena"), lx, ty, GOLD, 0.5f);
        text(g, Tr.t("arena.next"), lx, ty + 11, MUTED, 0.5f);
        chip(g, lx + 22, ty + 9, 34, 9, Tr.t("arena.rotate"), !state.random(), TQ, () -> send(RegionActionPacket.ARENA_PICK, "rotate", ""));
        chip(g, lx + 59, ty + 9, 34, 9, Tr.t("arena.random"), state.random(), TQ, () -> send(RegionActionPacket.ARENA_PICK, "random", ""));
        String next = state.ticked().isEmpty() ? Tr.t("profiles.nothing_ticked") : state.random() ? Tr.t("profiles.next_random") : Tr.t("profiles.next_up", state.next());
        text(g, fit(next, LIST_W, 0.45f), lx, ty + 22, HINT, 0.45f);
    }

    private void drawForm(GuiGraphics g, int x, int y, ArenaProfilesPacket.Profile p) {
        int fx = x + FORM_X;
        // NAME and IN ROTATION
        text(g, Tr.t("profiles.name"), fx, y + 22, GOLD, 0.55f);
        field(g, name);
        boolean ticked = state.ticked().contains(p.id());
        chip(g, fx + FORM_W - 62, y + 19, 60, 11, Tr.t("profiles.in_rotation"), ticked, TQ,
                () -> send(RegionActionPacket.ARENA_USE, p.id(), ticked ? "off" : "on"));
        // BIOMES
        int by = y + 36;
        text(g, Tr.t("profiles.biomes"), fx, by + 2, GOLD, 0.55f);
        chip(g, fx + 36, by, 30, 10, Tr.t("profiles.add"), true, TQ, () -> {
            picker = !picker;
            search.setVisible(picker);
            if (picker) {
                search.setValue("");
                setFocused(search);
                search.setFocused(true);
            } else {
                closePicker();
            }
        });
        text(g, Tr.t("profiles.add_hint"), fx + 70, by + 3, HINT, 0.45f);
        int cx = fx, cy = by + 13;
        for (String b : p.biomes()) {
            int c = b.indexOf(':');
            String mod = c > 0 ? b.substring(0, c) : "minecraft", path = c > 0 ? b.substring(c + 1) : b;
            int w = (int) ((font.width(path) + font.width(mod)) * 0.45f) + 18;
            if (cx + w > fx + FORM_W) {
                cx = fx;
                cy += 11;
            }
            if (cy > by + 35) {
                text(g, "...", cx, cy + 2, HINT, 0.5f);
                break;
            }
            g.fill(cx, cy, cx + w, cy + 10, INSET);
            frame(g, cx, cy, w, 10, LINE);
            text(g, path, cx + 3, cy + 3, TEXT, 0.45f);
            text(g, mod, cx + 5 + (int) (font.width(path) * 0.45f), cy + 3, VIO, 0.45f);
            String biome = b;
            text(g, "x", cx + w - 6, cy + 2, BAD, 0.5f);
            hits.add(new Hit(cx + w - 8, cy, 8, 10, () -> set("biome remove " + biome)));
            cx += w + 3;
        }
        // LAYOUT
        int ly = y + 82;
        text(g, Tr.t("profiles.layout"), fx, ly + 2, GOLD, 0.55f);
        chip(g, fx + 36, ly, 40, 10, Tr.t("profiles.patches"), p.patches(), TQ, () -> set("layout patches"));
        chip(g, fx + 79, ly, 58, 10, Tr.t("profiles.one_random"), !p.patches(), TQ, () -> set("layout one"));
        // HILLS
        int hy = y + 95;
        text(g, Tr.t("profiles.hills"), fx, hy + 2, GOLD, 0.55f);
        int hx = fx + 36;
        for (String h : HILLS) {
            String label = Tr.t("hills." + h);
            int w = (int) (font.width(label) * 0.5f) + 8;
            chip(g, hx, hy, w, 10, label, p.hills().equals(h), TQ, () -> set("hills " + h));
            hx += w + 2;
        }
        // DEPTH, DEEPSLATE, CAVES, PLANTS
        int dy = y + 108;
        text(g, Tr.t("profiles.depth"), fx, dy + 2, GOLD, 0.5f);
        field(g, depth);
        text(g, Tr.t("profiles.deepslate"), fx + 60, dy + 2, GOLD, 0.5f);
        field(g, deepslate);
        text(g, Tr.t("profiles.caves"), fx + 152, dy + 2, GOLD, 0.5f);
        chip(g, fx + 176, dy, 18, 10, Tr.t("arena.on"), p.caves(), TQ, () -> set("caves on"));
        chip(g, fx + 196, dy, 18, 10, Tr.t("arena.off"), !p.caves(), TEXT, () -> set("caves off"));
        text(g, Tr.t("profiles.plants"), fx + 220, dy + 2, GOLD, 0.5f);
        chip(g, fx + 248, dy, 18, 10, Tr.t("arena.on"), p.plants(), TQ, () -> set("plants on"));
        chip(g, fx + 268, dy, 18, 10, Tr.t("arena.off"), !p.plants(), TEXT, () -> set("plants off"));
        // the cave tip (D234), for ground as deep as this arena allows
        int height = state.maxY() - state.minY() + 1;
        int ground = state.maxY() > state.minY() ? Math.min(p.depth(), height) : p.depth();
        boolean cavesOk = ground >= CAVE_DEPTH;
        String tip = cavesOk ? Tr.t("profiles.caves_possible", ground) : Tr.t("profiles.too_shallow", ground, CAVE_DEPTH);
        text(g, fit(tip, FORM_W, 0.5f), fx, y + 122, cavesOk ? TQ : WARN, 0.5f);
        drawSide(g, fx, y + 131, FORM_W, H - 135, p, ground, cavesOk);
    }

    /** The side view (D235): the arena from its floor to its top, with the ground, its hills, the deepslate and caves. */
    private void drawSide(GuiGraphics g, int sx, int sy, int sw, int sh, ArenaProfilesPacket.Profile p, int ground, boolean cavesOk) {
        g.fill(sx, sy, sx + sw, sy + sh, 0xFF0F1823);
        frame(g, sx, sy, sw, sh, LINE);
        int minY = state.minY(), maxY = Math.max(state.maxY(), minY + ground), span = maxY - minY + 1;
        java.util.function.IntUnaryOperator py = yy -> sy + sh - 2 - (int) Math.round((yy - minY + 0.5) * (sh - 4) / (double) span);
        int top = minY + ground - 1, slate = minY + Math.min(p.deepslate(), ground) - 1;
        double amp = switch (p.hills()) {
            case "gentle" -> 0.15;
            case "rolling" -> 0.3;
            case "hilly" -> 0.5;
            case "extreme" -> 0.85;
            case "plateaus" -> 0.55;
            case "canyons" -> 0.75;
            default -> 0;
        };
        double k = switch (p.hills()) {
            case "gentle" -> 0.7;
            case "hilly", "plateaus" -> 1.3;
            case "extreme", "canyons" -> 1.5;
            default -> 1;
        };
        int grassy = sandy(p) ? 0xFFDBCF8C : 0xFF6FA84A;
        for (int i = 1; i < sw - 1; i++) {
            double n = Math.sin(i * 0.045 * k) * 0.65 + Math.sin(i * 0.11 * k + 1.3) * 0.35;
            double v = Math.max(0, Math.min(1, (n + 1) / 2));
            switch (p.hills()) {
                case "extreme" -> v = Math.pow(v, 1.6);
                case "plateaus" -> v = Math.min(1, Math.floor(v * 4) / 3.0);
                case "canyons" -> {
                    double ridge = 1 - Math.abs(n), t = Math.max(0, Math.min(1, (ridge - 0.78) / 0.17));
                    v = 1 - t * t * (3 - 2 * t);
                }
                default -> {
                }
            }
            int surf = ground < 3 ? top : Math.max(minY + 1, top - (int) Math.round(amp * ground * (1 - v)));
            int x = sx + i;
            g.fill(x, py.applyAsInt(surf), x + 1, py.applyAsInt(minY) + 1, 0xFF6B6E73);
            if (p.deepslate() > 0) {
                g.fill(x, py.applyAsInt(Math.min(slate, surf)), x + 1, py.applyAsInt(minY) + 1, 0xFF34324A);
            }
            g.fill(x, py.applyAsInt(surf), x + 1, py.applyAsInt(surf) + 2, grassy);
        }
        if (p.caves() && cavesOk) {
            int cy = py.applyAsInt(minY + ground / 2);
            for (double f : new double[]{0.18, 0.44, 0.71, 0.88}) {
                int cx = sx + (int) (sw * f);
                g.fill(cx - 7, cy - 2, cx + 7, cy + 2, 0xFF0B0E13);
                g.fill(cx - 4, cy - 3, cx + 4, cy + 3, 0xFF0B0E13);
            }
        }
        dashed(g, sx, sw, py.applyAsInt(top), GOLD);
        String dl = Tr.t("profiles.depth_line", ground, top);
        text(g, dl, sx + sw - 4 - (int) (font.width(dl) * 0.45f), py.applyAsInt(top) - 6, GOLD, 0.45f);
        if (p.deepslate() > 0) {
            dashed(g, sx, sw, py.applyAsInt(slate), VIO);
            String sl = Tr.t("profiles.deepslate_line", p.deepslate(), slate);
            text(g, sl, sx + sw - 4 - (int) (font.width(sl) * 0.45f), py.applyAsInt(slate) - 6, VIO, 0.45f);
        }
        text(g, Tr.t("profiles.air"), sx + 4, sy + 4, MUTED, 0.45f);
        text(g, Tr.t("profiles.floor", minY), sx + 4, sy + sh - 7, HINT, 0.45f);
    }

    private static boolean sandy(ArenaProfilesPacket.Profile p) {
        String b = p.biomes().isEmpty() ? "" : p.biomes().get(0);
        return b.contains("desert") || b.contains("badlands") || b.contains("beach") || b.contains("dune") || b.contains("sand");
    }

    private static void dashed(GuiGraphics g, int sx, int sw, int y, int colour) {
        for (int x = sx + 1; x < sx + sw - 1; x += 6) {
            g.fill(x, y, Math.min(x + 3, sx + sw - 1), y + 1, colour);
        }
    }

    /** The biome picker (mock-up default 2): every loaded biome, grouped by mod, searchable; a click adds or removes. */
    private void drawPicker(GuiGraphics g, int x, int y, ArenaProfilesPacket.Profile p, int mouseX, int mouseY, float partial) {
        int px = x + FORM_X + 104, pyy = y + 44, pw = FORM_W - 104, ph = H - 50;
        List<Hit> own = new ArrayList<>(); // the pop-out's clicks come before the form's under it
        g.pose().pushPose();
        g.pose().translate(0, 0, 200);
        g.fill(px, pyy, px + pw, pyy + ph, 0xFA10151C);
        frame(g, px, pyy, pw, ph, VIO);
        field(g, search);
        search.render(g, mouseX, mouseY, partial);
        chip(g, px + pw - 20, pyy + 3, 16, 9, "X", false, MUTED, null);
        own.add(new Hit(px + pw - 20, pyy + 3, 16, 9, this::closePicker));
        String q = search.getValue().trim().toLowerCase(Locale.ROOT);
        List<String[]> rows = new ArrayList<>(); // {header} or {id}
        String lastMod = null;
        for (String b : RegionClient.biomes()) {
            if (!q.isEmpty() && !b.contains(q)) {
                continue;
            }
            int c = b.indexOf(':');
            String mod = c > 0 ? b.substring(0, c) : "minecraft";
            if (!mod.equals(lastMod)) {
                rows.add(new String[]{mod.toUpperCase(Locale.ROOT), null});
                lastMod = mod;
            }
            rows.add(new String[]{b.substring(c + 1), b});
        }
        int shown = (ph - 20) / 9;
        pickScroll = Math.max(0, Math.min(pickScroll, Math.max(0, rows.size() - shown)));
        int ry = pyy + 18;
        for (int i = pickScroll; i < rows.size() && i < pickScroll + shown; i++) {
            String[] r = rows.get(i);
            if (r[1] == null) {
                text(g, r[0], px + 5, ry + 2, VIO, 0.45f);
            } else {
                boolean in = p.biomes().contains(r[1]);
                text(g, in ? "■" : "□", px + 6, ry + 1, in ? TQ : HINT, 0.55f);
                text(g, fit(r[0], pw - 24, 0.5f), px + 15, ry + 2, in ? TEXT : MUTED, 0.5f);
                String id = r[1];
                own.add(new Hit(px + 2, ry, pw - 4, 9, () -> set((in ? "biome remove " : "biome add ") + id)));
            }
            ry += 9;
        }
        if (rows.isEmpty()) {
            text(g, Tr.t("profiles.no_biomes"), px + 6, pyy + 20, HINT, 0.5f);
        }
        own.add(new Hit(px, pyy, pw, ph, () -> { })); // clicks inside the pop-out never reach the form under it
        hits.addAll(0, own);
        g.pose().popPose();
    }

    @Override
    protected boolean onClick(double mx, double my, int button) {
        for (Hit h : List.copyOf(hits)) {
            if (h.contains(mx, my)) {
                if (picker && search.isMouseOver(mx, my)) {
                    break; // the search field takes it
                }
                h.action().run();
                return true;
            }
        }
        return super.onClick(mx, my, button);
    }

    @Override
    protected boolean onScroll(double mx, double my, double delta) {
        int x = left(), y = top();
        if (picker && mx >= x + FORM_X + 104) {
            pickScroll -= (int) Math.signum(delta) * 3;
            return true;
        }
        if (mx < x + LIST_X + LIST_W && my > y + LIST_Y) {
            listScroll -= (int) Math.signum(delta);
            return true;
        }
        return super.onScroll(mx, my, delta);
    }
}
