package com.mrgregles.bsp_region_guard.client;

import com.mrgregles.bsp_region_guard.network.InsuranceActionPacket;
import com.mrgregles.bsp_region_guard.network.InsuranceShopPacket;
import com.mrgregles.bsp_region_guard.network.RegionNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * An Insurance Stand's shop (D274, look 5A "tier cards", D332): the arena and the player's cover on top, one card per
 * tier (its chance per stack, its price, BUY; CANCEL on the tier they have), "How it works" with the container warning
 * (D327), and what they have to pay with. More than four tiers scroll sideways.
 */
public class InsuranceShopScreen extends HoloScreen {
    static final int W = 340, H = 226;
    private static final int BG = 0xF010151C, LINE = 0xFF2A2F3A, INSET = 0xFF0C0E12, TQ = 0xFF19D3B0, GOLD = 0xFFFFD23A, TEXT = 0xFFE6EAF2,
            MUTED = 0xFF9AA3B5, HINT = RegionScreen.HINT, BAD = 0xFFFF6B5C, WARN = RegionScreen.WARN, RED = RegionScreen.RED, DIM = RegionScreen.DIM;
    /** The tiers' colours in order: bronze, silver, gold, then the mod's turquoise, violet and on round. */
    static final int[] TIER_COLOURS = {0xFFD98A4A, 0xFFE6EAF2, 0xFFFFD23A, 0xFF19D3B0, 0xFFB58CFF, 0xFFFF8FB0, 0xFF8FD3FF, 0xFFB8E986};
    private static final int VISIBLE = 4;

    private InsuranceShopPacket msg;
    private long receivedAt = System.currentTimeMillis();
    private int scroll;
    private final List<Hit> hits = new ArrayList<>();

    private record Hit(int x, int y, int w, int h, Runnable action) {
        boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    InsuranceShopScreen(InsuranceShopPacket msg) {
        super(Component.literal(Tr.t("shop.title")), W, H);
        this.msg = msg;
    }

