package com.mrgregles.bsp_region_guard.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/** Drawing shared by the extraction screens (X4): the Raid Gate, the Stash and the EXTRACTION page. */
final class RaidUi {
    static final int BG = 0xF010151C, LINE = 0xFF2A2F3A, INSET = 0xFF0C0E12, TQ = 0xFF19D3B0, GOLD = 0xFFFFD23A, TEXT = 0xFFE6EAF2,
            MUTED = 0xFF9AA3B5, HINT = RegionScreen.HINT, BAD = 0xFFFF6B5C, WARN = RegionScreen.WARN, RED = RegionScreen.RED, DIM = RegionScreen.DIM,
            VIO = 0xFFB58CFF;

    private RaidUi() {
    }

    static void text(GuiGraphics g, Font font, String s, int x, int y, int colour, float scale) {
        RegionScreen.text(g, font, s, x, y, colour, scale);
    }

    static void frame(GuiGraphics g, int x, int y, int w, int h, int colour) {
        g.fill(x, y, x + w, y + 1, colour);
        g.fill(x, y + h - 1, x + w, y + h, colour);
        g.fill(x, y, x + 1, y + h, colour);
        g.fill(x + w - 1, y, x + w, y + h, colour);
    }

    static String fit(Font font, String s, int room, float scale) {
        int px = (int) (room / scale);
        return font.width(s) <= px ? s : font.plainSubstrByWidth(s, Math.max(0, px - font.width("..."))) + "...";
    }

    static List<String> wrap(Font font, String s, int room, float scale) {
        List<String> out = new ArrayList<>();
        for (FormattedText line : font.getSplitter().splitLines(s, (int) (room / scale), Style.EMPTY)) {
            out.add(line.getString());
        }
        return out;
    }

    /** An item in a slot of {@code size} units, with its count. */
    static void item(GuiGraphics g, Font font, ItemStack stack, int x, int y, int size, boolean dim) {
        g.fill(x, y, x + size, y + size, INSET);
        frame(g, x, y, size, size, LINE);
        if (stack.isEmpty()) {
            return;
        }
        float s = (size - 2) / 16f;
        g.pose().pushPose();
        g.pose().translate(x + 1, y + 1, 0);
        g.pose().scale(s, s, 1);
        g.renderItem(stack, 0, 0);
        g.renderItemDecorations(font, stack, 0, 0);
        g.pose().popPose();
        if (dim) {
            g.fill(x + 1, y + 1, x + size - 1, y + size - 1, 0xA0101318);
        }
    }

    /**
     * An item's tooltip at the mouse, drawn at Minecraft's own GUI size rather than the screen's larger units:
     * {@code unitsWide} is the screen's width in its units.
     */
    static void tooltip(GuiGraphics g, Font font, ItemStack stack, int mouseX, int mouseY, int unitsWide) {
        Minecraft mc = Minecraft.getInstance();
        float s = mc.getWindow().getGuiScaledWidth() / (float) Math.max(1, unitsWide);
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        g.pose().scale(1 / s, 1 / s, 1);
        g.renderTooltip(font, stack, (int) (mouseX * s), (int) (mouseY * s));
        g.pose().popPose();
    }

    /** "1:05", "12:31", "1:02:00". */
    static String clock(int seconds) {
        return ArenaView.clock(Math.max(0, seconds));
    }
}
