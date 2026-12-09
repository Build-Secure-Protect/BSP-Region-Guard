package com.mrgregles.bsp_region_guard.client;

import com.mrgregles.bsp_region_guard.network.ArenaToastPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.components.toasts.ToastComponent;

/** An arena event's toast in the top right (look 21C, D481): shown for 7 seconds, then it slides away. */
public class ArenaToast implements Toast {
    private static final long SHOW_MILLIS = 7000;
    private final ArenaToastPacket msg;

    ArenaToast(ArenaToastPacket msg) {
        this.msg = msg;
    }

    public static void show(ArenaToastPacket msg) {
        Minecraft.getInstance().getToasts().addToast(new ArenaToast(msg));
    }

    @Override
    public int width() {
        return 200;
    }

    @Override
    public int height() {
        return msg.hint().isEmpty() ? 26 : 36;
    }

    @Override
    public Visibility render(GuiGraphics g, ToastComponent toasts, long shown) {
        var font = toasts.getMinecraft().font;
        g.fill(0, 0, width(), height(), 0xF0212121);
        RaidUi.frame(g, 0, 0, width(), height(), msg.red() ? 0xFFFF5A5A : 0xFF555555);
        g.drawString(font, RaidUi.fit(font, msg.title(), width() - 10, 1f), 5, 4, msg.red() ? 0xFFFF5A5A : 0xFFFFD23A, false);
        g.drawString(font, RaidUi.fit(font, msg.line(), width() - 10, 1f), 5, 15, 0xFFE6EAF2, false);
        if (!msg.hint().isEmpty()) {
            g.drawString(font, RaidUi.fit(font, msg.hint(), width() - 10, 1f), 5, 25, 0xFF19D3B0, false);
        }
        return shown >= SHOW_MILLIS ? Visibility.HIDE : Visibility.SHOW;
    }
}