    /** From the server: a stand was clicked (opens), or the state after an action (an open screen of that arena takes it). */
    public static void receive(InsuranceShopPacket msg) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof InsuranceShopScreen s && s.msg.dimension().equals(msg.dimension()) && s.msg.arena().equals(msg.arena())) {
            s.msg = msg;
            s.receivedAt = System.currentTimeMillis();
            s.scroll = Math.max(0, Math.min(s.scroll, msg.tiers().size() - VISIBLE));
            return;
        }
        if (msg.open()) {
            mc.setScreen(new InsuranceShopScreen(msg));
        } else if (!msg.answer().isEmpty() && mc.player != null) {
            mc.player.displayClientMessage(Component.literal(msg.answer()), false);
        }
    }

    static int tierColour(int index) {
        return TIER_COLOURS[Math.floorMod(index, TIER_COLOURS.length)];
    }

    /** "1,500 pieces" or "1,500 copper in coins"; "free" for 0. */
    static String price(long price, boolean coins) {
        if (price <= 0) {
            return Tr.t("shop.free");
        }
        String n = String.format(Locale.ROOT, "%,d", price);
        return coins ? Tr.t("shop.coins", n) : Tr.t("shop.pieces", n);
    }

    @Override
    protected float sizeFactor() {
        return 0.8f;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private void send(String action, int tier, String tierName) {
        InsuranceShopPacket.Tier t = tier >= 0 && tier < msg.tiers().size() ? msg.tiers().get(tier) : null;
        RegionNetwork.CHANNEL.sendToServer(t == null ? new InsuranceActionPacket(action, msg.dimension(), msg.arena(), tier, tierName)
                : new InsuranceActionPacket(action, msg.dimension(), msg.arena(), tier, tierName, t.price(), t.percent(), t.coins())); // the price shown is the price paid
    }

    @Override
    public void removed() {
        send(InsuranceActionPacket.CLOSED, -1, "");
        super.removed();
    }

    // ------------------------------------------------------------------ drawing

    private void text(GuiGraphics g, String s, int x, int y, int colour, float scale) {
        RegionScreen.text(g, font, s, x, y, colour, scale);
    }

    private static void frame(GuiGraphics g, int x, int y, int w, int h, int colour) {
        g.fill(x, y, x + w, y + 1, colour);
        g.fill(x, y + h - 1, x + w, y + h, colour);
        g.fill(x, y, x + 1, y + h, colour);
        g.fill(x + w - 1, y, x + w, y + h, colour);
    }

    private String fit(String s, int room, float scale) {
        int px = (int) (room / scale);
        return font.width(s) <= px ? s : font.plainSubstrByWidth(s, Math.max(0, px - font.width("..."))) + "...";
    }

    /** A chip with its label; returns the x after it. */
    private int chip(GuiGraphics g, int x, int y, String label, int colour) {
        int w = (int) (font.width(label) * 0.5f) + 8;
        g.fill(x, y, x + w, y + 10, INSET);
        frame(g, x, y, w, 10, colour & 0x80FFFFFF);
        text(g, label, x + 4, y + 3, colour, 0.5f);
        return x + w + 3;
    }

    private void button(GuiGraphics g, int x, int y, int w, int h, String label, int colour, boolean lit, @Nullable Runnable action, int mouseX, int mouseY) {
        boolean over = action != null && mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
        g.fill(x, y, x + w, y + h, lit ? colour : over ? (colour & 0xFFFFFF) | 0x44000000 : (colour & 0xFFFFFF) | 0x1E000000);
        frame(g, x, y, w, h, action == null ? DIM : colour);
        int tw = (int) (font.width(label) * 0.6f);
        text(g, label, x + (w - tw) / 2, y + (h - 5) / 2, lit ? 0xFF05070A : action == null ? DIM : colour, 0.6f);
        if (action != null) {
            hits.add(new Hit(x, y, w, h, action));
        }
    }

    private List<String> wrap(String s, int room, float scale) {
        List<String> out = new ArrayList<>();
        for (FormattedText line : font.getSplitter().splitLines(s, (int) (room / scale), Style.EMPTY)) {
            out.add(line.getString());
        }
        return out;
    }

    @Override
    protected void draw(GuiGraphics g, int mouseX, int mouseY, float partial) {
        hits.clear();
        int x = (width - W) / 2, y = (height - H) / 2;
        g.fill(x, y, x + W, y + H, BG);
        frame(g, x, y, W, H, LINE);
        text(g, Tr.t("shop.title"), x + 7, y + 6, GOLD, 0.9f);
        text(g, fit(msg.name(), W - 90, 0.65f), x + 12 + (int) (font.width(Tr.t("shop.title")) * 0.9f), y + 8, MUTED, 0.65f);
        // the battle and the player's cover
        int cx = x + 7, cy = y + 20;
        int left = msg.secondsLeft() < 0 ? -1 : (int) Math.max(0, msg.secondsLeft() - (System.currentTimeMillis() - receivedAt) / 1000);
        cx = chip(g, cx, cy, left < 0 ? Tr.t("shop.next_not_started") : Tr.t("shop.battle_running", ArenaView.clock(left)), left < 0 ? TEXT : RED);
        String cover = msg.cover().isEmpty() ? Tr.t("shop.not_covered") : msg.coverActive() ? Tr.t("shop.in_use", msg.cover())
                : Tr.t("shop.covered", msg.cover(), msg.coverPercent() + "%");
        chip(g, cx, cy, cover, msg.cover().isEmpty() ? HINT : msg.coverActive() ? WARN : GOLD);
        // the tier cards
        List<InsuranceShopPacket.Tier> tiers = msg.tiers();
        int ty = y + 34, th = 104, gap = 5, tw = (W - 14 - gap * (VISIBLE - 1)) / VISIBLE;
        if (tiers.isEmpty()) {
            g.fill(x + 7, ty, x + W - 7, ty + th, INSET);
            frame(g, x + 7, ty, W - 14, th, LINE);
            String none = Tr.t("shop.none");
            text(g, none, x + (W - (int) (font.width(none) * 0.7f)) / 2, ty + th / 2 - 3, MUTED, 0.7f);
        }
        String refusal = msg.fighting() ? Tr.t("shop.fighting") : msg.coverActive() ? Tr.t("shop.in_use_hint") : null;
        for (int k = 0; k < VISIBLE && scroll + k < tiers.size(); k++) {
            int i = scroll + k;
            InsuranceShopPacket.Tier t = tiers.get(i);
            int colour = tierColour(i), tx = x + 7 + k * (tw + gap);
            boolean mine = t.name().equals(msg.cover()) && t.percent() == msg.coverPercent();
            g.fill(tx, ty, tx + tw, ty + th, mine ? (colour & 0xFFFFFF) | 0x22000000 : INSET);
            frame(g, tx, ty, tw, th, mine ? colour : (colour & 0xFFFFFF) | 0x90000000);
            text(g, fit(t.name().toUpperCase(Locale.ROOT), tw - 8, 0.7f), tx + 5, ty + 5, colour, 0.7f);
            String pct = String.valueOf(t.percent());
            text(g, pct, tx + 5, ty + 16, colour, 2.4f);
            text(g, "%", tx + 7 + (int) (font.width(pct) * 2.4f), ty + 25, colour, 1.2f);
            int ly = ty + 40;
            for (String line : wrap(t.percent() >= 100 ? Tr.t("shop.all_back") : Tr.t("shop.chance"), tw - 10, 0.45f)) {
                text(g, line, tx + 5, ly, HINT, 0.45f);
                ly += 5;
            }
            text(g, fit(price(t.price(), t.coins()), tw - 10, 0.6f), tx + 5, ty + 60, TEXT, 0.6f);
            text(g, fit(t.price() <= 0 ? "" : t.coins() ? Tr.t("shop.from_coins") : Tr.t("shop.from_bank"), tw - 10, 0.45f), tx + 5, ty + 68, HINT, 0.45f);
            int by = ty + th - 17;
            String name = t.name();
            int index = i;
            if (mine && msg.coverActive()) {
                button(g, tx + 5, by, tw - 10, 12, Tr.t("shop.in_use_button"), WARN, false, null, mouseX, mouseY);
            } else if (mine) {
                button(g, tx + 5, by, tw - 10, 12, Tr.t("shop.cancel"), BAD, false, () -> send(InsuranceActionPacket.CANCEL, index, name), mouseX, mouseY);
            } else if (refusal != null) {
                button(g, tx + 5, by, tw - 10, 12, Tr.t("shop.buy"), TQ, false, null, mouseX, mouseY);
            } else {
                button(g, tx + 5, by, tw - 10, 12, Tr.t("shop.buy"), i == 2 ? GOLD : TQ, false, () -> send(InsuranceActionPacket.BUY, index, name), mouseX, mouseY);
            }
        }
        if (tiers.size() > VISIBLE) { // more than four: scroll sideways
            if (scroll > 0) {
                button(g, x + 1, ty + th / 2 - 8, 6, 16, "<", TEXT, false, () -> scroll--, mouseX, mouseY);
            }
            if (scroll + VISIBLE < tiers.size()) {
                button(g, x + W - 7, ty + th / 2 - 8, 6, 16, ">", TEXT, false, () -> scroll++, mouseX, mouseY);
            }
        }
        // how it works, with the containers warning (D327)
        int hy = ty + th + 5, hh = 46;
        g.fill(x + 7, hy, x + W - 7, hy + hh, 0xCC0C0E12);
        frame(g, x + 7, hy, W - 14, hh, LINE);
        text(g, refusal != null ? refusal : Tr.t("shop.how"), x + 11, hy + 4, refusal != null ? WARN : TEXT, 0.6f);
        int ly = hy + 12;
        for (String line : wrap(Tr.t("shop.how_text"), W - 22, 0.45f)) {
            text(g, line, x + 11, ly, HINT, 0.45f);
            ly += 5;
        }
        for (String line : wrap(Tr.t("shop.containers"), W - 22, 0.45f)) {
            text(g, line, x + 11, ly + 1, WARN, 0.45f);
            ly += 5;
        }
        // the answer to the last action, then what they have and CLOSE
        int fy = y + H - 15;
        if (!msg.answer().isEmpty() && System.currentTimeMillis() - receivedAt < 8000) {
            List<String> lines = wrap(msg.answer(), W - 60, 0.45f);
            int ay = fy - 2 - Math.max(0, lines.size() - 2) * 5;
            for (int i = 0; i < lines.size() && i < 3; i++) {
                text(g, lines.get(i), x + 7, ay + i * 5, msg.answerOk() ? TQ : BAD, 0.45f);
            }
        } else {
            String have = Tr.t("shop.you_have", msg.pieces() < 0 ? "?" : price(msg.pieces(), false), price(msg.coinWorth(), true));
            text(g, fit(have, W - 60, 0.55f), x + 7, fy + 2, TEXT, 0.55f);
        }
        button(g, x + W - 47, fy - 2, 40, 12, Tr.t("shop.close"), TEXT, false, this::onClose, mouseX, mouseY);
        super.draw(g, mouseX, mouseY, partial);
    }

    @Override
    protected boolean onClick(double mx, double my, int button) {
        if (button == 0) {
            for (Hit h : List.copyOf(hits)) {
                if (h.contains(mx, my)) {
                    h.action().run();
                    return true;
                }
            }
        }
        return super.onClick(mx, my, button);
    }

    @Override
    protected boolean onScroll(double mx, double my, double delta) {
        if (msg.tiers().size() > VISIBLE) {
            scroll = Math.max(0, Math.min(msg.tiers().size() - VISIBLE, scroll - (int) Math.signum(delta)));
            return true;
        }
        return super.onScroll(mx, my, delta);
    }
}
