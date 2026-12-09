package com.mrgregles.bsp_region_guard.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mrgregles.bsp_region_guard.network.ArenaPlanActionPacket;
import com.mrgregles.bsp_region_guard.network.ArenaPlanPacket;
import com.mrgregles.bsp_region_guard.network.RegionNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.biome.Biome;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The arena planner (E6: D344, D351, D352 look 7B "floating cards", D354 to D357): the arena's next growth fills the
 * window, previewed from its seed (grass, sand or snow by biome, lighter where the ground is higher), with the planned
 * structures over it: pinned ones solid in their tier's colour, random ones dashed, any that don't fit in red. A
 * folding card lists the profile (◀ ▶), REROLL, the pins and the profile's random structures with + PIN and + RANDOM; a
 * card beside the picked pin holds its turn, loot tier, guards (part 2), MOVE and UNPIN; the bar at the bottom has
 * GROW NOW. The wheel zooms, a drag pans, a click picks a pin (or places one while pinning or moving). An extraction
 * arena's list also holds its raid points with + EXTRACT, + GATEWAY and + SECRET DOOR (X4, D433); a picked point's card
 * has a door's PLACE, MOVE and DELETE, and points the last growth couldn't place are red.
 */
public class ArenaPlannerScreen extends HoloScreen {
    private static final int BASE_W = 420, BASE_H = 236;
    private static final int PANEL = 0xF010151C, LINE = 0xFF2A2F3A, INSET = 0xFF0C0E12, TQ = 0xFF19D3B0, GOLD = 0xFFFFD23A, TEXT = 0xFFE6EAF2,
            MUTED = 0xFF9AA3B5, HINT = RegionScreen.HINT, BAD = 0xFFFF6B5C, RED = 0xFFFF5A5A, WARN = RegionScreen.WARN, DIM = RegionScreen.DIM;
    private static final int LIST_W = 130;
    private static final String[] TURNS = {"0", "90", "180", "270"};

    private ArenaPlanPacket msg;
    private long answerAt;
    @Nullable
    private DynamicTexture texture;
    @Nullable
    private ResourceLocation textureId;
    private boolean painted;
    /** The view: the block at the window's middle and units per block. */
    private double viewX, viewZ, zoom = -1;
    private boolean folded, dragging;
    private double pressX = -1, pressY, pressViewX, pressViewZ;
    /** The pin picked (-1 none), the random entry picked (-1 none), the raid point picked (-1 none, X4). */
    private int pin = -1, entry = -1, point = -1;
    /** Adding a raid point: its kind (chest, gateway, door) while {@link #mode} is "point". */
    private String pointKind = "";
    private boolean armedPointDel;
    /** Placing: "pin" with {@link #placing} the structure, or "move" the picked pin; null when not placing. */
    @Nullable
    private String mode;
    private String placing = "";
    private boolean armedGrow, armedUnpin;
    private long armedAt;
    /** The structure picker: open for "pin" or "random", its search and scroll. */
    @Nullable
    private String picker;
    private EditBox search;
    private int pickScroll;
    private final List<Hit> hits = new ArrayList<>();

    private record Hit(int x, int y, int w, int h, Runnable action) {
        boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    ArenaPlannerScreen(ArenaPlanPacket msg) {
        super(Component.literal(Tr.t("plan.title")), BASE_W, BASE_H);
        this.msg = msg;
    }

