package com.mrgregles.bsp_region_guard.client;

import com.mrgregles.bsp_region_guard.network.RaidScreenActionPacket;
import com.mrgregles.bsp_region_guard.network.RegionNetwork;
import com.mrgregles.bsp_region_guard.network.StashPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static com.mrgregles.bsp_region_guard.client.RaidUi.*;

/**
 * The Stash's screen (12C "stash and record", D447 to D449, X4): the stash as a grid of 54 a page with search and SORT
 * (NEWEST, OLDEST, NAME), a click takes a stack, TAKE ALL takes what the search shows; the hotbar below; the raid record
 * on the right. Pages come from the server one at a time.
 */
public class StashScreen extends HoloScreen {
    static final int W = 340, H = 226;
    private static final int SLOT = 18, COLS = 9;
    private static final String[] SORTS = {"newest", "oldest", "name"};

    private StashPacket msg;
    private final BlockPos stash;
    private EditBox search;
    private int searchDirty = -1;
    private String answer = "";
    private boolean answerOk;
    private long answerAt;
    private final List<Hit> hits = new ArrayList<>();
    @Nullable
    private ItemStack hovered;

    private record Hit(int x, int y, int w, int h, Runnable action) {
        boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    StashScreen(StashPacket msg, BlockPos stash) {
        super(Component.literal(Tr.t("stash.title")), W, H);
        this.msg = msg;
        this.stash = stash;
    }

