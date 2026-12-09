package com.mrgregles.bsp_region_guard.network;

import com.mrgregles.bsp_region_guard.BSPRegionGuard;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

/** The mod's channel: {@code bsp_region_guard:main}. The server decides, the client displays. */
public final class RegionNetwork {
    private static final String PROTOCOL = "15"; // 15: arena event toasts (D481); 14: PvP arenas (region shapes in the list and the selection, wand shape) and extraction mode (unreleased); 13: plot owner flags (VISITORS / OWNERS / MEMBERS); 2: edge-link travel pop-up; 3: server switcher; 4: claim wipe in the screen; 5: banned items pop-up; 6: plot map tiles and screen; 7: corners on the plot map; 8: plot looks and the bought-plot pop-up; 9: action answers in the screen; 10: longer values in the region detail and actions; 11: banned lists for players (BANNED HERE); 12: Land Office plot lists (OFFICE PLOTS)
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            ResourceLocation.fromNamespaceAndPath(BSPRegionGuard.MODID, "main"), () -> PROTOCOL, PROTOCOL::equals, PROTOCOL::equals);

    private RegionNetwork() {
    }

    public static void register() {
        int id = 0;
        CHANNEL.messageBuilder(RegionListPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(RegionListPacket::encode).decoder(RegionListPacket::decode)
                .consumerMainThread(RegionListPacket::handle).add();
        CHANNEL.messageBuilder(RegionDetailPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(RegionDetailPacket::encode).decoder(RegionDetailPacket::decode)
                .consumerMainThread(RegionDetailPacket::handle).add();
        CHANNEL.messageBuilder(SelectionPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(SelectionPacket::encode).decoder(SelectionPacket::decode)
                .consumerMainThread(SelectionPacket::handle).add();
        CHANNEL.messageBuilder(ClaimOpenPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ClaimOpenPacket::encode).decoder(ClaimOpenPacket::decode)
                .consumerMainThread(ClaimOpenPacket::handle).add();
        CHANNEL.messageBuilder(ClaimActionPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(ClaimActionPacket::encode).decoder(ClaimActionPacket::decode)
                .consumerMainThread(ClaimActionPacket::handle).add();
        CHANNEL.messageBuilder(RegionActionPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(RegionActionPacket::encode).decoder(RegionActionPacket::decode)
                .consumerMainThread(RegionActionPacket::handle).add();
        CHANNEL.messageBuilder(EdgePromptPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(EdgePromptPacket::encode).decoder(EdgePromptPacket::decode)
                .consumerMainThread(EdgePromptPacket::handle).add();
        CHANNEL.messageBuilder(EdgeAnswerPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(EdgeAnswerPacket::encode).decoder(EdgeAnswerPacket::decode)
                .consumerMainThread(EdgeAnswerPacket::handle).add();
        CHANNEL.messageBuilder(ClaimWipePacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ClaimWipePacket::encode).decoder(ClaimWipePacket::decode)
                .consumerMainThread(ClaimWipePacket::handle).add();
        CHANNEL.messageBuilder(BannedPopupPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(BannedPopupPacket::encode).decoder(BannedPopupPacket::decode)
                .consumerMainThread(BannedPopupPacket::handle).add();
        CHANNEL.messageBuilder(MapTilesRequestPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(MapTilesRequestPacket::encode).decoder(MapTilesRequestPacket::decode)
                .consumerMainThread(MapTilesRequestPacket::handle).add();
        CHANNEL.messageBuilder(MapTilesPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(MapTilesPacket::encode).decoder(MapTilesPacket::decode)
                .consumerMainThread(MapTilesPacket::handle).add();
        CHANNEL.messageBuilder(PlotMapActionPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(PlotMapActionPacket::encode).decoder(PlotMapActionPacket::decode)
                .consumerMainThread(PlotMapActionPacket::handle).add();
        CHANNEL.messageBuilder(PlotMapStatePacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(PlotMapStatePacket::encode).decoder(PlotMapStatePacket::decode)
                .consumerMainThread(PlotMapStatePacket::handle).add();
        CHANNEL.messageBuilder(PlotBoughtPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(PlotBoughtPacket::encode).decoder(PlotBoughtPacket::decode)
                .consumerMainThread(PlotBoughtPacket::handle).add();
        CHANNEL.messageBuilder(ActionAnswerPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ActionAnswerPacket::encode).decoder(ActionAnswerPacket::decode)
                .consumerMainThread(ActionAnswerPacket::handle).add();
        CHANNEL.messageBuilder(BannedListRequestPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(BannedListRequestPacket::encode).decoder(BannedListRequestPacket::decode)
                .consumerMainThread(BannedListRequestPacket::handle).add();
        CHANNEL.messageBuilder(BannedListPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(BannedListPacket::encode).decoder(BannedListPacket::decode)
                .consumerMainThread(BannedListPacket::handle).add();
        CHANNEL.messageBuilder(OfficeEditPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(OfficeEditPacket::encode).decoder(OfficeEditPacket::decode)
                .consumerMainThread(OfficeEditPacket::handle).add();
        CHANNEL.messageBuilder(OfficeStatePacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(OfficeStatePacket::encode).decoder(OfficeStatePacket::decode)
                .consumerMainThread(OfficeStatePacket::handle).add();
        CHANNEL.messageBuilder(ArenaPanelPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ArenaPanelPacket::encode).decoder(ArenaPanelPacket::decode)
                .consumerMainThread(ArenaPanelPacket::handle).add();
        CHANNEL.messageBuilder(ArenaProfilesPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ArenaProfilesPacket::encode).decoder(ArenaProfilesPacket::decode)
                .consumerMainThread(ArenaProfilesPacket::handle).add();
        CHANNEL.messageBuilder(SkyTimersPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(SkyTimersPacket::encode).decoder(SkyTimersPacket::decode)
                .consumerMainThread(SkyTimersPacket::handle).add();
        CHANNEL.messageBuilder(WandShapePacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(WandShapePacket::encode).decoder(WandShapePacket::decode)
                .consumerMainThread(WandShapePacket::handle).add();
        // E3: the arena map, watch mode and its keys
        CHANNEL.messageBuilder(ArenaMapPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ArenaMapPacket::encode).decoder(ArenaMapPacket::decode).consumerMainThread(ArenaMapPacket::handle).add();
        CHANNEL.messageBuilder(WatchStatePacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(WatchStatePacket::encode).decoder(WatchStatePacket::decode).consumerMainThread(WatchStatePacket::handle).add();
        CHANNEL.messageBuilder(ArenaWatchPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(ArenaWatchPacket::encode).decoder(ArenaWatchPacket::decode).consumerMainThread(ArenaWatchPacket::handle).add();
        CHANNEL.messageBuilder(InsuranceShopPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(InsuranceShopPacket::encode).decoder(InsuranceShopPacket::decode).consumerMainThread(InsuranceShopPacket::handle).add();
        CHANNEL.messageBuilder(InsuranceActionPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(InsuranceActionPacket::encode).decoder(InsuranceActionPacket::decode).consumerMainThread(InsuranceActionPacket::handle).add();
        CHANNEL.messageBuilder(ArenaPlanPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ArenaPlanPacket::encode).decoder(ArenaPlanPacket::decode).consumerMainThread(ArenaPlanPacket::handle).add();
        CHANNEL.messageBuilder(ArenaPlanActionPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(ArenaPlanActionPacket::encode).decoder(ArenaPlanActionPacket::decode).consumerMainThread(ArenaPlanActionPacket::handle).add();
        CHANNEL.messageBuilder(LootTiersPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(LootTiersPacket::encode).decoder(LootTiersPacket::decode).consumerMainThread(LootTiersPacket::handle).add();
        // extraction screens (X4): the Raid Gate (18A), the Stash (12C), the raiders' compass strip (14B)
        CHANNEL.messageBuilder(RaidGatePacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(RaidGatePacket::encode).decoder(RaidGatePacket::decode).consumerMainThread(RaidGatePacket::handle).add();
        CHANNEL.messageBuilder(StashPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(StashPacket::encode).decoder(StashPacket::decode).consumerMainThread(StashPacket::handle).add();
        CHANNEL.messageBuilder(RaidScreenActionPacket.class, id++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(RaidScreenActionPacket::encode).decoder(RaidScreenActionPacket::decode).consumerMainThread(RaidScreenActionPacket::handle).add();
        CHANNEL.messageBuilder(RaidHudPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(RaidHudPacket::encode).decoder(RaidHudPacket::decode).consumerMainThread(RaidHudPacket::handle).add();
        // arena event announcements as toasts (21C, D481)
        CHANNEL.messageBuilder(ArenaToastPacket.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(ArenaToastPacket::encode).decoder(ArenaToastPacket::decode).consumerMainThread(ArenaToastPacket::handle).add();
    }

    public static void sendTo(ServerPlayer player, Object packet) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), packet);
    }
}