    public static void receive(ArenaPlanPacket msg) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof ArenaPlannerScreen s && s.msg.arena().equals(msg.arena()) && s.msg.dimension().equals(msg.dimension())) {
            s.update(msg);
            return;
        }
        if (msg.open()) {
            mc.setScreen(new ArenaPlannerScreen(msg));
        }
    }

    /** Opens the planner for an arena of the world the admin is in. */
    static void open(String arena) {
        RegionNetwork.CHANNEL.sendToServer(new ArenaPlanActionPacket("open", "", arena, "", ""));
    }

    private void update(ArenaPlanPacket m) {
        boolean newImage = m.w() != msg.w() || m.h() != msg.h() || !java.util.Arrays.equals(m.biome(), msg.biome()) || !java.util.Arrays.equals(m.height(), msg.height());
        msg = m;
        answerAt = System.currentTimeMillis();
        if (newImage) {
            painted = false;
        }
        if (pin >= m.pins().size()) {
            pin = -1;
        }
        if (entry >= m.random().size()) {
            entry = -1;
        }
        if (point >= m.points().size()) {
            point = -1;
        }
    }

    private void act(String action, String a, String b) {
        RegionNetwork.CHANNEL.sendToServer(new ArenaPlanActionPacket(action, msg.dimension(), msg.arena(), a, b));
    }

    @Override
    protected float sizeFactor() {
        return 0.8f;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void layout() {
        search = new EditBox(font, 0, 0, 150, 10, Component.empty());
        search.setBordered(false);
        search.setMaxLength(64);
        search.setHint(Component.literal(Tr.t("plan.search")));
        search.setResponder(t -> pickScroll = 0);
        search.setVisible(false);
        addRenderableWidget(search);
        if (zoom < 0) {
            fitView();
        }
    }

    private void fitView() {
        viewX = (msg.minX() + msg.maxX() + 1) / 2.0;
        viewZ = (msg.minZ() + msg.maxZ() + 1) / 2.0;
        double sx = (width - 40) / (double) (msg.maxX() - msg.minX() + 1), sz = (height - 40) / (double) (msg.maxZ() - msg.minZ() + 1);
        zoom = Math.max(0.05, Math.min(16, Math.min(sx, sz)));
    }

    @Override
    public void removed() {
        if (textureId != null && minecraft != null) {
            minecraft.getTextureManager().release(textureId);
        }
        texture = null;
        textureId = null;
        super.removed();
    }

    // ------------------------------------------------------------------ the map

    private double sx(double bx) {
        return width / 2.0 + (bx - viewX) * zoom;
    }

    private double sz(double bz) {
        return height / 2.0 + (bz - viewZ) * zoom;
    }

    private int blockX(double ux) {
        return (int) Math.floor(viewX + (ux - width / 2.0) / zoom);
    }

    private int blockZ(double uy) {
        return (int) Math.floor(viewZ + (uy - height / 2.0) / zoom);
    }

    /** Paints the preview: each pixel its biome's ground colour, lighter where higher; the arena's edge red; outside clear. */
    private void paint() {
        Minecraft mc = Minecraft.getInstance();
        int w = Math.max(1, msg.w()), h = Math.max(1, msg.h());
        if (texture == null || texture.getPixels() == null || texture.getPixels().getWidth() != w || texture.getPixels().getHeight() != h) {
            if (textureId != null) {
                mc.getTextureManager().release(textureId);
            }
            texture = new DynamicTexture(w, h, true);
            textureId = mc.getTextureManager().register("bsp_rg_planner", texture);
        }
        NativeImage img = texture.getPixels();
        if (img == null) {
            return;
        }
        int[] colours = new int[msg.biomes().size()];
        var registry = mc.level == null ? null : mc.level.registryAccess().registryOrThrow(Registries.BIOME);
        for (int i = 0; i < colours.length; i++) {
            ArenaPlanPacket.BiomeView b = msg.biomes().get(i);
            int c = 0x5D7A4C;
            if (b.kind() == 1) {
                c = 0xD2BE84;
            } else if (b.kind() == 2) {
                c = 0xE8EEF2;
            } else if (registry != null) {
                Biome biome = registry.get(ResourceLocation.tryParse(b.id()));
                if (biome != null) {
                    c = biome.getGrassColor(0, 0) & 0xFFFFFF;
                }
            }
            colours[i] = c;
        }
        for (int pz = 0; pz < h; pz++) {
            for (int px = 0; px < w; px++) {
                int i = pz * w + px, k = msg.biome()[i];
                if (k < 0 || k >= colours.length) {
                    img.setPixelRGBA(px, pz, 0);
                    continue;
                }
                boolean edge = outside(px - 1, pz) || outside(px + 1, pz) || outside(px, pz - 1) || outside(px, pz + 1);
                int rgb = edge ? 0xFF5A5A : shade(colours[k], (msg.height()[i] & 0xFF) / 255.0);
                img.setPixelRGBA(px, pz, 0xFF000000 | (rgb & 0xFF) << 16 | (rgb & 0xFF00) | (rgb >> 16 & 0xFF));
            }
        }
        texture.upload();
        painted = true;
    }

    private boolean outside(int px, int pz) {
        return px < 0 || pz < 0 || px >= msg.w() || pz >= msg.h() || msg.biome()[pz * msg.w() + px] < 0;
    }

    private static int shade(int rgb, double height) {
        double f = 0.62 + 0.5 * height;
        int r = (int) Math.min(255, (rgb >> 16 & 0xFF) * f), g = (int) Math.min(255, (rgb >> 8 & 0xFF) * f), b = (int) Math.min(255, (rgb & 0xFF) * f);
        return r << 16 | g << 8 | b;
    }

    private int tierColour(String key) {
        for (ArenaPlanPacket.TierView t : msg.tiers()) {
            if (t.key().equals(key)) {
                return 0xFF000000 | t.colour();
            }
        }
        return TEXT;
    }

    private String tierName(String key) {
        for (ArenaPlanPacket.TierView t : msg.tiers()) {
            if (t.key().equals(key)) {
                return t.name();
            }
        }
        return key;
    }

    private void drawMap(GuiGraphics g) {
        g.fill(0, 0, width, height, 0xFF0B0E13);
        if (!painted) {
            paint();
        }
        if (textureId != null) {
            int x0 = (int) Math.round(sx(msg.minX())), z0 = (int) Math.round(sz(msg.minZ()));
            int dw = (int) Math.round(msg.w() * msg.step() * zoom), dh = (int) Math.round(msg.h() * msg.step() * zoom);
            g.blit(textureId, x0, z0, dw, dh, 0f, 0f, msg.w(), msg.h(), msg.w(), msg.h());
        }
        // the planned structures: pins solid, random dashed, red when they don't fit
        for (ArenaPlanPacket.Box b : msg.boxes()) {
            if (!b.fits() && b.minX() == 0 && b.maxX() == 0) {
                continue;
            }
            int x1 = (int) sx(b.minX()), z1 = (int) sz(b.minZ()), x2 = (int) sx(b.maxX() + 1), z2 = (int) sz(b.maxZ() + 1);
            int colour = !b.fits() ? RED : b.pin() >= 0 ? tierColour(b.tier()) : TQ;
            if (b.pin() >= 0) {
                g.fill(x1, z1, x2, z2, (colour & 0xFFFFFF) | 0x30000000);
                outline(g, x1, z1, x2, z2, colour, b.pin() == pin ? 2 : 1, false);
            } else {
                outline(g, x1, z1, x2, z2, colour, 1, true);
            }
            if (x2 - x1 > 30) {
                RegionScreen.text(g, font, fit(path(b.structure()), x2 - x1 - 4, 0.5f), x1 + 2, z1 + 2, colour, 0.5f);
            }
        }
        // the pins: a marker at each, numbered
        for (int i = 0; i < msg.pins().size(); i++) {
            ArenaPlanPacket.PinView p = msg.pins().get(i);
            int x = (int) sx(p.x() + 0.5), z = (int) sz(p.z() + 0.5), colour = tierColour(p.tier());
            g.fill(x - 4, z - 4, x + 5, z + 5, 0xFF000000);
            g.fill(x - 3, z - 3, x + 4, z + 4, i == pin ? 0xFFFFFFFF : colour);
            String n = String.valueOf(i + 1);
            RegionScreen.text(g, font, n, x - (int) (font.width(n) * 0.25f), z - 1, 0xFF000000, 0.5f);
            if (!p.guards().isEmpty()) {
                g.fill(x + 5, z - 6, x + 9, z - 2, RED);
            }
        }
        // the raid points (X4, D433): chests as diamonds, gateways as squares, doors as rings; red when the last growth couldn't place them
        for (int i = 0; i < msg.points().size(); i++) {
            ArenaPlanPacket.PointView p = msg.points().get(i);
            int x = (int) sx(p.x() + 0.5), z = (int) sz(p.z() + 0.5);
            int colour = i == point ? 0xFFFFFFFF : !p.fits() ? RED : pointColour(p.kind());
            if (p.kind().equals("chest")) {
                for (int k = 0; k <= 4; k++) {
                    g.fill(x - k, z - 4 + k, x + k + 1, z - 3 + k, 0xFF000000);
                    g.fill(x - k, z + 4 - k, x + k + 1, z + 5 - k, 0xFF000000);
                }
                for (int k = 0; k <= 3; k++) {
                    g.fill(x - k, z - 3 + k, x + k + 1, z - 2 + k, colour);
                    g.fill(x - k, z + 3 - k, x + k + 1, z + 4 - k, colour);
                }
            } else if (p.kind().equals("gateway")) {
                g.fill(x - 5, z - 5, x + 6, z + 6, 0xFF000000);
                g.fill(x - 4, z - 4, x + 5, z + 5, colour);
                g.fill(x - 2, z - 2, x + 3, z + 3, 0xFF000000);
            } else {
                g.fill(x - 4, z - 4, x + 5, z + 5, 0xFF000000);
                g.fill(x - 3, z - 3, x + 4, z + 4, colour);
                g.fill(x - 1, z - 1, x + 2, z + 2, 0xFF000000);
            }
            text(g, pointLabel(p.kind(), i), x + 6, z - 2, colour, 0.45f);
        }
    }

    private static int pointColour(String kind) {
        return kind.equals("chest") ? TQ : kind.equals("gateway") ? GOLD : 0xFFB58CFF;
    }

    /** "CHEST 1", "GATEWAY 2", "DOOR 3": the point's number counts every point, as {@code /rg arena point list} does. */
    private static String pointLabel(String kind, int index) {
        return Tr.t("plan_point." + kind, index + 1);
    }

    private static void outline(GuiGraphics g, int x1, int z1, int x2, int z2, int colour, int thick, boolean dashed) {
        if (!dashed) {
            g.fill(x1, z1, x2, z1 + thick, colour);
            g.fill(x1, z2 - thick, x2, z2, colour);
            g.fill(x1, z1, x1 + thick, z2, colour);
            g.fill(x2 - thick, z1, x2, z2, colour);
            return;
        }
        for (int x = x1; x < x2; x += 6) {
            g.fill(x, z1, Math.min(x2, x + 3), z1 + 1, colour);
            g.fill(x, z2 - 1, Math.min(x2, x + 3), z2, colour);
        }
        for (int z = z1; z < z2; z += 6) {
            g.fill(x1, z, x1 + 1, Math.min(z2, z + 3), colour);
            g.fill(x2 - 1, z, x2, Math.min(z2, z + 3), colour);
        }
    }

    // ------------------------------------------------------------------ cards

    private void text(GuiGraphics g, String s, int x, int y, int colour, float scale) {
        RegionScreen.text(g, font, s, x, y, colour, scale);
    }

    private String fit(String s, int room, float scale) {
        int px = (int) (room / scale);
        return font.width(s) <= px ? s : font.plainSubstrByWidth(s, Math.max(0, px - font.width("..."))) + "...";
    }

    private static String path(String id) {
        return id.substring(id.indexOf(':') + 1);
    }

    private static void frame(GuiGraphics g, int x, int y, int w, int h, int colour) {
        g.fill(x, y, x + w, y + 1, colour);
        g.fill(x, y + h - 1, x + w, y + h, colour);
        g.fill(x, y, x + 1, y + h, colour);
        g.fill(x + w - 1, y, x + w, y + h, colour);
    }

    private void card(GuiGraphics g, int x, int y, int w, int h, int border) {
        g.fill(x, y, x + w, y + h, PANEL);
        frame(g, x, y, w, h, border);
        hits.add(new Hit(x, y, w, h, () -> {
        })); // a click on a card goes no further
    }

    private void chip(GuiGraphics g, int x, int y, int w, int h, String label, boolean on, int colour, @Nullable Runnable action) {
        g.fill(x, y, x + w, y + h, on ? (colour & 0xFFFFFF) | 0x22000000 : INSET);
        frame(g, x, y, w, h, action == null ? RegionScreen.DIM_LINE : on ? colour : LINE);
        int tw = (int) (font.width(label) * 0.5f);
        text(g, label, x + (w - tw) / 2, y + (int) ((h - 4) / 2f), action == null ? DIM : on ? colour : MUTED, 0.5f);
        if (action != null) {
            hits.add(0, new Hit(x, y, w, h, action)); // over the card's own hit
        }
    }

    private void row(GuiGraphics g, int x, int y, int w, String left, String right, int leftColour, int rightColour, boolean on, Runnable action) {
        g.fill(x, y, x + w, y + 10, on ? 0x33FFD23A : INSET);
        if (on) {
            g.fill(x, y, x + 1, y + 10, GOLD);
        }
        int rw = (int) (font.width(right) * 0.45f);
        text(g, fit(left, w - rw - 8, 0.5f), x + 3, y + 3, leftColour, 0.5f);
        text(g, right, x + w - rw - 3, y + 3, rightColour, 0.45f);
        hits.add(0, new Hit(x, y, w, 10, action));
    }

    private String profileName() {
        for (ArenaPlanPacket.Named p : msg.profiles()) {
            if (p.id().equals(msg.profile())) {
                return p.name();
            }
        }
        return Tr.t("plan.no_profile");
    }

    private void cycleProfile(int by) {
        List<ArenaPlanPacket.Named> ps = msg.profiles();
        if (ps.isEmpty()) {
            return;
        }
        int at = 0;
        for (int i = 0; i < ps.size(); i++) {
            if (ps.get(i).id().equals(msg.profile())) {
                at = i;
            }
        }
        entry = -1;
        act("profile", ps.get(Math.floorMod(at + by, ps.size())).id(), "");
    }

    /** The folding card: profile, REROLL, the pins and the random list (D352). */
    private void drawList(GuiGraphics g) {
        int x = 6, y = 6, w = LIST_W;
        if (folded) {
            card(g, x, y, 64, 14, LINE);
            chip(g, x + 2, y + 2, 60, 10, Tr.t("plan.planner") + " +", false, GOLD, () -> folded = false);
            return;
        }
        int raid = msg.extraction() ? 30 + 11 * msg.points().size() : 0;
        int h = Math.min(height - 40, 40 + 12 * (msg.pins().size() + msg.random().size()) + 52 + raid);
        card(g, x, y, w, h, LINE);
        text(g, Tr.t("plan.planner"), x + 4, y + 4, GOLD, 0.65f);
        text(g, fit(msg.name(), w - 60, 0.45f), x + 46, y + 5, HINT, 0.45f);
        chip(g, x + w - 12, y + 2, 10, 10, "-", false, TEXT, () -> folded = true);
        chip(g, x + 4, y + 14, 10, 10, "<", false, TEXT, () -> cycleProfile(-1));
        text(g, fit(profileName(), w - 64, 0.5f), x + 17, y + 17, msg.next() ? TQ : TEXT, 0.5f);
        chip(g, x + w - 46, y + 14, 10, 10, ">", false, TEXT, () -> cycleProfile(1));
        chip(g, x + w - 34, y + 14, 30, 10, Tr.t("plan.reroll"), false, TEXT, () -> act("reroll", "", ""));
        text(g, msg.next() ? Tr.t("plan.next_growth") : Tr.t("plan.not_next"), x + 4, y + 27, HINT, 0.4f);
        int ry = y + 34;
        text(g, Tr.t("plan.pinned"), x + 4, ry, HINT, 0.45f);
        ry += 6;
        for (int i = 0; i < msg.pins().size() && ry < y + h - 40; i++, ry += 11) {
            ArenaPlanPacket.PinView p = msg.pins().get(i);
            int idx = i;
            boolean bad = msg.boxes().stream().anyMatch(b -> b.pin() == idx && !b.fits());
            row(g, x + 3, ry, w - 6, (i + 1) + " " + path(p.structure()), tierName(p.tier()), bad ? RED : TEXT, tierColour(p.tier()), i == pin, () -> {
                pin = idx;
                entry = -1;
                point = -1;
                mode = null;
                ArenaPlanPacket.PinView q = msg.pins().get(idx);
                viewX = q.x();
                viewZ = q.z();
            });
        }
        if (msg.pins().isEmpty()) {
            text(g, Tr.t("plan.no_pins"), x + 4, ry, DIM, 0.45f);
            ry += 8;
        }
        ry += 3;
        text(g, Tr.t("plan.random"), x + 4, ry, HINT, 0.45f);
        ry += 6;
        for (int i = 0; i < msg.random().size() && ry < y + h - 28; i++, ry += 11) {
            ArenaPlanPacket.RandomView e = msg.random().get(i);
            int idx = i;
            row(g, x + 3, ry, w - 6, "x" + e.count() + " " + path(e.structure()), tierName(e.tier()), TEXT, tierColour(e.tier()), i == entry, () -> {
                entry = idx;
                pin = -1;
                mode = null;
            });
            if (i == entry) { // its count, tier and remove, on the line under it
                ry += 11;
                chip(g, x + 6, ry, 10, 9, "-", false, TEXT, () -> act("random-count", String.valueOf(idx), String.valueOf(Math.max(1, e.count() - 1))));
                chip(g, x + 18, ry, 10, 9, "+", false, TEXT, () -> act("random-count", String.valueOf(idx), String.valueOf(e.count() + 1)));
                chip(g, x + 31, ry, 54, 9, tierName(e.tier()), true, tierColour(e.tier()), () -> act("random-tier", String.valueOf(idx), nextTier(e.tier())));
                chip(g, x + w - 20, ry, 14, 9, "x", false, BAD, () -> {
                    act("random-del", String.valueOf(idx), "");
                    entry = -1;
                });
            }
        }
        if (msg.random().isEmpty()) {
            text(g, Tr.t("plan.no_random"), x + 4, ry, DIM, 0.45f);
            ry += 8;
        }
        if (msg.skipped() > 0) {
            text(g, fit(Tr.n("plan.skipped", msg.skipped()), w - 8, 0.4f), x + 4, ry + 2, WARN, 0.4f);
            ry += 7;
        }
        if (msg.extraction()) { // X4 (D433): the raid points and their buttons
            ry += 3;
            text(g, Tr.t("plan.raid_points"), x + 4, ry, HINT, 0.45f);
            ry += 6;
            for (int i = 0; i < msg.points().size() && ry < y + h - 40; i++, ry += 11) {
                ArenaPlanPacket.PointView p = msg.points().get(i);
                int idx = i;
                String right = !p.fits() ? Tr.t("plan.point_bad") : p.kind().equals("door") ? Tr.t("plan_place." + (p.place().isEmpty() ? "any" : p.place())) : p.x() + " " + p.z();
                row(g, x + 3, ry, w - 6, pointLabel(p.kind(), i), right, !p.fits() ? RED : pointColour(p.kind()), !p.fits() ? RED : MUTED, i == point, () -> {
                    point = idx;
                    pin = -1;
                    entry = -1;
                    mode = null;
                    viewX = p.x();
                    viewZ = p.z();
                });
            }
            if (msg.points().isEmpty()) {
                text(g, Tr.t("plan.no_points"), x + 4, ry, DIM, 0.45f);
            }
            int by = y + h - 27, bw = (w - 12) / 3;
            String[][] kinds = {{"chest", Tr.t("plan.add_extract")}, {"gateway", Tr.t("plan.add_gateway")}, {"door", Tr.t("plan.add_door")}};
            for (int i = 0; i < 3; i++) {
                String k = kinds[i][0];
                chip(g, x + 4 + i * (bw + 2), by, bw, 11, kinds[i][1], "point".equals(mode) && pointKind.equals(k), pointColour(k), msg.points().size() >= 16 ? null : () -> {
                    mode = "point".equals(mode) && pointKind.equals(k) ? null : "point";
                    pointKind = k;
                    pin = -1;
                    point = -1;
                });
            }
        }
        chip(g, x + 4, y + h - 14, 58, 11, Tr.t("plan.add_pin"), "pin".equals(mode) || "move".equals(mode) || "pin".equals(picker), TQ, () -> openPicker("pin"));
        chip(g, x + 66, y + h - 14, w - 70, 11, Tr.t("plan.add_random"), "random".equals(picker), TQ, msg.profile().isEmpty() ? null : () -> openPicker("random"));
    }

    private String nextTier(String key) {
        List<ArenaPlanPacket.TierView> t = msg.tiers();
        for (int i = 0; i < t.size(); i++) {
            if (t.get(i).key().equals(key)) {
                return t.get((i + 1) % t.size()).key();
            }
        }
        return t.isEmpty() ? key : t.get(0).key();
    }

    /** The card beside the picked pin: turn, loot tier, guards (part 2), MOVE, UNPIN. */
    private void drawPinCard(GuiGraphics g) {
        if (pin < 0 || pin >= msg.pins().size()) {
            return;
        }
        ArenaPlanPacket.PinView p = msg.pins().get(pin);
        String why = null;
        for (ArenaPlanPacket.Box b : msg.boxes()) {
            if (b.pin() == pin && !b.fits()) {
                why = b.why();
            }
        }
        int guardsY = 56 + (why != null ? 6 : 0);
        int w = 150, h = guardsY + 8 + 10 * p.guards().size() + 13 + (msg.apotheosis() ? 0 : 6) + 16;
        int x = (int) Math.min(width - w - 6, Math.max(LIST_W + 12, sx(p.x()) + 14)), y = (int) Math.min(height - h - 24, Math.max(6, sz(p.z()) - 20));
        card(g, x, y, w, h, GOLD);
        String idx = String.valueOf(pin);
        text(g, fit((pin + 1) + "  " + path(p.structure()), w - 8, 0.6f), x + 4, y + 4, GOLD, 0.6f);
        text(g, fit(p.structure().substring(0, Math.max(0, p.structure().indexOf(':'))), w - 8, 0.4f), x + 4, y + 12, HINT, 0.4f);
        text(g, Tr.t("plan.turn"), x + 4, y + 21, HINT, 0.45f);
        for (int t = 0; t < 4; t++) {
            int turn = t;
            chip(g, x + 30 + t * 21, y + 19, 19, 9, TURNS[t], p.turn() == t, TQ, () -> act("pin-turn", idx, String.valueOf(turn)));
        }
        chip(g, x + 30 + 4 * 21, y + 19, 22, 9, Tr.t("plan.rnd"), p.turn() < 0, TQ, () -> act("pin-turn", idx, "-1"));
        text(g, Tr.t("plan.loot"), x + 4, y + 33, HINT, 0.45f);
        int cx = x + 30;
        for (ArenaPlanPacket.TierView t : msg.tiers()) {
            String label = t.name().length() > 4 ? t.name().substring(0, 4).toUpperCase(Locale.ROOT) : t.name().toUpperCase(Locale.ROOT);
            String key = t.key();
            chip(g, cx, y + 31, 22, 9, label, p.tier().equals(key), 0xFF000000 | t.colour(), () -> act("pin-tier", idx, key));
            cx += 23;
        }
        boolean only = !p.profiles().isEmpty();
        chip(g, x + 4, y + 43, w - 8, 9, only ? Tr.t("plan.only_profile", fit(p.profiles(), 60, 0.5f)) : Tr.t("plan.every_profile"), only, TQ,
                () -> act("pin-only", idx, only ? "" : msg.profile()));
        if (why != null) {
            text(g, fit(Tr.t("plan.does_not_fit", why), w - 8, 0.4f), x + 4, y + 55, RED, 0.4f);
        }
        // GUARDS (part 2, D348, D359): each entry with its count, - +, and x
        int gy = y + guardsY;
        text(g, Tr.t("plan.guards"), x + 4, gy, HINT, 0.45f);
        if (p.guards().isEmpty()) {
            text(g, Tr.t("plan.no_guards"), x + 34, gy, DIM, 0.45f);
        }
        gy += 7;
        for (int i = 0; i < p.guards().size(); i++, gy += 10) {
            ArenaPlanPacket.GuardView gv = p.guards().get(i);
            String e = String.valueOf(i);
            boolean boss = gv.kind().equals("boss");
            text(g, fit((boss ? Tr.t("plan.boss") + " " : "") + guardName(gv.id()), w - 62, 0.5f), x + 6, gy + 2, boss ? RED : TEXT, 0.5f);
            chip(g, x + w - 54, gy, 10, 9, "-", false, TEXT, () -> act("guard-count", idx, e + " " + Math.max(1, gv.count() - 1)));
            String n = "x" + gv.count();
            text(g, n, x + w - 41, gy + 2, TEXT, 0.5f);
            chip(g, x + w - 28, gy, 10, 9, "+", false, TEXT, () -> act("guard-count", idx, e + " " + Math.min(16, gv.count() + 1)));
            chip(g, x + w - 15, gy, 10, 9, "x", false, BAD, () -> act("guard-del", idx, e));
        }
        chip(g, x + 4, gy + 1, 44, 10, Tr.t("plan.add_boss"), "boss".equals(picker), RED, () -> openPicker("boss"));
        chip(g, x + 51, gy + 1, 44, 10, Tr.t("plan.add_mob"), "mob".equals(picker), TQ, () -> openPicker("mob"));
        if (!msg.apotheosis()) {
            text(g, fit(Tr.t("plan.no_apotheosis"), w - 8, 0.4f), x + 4, gy + 14, WARN, 0.4f);
        }
        chip(g, x + 4, y + h - 14, 36, 10, Tr.t("plan.move"), "move".equals(mode), TQ, () -> mode = "move".equals(mode) ? null : "move");
        boolean armed = armedUnpin && System.currentTimeMillis() - armedAt < 3000;
        chip(g, x + w - 44, y + h - 14, 40, 10, armed ? Tr.t("cameras.sure") : Tr.t("plan.unpin"), true, BAD, () -> {
            if (armed) {
                act("pin-del", idx, "");
                pin = -1;
                armedUnpin = false;
            } else {
                armedUnpin = true;
                armedAt = System.currentTimeMillis();
            }
        });
    }

    /** The card beside the picked raid point (X4): what it is, a door's PLACE (D416), the last growth, MOVE, DELETE. */
    private void drawPointCard(GuiGraphics g) {
        if (point < 0 || point >= msg.points().size()) {
            return;
        }
        ArenaPlanPacket.PointView p = msg.points().get(point);
        boolean door = p.kind().equals("door");
        int w = 150, h = door ? 66 : 50;
        int x = (int) Math.min(width - w - 6, Math.max(LIST_W + 12, sx(p.x()) + 14)), y = (int) Math.min(height - h - 24, Math.max(6, sz(p.z()) - 20));
        card(g, x, y, w, h, p.fits() ? pointColour(p.kind()) : RED);
        String idx = String.valueOf(point);
        text(g, pointLabel(p.kind(), point), x + 4, y + 4, p.fits() ? pointColour(p.kind()) : RED, 0.6f);
        text(g, p.x() + " " + p.z(), x + w - 4 - (int) (font.width(p.x() + " " + p.z()) * 0.45f), y + 5, HINT, 0.45f);
        int ry = y + 16;
        if (door) {
            text(g, Tr.t("plan.place"), x + 4, ry + 2, HINT, 0.45f);
            int cx = x + 30;
            for (String pl : new String[]{"any", "cave", "structure", "hill"}) {
                String label = Tr.t("plan_place." + pl);
                int cw = (int) (font.width(label) * 0.5f) + 6;
                String now = p.place().isEmpty() ? "any" : p.place();
                chip(g, cx, ry, cw, 9, label, now.equals(pl), 0xFFB58CFF, () -> act("point-place", idx, pl));
                cx += cw + 2;
            }
            ry += 12;
            text(g, fit(Tr.t("plan.place_hint"), w - 8, 0.4f), x + 4, ry, HINT, 0.4f);
            ry += 7;
        }
        String grown = !p.grown() ? Tr.t("plan.point_not_grown") : p.fits() ? Tr.t("plan.point_grown") : Tr.t("plan.point_did_not_fit", p.why());
        text(g, fit(grown, w - 8, 0.4f), x + 4, ry + 1, p.fits() ? HINT : RED, 0.4f);
        chip(g, x + 4, y + h - 14, 36, 10, Tr.t("plan.move"), "point-move".equals(mode), TQ, () -> mode = "point-move".equals(mode) ? null : "point-move");
        boolean armed = armedPointDel && System.currentTimeMillis() - armedAt < 3000;
        chip(g, x + w - 44, y + h - 14, 40, 10, armed ? Tr.t("cameras.sure") : Tr.t("plan.delete"), true, BAD, () -> {
            if (armed) {
                act("point-del", idx, "");
                point = -1;
                armedPointDel = false;
            } else {
                armedPointDel = true;
                armedAt = System.currentTimeMillis();
            }
        });
    }

    private void openPicker(String what) {
        picker = what;
        mode = null;
        search.setValue("");
        search.setVisible(true);
        setFocused(search);
        pickScroll = 0;
    }

    /** A guard's id as admins read it: "overworld/zombie" for an Apotheosis boss, "zombie" for a vanilla mob, "random boss". */
    private static String guardName(String id) {
        return id.equals("random") ? Tr.t("plan.random_boss") : id.startsWith("minecraft:") ? id.substring(10) : id.substring(id.indexOf(':') + 1);
    }

    private List<String> picks() {
        String q = search.getValue().trim().toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        List<String> from = "boss".equals(picker) ? msg.bosses() : "mob".equals(picker) ? msg.mobs() : msg.catalogue();
        for (String id : from) {
            if (q.isEmpty() || id.contains(q)) {
                out.add(id);
            }
        }
        return out;
    }

    /** The structure picker: the ones that suit arenas first (D342), then the rest. */
    private void drawPicker(GuiGraphics g, int mouseX, int mouseY) {
        int w = 200, h = 170, x = (width - w) / 2, y = (height - h) / 2;
        card(g, x, y, w, h, TQ);
        String title = switch (picker == null ? "" : picker) {
            case "pin" -> Tr.t("plan.pick_pin");
            case "boss" -> Tr.t("plan.pick_boss");
            case "mob" -> Tr.t("plan.pick_mob");
            default -> Tr.t("plan.pick_random");
        };
        text(g, title, x + 5, y + 5, GOLD, 0.6f);
        boolean structures = "pin".equals(picker) || "random".equals(picker);
        chip(g, x + w - 14, y + 3, 11, 10, "x", false, TEXT, this::closePicker);
        search.setPosition(x + 7, y + 18);
        g.fill(x + 5, y + 16, x + w - 5, y + 28, 0xFF050608);
        frame(g, x + 5, y + 16, w - 10, 12, TQ);
        List<String> all = picks();
        int rows = (h - 40) / 10;
        pickScroll = Math.max(0, Math.min(pickScroll, Math.max(0, all.size() - rows)));
        int ry = y + 32;
        for (int i = pickScroll; i < all.size() && i < pickScroll + rows; i++, ry += 10) {
            String id = all.get(i);
            boolean fit = !structures || msg.catalogue().indexOf(id) < msg.fit();
            boolean over = mouseX >= x + 5 && mouseX < x + w - 5 && mouseY >= ry && mouseY < ry + 10;
            g.fill(x + 5, ry, x + w - 5, ry + 9, over ? 0x3319D3B0 : INSET);
            text(g, fit(id.equals("random") ? Tr.t("plan.random_boss") : id, w - 50, 0.5f), x + 8, ry + 2, fit ? TEXT : MUTED, 0.5f);
            if (structures) {
                text(g, fit ? Tr.t("plan.fits_arenas") : Tr.t("plan.may_be_big"), x + w - 44, ry + 2, fit ? TQ : DIM, 0.4f);
            }
            hits.add(0, new Hit(x + 5, ry, w - 10, 9, () -> pick(id)));
        }
        if (all.isEmpty()) {
            text(g, Tr.t("plan.none_found"), x + 8, ry + 2, DIM, 0.5f);
        }
    }

    private void pick(String id) {
        if ("random".equals(picker)) {
            act("random-add", id, "");
        } else if ("boss".equals(picker) || "mob".equals(picker)) {
            act("guard-add", String.valueOf(pin), picker + " " + id);
        } else {
            mode = "pin";
            placing = id;
        }
        closePicker();
    }

    private void closePicker() {
        picker = null;
        search.setVisible(false);
        setFocused(null);
    }

    /** The bar at the bottom: GROW NOW (clicked twice), the state and the hints. */
    private void drawBar(GuiGraphics g) {
        int h = 16, y = height - h - 4, x = LIST_W + 12, w = width - x - 6;
        card(g, x, y, w, h, LINE);
        boolean armed = armedGrow && System.currentTimeMillis() - armedAt < 3000;
        chip(g, x + 3, y + 3, 50, 10, armed ? Tr.t("plan.grow_sure") : Tr.t("plan.grow"), true, armed ? WARN : TQ, msg.busy().isEmpty() ? () -> {
            if (armed) {
                act("grow", "", "");
                armedGrow = false;
            } else {
                armedGrow = true;
                armedAt = System.currentTimeMillis();
            }
        } : null);
        String line;
        int colour;
        if (!msg.answer().isEmpty() && System.currentTimeMillis() - answerAt < 6000) {
            line = msg.answer();
            colour = msg.ok() ? TQ : BAD;
        } else if (!msg.busy().isEmpty()) {
            line = msg.busy();
            colour = WARN;
        } else if ("pin".equals(mode)) {
            line = Tr.t("plan.click_to_pin", path(placing));
            colour = GOLD;
        } else if ("move".equals(mode) || "point-move".equals(mode)) {
            line = Tr.t("plan.click_to_move");
            colour = GOLD;
        } else if ("point".equals(mode)) {
            line = Tr.t("plan_click." + pointKind);
            colour = GOLD;
        } else {
            line = Tr.t("plan.hint");
            colour = HINT;
        }
        text(g, fit(line, w - 64, 0.5f), x + 58, y + 6, colour, 0.5f);
    }

    @Override
    protected void draw(GuiGraphics g, int mouseX, int mouseY, float partial) {
        hits.clear();
        drawMap(g);
        drawBar(g);
        drawList(g);
        drawPinCard(g);
        drawPointCard(g);
        if (picker != null) {
            drawPicker(g, mouseX, mouseY);
        }
        if (mode != null && picker == null) {
            String where = blockX(mouseX) + " " + blockZ(mouseY);
            text(g, where, mouseX + 8, mouseY + 8, GOLD, 0.5f);
        }
        super.draw(g, mouseX, mouseY, partial);
    }

    // ------------------------------------------------------------------ input

    private float unitScale() {
        return minecraft == null ? 1 : (float) minecraft.getWindow().getGuiScaledWidth() / Math.max(1, width);
    }

    @Override
    protected boolean onClick(double mx, double my, int button) {
        for (Hit h : List.copyOf(hits)) {
            if (h.contains(mx, my)) {
                h.action().run();
                return true;
            }
        }
        if (picker != null) {
            return super.onClick(mx, my, button);
        }
        if (button == 0) {
            pressX = mx;
            pressY = my;
            pressViewX = viewX;
            pressViewZ = viewZ;
            dragging = false;
            return true;
        }
        if (button == 1) {
            mode = null;
            pin = -1;
            point = -1;
            return true;
        }
        return super.onClick(mx, my, button);
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (picker == null && button == 0 && pressX >= 0) {
            float s = unitScale();
            double ux = mx / s, uy = my / s;
            if (dragging || Math.abs(ux - pressX) + Math.abs(uy - pressY) > 3) {
                dragging = true;
                viewX = pressViewX - (ux - pressX) / zoom;
                viewZ = pressViewZ - (uy - pressY) / zoom;
            }
            return true;
        }
        return super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    protected boolean onRelease(double mx, double my, int button) {
        if (button == 0 && pressX >= 0 && picker == null) {
            boolean was = dragging;
            dragging = false;
            pressX = -1;
            if (!was) {
                mapClick(mx, my);
            }
            return true;
        }
        return super.onRelease(mx, my, button);
    }

    /** A click on the map: places a pin or moves the picked one while doing that; else picks the pin under it. */
    private void mapClick(double mx, double my) {
        int bx = blockX(mx), bz = blockZ(my);
        if ("pin".equals(mode)) {
            act("pin", placing, bx + " " + bz);
            mode = null;
            pin = msg.pins().size(); // the new one, once the answer comes
            return;
        }
        if ("move".equals(mode) && pin >= 0) {
            act("pin-move", String.valueOf(pin), bx + " " + bz);
            mode = null;
            return;
        }
        if ("point".equals(mode)) {
            act("point-add", pointKind, bx + " " + bz);
            mode = null;
            point = msg.points().size(); // the new one, once the answer comes
            return;
        }
        if ("point-move".equals(mode) && point >= 0) {
            act("point-move", String.valueOf(point), bx + " " + bz);
            mode = null;
            return;
        }
        for (int i = 0; i < msg.points().size(); i++) { // a raid point under the mouse comes first
            ArenaPlanPacket.PointView p = msg.points().get(i);
            if (Math.pow(sx(p.x() + 0.5) - mx, 2) + Math.pow(sz(p.z() + 0.5) - my, 2) < 36) {
                point = i;
                pin = -1;
                entry = -1;
                return;
            }
        }
        point = -1;
        int best = -1;
        double bestD = 8 * 8;
        for (int i = 0; i < msg.pins().size(); i++) {
            ArenaPlanPacket.PinView p = msg.pins().get(i);
            double d = Math.pow(sx(p.x() + 0.5) - mx, 2) + Math.pow(sz(p.z() + 0.5) - my, 2);
            if (d < bestD) {
                bestD = d;
                best = i;
            }
        }
        pin = best;
        if (best >= 0) {
            entry = -1;
        }
    }

    @Override
    protected boolean onScroll(double mx, double my, double delta) {
        if (picker != null) {
            pickScroll = Math.max(0, pickScroll - (int) Math.signum(delta) * 3);
            return true;
        }
        double bx = viewX + (mx - width / 2.0) / zoom, bz = viewZ + (my - height / 2.0) / zoom;
        zoom = Math.max(0.05, Math.min(16, zoom * (delta > 0 ? 1.25 : 0.8)));
        viewX = bx - (mx - width / 2.0) / zoom; // the block under the mouse stays under it
        viewZ = bz - (my - height / 2.0) / zoom;
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == 256 && (picker != null || mode != null)) {
            closePicker();
            mode = null;
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }
}
