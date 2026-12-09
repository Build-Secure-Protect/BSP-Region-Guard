package com.mrgregles.bsp_region_guard.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mrgregles.bsp_region_guard.block.RaidBlocks;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BeaconRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Extraction mode (D390, D418): an open Extraction Chest or main gateway sends up a beacon-style beam, turquoise when
 * open and gold while someone extracts or leaves; closed, none. Drawn by the game's own beacon beam.
 */
public class RaidBeamRenderer implements BlockEntityRenderer<RaidBlocks.Beam> {
    private static final float[] TURQUOISE = {0.1F, 0.83F, 0.69F}, GOLD = {1.0F, 0.82F, 0.23F};

    public RaidBeamRenderer(BlockEntityRendererProvider.Context ctx) {
    }

    @Override
    public void render(RaidBlocks.Beam be, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        BlockState s = be.getBlockState();
        if (!s.hasProperty(RaidBlocks.PHASE) || be.getLevel() == null) {
            return;
        }
        int phase = s.getValue(RaidBlocks.PHASE);
        if (phase == RaidBlocks.CLOSED) {
            return;
        }
        boolean pad = s.getBlock() instanceof RaidBlocks.GatewayPad;
        pose.pushPose();
        if (pad) {
            pose.translate(0, 0.2, 0);
        }
        BeaconRenderer.renderBeaconBeam(pose, buffers, BeaconRenderer.BEAM_LOCATION, partialTick, 1.0F, be.getLevel().getGameTime(), pad ? 0 : 1, 256,
                phase == RaidBlocks.BUSY ? GOLD : TURQUOISE, pad ? 0.3F : 0.2F, pad ? 0.4F : 0.25F);
        pose.popPose();
    }

    @Override
    public boolean shouldRenderOffScreen(RaidBlocks.Beam be) {
        return true;
    }

    @Override
    public int getViewDistance() {
        return 256;
    }

    @Override
    public boolean shouldRender(RaidBlocks.Beam be, Vec3 camera) {
        return Vec3.atCenterOf(be.getBlockPos()).multiply(1.0, 0.0, 1.0).closerThan(camera.multiply(1.0, 0.0, 1.0), getViewDistance());
    }
}
