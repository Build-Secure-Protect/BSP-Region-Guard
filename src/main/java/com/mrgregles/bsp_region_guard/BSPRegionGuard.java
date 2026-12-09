package com.mrgregles.bsp_region_guard;

import com.mojang.logging.LogUtils;
import com.mrgregles.bsp_region_guard.command.RegionCommands;
import com.mrgregles.bsp_region_guard.compat.BspCore;
import com.mrgregles.bsp_region_guard.compat.BspTeleport;
import com.mrgregles.bsp_region_guard.compat.LuckPermsBridge;
import com.mrgregles.bsp_region_guard.event.WandHandler;
import com.mrgregles.bsp_region_guard.flag.Flags;
import com.mrgregles.bsp_region_guard.protection.BlockProtection;
import com.mrgregles.bsp_region_guard.protection.ChatProtection;
import com.mrgregles.bsp_region_guard.protection.EntityProtection;
import com.mrgregles.bsp_region_guard.protection.MovementTracker;
import com.mrgregles.bsp_region_guard.protection.Protection;
import com.mrgregles.bsp_region_guard.protection.WorldProtection;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import com.mrgregles.bsp_region_guard.registry.ModItems;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.slf4j.Logger;

/**
 * Entry point for BSP Region Guard: world protection, land claims, automated mines and region-driven teleports for
 * the Build Secure Protect modpack.
 *
 * <p>Features live in their own packages and are wired up here. Everything another mod may call is in
 * {@code com.mrgregles.bsp_region_guard.api}.
 */
@Mod(BSPRegionGuard.MODID)
public class BSPRegionGuard {
    /** Mod id. Must match {@code mod_id} in gradle.properties and {@code modId} in mods.toml. */
    public static final String MODID = "bsp_region_guard";
    public static final Logger LOGGER = LogUtils.getLogger();

