package com.mrgregles.bsp_region_guard.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.mrgregles.bsp_region_guard.block.InsuranceStandBlock;
import com.mrgregles.bsp_region_guard.block.InsuranceStandBlockEntity;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.Direction;
import org.joml.Matrix4f;

import java.util.List;
import java.util.Locale;

/**
 * Draws the Insurance Stand's screen (look 4A, D331): a gold shield, INSURANCE and the arena's name, and under them up
 * to three tiers in their colours with their chance and price. The screen is the recess in the model from x 4 to 28
 * and y 17 to 29 (model pixels, front at z 10; see {@code tools/gen_assets.py}), on a canvas of 8 units per pixel.
 */
public class InsuranceStandRenderer implements BlockEntityRenderer<InsuranceStandBlockEntity> {
    /** The screen recess in model pixels; keep in step with tools/gen_assets.py. */
    private static final float X0 = 4, X1 = 28, Y0 = 17, Y1 = 29, FRONT = 10;
    private static final int K = 8, W = (int) ((X1 - X0) * K), H = (int) ((Y1 - Y0) * K);
    private static final int GOLD = 0xFFFFD23A, GOLD_DARK = 0xFFB8901C, TQ = 0xFF19D3B0, MUTED = 0xFF9AA3B5;
    /** The shield, row by row from the top: where each row starts and ends, out of 12. */
    private static final int[][] SHIELD = {{1, 11}, {0, 12}, {0, 12}, {0, 12}, {0, 12}, {0, 12}, {1, 11}, {1, 11}, {2, 10}, {3, 9}, {4, 8}, {5, 7}};

    private final Font font;

    public InsuranceStandRenderer(BlockEntityRendererProvider.Context ctx) {
        this.font = ctx.getFont();
    }

    @Override
    public boolean shouldRenderOffScreen(InsuranceStandBlockEntity stand) {
        return true;
    }

    @Override
    public int getViewDistance() {
        return 48;
    }

    @Override
    public void render(InsuranceStandBlockEntity stand, float partialTick, PoseStack pose, MultiBufferSource buffers, int packedLight, int packedOverlay) {
        if (stand.getLevel() == null || !(stand.getBlockState().getBlock() instanceof InsuranceStandBlock)) {
            return;
        }
        Direction facing = stand.getBlockState().getValue(InsuranceStandBlock.FACING);
        pose.pushPose();
        // into the stand's own frame (as the blockstate turns the model), then onto the screen's top-left corner as the
        // viewer sees it: the model runs toward +x into the wing, which is on the viewer's left
        pose.translate(0.5, 0.5, 0.5);
        pose.mulPose(Axis.YP.rotationDegrees(-facing.toYRot()));
        pose.translate(0.5 - X1 / 16f, Y1 / 16f - 0.5, 0.5 - FRONT / 16f + 0.004);
        pose.scale(1f / (16 * K), -1f / (16 * K), 1f / (16 * K));
        Matrix4f m = pose.last().pose();

        // the shield: gold, darker down its right half, at the top left
        VertexConsumer fill = buffers.getBuffer(RenderType.textBackground());
        int s = 3, sx = 8, sy = 7;
        for (int row = 0; row < SHIELD.length; row++) {
            int a = SHIELD[row][0], b = SHIELD[row][1];
            quad(fill, m, sx + a * s, sy + row * s, sx + Math.min(b, 6) * s, sy + (row + 1) * s, GOLD);
            if (b > 6) {
                quad(fill, m, sx + Math.max(a, 6) * s, sy + row * s, sx + b * s, sy + (row + 1) * s, GOLD_DARK);
            }
        }
        String arena = stand.arenaName();
        draw("INSURANCE", 50, 9, GOLD, m, buffers);
        draw(arena.isEmpty() ? "not linked" : fit(arena, W - 56), 50, 22, arena.isEmpty() ? MUTED : TQ, m, buffers);
        List<String> lines = stand.tierLines();
        if (!arena.isEmpty() && lines.isEmpty()) {
            draw("No cover sold here yet", 8, 54, MUTED, m, buffers);
        }
        for (int i = 0; i < Math.min(3, lines.size()); i++) {
            String[] bits = lines.get(i).split("\\|", 3);
            if (bits.length < 3) {
                continue;
            }
            int y = 50 + i * 14, colour = InsuranceShopScreen.tierColour(i);
            String left = bits[0].toUpperCase(Locale.ROOT) + " " + bits[1] + "%";
            draw(fit(left, W / 2 - 4), 8, y, colour, m, buffers);
            String price = fit(bits[2], W / 2 - 8);
            draw(price, W - 8 - font.width(price), y, 0xFFE6EAF2, m, buffers);
        }
        if (lines.size() > 3) {
            draw("+" + (lines.size() - 3) + " more", 8, 50 + 3 * 14 - 2, MUTED, m, buffers);
        }
        pose.popPose();
    }

    private String fit(String s, int room) {
        return font.width(s) <= room ? s : font.plainSubstrByWidth(s, Math.max(0, room - font.width("..."))) + "...";
    }

    private void draw(String s, float x, float y, int colour, Matrix4f m, MultiBufferSource buffers) {
        font.drawInBatch(s, x, y, colour, false, m, buffers, Font.DisplayMode.NORMAL, 0, LightTexture.FULL_BRIGHT);
    }

    /** A flat rectangle on the screen, full bright, a hair in front of it; both windings, as back faces are culled. */
    private static void quad(VertexConsumer v, Matrix4f m, float x0, float y0, float x1, float y1, int argb) {
        int a = argb >>> 24, r = argb >> 16 & 0xFF, g = argb >> 8 & 0xFF, b = argb & 0xFF;
        float z = -0.5f;
        v.vertex(m, x0, y0, z).color(r, g, b, a).uv2(LightTexture.FULL_BRIGHT).endVertex();
        v.vertex(m, x0, y1, z).color(r, g, b, a).uv2(LightTexture.FULL_BRIGHT).endVertex();
        v.vertex(m, x1, y1, z).color(r, g, b, a).uv2(LightTexture.FULL_BRIGHT).endVertex();
        v.vertex(m, x1, y0, z).color(r, g, b, a).uv2(LightTexture.FULL_BRIGHT).endVertex();
        // and the other way round, so it shows whichever way the flipped canvas winds it
        v.vertex(m, x1, y0, z).color(r, g, b, a).uv2(LightTexture.FULL_BRIGHT).endVertex();
        v.vertex(m, x1, y1, z).color(r, g, b, a).uv2(LightTexture.FULL_BRIGHT).endVertex();
        v.vertex(m, x0, y1, z).color(r, g, b, a).uv2(LightTexture.FULL_BRIGHT).endVertex();
        v.vertex(m, x0, y0, z).color(r, g, b, a).uv2(LightTexture.FULL_BRIGHT).endVertex();
    }
}
