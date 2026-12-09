package com.mrgregles.bsp_region_guard.selection;

import com.mrgregles.bsp_region_guard.region.RegionShape;
import net.minecraft.server.level.ServerPlayer;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Server-side selections per player. Not saved: a restart clears them. */
public final class Selections {
    private static final Map<UUID, Selection> SELECTIONS = new HashMap<>();

    private Selections() {
    }

    public static Selection of(ServerPlayer player) {
        return SELECTIONS.computeIfAbsent(player.getUUID(), k -> new Selection());
    }

    /** Sends the player's selection to their client so it can be drawn. Call after every change. */
    public static void sync(ServerPlayer player) {
        Selection sel = of(player);
        com.mrgregles.bsp_region_guard.network.RegionNetwork.sendTo(player,
                new com.mrgregles.bsp_region_guard.network.SelectionPacket(sel.dimension() == null ? null : sel.dimension().location(), sel.pos1(), sel.pos2(),
                        sel.shape().key(), sel.cuboid()));
    }

    /**
     * The selection for claims, which are always boxes: a wand on CIRCLE or HEXAGON is put back on BOX first, so the
     * clicks are read as corners again (audit 2026-12-06). Null until both are set.
     */
    @org.jetbrains.annotations.Nullable
    public static com.mrgregles.bsp_region_guard.api.Cuboid boxForClaims(ServerPlayer player) {
        Selection sel = of(player);
        if (sel.shape() != RegionShape.BOX) {
            sel.setShape(RegionShape.BOX);
            sync(player);
        }
        return sel.cuboid();
    }

    /** Only admins draw circles and hexagons (D210); anyone else is put back on boxes. */
    public static void keepShapeAllowed(ServerPlayer player) {
        Selection sel = of(player);
        if (sel.shape() != RegionShape.BOX && !com.mrgregles.bsp_region_guard.network.RegionSync.mayEdit(player)) {
            sel.setShape(RegionShape.BOX);
        }
    }

    /**
     * Shift + scroll with the wand (D210): the next shape for an admin, shown on the action bar. Players using the
     * wand as the plot tool always draw boxes and are told so.
     */
    public static void cycleShape(ServerPlayer player, boolean up) {
        Selection sel = of(player);
        if (!com.mrgregles.bsp_region_guard.network.RegionSync.mayEdit(player)) {
            sel.setShape(RegionShape.BOX);
            player.displayClientMessage(net.minecraft.network.chat.Component.literal("The plot tool draws boxes."), true);
            return;
        }
        RegionShape next = sel.shape().next(up);
        sel.setShape(next);
        String how = switch (next) {
            case BOX -> "BOX: click two corners.";
            case CIRCLE -> "CIRCLE (arenas): click the centre, then the edge.";
            case HEXAGON -> "HEXAGON (arenas): click the centre, then a corner.";
        };
        player.displayClientMessage(net.minecraft.network.chat.Component.literal("Wand shape: " + how), true);
        sync(player);
    }

    public static void forget(UUID player) {
        SELECTIONS.remove(player);
    }

    public static void clearAll() {
        SELECTIONS.clear();
    }
}
