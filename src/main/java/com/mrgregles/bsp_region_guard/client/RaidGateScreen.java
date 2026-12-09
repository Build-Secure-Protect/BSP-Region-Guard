package com.mrgregles.bsp_region_guard.client;

import com.mrgregles.bsp_region_guard.network.RaidGatePacket;
import com.mrgregles.bsp_region_guard.network.RaidScreenActionPacket;
import com.mrgregles.bsp_region_guard.network.RegionNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static com.mrgregles.bsp_region_guard.client.RaidUi.*;

/**
 * The Raid Gate's screen (18A "gear cards", D417, D421, X4): the raid's state in chips on top; YOUR KIT and EXTRACTION
 * PACK cards from what waits at BSP-Core's Raid Kit Shop (or the empty-handed notes); SIGN UP (CANCEL once signed up);
 * the red warning about leaving the server (D386); the stash's size and CLOSE. Asks for a fresh state every second.
 */
public class RaidGateScreen extends HoloScreen {
    static final int W = 320, H = 232;

    private RaidGatePacket msg;
    private long receivedAt = System.currentTimeMillis();
    private int ticks;
    private final List<Hit> hits = new ArrayList<>();
    @Nullable
    private ItemStack hovered;

    private record Hit(int x, int y, int w, int h, Runnable action) {
        boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    RaidGateScreen(RaidGatePacket msg) {
        super(Component.literal(Tr.t("gate.title")), W, H);
        this.msg = msg;
    }

