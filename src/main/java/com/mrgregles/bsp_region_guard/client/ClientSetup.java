package com.mrgregles.bsp_region_guard.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.mrgregles.bsp_region_guard.BSPRegionGuard;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import org.lwjgl.glfw.GLFW;

/** Client-only registrations: the region renderer and the "show regions" key. Never referenced from common code. */
@Mod.EventBusSubscriber(modid = BSPRegionGuard.MODID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class ClientSetup {
    public static final KeyMapping SHOW_REGIONS = new KeyMapping("key.bsp_region_guard.show_regions", KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_B, "key.categories.bsp_region_guard");

    private ClientSetup() {
    }

    /** The battle panel (D254): for admins, no key set at first; set one in Controls. */
    public static final KeyMapping BATTLE_PANEL = new KeyMapping("key.bsp_region_guard.battle_panel", KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM, InputConstants.UNKNOWN.getValue(), "key.categories.bsp_region_guard");

    /** The arena map while watching (D285): M at first. Only does something while watching. */
    public static final KeyMapping ARENA_MAP = new KeyMapping("key.bsp_region_guard.arena_map", KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_M, "key.categories.bsp_region_guard");

    @SubscribeEvent
    public static void onRegisterKeys(RegisterKeyMappingsEvent event) {
        event.register(SHOW_REGIONS);
        event.register(BATTLE_PANEL);
        event.register(ARENA_MAP);
    }

    /** E4: the Insurance Stand's screen (D331). */
    @SubscribeEvent
    public static void onRegisterRenderers(net.minecraftforge.client.event.EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(com.mrgregles.bsp_region_guard.registry.ModBlocks.INSURANCE_STAND_ENTITY.get(), InsuranceStandRenderer::new);
        event.registerBlockEntityRenderer(com.mrgregles.bsp_region_guard.registry.ModBlocks.RAID_BEAM_ENTITY.get(), RaidBeamRenderer::new); // X2: open chests and gateways
    }

    /** E3: the broadcast look over a watcher's view (D317). */
    @SubscribeEvent
    public static void onRegisterOverlays(net.minecraftforge.client.event.RegisterGuiOverlaysEvent event) {
        event.registerAboveAll("arena_watch", ArenaWatchOverlay::render);
        event.registerAboveAll("raid_compass", RaidCompass::render); // X4: the raiders' compass strip (14B)
    }

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        MinecraftForge.EVENT_BUS.addListener(RegionRenderer::onRenderLevel);
        MinecraftForge.EVENT_BUS.addListener(SkyTimerRenderer::onRenderLevel); // E2: battle clocks in the sky
        MinecraftForge.EVENT_BUS.addListener(ClientSetup::onClientTick);
        MinecraftForge.EVENT_BUS.addListener(ClientSetup::onLoggingOut);
        MinecraftForge.EVENT_BUS.addListener(ClientSetup::onLoggingIn);
        MinecraftForge.EVENT_BUS.addListener(ClientSetup::onScroll);
        // E3: watch mode holds the player and catches the clicks, Esc and the map key
        MinecraftForge.EVENT_BUS.addListener(ArenaWatchClient::onMovementInput);
        MinecraftForge.EVENT_BUS.addListener(ArenaWatchClient::onInteractionKey);
        MinecraftForge.EVENT_BUS.addListener(ArenaWatchClient::onScreenOpening);
        MinecraftForge.EVENT_BUS.addListener(ArenaWatchClient::onOverlay);
        MinecraftForge.EVENT_BUS.addListener(ArenaWatchClient::onScroll);
        MinecraftForge.EVENT_BUS.addListener(ArenaWatchClient::onClientTick);
        // X4: the compass strip pushes the boss bars down (LOWEST: a cancelled bar never pushes without the pop)
        MinecraftForge.EVENT_BUS.addListener(net.minecraftforge.eventbus.api.EventPriority.LOWEST, RaidCompass::onOverlayPre);
        MinecraftForge.EVENT_BUS.addListener(net.minecraftforge.eventbus.api.EventPriority.LOWEST, RaidCompass::onOverlayPost);
        event.enqueueWork(() -> net.minecraft.client.gui.screens.MenuScreens.register(com.mrgregles.bsp_region_guard.registry.ModMenus.EXTRACTION_CHEST.get(),
                ExtractionChestScreen::new)); // X4: the Extraction Chest (11A)
    }

    /**
     * Shift + scroll with the Region Wand in the main hand picks the wand's shape (D210) instead of moving the hotbar.
     * Only for admins (the server's list says so); players keep their normal scrolling.
     */
    private static void onScroll(net.minecraftforge.client.event.InputEvent.MouseScrollingEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null || event.getScrollDelta() == 0 || !mc.options.keyShift.isDown()
                || !mc.player.getMainHandItem().is(com.mrgregles.bsp_region_guard.registry.ModItems.REGION_WAND.get())) {
            return;
        }
        var list = RegionClient.list();
        if (list == null || !list.admin()) {
            return;
        }
        event.setCanceled(true);
        com.mrgregles.bsp_region_guard.network.RegionNetwork.CHANNEL.sendToServer(new com.mrgregles.bsp_region_guard.network.WandShapePacket(event.getScrollDelta() < 0));
    }

    private static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        while (BATTLE_PANEL.consumeClick()) {
            Minecraft mc = Minecraft.getInstance();
            var list = RegionClient.list();
            if (mc.player != null && mc.screen == null && list != null && list.admin()) {
                mc.setScreen(new BattlePanelScreen(null, null));
            }
        }
        while (SHOW_REGIONS.consumeClick()) {
            boolean on = RegionClient.toggleShowRegions();
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null) {
                mc.player.displayClientMessage(Component.literal(on ? Tr.t("regions_shown") : Tr.t("regions_hidden")), true);
            }
        }
    }

    private static void onLoggingOut(net.minecraftforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) {
        RegionClient.clear();
        ArenaWatchClient.onLoggingOut();
        MapTileCache.clear();
        RaidCompass.clear();
    }

    /** Also on a proxy's server switch: another server's map tiles must not carry over (B12). */
    private static void onLoggingIn(net.minecraftforge.client.event.ClientPlayerNetworkEvent.LoggingIn event) {
        MapTileCache.clear();
        ArenaWatchClient.onLoggingOut(); // audit: a proxy switch while watching must not keep the keys held
        RaidCompass.clear();
    }
}