    public BSPRegionGuard(FMLJavaModLoadingContext context) {
        context.registerConfig(ModConfig.Type.SERVER, RegionGuardConfig.SPEC);
        context.registerConfig(ModConfig.Type.COMMON, NetworkConfig.SPEC, NetworkConfig.FILE); // D126: never sent to players
        context.registerConfig(ModConfig.Type.CLIENT, RegionGuardClientConfig.SPEC);
        Flags.init();
        com.mrgregles.bsp_region_guard.protection.TotemRule.init();
        com.mrgregles.bsp_region_guard.registry.ModBlocks.register(context.getModEventBus()); // E3: the Arena Viewer (its item joins ModItems.ITEMS)
        ModItems.register(context.getModEventBus());
        com.mrgregles.bsp_region_guard.registry.ModMenus.register(context.getModEventBus()); // X4: the Extraction Chest screen (11A)
        com.mrgregles.bsp_region_guard.network.RegionNetwork.register();
        context.getModEventBus().addListener((net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent e) ->
                e.enqueueWork(com.mrgregles.bsp_region_guard.arena.ArenaChunks::registerValidation)); // D296

        MinecraftForge.EVENT_BUS.addListener(RegionCommands::onRegister);
        MinecraftForge.EVENT_BUS.addListener((net.minecraftforge.event.RegisterCommandsEvent e) -> com.mrgregles.bsp_region_guard.command.ClaimCommands.register(e.getDispatcher()));
        MinecraftForge.EVENT_BUS.addListener(WandHandler::onLeftClick);
        MinecraftForge.EVENT_BUS.addListener(WandHandler::onLogout);
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.network.RegionSync::onLogin);
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.network.RegionSync::onServerTick);
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.claim.PendingCoins::onLogin);
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.network.PlotBoughtPacket::onPurchased);
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.network.RegionSync::onChangedDimension);
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.network.RegionSync::onRespawn);
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.region.RegionChanges::onServerTick);
        MinecraftForge.EVENT_BUS.addListener((net.minecraftforge.event.server.ServerStoppedEvent e) -> com.mrgregles.bsp_region_guard.region.RegionChanges.clear());
        com.mrgregles.bsp_region_guard.region.RegionStore.setChangeListener(store -> {
            com.mrgregles.bsp_region_guard.network.RegionSync.broadcast(store);
            var mirror = com.mrgregles.bsp_region_guard.storage.RegionMirror.active();
            if (mirror != null) {
                mirror.onStoreChanged(store);
            }
        });
        MinecraftForge.EVENT_BUS.addListener((net.minecraftforge.event.server.ServerAboutToStartEvent e) -> {
            NetworkConfig.moveFromServerConfig(); // D128: before shared storage connects, so it connects with the moved values
            com.mrgregles.bsp_region_guard.storage.RegionMirror.start(e.getServer());
        });
        MinecraftForge.EVENT_BUS.addListener((net.minecraftforge.event.level.LevelEvent.Load e) -> {
            var mirror = com.mrgregles.bsp_region_guard.storage.RegionMirror.active();
            if (mirror != null && e.getLevel() instanceof net.minecraft.server.level.ServerLevel level) {
                mirror.reconcile(level);
            }
        });
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.mine.Mines::onServerTick);
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.mine.Mines::onLoggedIn);
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.arena.Arenas::onServerTick);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOW, com.mrgregles.bsp_region_guard.arena.Arenas::onLoggedIn); // after MovementTracker.onLogin
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.arena.Arenas::onLoggedOut); // D242: fighters who log out of a battle
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.arena.Arenas::onServerStarted);
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.arena.Arenas::onServerStopping);
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.arena.ArenaTerrain::onServerTick);
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.arena.ArenaSky::onServerTick); // E2
        // E3: watch mode (put back on logout before saving, and at login after a crash, D299), viewers and viewing signs
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.arena.ArenaWatch::onServerTick);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGHEST, com.mrgregles.bsp_region_guard.arena.ArenaWatch::onLoggedOut);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGHEST, com.mrgregles.bsp_region_guard.arena.ArenaWatch::onLoggedIn);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGHEST, com.mrgregles.bsp_region_guard.arena.ArenaWatch::onDeath);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGHEST, com.mrgregles.bsp_region_guard.arena.ArenaWatch::onAttack);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGHEST, com.mrgregles.bsp_region_guard.arena.ArenaWatch::onInteract);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGH, com.mrgregles.bsp_region_guard.arena.ArenaWatch::onServerStopping);
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.arena.ArenaViewers::onPlace);
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.arena.ArenaViewers::onBreak);
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.arena.ArenaViewers::onRightClickBlock);
        // E6 part 2: arena guards keep to their posts; any left over from an ended battle go as they load
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.arena.ArenaGuards::onServerTick);
        // extraction mode, X1: raids
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.arena.Raids::onServerTick);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGHEST, com.mrgregles.bsp_region_guard.arena.Raids::onLoggedOut); // before BSP-InventorySync saves (LOWEST)
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.arena.Raids::onLoggedIn);
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.arena.Raids::onRespawn);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGH, com.mrgregles.bsp_region_guard.arena.Raids::onRightClickBlock);
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.arena.Raids::onEntityJoin);
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.arena.RaidGates::onPlace); // X2: admins place gates and stashes
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.arena.RaidGates::onBreak);
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.arena.ArenaGuards::onEntityJoin);
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.arena.ArenaGuards::onConversion);
        // E4: Insurance Stands, and the copies a death with cover gives back at the respawn
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.arena.ArenaInsurance::onPlace);
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.arena.ArenaInsurance::onBreak);
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.arena.ArenaInsurance::onRespawn);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGH, com.mrgregles.bsp_region_guard.arena.ArenaInsurance::onDrops); // before graves take the drops
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.claim.PendingCoins::onLogout);
        com.mrgregles.bsp_region_guard.claim.PendingCoins.registerRestoreListener(); // audit: after BSP-InventorySync's restore
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.arena.ArenaInsurance::onLoggedIn);
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.arena.ArenaInsurance::onLoggedOut);
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.arena.ArenaSky::onLoggedIn);
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.arena.ArenaSky::onChangedDimension);
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.arena.ArenaTerrain::onServerStopping);
        MinecraftForge.EVENT_BUS.addListener((net.minecraftforge.event.server.ServerStartingEvent e) -> com.mrgregles.bsp_region_guard.arena.ArenaProfiles.reload());
        MinecraftForge.EVENT_BUS.addListener((net.minecraftforge.event.server.ServerStartingEvent e) -> com.mrgregles.bsp_region_guard.arena.ArenaLoot.reload()); // E6: the loot tier file, read fresh
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.trigger.Triggers::onEnter);
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.trigger.Triggers::onLeave);
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.trigger.Triggers::onServerTick);
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.trigger.Triggers::onServerStopping);
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.protection.WorldBorders::onServerStarted);
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.protection.EdgeLinks::onServerTick);
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.claim.MapTiles::onServerTick);
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.claim.PlotBlocks::onServerTick);
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.protection.EdgeLinks::onRemoteMessage);
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.arena.ArenaPodium::onRemoteMessage); // D281
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.arena.ArenaSchedule::onRemoteMessage); // D474, D477
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.arena.ArenaSchedule::onServerTick); // D470
        MinecraftForge.EVENT_BUS.addListener(com.mrgregles.bsp_region_guard.arena.ArenaSchedule::onRegionChanged); // audit: renames and removals reach /arenas
        // PR16: BSP-Core's player reset, by class name (the BSP-Core jar built against may predate the event)
        MinecraftForge.EVENT_BUS.addListener((net.minecraftforge.event.server.ServerStartingEvent e) ->
                BspCore.listenForPlayerReset(BspCore.PLAYER_RESET_FORGOTTEN, com.mrgregles.bsp_region_guard.claim.PlayerForget::onForgotten));
        // SR11: BSP-Core's season reset, by class name; isSeasonReset/isOrigin read by reflection (missing: false)
        MinecraftForge.EVENT_BUS.addListener((net.minecraftforge.event.server.ServerStartingEvent e) ->
                BspCore.listenForSeasonEnd(BspCore.SEASON_ENDED, com.mrgregles.bsp_region_guard.claim.SeasonForget::onSeasonEnded));
        MinecraftForge.EVENT_BUS.addListener(this::onServerStarted);
        MinecraftForge.EVENT_BUS.addListener(this::onServerStopped);
        registerProtection(MinecraftForge.EVENT_BUS);
    }

    /** Every enforcement listener. HIGH priority so a refusal comes before other mods act on the event. */
    public static void registerProtection(IEventBus bus) {
        bus.addListener(EventPriority.HIGH, BlockProtection::onBreak);
        bus.addListener(EventPriority.HIGH, BlockProtection::onPlace);
        bus.addListener(EventPriority.HIGH, BlockProtection::onRightClickBlock);
        bus.addListener(EventPriority.HIGH, BlockProtection::onRightClickItem);
        bus.addListener(EventPriority.HIGH, BlockProtection::onToolModification);
        bus.addListener(EventPriority.HIGH, BlockProtection::onFillBucket);
        bus.addListener(EventPriority.HIGH, BlockProtection::onBonemeal);
        bus.addListener(EventPriority.HIGH, BlockProtection::onTrample);

        bus.addListener(EventPriority.HIGH, EntityProtection::onLivingAttack);
        bus.addListener(EventPriority.HIGH, EntityProtection::onAttackEntity);
        bus.addListener(EventPriority.HIGH, EntityProtection::onEntityInteract);
        bus.addListener(EventPriority.HIGH, EntityProtection::onMount);
        bus.addListener(EventPriority.HIGH, EntityProtection::onSleep);
        bus.addListener(EventPriority.HIGH, EntityProtection::onProjectileImpact);
        bus.addListener(EventPriority.HIGH, EntityProtection::onEnderPearl);
        bus.addListener(EventPriority.HIGH, EntityProtection::onChorusFruit);
        bus.addListener(EventPriority.HIGH, com.mrgregles.bsp_region_guard.protection.WorldBorders::onTeleport); // every teleport event, Travel Anchors' included (B27)
        bus.addListener(EventPriority.HIGH, com.mrgregles.bsp_region_guard.arena.Arenas::onTeleport); // D238: no pearls or other teleports into or out of a battle
        bus.addListener(EventPriority.HIGH, EntityProtection::onItemToss);
        bus.addListener(EventPriority.HIGH, EntityProtection::onItemPickup);
        bus.addListener(EventPriority.HIGH, EntityProtection::onExperienceDrop);
        bus.addListener(EventPriority.HIGH, EntityProtection::onLivingHeal);

        bus.addListener(EventPriority.HIGH, WorldProtection::onExplosionStart);
        bus.addListener(EventPriority.HIGH, WorldProtection::onExplosionDetonate);
        bus.addListener(EventPriority.HIGH, WorldProtection::onMobGriefing);
        bus.addListener(EventPriority.HIGH, WorldProtection::onDestroyBlock);
        bus.addListener(EventPriority.HIGH, WorldProtection::onFinalizeSpawn);
        bus.addListener(EventPriority.HIGH, WorldProtection::onEntityJoin);
        bus.addListener(EventPriority.HIGH, WorldProtection::onCropGrow);
        bus.addListener(EventPriority.HIGH, WorldProtection::onSaplingGrow);
        bus.addListener(EventPriority.HIGH, WorldProtection::onPiston);

        bus.addListener(EventPriority.HIGH, ChatProtection::onCommand);
        bus.addListener(EventPriority.HIGH, ChatProtection::onChat);

        bus.addListener(MovementTracker::onPlayerTick);
        bus.addListener(MovementTracker::onLogin);
        bus.addListener(MovementTracker::onLogout);
        bus.addListener(MovementTracker::onDeath);
        bus.addListener(MovementTracker::onRespawn);
    }

    private void onServerStarted(ServerStartedEvent event) {
        LOGGER.info("BSP Region Guard ready. LuckPerms: {}. BSP-Teleport: {}.",
                LuckPermsBridge.isPresent() ? "found" : "not found",
                BspTeleport.isPresent() ? "found" : "not found");
    }

    private void onServerStopped(ServerStoppedEvent event) {
        com.mrgregles.bsp_region_guard.selection.Selections.clearAll();
        MovementTracker.clearAll();
        com.mrgregles.bsp_region_guard.mine.Mines.clearAll();
        com.mrgregles.bsp_region_guard.storage.RegionMirror.stop();
        com.mrgregles.bsp_region_guard.trigger.Triggers.clearAll();
        com.mrgregles.bsp_region_guard.arena.ArenaInsurance.clearAll();
        com.mrgregles.bsp_region_guard.arena.ArenaGuards.clearAll();
        LuckPermsBridge.reset();
    }
}
