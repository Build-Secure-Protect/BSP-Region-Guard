package com.mrgregles.bsp_region_guard.client;

import java.util.List;

/**
 * Where the BANNED inventory button stands, in plain numbers (no Minecraft classes, so GameTests can call it on the
 * server). Rectangles are {@code {x, y, width, height}} in GUI units.
 *
 * <p>The order in the top left corner is TEAM, KITS, SUPPORT BSP, PERKS, MESSAGE STAFF, BANNED (Server Utilities
 * decisions D587, D652 and D1014; SU-RG1, SU-RG2). BANNED starts on the last row of Server Utilities' keys when any is
 * drawn, otherwise on BSP-Core's top row, right of the rightmost key of either kind on that row (or the window's corner
 * when there is none). It then steps right past anything in the
 * way, and down a row when the left half of the window is used.
 */
public final class BannedButtonRow {
    public static final int W = 40, H = 14, GAP = 2, MARGIN = 2;
    /** Room kept free above and below the inventory panel for tab rows, as BSP-Core keeps. */
    static final int TAB_ROWS = 32;

    private BannedButtonRow() {
    }

    /**
     * @param blocked     every other drawn widget (BSP-Core's and Server Utilities' keys included)
     * @param core        BSP-Core's drawn TEAM and KITS keys
     * @param serverUtils Server Utilities' drawn keys: SUPPORT BSP, PERKS, MESSAGE STAFF
     * @param panel       the inventory panel {@code {guiLeft, guiTop, xSize, ySize}}
     * @param screenWidth the window's width in GUI units
     * @return {@code {x, y}}
     */
    public static int[] place(List<int[]> blocked, List<int[]> core, List<int[]> serverUtils, int[] panel, int screenWidth) {
        int x = MARGIN, y = MARGIN;
        if (!core.isEmpty() || !serverUtils.isEmpty()) {
            // Server Utilities' keys stand after BSP-Core's, each after the one before, so the lowest row of theirs is
            // the last; BSP-Core's keys start on their top row.
            y = serverUtils.isEmpty()
                    ? core.stream().mapToInt(r -> r[1]).min().getAsInt()
                    : serverUtils.stream().mapToInt(r -> r[1]).max().getAsInt();
            for (List<int[]> keys : List.of(core, serverUtils)) {
                for (int[] k : keys) {
                    if (k[1] == y) {
                        x = Math.max(x, k[0] + k[2] + GAP);
                    }
                }
            }
            // Server Utilities' last key may end close to the middle of the window (it keeps to the left half, BANNED's
            // 40 more may not fit): then the next row, as when stepping past something. Not checked after BSP-Core's
            // keys alone, so BANNED stands exactly where it did before SU-RG1 when Server Utilities draws no key.
            if (!serverUtils.isEmpty() && x + W > screenWidth / 2) {
                x = MARGIN;
                y += H + GAP;
            }
        }
        int[] panelBand = {panel[0], panel[1] - TAB_ROWS, panel[2], panel[3] + 2 * TAB_ROWS};
        for (int tries = 0; tries < 64; tries++) {
            int[] hit = overlap(blocked, panelBand, x, y);
            if (hit == null) {
                return new int[]{x, y};
            }
            x = hit[0] + hit[2] + GAP;
            if (x + W > screenWidth / 2) {
                x = MARGIN;
                y += H + GAP;
            }
        }
        return new int[]{x, y};
    }

    private static int[] overlap(List<int[]> blocked, int[] panelBand, int x, int y) {
        for (int[] b : blocked) {
            if (hits(b, x, y)) {
                return b;
            }
        }
        return hits(panelBand, x, y) ? panelBand : null;
    }

    private static boolean hits(int[] b, int x, int y) {
        return x < b[0] + b[2] && x + W > b[0] && y < b[1] + b[3] && y + H > b[1];
    }
}
