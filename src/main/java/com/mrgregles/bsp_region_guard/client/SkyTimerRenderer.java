package com.mrgregles.bsp_region_guard.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mrgregles.bsp_region_guard.RegionGuardClientConfig;
import com.mrgregles.bsp_region_guard.RegionGuardConfig;
import com.mrgregles.bsp_region_guard.network.SkyTimersPacket;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

import java.util.Locale;

/**
 * Draws the PvP arenas' battle clocks in the sky (E2, D267, D268, D283): for every player in the world within 512
 * blocks, above each arena with a battle (or "BATTLE OVER" for a few seconds after), turned to face the viewer, in the
 * arena's style: BLOCKY (big pixel digits with a drop shadow), NEON (a glowing outline), SCOREBOARD (a dark panel with
 * the arena's name and fighters left) or MINIMAL (plain light text). The last 10 seconds flash. A timer beyond the
 * render distance is drawn closer along the line of sight at the size it would look from where it is, so it still
 * shows. Drawn after the world's blocks, so nearer blocks hide it. The client setting {@code arena.skyTimers} hides
 * them all.
 */
public final class SkyTimerRenderer {
    private static final double MAX_DISTANCE = 512;
    private static final int FULL_BRIGHT = 0xF000F0;
    private static final int RED = 0xFF5A5A, DARK_RED = 0x7A1010, GOLD = 0xFFD23A, GREY = 0x9AA3B5;

