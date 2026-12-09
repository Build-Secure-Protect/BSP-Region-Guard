package com.mrgregles.bsp_region_guard.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.math.Axis;
import com.mrgregles.bsp_region_guard.api.Cuboid;
import com.mrgregles.bsp_region_guard.region.RegionShape;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.material.MapColor;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * An arena seen from above (D316, D318, D321): the terrain of its box and 32 blocks around, from the server's map tiles
 * ({@link MapTileCache}; a player who is no admin gets tiles only around the arena whose map they have open, D314),
 * the arena tinted red inside its outline, and the cameras as gold arrows pointing where they look (a ring for a
 * camera looking straight down or up). Used by the Arena Viewer's map and by the CAMERAS page of ARENA SETTINGS.
 *
 * <p>The terrain is painted into one picture, one pixel per block (or per few blocks for a very large arena), and
 * painted again when new tiles arrive. {@link #release} lets the picture go when the screen closes.
 */
final class ArenaMiniMap {
    /** Blocks shown around the arena's box (D318). */
    static final int AROUND = 32;
    /** The largest picture side; a larger area takes several blocks per pixel. */
    private static final int MAX_SIDE = 512;
    private static final int UNKNOWN = 0x1A1E26, EMPTY = 0x10131A, RED = 0xFF5A5A;
    static final int GOLD = 0xFFFFD23A, LIVE = 0xFFFF5A5A, HOVER = 0xFFFFFFFF;

    /** A camera as the map draws it: where it stands, its yaw, and whether it looks steeply down or up. */
    record Cam(String name, double x, double z, float yaw, boolean steep) {
    }

    @Nullable
    private String dimension;
    @Nullable
    private Cuboid box;
    private RegionShape shape = RegionShape.BOX;
    @Nullable
    private DynamicTexture texture;
    @Nullable
    private ResourceLocation id;
    private int step = 1, imageW, imageH, ax0, az0, frame;
    /** What the picture was painted from: a sum over the chunks' colour arrays, so new arrivals paint it again. */
    private long paintedFrom = Long.MIN_VALUE;

    /** The arena to show; a change paints a new picture. */
    void show(String dimension, Cuboid box, RegionShape shape) {
        if (dimension.equals(this.dimension) && box.equals(this.box) && shape == this.shape) {
            return;
        }
        this.dimension = dimension;
        this.box = box;
        this.shape = shape;
        ax0 = box.minX() - AROUND;
        az0 = box.minZ() - AROUND;
        int areaW = box.sizeX() + 2 * AROUND, areaH = box.sizeZ() + 2 * AROUND;
        step = Math.max(1, (int) Math.ceil(Math.max(areaW, areaH) / (double) MAX_SIDE));
        int w = (areaW + step - 1) / step, h = (areaH + step - 1) / step;
        if (texture == null || w != imageW || h != imageH) {
            release();
            imageW = w;
            imageH = h;
            texture = new DynamicTexture(w, h, true);
            id = Minecraft.getInstance().getTextureManager().register("bsp_rg_arenamap", texture);
        }
        paintedFrom = Long.MIN_VALUE;
        frame = 0;
    }

    void release() {
        if (id != null) {
            Minecraft.getInstance().getTextureManager().release(id);
        }
        texture = null;
        id = null;
    }

    /** Every ten frames: asks for the tiles still missing and paints again if new ones arrived. */
    private void refresh() {
        if (texture == null || box == null || dimension == null || frame++ % 10 != 0) {
            return;
        }
        int c0x = ax0 >> 4, c0z = az0 >> 4, c1x = (ax0 + imageW * step - 1) >> 4, c1z = (az0 + imageH * step - 1) >> 4;
        List<Long> missing = new ArrayList<>();
        long from = 0;
        for (int cx = c0x; cx <= c1x; cx++) {
            for (int cz = c0z; cz <= c1z; cz++) {
                byte[] colours = MapTileCache.chunk(dimension, ChunkPos.asLong(cx, cz));
                if (colours == null) {
                    missing.add(ChunkPos.asLong(cx, cz));
                } else {
                    from = from * 31 + System.identityHashCode(colours);
                }
            }
        }
        if (!missing.isEmpty()) {
            MapTileCache.want(dimension, missing, false);
        }
        if (from != paintedFrom) {
            paintedFrom = from;
            paint();
        }
    }

    private void paint() {
        NativeImage img = texture == null ? null : texture.getPixels();
        if (img == null || box == null || dimension == null) {
            return;
        }
        for (int pz = 0; pz < imageH; pz++) {
            for (int px = 0; px < imageW; px++) {
                int wx = ax0 + px * step, wz = az0 + pz * step;
                byte[] colours = MapTileCache.chunk(dimension, ChunkPos.asLong(wx >> 4, wz >> 4));
                int rgb;
                if (colours == null) {
                    rgb = UNKNOWN;
                } else if (colours.length < 256 || colours[(wz & 15) * 16 + (wx & 15)] == 0) {
                    rgb = EMPTY;
                } else {
                    int abgr = MapColor.getColorFromPackedId(colours[(wz & 15) * 16 + (wx & 15)] & 0xFF);
                    rgb = (abgr & 0xFF) << 16 | (abgr & 0xFF00) | (abgr >> 16 & 0xFF);
                }
                boolean inside = shape.containsColumn(box, wx, wz);
                if (inside && edge(wx, wz)) {
                    rgb = RED;
                } else if (inside) {
                    rgb = mix(rgb, RED, 0.18f);
                } else {
                    rgb = mix(rgb, 0, 0.35f);
                }
                img.setPixelRGBA(px, pz, 0xFF000000 | (rgb & 0xFF) << 16 | (rgb & 0xFF00) | (rgb >> 16 & 0xFF));
            }
        }
        texture.upload();
    }

    /** Inside, with a column within two pixels outside: the outline, two pixels thick so it survives a smaller drawing. */
    private boolean edge(int wx, int wz) {
        for (int k = 1; k <= 2; k++) {
            int d = k * step;
            if (!shape.containsColumn(box, wx + d, wz) || !shape.containsColumn(box, wx - d, wz)
                    || !shape.containsColumn(box, wx, wz + d) || !shape.containsColumn(box, wx, wz - d)) {
                return true;
            }
        }
        return false;
    }

    private static int mix(int rgb, int with, float t) {
        int r = (int) ((rgb >> 16 & 0xFF) * (1 - t) + (with >> 16 & 0xFF) * t);
        int g = (int) ((rgb >> 8 & 0xFF) * (1 - t) + (with >> 8 & 0xFF) * t);
        int b = (int) ((rgb & 0xFF) * (1 - t) + (with & 0xFF) * t);
        return r << 16 | g << 8 | b;
    }

    /**
     * Draws the map fitted into the box {@code x, y, w, h} (it keeps its shape, centred), with the cameras over it.
     * {@code names}: their names beside the arrows, else their numbers. Returns the camera under the mouse, or -1.
     */
    int draw(GuiGraphics g, Font font, int x, int y, int w, int h, List<Cam> cams, int watching, boolean names, int mouseX, int mouseY) {
        g.fill(x, y, x + w, y + h, 0xFF000000 | UNKNOWN);
        if (texture == null || id == null || box == null) {
            return -1;
        }
        refresh();
        float k = Math.min(w / (float) imageW, h / (float) imageH);
        int dw = Math.max(1, Math.round(imageW * k)), dh = Math.max(1, Math.round(imageH * k));
        int ox = x + (w - dw) / 2, oy = y + (h - dh) / 2;
        g.blit(id, ox, oy, dw, dh, 0f, 0f, imageW, imageH, imageW, imageH);
        double perBlock = dw / (double) (imageW * step);
        int hovered = -1;
        double best = 7 * 7;
        for (int i = 0; i < cams.size(); i++) {
            Cam c = cams.get(i);
            double sx = ox + (c.x() - ax0) * perBlock, sy = oy + (c.z() - az0) * perBlock;
            double d = (mouseX - sx) * (mouseX - sx) + (mouseY - sy) * (mouseY - sy);
            if (d < best) {
                best = d;
                hovered = i;
            }
        }
        HoloScreen.scissor(g, x, y, x + w, y + h);
        for (int i = 0; i < cams.size(); i++) {
            Cam c = cams.get(i);
            float sx = (float) (ox + (c.x() - ax0) * perBlock), sy = (float) (oy + (c.z() - az0) * perBlock);
            int colour = i == hovered ? HOVER : i == watching ? LIVE : GOLD;
            arrow(g, sx, sy, c, colour);
            String label = names ? c.name() : String.valueOf(i + 1);
            RegionScreen.text(g, font, label, Math.round(sx) + 7, Math.round(sy) + 3, colour, names ? 0.5f : 0.55f);
        }
        g.disableScissor();
        return hovered;
    }

    /**
     * Where block column {@code bx, bz} falls in the box {@code x, y, w, h} as {@link #draw} fits the picture into it, or
     * null before there is a picture (the EXTRACTION page's raid points, X4).
     */
    @org.jetbrains.annotations.Nullable
    float[] at(int x, int y, int w, int h, double bx, double bz) {
        if (texture == null || box == null || imageW <= 0 || imageH <= 0) {
            return null;
        }
        float k = Math.min(w / (float) imageW, h / (float) imageH);
        int dw = Math.max(1, Math.round(imageW * k)), dh = Math.max(1, Math.round(imageH * k));
        int ox = x + (w - dw) / 2, oy = y + (h - dh) / 2;
        double perBlock = dw / (double) (imageW * step);
        return new float[]{(float) (ox + (bx - ax0) * perBlock), (float) (oy + (bz - az0) * perBlock)};
    }

    /** A camera's arrow pointing where it looks (yaw 0 looks south, down the screen), or a ring when it looks down or up. */
    private static void arrow(GuiGraphics g, float sx, float sy, Cam c, int colour) {
        g.pose().pushPose();
        g.pose().translate(sx, sy, 0);
        if (c.steep()) {
            g.fill(-4, -4, 5, 5, 0xFF000000);
            g.fill(-3, -3, 4, 4, colour);
            g.fill(-1, -1, 2, 2, 0xFF000000);
        } else {
            g.pose().mulPose(Axis.ZP.rotationDegrees(c.yaw() + 90)); // pointing east (+x) at no turn
            for (int pass = 0; pass < 2; pass++) {
                int col = pass == 0 ? 0xFF000000 : colour, o = pass == 0 ? 1 : 0;
                g.fill(-5 - o, -1 - o, 2, 2 + o, col);
                for (int k = 0; k < 5; k++) { // the head, narrowing to the tip
                    int half = 4 - k + o;
                    g.fill(2 + k, -half, 3 + k + o, half + 1, col);
                }
            }
        }
        g.pose().popPose();
    }
}
