package com.mrgregles.bsp_region_guard.arena;

import com.mrgregles.bsp_region_guard.block.RaidBlocks;
import com.mrgregles.bsp_region_guard.command.RegionEdits;
import com.mrgregles.bsp_region_guard.compat.BspCore;
import com.mrgregles.bsp_region_guard.network.RaidGatePacket;
import com.mrgregles.bsp_region_guard.network.RaidScreenActionPacket;
import com.mrgregles.bsp_region_guard.network.RegionNetwork;
import com.mrgregles.bsp_region_guard.network.RegionSync;
import com.mrgregles.bsp_region_guard.region.Region;
import com.mrgregles.bsp_region_guard.region.RegionStore;
import com.mrgregles.bsp_region_guard.registry.ModItems;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.level.BlockEvent;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * Extraction mode: what the raid blocks do when used. The Raid Gate (look 9C) is linked to an extraction arena with the
 * Region Wand; for players it opens its screen (18A, X4: the raid, their gear, SIGN UP). The Stash opens the stash screen
 * (12C, {@link RaidStash}). Extraction Chests and secret doors are {@link Extraction}'s (X3). Admins place and break gates
 * and stashes, never inside an arena.
 */
public final class RaidGates {
    private RaidGates() {
    }

    /** How near the gate or stash a player must stand for its screen to act (D448, D450). */
    public static final double REACH = 8;

    /** A right-click on a Raid Gate: admins with the wand link it; everyone else gets its screen (18A, X4). */
    public static void useGate(ServerPlayer player, ServerLevel level, BlockPos controller) {
        if (!(level.getBlockEntity(controller) instanceof RaidBlocks.Gate gate)) {
            return;
        }
        if (RegionSync.mayEdit(player) && player.getMainHandItem().is(ModItems.REGION_WAND.get())) {
            player.displayClientMessage(Component.literal(link(level, gate).message()), false);
            return;
        }
        Region r = arenaOf(level, gate);
        if (r == null) {
            player.displayClientMessage(Component.literal(gate.arena().isEmpty() ? "This Raid Gate isn't linked to an arena yet." : "This gate's arena is gone or isn't an extraction arena."), true);
            return;
        }
        RegionNetwork.sendTo(player, gatePacket(player, controller, r, true, "", true));
    }

    @Nullable
    private static Region arenaOf(ServerLevel level, RaidBlocks.Gate gate) {
        Region r = gate.arena().isEmpty() ? null : RegionStore.get(level).get(gate.arena());
        return r != null && Raids.isExtraction(r) ? r : null;
    }

    /** What the gate's screen shows this player now (18A, D417). Public for tests. */
    public static RaidGatePacket gatePacket(ServerPlayer player, BlockPos gate, Region r, boolean open, String answer, boolean ok) {
        MinecraftServer server = player.server;
        String state = Arenas.running(r) ? "running" : Raids.secondsToStart(server, r) >= 0 ? "starting" : "open";
        int startsIn = state.equals("starting") ? Raids.secondsToStart(server, r) : state.equals("open") ? Raids.secondsToAutoStart(server, r) : -1;
        String key = Arenas.key(r.dimension(), r.id()), mine = Raids.signedUpFor(player.getUUID());
        String elsewhere = mine == null || mine.equals(key) ? "" : mine.substring(mine.indexOf('|') + 1);
        BspCore.RaidGear gear = BspCore.waitingRaidGear(player);
        List<ItemStack> items = new ArrayList<>();
        for (ItemStack s : gear.items()) {
            items.add(s.copy());
        }
        String text = answer.length() > 500 ? answer.substring(0, 497) + "..." : answer;
        return new RaidGatePacket(open, gate, cap(r.name(), 128), state, startsIn, state.equals("running") ? Arenas.secondsLeft(server, r) : -1,
                Raids.signups(r).size(), Raids.min(r), Raids.max(r), Arenas.length(r), key.equals(mine), cap(elsewhere, 128), cap(gear.kitName(), 64), items,
                cap(gear.packName(), 64), gear.packSlots() > 0 ? Raids.allowance(gear.packSlots()) : 0, Raids.baseSlots(),
                RaidStore.stashSize(server, player.getUUID()), text, ok);
    }

    private static String cap(String s, int max) {
        return s.length() > max ? s.substring(0, max) : s;
    }