    private SkyTimerRenderer() {
    }

    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        SkyTimersPacket timers = RegionClient.skyTimers();
        if (mc.level == null || timers == null || timers.timers().isEmpty() || !timers.dimension().equals(mc.level.dimension().location())
                || !RegionGuardConfig.getOr(RegionGuardClientConfig.SKY_TIMERS, true)) {
            return;
        }
        long now = net.minecraft.Util.getMillis(), gone = now - RegionClient.skyTimersAt();
        Camera camera = event.getCamera();
        Vec3 cam = camera.getPosition();
        double far = Math.max(32, mc.options.getEffectiveRenderDistance() * 16 * 0.6); // inside the fog, so it keeps its colour
        PoseStack pose = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        for (SkyTimersPacket.Timer t : timers.timers()) {
            if (t.over() && gone > 6000) {
                continue; // "BATTLE OVER" only for a few seconds
            }
            Vec3 at = new Vec3(t.x(), t.y(), t.z());
            double dist = at.distanceTo(cam);
            if (dist > MAX_DISTANCE) {
                continue;
            }
            double tall = t.tall();
            if (dist > far) { // beyond the far plane: closer along the line of sight, as big as it would look
                double k = far / dist;
                at = cam.add(at.subtract(cam).scale(k));
                tall *= k;
            }
            int left = (int) Math.max(0, t.secondsLeft() - gone / 1000);
            boolean last = !t.over() && left <= 10;
            boolean blinkOff = last && (now / 500) % 2 == 1;
            String clock = t.over() ? "BATTLE OVER" : clock(left);
            pose.pushPose();
            pose.translate(at.x - cam.x, at.y - cam.y, at.z - cam.z);
            pose.mulPose(camera.rotation());
            float s = (float) (tall / 8.0); // the font is 8 units tall
            pose.scale(-s, -s, s);
            Matrix4f m = pose.last().pose();
            switch (t.style()) {
                case "neon" -> neon(mc.font, m, buffers, clock, last, now);
                case "scoreboard" -> scoreboard(mc.font, pose, buffers, t, clock, last);
                case "minimal" -> {
                    if (!blinkOff) {
                        minimal(mc.font, m, buffers, clock);
                    }
                }
                default -> {
                    if (!blinkOff) {
                        blocky(mc.font, m, buffers, clock);
                    }
                }
            }
            pose.popPose();
        }
        buffers.endBatch();
    }

    static String clock(int seconds) {
        return seconds >= 3600 ? String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
                : String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60);
    }

    private static void draw(Font font, Matrix4f m, MultiBufferSource buffers, String text, float x, float y, int argb) {
        font.drawInBatch(text, x, y, argb, false, m, buffers, Font.DisplayMode.NORMAL, 0, FULL_BRIGHT);
    }

    /** BLOCKY: the game's pixel font, red, with a dark red drop shadow; blinks in the last 10 seconds. */
    private static void blocky(Font font, Matrix4f m, MultiBufferSource buffers, String text) {
        float x = -font.width(text) / 2f;
        draw(font, m, buffers, text, x + 0.6f, -8 + 0.6f, 0xFF000000 | DARK_RED);
        Matrix4f front = new Matrix4f(m).translate(0, 0, -0.05f);
        draw(font, front, buffers, text, x, -8, 0xFF000000 | RED);
    }

    /** NEON: a red glow from copies around the text, white in the middle; the glow pulses in the last 10 seconds. */
    private static void neon(Font font, Matrix4f m, MultiBufferSource buffers, String text, boolean last, long now) {
        float x = -font.width(text) / 2f;
        float pulse = last ? 0.5f + 0.5f * (float) Math.sin(now / 120.0) : 1f;
        int glow = ((int) (0x55 * pulse) << 24) | RED;
        float[][] ring = {{-0.8f, 0}, {0.8f, 0}, {0, -0.8f}, {0, 0.8f}, {-0.6f, -0.6f}, {0.6f, 0.6f}, {-0.6f, 0.6f}, {0.6f, -0.6f}};
        for (float[] o : ring) {
            draw(font, m, buffers, text, x + o[0], -8 + o[1], glow);
        }
        Matrix4f front = new Matrix4f(m).translate(0, 0, -0.05f);
        draw(font, front, buffers, text, x, -8, 0xFFFFFFFF);
    }

    /** SCOREBOARD: a dark panel with the arena's name, the clock and fighters left; the panel turns red in the last 10 seconds. */
    private static void scoreboard(Font font, PoseStack pose, MultiBufferSource buffers, SkyTimersPacket.Timer t, String clock, boolean last) {
        String name = t.name().toUpperCase(Locale.ROOT);
        String left = t.over() || t.fighters() == 0 ? "" : t.alive() + " OF " + t.fighters() + " LEFT";
        float small = 0.38f;
        float w = Math.max(font.width(clock), Math.max(font.width(name), font.width(left)) * small) + 8;
        float top = -8 - 8 * small - 4, bottom = left.isEmpty() ? 3 : 3 + 8 * small + 2;
        Matrix4f m = pose.last().pose();
        VertexConsumer quad = buffers.getBuffer(RenderType.textBackground());
        int panel = last ? 0xD8601010 : 0xD80A0C10;
        quad.vertex(m, -w / 2, top, 0.05f).color(panel).uv2(FULL_BRIGHT).endVertex();
        quad.vertex(m, -w / 2, bottom, 0.05f).color(panel).uv2(FULL_BRIGHT).endVertex();
        quad.vertex(m, w / 2, bottom, 0.05f).color(panel).uv2(FULL_BRIGHT).endVertex();
        quad.vertex(m, w / 2, top, 0.05f).color(panel).uv2(FULL_BRIGHT).endVertex();
        Matrix4f front = new Matrix4f(m).translate(0, 0, -0.05f);
        draw(font, front, buffers, clock, -font.width(clock) / 2f, -8, 0xFF000000 | RED);
        Matrix4f smallM = new Matrix4f(front).scale(small, small, 1);
        draw(font, new Matrix4f(smallM), buffers, name, -font.width(name) / 2f, (-8 - 8 * small - 2) / small, 0xFF000000 | GOLD);
        if (!left.isEmpty()) {
            draw(font, new Matrix4f(smallM), buffers, left, -font.width(left) / 2f, 2 / small, 0xFF000000 | GREY);
        }
    }

    /** MINIMAL: plain light text with the font's soft shadow; blinks in the last 10 seconds. */
    private static void minimal(Font font, Matrix4f m, MultiBufferSource buffers, String text) {
        String t = text.startsWith("0") && text.length() == 5 ? text.substring(1) : text;
        font.drawInBatch(t, -font.width(t) / 2f, -8, 0xEEFFFFFF, true, m, buffers, Font.DisplayMode.NORMAL, 0, FULL_BRIGHT);
    }
}