    public static void receive(StashPacket msg) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof StashScreen s && s.stash.equals(msg.stash())) {
            s.take(msg);
            return;
        }
        if (msg.open()) {
            StashScreen s = new StashScreen(msg, msg.stash());
            s.take(msg);
            mc.setScreen(s);
        }
    }

    private void take(StashPacket m) {
        msg = m;
        if (!m.answer().isEmpty()) {
            answer = m.answer();
            answerOk = m.ok();
            answerAt = System.currentTimeMillis();
        }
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
        int x = (width - W) / 2, y = (height - H) / 2;
        search = new EditBox(font, x + 86, y + 8, 90, 10, Component.empty());
        search.setBordered(false);
        search.setMaxLength(64);
        search.setHint(Component.literal(Tr.t("stash.search")));
        search.setValue(msg.query());
        search.setResponder(t -> searchDirty = 6);
        addRenderableWidget(search);
    }

    @Override
    public void tick() {
        super.tick();
        if (searchDirty > 0 && --searchDirty == 0) {
            page(0);
        }
    }

    private void page(int page) {
        RegionNetwork.CHANNEL.sendToServer(new RaidScreenActionPacket(RaidScreenActionPacket.PAGE, stash, search.getValue(), msg.sort() + " " + page));
    }

    private void sort() {
        int at = 0;
        for (int i = 0; i < SORTS.length; i++) {
            if (SORTS[i].equals(msg.sort())) {
                at = i;
            }
        }
        RegionNetwork.CHANNEL.sendToServer(new RaidScreenActionPacket(RaidScreenActionPacket.PAGE, stash, search.getValue(), SORTS[(at + 1) % SORTS.length] + " 0"));
    }

    private void takeOne(StashPacket.Entry e) {
        var key = ForgeRegistries.ITEMS.getKey(e.stack().getItem());
        RegionNetwork.CHANNEL.sendToServer(new RaidScreenActionPacket(RaidScreenActionPacket.TAKE, stash, search.getValue(),
                e.index() + " " + (key == null ? "" : key) + " " + e.stack().getCount() + " " + msg.sort() + " " + msg.page()));
    }

    private void takeAll() {
        RegionNetwork.CHANNEL.sendToServer(new RaidScreenActionPacket(RaidScreenActionPacket.ALL, stash, search.getValue(), msg.sort()));
    }

    // ------------------------------------------------------------------ drawing

    private void t(GuiGraphics g, String s, int x, int y, int colour, float scale) {
        text(g, font, s, x, y, colour, scale);
    }

    private void button(GuiGraphics g, int x, int y, int w, int h, String label, int colour, @Nullable Runnable action, int mouseX, int mouseY) {
        boolean over = action != null && mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
        g.fill(x, y, x + w, y + h, over ? (colour & 0xFFFFFF) | 0x44000000 : (colour & 0xFFFFFF) | 0x1E000000);
        frame(g, x, y, w, h, action == null ? DIM : colour);
        int tw = (int) (font.width(label) * 0.55f);
        t(g, label, x + (w - tw) / 2, y + (h - 4) / 2, action == null ? DIM : colour, 0.55f);
        if (action != null) {
            hits.add(new Hit(x, y, w, h, action));
        }
    }

    private static String when(long millis) {
        if (millis <= 0) {
            return Tr.t("stash.never");
        }
        ZonedDateTime at = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault());
        String time = at.format(DateTimeFormatter.ofPattern("HH:mm"));
        LocalDate day = at.toLocalDate(), today = LocalDate.now();
        if (day.equals(today)) {
            return Tr.t("stash.today", time);
        }
        if (day.equals(today.minusDays(1))) {
            return Tr.t("stash.yesterday", time);
        }
        return at.format(DateTimeFormatter.ofPattern("d MMM", Locale.ROOT)) + " " + time;
    }

    @Override
    protected void draw(GuiGraphics g, int mouseX, int mouseY, float partial) {
        hits.clear();
        hovered = null;
        int x = (width - W) / 2, y = (height - H) / 2;
        g.fill(x, y, x + W, y + H, BG);
        frame(g, x, y, W, H, LINE);
        t(g, Tr.t("stash.title"), x + 8, y + 7, GOLD, 0.9f);
        // search and sort
        g.fill(x + 83, y + 6, x + 179, y + 18, 0xFF050608);
        frame(g, x + 83, y + 6, 96, 12, search.isFocused() ? TQ : LINE);
        button(g, x + 182, y + 6, 70, 12, Tr.t("stash.sort", Tr.t("stash_sort." + msg.sort())), TEXT, this::sort, mouseX, mouseY);
        String count = Tr.n("stash.stacks", msg.size());
        t(g, count, x + W - 8 - (int) (font.width(count) * 0.55f), y + 10, MUTED, 0.55f);
        // the grid
        int gx = x + 8, gy = y + 24;
        for (int i = 0; i < StashPacket.PAGE; i++) {
            int sx = gx + (i % COLS) * SLOT, sy = gy + (i / COLS) * SLOT;
            StashPacket.Entry e = i < msg.entries().size() ? msg.entries().get(i) : null;
            boolean over = mouseX >= sx && mouseX < sx + SLOT && mouseY >= sy && mouseY < sy + SLOT;
            item(g, font, e == null ? ItemStack.EMPTY : e.stack(), sx, sy, SLOT, false);
            if (e != null) {
                if (over) {
                    g.fill(sx + 1, sy + 1, sx + SLOT - 1, sy + SLOT - 1, 0x3319D3B0);
                    hovered = e.stack();
                }
                hits.add(new Hit(sx, sy, SLOT, SLOT, () -> takeOne(e)));
            }
        }
        if (msg.entries().isEmpty()) {
            String none = msg.size() == 0 ? Tr.t("stash.empty") : Tr.t("stash.no_match");
            t(g, none, gx + (COLS * SLOT - (int) (font.width(none) * 0.6f)) / 2, gy + 50, MUTED, 0.6f);
        }
        // TAKE ALL and the pages
        int by = gy + 6 * SLOT + 5;
        button(g, gx, by, 54, 13, Tr.t("stash.take_all"), TQ, msg.entries().isEmpty() ? null : this::takeAll, mouseX, mouseY);
        if (msg.pages() > 1) {
            button(g, gx + 104, by, 14, 13, "<", TEXT, msg.page() > 0 ? () -> page(msg.page() - 1) : null, mouseX, mouseY);
            String pg = Tr.t("stash.page", msg.page() + 1, msg.pages());
            t(g, pg, gx + 133 - (int) (font.width(pg) * 0.25f), by + 4, MUTED, 0.5f);
            button(g, gx + 148, by, 14, 13, ">", TEXT, msg.page() + 1 < msg.pages() ? () -> page(msg.page() + 1) : null, mouseX, mouseY);
        }
        // the hotbar
        int hy = by + 20;
        t(g, Tr.t("stash.inventory"), gx, hy, HINT, 0.5f);
        Minecraft mc = Minecraft.getInstance();
        for (int i = 0; i < 9; i++) {
            ItemStack s = mc.player == null ? ItemStack.EMPTY : mc.player.getInventory().getItem(i);
            int sx = gx + i * SLOT, sy = hy + 7;
            item(g, font, s, sx, sy, SLOT, false);
            if (!s.isEmpty() && mouseX >= sx && mouseX < sx + SLOT && mouseY >= sy && mouseY < sy + SLOT) {
                hovered = s;
            }
        }
        // the raid record
        int rx = x + 182, ry = y + 24, rw = W - 190, rh = 108;
        g.fill(rx, ry, rx + rw, ry + rh, INSET);
        frame(g, rx, ry, rw, rh, LINE);
        t(g, Tr.t("stash.record"), rx + 6, ry + 6, GOLD, 0.65f);
        String[][] rows = {
                {Tr.t("stash.raids"), String.valueOf(msg.raids())},
                {Tr.t("stash.got_out"), String.valueOf(msg.gotOut())},
                {Tr.t("stash.extracted"), String.valueOf(msg.extracted())},
                {Tr.t("stash.lost"), String.valueOf(msg.lost())},
                {Tr.t("stash.kills"), String.valueOf(msg.kills())},
                {Tr.t("stash.last"), when(msg.last())}};
        for (int i = 0; i < rows.length; i++) {
            int ly = ry + 20 + i * 14;
            g.fill(rx + 4, ly + 10, rx + rw - 4, ly + 11, LINE);
            t(g, rows[i][0], rx + 6, ly + 2, MUTED, 0.5f);
            int vw = (int) (font.width(rows[i][1]) * 0.65f);
            t(g, rows[i][1], rx + rw - 6 - vw, ly + 1, i == 3 ? BAD : TEXT, 0.65f);
        }
        int ly = ry + rh + 6;
        for (String line : wrap(font, Tr.t("stash.how"), rw, 0.45f)) {
            t(g, line, rx, ly, HINT, 0.45f);
            ly += 6;
        }
        // the answer, CLOSE
        if (!answer.isEmpty() && System.currentTimeMillis() - answerAt < 8000) {
            t(g, fit(font, answer, W - 70, 0.5f), x + 8, y + H - 12, answerOk ? TQ : BAD, 0.5f);
        } else {
            t(g, Tr.t("stash.hint"), x + 8, y + H - 12, HINT, 0.5f);
        }
        button(g, x + W - 50, y + H - 17, 42, 13, Tr.t("stash.close"), TEXT, this::onClose, mouseX, mouseY);
        super.draw(g, mouseX, mouseY, partial);
        if (hovered != null) {
            tooltip(g, font, hovered, mouseX, mouseY, width);
        }
    }

    @Override
    protected boolean onClick(double mx, double my, int button) {
        if (button == 0) {
            for (Hit h : List.copyOf(hits)) {
                if (h.contains(mx, my)) {
                    setFocused(null);
                    h.action().run();
                    return true;
                }
            }
        }
        return super.onClick(mx, my, button);
    }

    @Override
    protected boolean onScroll(double mx, double my, double delta) {
        if (msg.pages() > 1) {
            int to = msg.page() - (int) Math.signum(delta);
            if (to >= 0 && to < msg.pages()) {
                page(to);
            }
            return true;
        }
        return super.onScroll(mx, my, delta);
    }
}