    /**
     * SIGN UP, CANCEL or a refresh from the gate's screen. The player must stand near a gate linked to an extraction
     * arena; the screen gets the new state with the answer. Public for tests: returns the result (null when refused unseen).
     */
    @Nullable
    public static RegionEdits.Result gateAction(ServerPlayer player, BlockPos gate, String action) {
        ServerLevel level = player.serverLevel();
        if (!level.isLoaded(gate) || !(level.getBlockEntity(gate) instanceof RaidBlocks.Gate g)
                || player.distanceToSqr(gate.getX() + 1.0, gate.getY() + 1.0, gate.getZ() + 1.0) > REACH * REACH) {
            return null;
        }
        Region r = arenaOf(level, g);
        if (r == null) {
            player.closeContainer();
            return null;
        }
        RegionEdits.Result res = switch (action) {
            case RaidScreenActionPacket.SIGNUP -> Raids.signUp(player, r);
            case RaidScreenActionPacket.CANCEL -> Raids.cancel(player.getUUID());
            default -> new RegionEdits.Result(true, "");
        };
        RegionNetwork.sendTo(player, gatePacket(player, gate, r, false, res.message(), res.ok()));
        return res;
    }

    /** Links the gate to the nearest extraction arena of its world, then the next on each click. */
    public static RegionEdits.Result link(ServerLevel level, RaidBlocks.Gate gate) {
        List<Region> arenas = new ArrayList<>();
        for (Region r : ArenaViewers.arenasByDistance(level, gate.getBlockPos())) {
            if (Raids.isExtraction(r)) {
                arenas.add(r);
            }
        }
        if (arenas.isEmpty()) {
            return new RegionEdits.Result(false, "No extraction arenas in this world yet. Switch one: /rg arena mode <arena> extraction.");
        }
        Region next = ArenaViewers.nextArena(arenas, gate.arena());
        gate.setArena(next.id());
        return new RegionEdits.Result(true, "Raid Gate linked to " + next.name() + "." + (arenas.size() > 1 ? " Right-click again with the wand for the next arena." : ""));
    }

    /** Nothing is kept on the arena's side for gates yet. */
    public static void unlinkGate(ServerLevel level, BlockPos pos, String arenaId) {
    }

    /** A right-click on a Stash: its screen (12C, X4). */
    public static void useStash(ServerPlayer player, BlockPos controller) {
        RaidStash.open(player, controller);
    }

    /** An Extraction Chest: its screen (11A) while it is open in the raiders' raid. */
    public static void useChest(ServerPlayer player, ServerLevel level, BlockPos pos) {
        Extraction.openChest(player, level, pos); // X3
    }

    /** A secret door: opens with this arena's Raid Key (D410). */
    public static void useDoor(ServerPlayer player, ServerLevel level, BlockPos controller) {
        Extraction.useDoor(player, level, controller); // X3
    }

    /** Only admins place a Raid Gate or a Stash, never inside an arena. */
    public static void onPlace(BlockEvent.EntityPlaceEvent event) {
        boolean gate = event.getPlacedBlock().getBlock() instanceof RaidBlocks.RaidGate, stash = event.getPlacedBlock().getBlock() instanceof RaidBlocks.Stash;
        if (!gate && !stash || !(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        String name = gate ? "Raid Gates" : "Stashes";
        String why = null;
        if (!(event.getEntity() instanceof ServerPlayer sp) || !RegionSync.mayEdit(sp)) {
            why = "Only admins place " + name + ".";
        } else {
            Region in = ArenaViewers.arenaAt(level, event.getPos());
            if (in != null) {
                why = name + " stand outside arenas, and this is inside " + in.name() + ".";
            }
        }
        if (why != null) {
            event.setCanceled(true);
            if (event.getEntity() instanceof Player p) {
                p.displayClientMessage(Component.literal(why), true);
            }
        } else if (gate && event.getEntity() instanceof Player p) {
            p.displayClientMessage(Component.literal("Link it to an extraction arena: right-click it with the Region Wand."), true);
        }
    }

    public static void onBreak(BlockEvent.BreakEvent event) {
        boolean ours = event.getState().getBlock() instanceof RaidBlocks.RaidGate || event.getState().getBlock() instanceof RaidBlocks.Stash;
        if (ours && (!(event.getPlayer() instanceof ServerPlayer sp) || !RegionSync.mayEdit(sp))) {
            event.setCanceled(true);
            event.getPlayer().displayClientMessage(Component.literal("Only admins break this."), true);
        }
    }
}
