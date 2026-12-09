package com.mrgregles.bsp_region_guard.client;

import com.mrgregles.bsp_region_guard.arena.Extraction;
import com.mrgregles.bsp_region_guard.menu.ExtractionMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;

import static com.mrgregles.bsp_region_guard.client.RaidUi.*;

/**
 * The Extraction Chest's screen (11A "chest and bar", X4): nine extraction slots above the inventory, EXTRACT N STACKS,
 * the allowance bar with the countdown's rule under it, and the stacks got out this raid. Items that can't go in (kit
 * items, Raid Keys) are dimmed. EXTRACT closes the screen; the countdown shows at the top (the boss bar under the compass).
 */
public class ExtractionChestScreen extends AbstractContainerScreen<ExtractionMenu> {
    private static final int BUTTON_Y = 44, BUTTON_H = 14, BAR_Y = 63;

    public ExtractionChestScreen(ExtractionMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        imageWidth = 176;
        imageHeight = 188;
        inventoryLabelY = 10000; // drawn by hand
        titleLabelY = 10000;
    }

    private void t(GuiGraphics g, String s, int x, int y, int colour, float scale) {
        text(g, font, s, x, y, colour, scale);
    }

    private boolean overButton(double mx, double my) {
        int x = leftPos + 8, y = topPos + BUTTON_Y;
        return mx >= x && mx < x + 160 && my >= y && my < y + BUTTON_H;
    }

    @Override
    protected void renderBg(GuiGraphics g, float partial, int mouseX, int mouseY) {
        int x = leftPos, y = topPos;
        g.fill(x, y, x + imageWidth, y + imageHeight, BG);
        frame(g, x, y, imageWidth, imageHeight, LINE);
        for (Slot s : menu.slots) {
            boolean box = s.index < Extraction.SLOTS_A_GO;
            g.fill(x + s.x - 1, y + s.y - 1, x + s.x + 17, y + s.y + 17, INSET);
            frame(g, x + s.x - 1, y + s.y - 1, 18, 18, box ? 0xFF1E6F62 : LINE);
        }
        // EXTRACT N STACKS
        int n = menu.filled();
        boolean on = n > 0, over = on && overButton(mouseX, mouseY);
        int bx = x + 8, by = y + BUTTON_Y;
        g.fill(bx, by, bx + 160, by + BUTTON_H, on ? over ? 0x6619D3B0 : 0x3319D3B0 : 0x11FFFFFF);
        frame(g, bx, by, 160, BUTTON_H, on ? TQ : DIM);
        String label = on ? Tr.n("chest.extract", n) : Tr.t("chest.put_in");
        int tw = (int) (font.width(label) * 0.85f);
        t(g, label, bx + (160 - tw) / 2, by + 4, on ? TQ : DIM, 0.85f);
        // the allowance: got out so far, about to go, left
        int bar = y + BAR_Y, w = 160, slots = Math.max(1, menu.slots());
        g.fill(bx, bar, bx + w, bar + 3, 0xFF1A1F28);
        int used = Math.min(slots, menu.used()), going = Math.min(slots - used, n);
        g.fill(bx, bar, bx + w * used / slots, bar + 3, GOLD);
        g.fill(bx + w * used / slots, bar, bx + w * (used + going) / slots, bar + 3, TQ);
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        t(g, Tr.t("chest.title"), 8, 7, GOLD, 0.85f);
        String which = menu.point() > 0 ? Tr.t("chest.number", menu.point()) : "";
        t(g, which, 12 + (int) (font.width(Tr.t("chest.title")) * 0.85f), 8, MUTED, 0.65f);
        String allowance = Tr.t("chest.allowance", menu.used() + menu.filled(), menu.slots());
        t(g, allowance, 168 - (int) (font.width(allowance) * 0.55f), 8, menu.used() + menu.filled() >= menu.slots() ? WARN : MUTED, 0.55f);
        t(g, fit(font, Tr.t("chest.rule"), 160, 0.5f), 8, BAR_Y + 6, HINT, 0.5f);
        t(g, Tr.n("chest.limit", menu.limit()), 8, BAR_Y + 13, menu.filled() >= menu.limit() ? WARN : HINT, 0.5f);
        t(g, Tr.t("chest.inventory"), 8, ExtractionMenu.INV_Y - 9, HINT, 0.55f);
        String kit = Tr.t("chest.kit_note");
        t(g, kit, 168 - (int) (font.width(kit) * 0.5f), ExtractionMenu.INV_Y - 9, HINT, 0.5f);
        t(g, Tr.n("chest.extracted", menu.used()), 8, imageHeight - 12, MUTED, 0.55f);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        renderBackground(g);
        super.render(g, mouseX, mouseY, partial);
        // what can't go in is dimmed (kit items, Raid Keys)
        g.pose().pushPose();
        g.pose().translate(0, 0, 300);
        for (Slot s : menu.slots) {
            if (s.index >= Extraction.SLOTS_A_GO && s.hasItem() && !Extraction.mayDeposit(s.getItem())) {
                g.fill(leftPos + s.x, topPos + s.y, leftPos + s.x + 16, topPos + s.y + 16, 0xA0101318);
            }
        }
        g.pose().popPose();
        renderTooltip(g, mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button == 0 && menu.filled() > 0 && overButton(mx, my) && minecraft != null && minecraft.gameMode != null) {
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, ExtractionMenu.EXTRACT);
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }
}