    /** From the server: a gate was clicked (opens), or the state after an action or a refresh (an open gate screen takes it). */
    public static void receive(RaidGatePacket msg) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof RaidGateScreen s && s.msg.gate().equals(msg.gate())) {
            s.take(msg);
            return;
        }
        if (msg.open()) {
            RaidGateScreen s = new RaidGateScreen(msg);
            s.take(msg);
            mc.setScreen(s);
        }
    }

    /** The answer to the last action stays for 8 seconds; the refreshes in between carry none. */
    private String answer = "";
    private boolean answerOk;
    private long answerAt;

    private void take(RaidGatePacket m) {
        msg = m;
        receivedAt = System.currentTimeMillis();
        if (!m.answer().isEmpty()) {
            answer = m.answer();
            answerOk = m.ok();
            answerAt = receivedAt;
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

    private void send(String action) {
        RegionNetwork.CHANNEL.sendToServer(new RaidScreenActionPacket(action, msg.gate(), "", ""));
    }

    @Override
    public void tick() {
        super.tick();
        if (++ticks % 20 == 0) {
            send(RaidScreenActionPacket.REFRESH);
        }
    }

    // ------------------------------------------------------------------ drawing

    private void t(GuiGraphics g, String s, int x, int y, int colour, float scale) {
        text(g, font, s, x, y, colour, scale);
    }

    /** A chip with its label; returns the x after it. */
    private int chip(GuiGraphics g, int x, int y, String label, int colour) {
        int w = (int) (font.width(label) * 0.5f) + 8;
        g.fill(x, y, x + w, y + 10, INSET);
        frame(g, x, y, w, 10, colour & 0x80FFFFFF);
        t(g, label, x + 4, y + 3, colour, 0.5f);
        return x + w + 3;
    }

    private void button(GuiGraphics g, int x, int y, int w, int h, String label, int colour, @Nullable Runnable action, int mouseX, int mouseY, float scale) {
        boolean over = action != null && mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
        g.fill(x, y, x + w, y + h, over ? (colour & 0xFFFFFF) | 0x44000000 : (colour & 0xFFFFFF) | 0x1E000000);
        frame(g, x, y, w, h, action == null ? DIM : colour);
        int tw = (int) (font.width(label) * scale);
        t(g, label, x + (w - tw) / 2, y + (int) ((h - 8 * scale) / 2) + 1, action == null ? DIM : colour, scale);
        if (action != null) {
            hits.add(new Hit(x, y, w, h, action));
        }
    }

    /** Seconds counted down since the state came. */
    private int since(int seconds) {
        return seconds < 0 ? -1 : (int) Math.max(0, seconds - (System.currentTimeMillis() - receivedAt) / 1000);
    }

    @Override
    protected void draw(GuiGraphics g, int mouseX, int mouseY, float partial) {
        hits.clear();
        hovered = null;
        int x = (width - W) / 2, y = (height - H) / 2;
        g.fill(x, y, x + W, y + H, BG);
        frame(g, x, y, W, H, LINE);
        String title = Tr.t("gate.title");
        t(g, title, x + 8, y + 7, GOLD, 0.9f);
        t(g, fit(font, msg.arena(), W - 30 - (int) (font.width(title) * 0.9f), 0.65f), x + 14 + (int) (font.width(title) * 0.9f), y + 9, MUTED, 0.65f);
        // the raid's state
        int cx = x + 8, cy = y + 22;
        int starts = since(msg.startsIn()), left = since(msg.secondsLeft());
        switch (msg.state()) {
            case "running" -> cx = chip(g, cx, cy, Tr.t("gate.running", clock(left)), RED);
            case "starting" -> cx = chip(g, cx, cy, Tr.t("gate.starting", clock(starts)), GOLD);
            default -> cx = chip(g, cx, cy, starts >= 0 ? Tr.t("gate.open_auto", clock(starts)) : Tr.t("gate.open"), TQ);
        }
        cx = chip(g, cx, cy, Tr.t("gate.signed", msg.signed(), msg.max()), msg.signed() >= msg.min() ? TEXT : MUTED);
        chip(g, cx, cy, Tr.t("gate.length", clock(msg.length())), TEXT);
        // YOUR KIT
        int cardY = y + 40, cardW = 148, cardH = 92;
        g.fill(x + 8, cardY, x + 8 + cardW, cardY + cardH, INSET);
        frame(g, x + 8, cardY, cardW, cardH, msg.kit().isEmpty() ? LINE : TQ);
        t(g, Tr.t("gate.your_kit"), x + 13, cardY + 5, HINT, 0.5f);
        if (msg.kit().isEmpty()) {
            t(g, Tr.t("gate.no_kit"), x + 13, cardY + 15, MUTED, 0.65f);
            int ly = cardY + 30;
            for (String line : wrap(font, Tr.t("gate.no_kit_hint"), cardW - 12, 0.45f)) {
                t(g, line, x + 13, ly, HINT, 0.45f);
                ly += 6;
            }
        } else {
            t(g, fit(font, msg.kit().toUpperCase(Locale.ROOT), cardW - 12, 0.65f), x + 13, cardY + 15, TEXT, 0.65f);
            List<ItemStack> items = msg.kitItems();
            int shown = Math.min(items.size(), 8);
            for (int i = 0; i < shown; i++) {
                int ix = x + 13 + (i % 4) * 17, iy = cardY + 27 + (i / 4) * 17;
                boolean more = i == 7 && items.size() > 8;
                item(g, font, more ? ItemStack.EMPTY : items.get(i), ix, iy, 16, false);
                if (more) {
                    t(g, "+" + (items.size() - 7), ix + 3, iy + 6, MUTED, 0.5f);
                } else if (mouseX >= ix && mouseX < ix + 16 && mouseY >= iy && mouseY < iy + 16) {
                    hovered = items.get(i);
                }
            }
            int ly = cardY + 68;
            for (String line : wrap(font, Tr.t("gate.kit_hint"), cardW - 12, 0.45f)) {
                t(g, line, x + 13, ly, HINT, 0.45f);
                ly += 6;
            }
        }
        // EXTRACTION PACK
        int px = x + 164;
        boolean pack = msg.packSlots() > 0;
        int slots = pack ? msg.packSlots() : msg.baseSlots();
        g.fill(px, cardY, px + cardW, cardY + cardH, INSET);
        frame(g, px, cardY, cardW, cardH, pack ? GOLD : LINE);
        t(g, Tr.t("gate.pack"), px + 5, cardY + 5, HINT, 0.5f);
        t(g, pack ? fit(font, msg.pack().toUpperCase(Locale.ROOT), cardW - 12, 0.65f) : Tr.t("gate.no_pack"), px + 5, cardY + 15, pack ? GOLD : MUTED, 0.65f);
        String n = String.valueOf(slots);
        t(g, n, px + 5, cardY + 28, pack ? GOLD : MUTED, 2.2f);
        t(g, Tr.t("gate.slots"), px + 8 + (int) (font.width(n) * 2.2f), cardY + 39, pack ? GOLD : MUTED, 0.65f);
        int ly = cardY + 60;
        for (String line : wrap(font, pack ? Tr.t("gate.pack_hint", slots, msg.baseSlots()) : Tr.t("gate.no_pack_hint", msg.baseSlots()), cardW - 12, 0.45f)) {
            t(g, line, px + 5, ly, HINT, 0.45f);
            ly += 6;
        }
        // SIGN UP / CANCEL
        int by = y + 140;
        if (msg.signedUp()) {
            button(g, x + 8, by, W - 16, 18, Tr.t("gate.cancel"), BAD, () -> send(RaidScreenActionPacket.CANCEL), mouseX, mouseY, 0.75f);
        } else if (!msg.elsewhere().isEmpty()) {
            button(g, x + 8, by, W - 16, 18, Tr.t("gate.cancel_other", msg.elsewhere()), BAD, () -> send(RaidScreenActionPacket.CANCEL), mouseX, mouseY, 0.75f);
        } else if (msg.state().equals("running")) {
            button(g, x + 8, by, W - 16, 18, Tr.t("gate.running_button"), TQ, null, mouseX, mouseY, 0.75f);
        } else if (msg.state().equals("starting")) {
            button(g, x + 8, by, W - 16, 18, Tr.t("gate.starting_button"), TQ, null, mouseX, mouseY, 0.75f);
        } else if (msg.signed() >= msg.max()) {
            button(g, x + 8, by, W - 16, 18, Tr.t("gate.full"), TQ, null, mouseX, mouseY, 0.75f);
        } else {
            button(g, x + 8, by, W - 16, 18, Tr.t("gate.sign_up"), TQ, () -> send(RaidScreenActionPacket.SIGNUP), mouseX, mouseY, 0.75f);
        }
        // the warning about leaving the server (D386)
        int wy = y + 164;
        g.fill(x + 8, wy, x + W - 8, wy + 24, 0x22FF6B5C);
        frame(g, x + 8, wy, W - 16, 24, BAD);
        int wl = wy + 4;
        for (String line : wrap(font, Tr.t("gate.warning"), W - 26, 0.5f)) {
            t(g, line, x + 13, wl, BAD, 0.5f);
            wl += 7;
        }
        // the answer, else the empty-handed note
        boolean shown = !answer.isEmpty() && System.currentTimeMillis() - answerAt < 8000;
        String note = shown ? answer : Tr.t("gate.empty_handed");
        List<String> lines = wrap(font, note, W - 16, 0.45f);
        for (int i = 0; i < lines.size() && i < 2; i++) {
            t(g, lines.get(i), x + 8, y + 194 + i * 6, shown ? answerOk ? TQ : BAD : HINT, 0.45f);
        }
        t(g, Tr.n("gate.stash", msg.stash()), x + 8, y + 216, TQ, 0.6f);
        button(g, x + W - 50, y + 212, 42, 13, Tr.t("gate.close"), TEXT, this::onClose, mouseX, mouseY, 0.6f);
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
                    h.action().run();
                    return true;
                }
            }
        }
        return super.onClick(mx, my, button);
    }
}
