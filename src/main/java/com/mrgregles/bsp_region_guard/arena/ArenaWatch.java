package com.mrgregles.bsp_region_guard.arena;

import com.mrgregles.bsp_region_guard.BSPRegionGuard;
import com.mrgregles.bsp_region_guard.command.RegionEdits;
import com.mrgregles.bsp_region_guard.flag.FlagLocation;
import com.mrgregles.bsp_region_guard.network.ArenaMapPacket;
import com.mrgregles.bsp_region_guard.network.RegionNetwork;
import com.mrgregles.bsp_region_guard.network.WatchStatePacket;
import com.mrgregles.bsp_region_guard.protection.MovementTracker;
import com.mrgregles.bsp_region_guard.region.Region;
import com.mrgregles.bsp_region_guard.region.RegionStore;
import com.mrgregles.bsp_region_guard.region.RegionType;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Watch mode (D285, D299 to D306): a player watching through an arena camera is put in spectator mode at the camera,
 * looking its way, and held there (they may turn their head, not move). Left and right click switch cameras, M opens
 * the map, sneak or Esc leaves; leaving puts back their spot, game mode, health, food, air and fire. What they had is
 * also kept in their saved player data, so a crash puts them back on their next login (D299).
 */
public final class ArenaWatch {
    /** The player data key holding what a watcher had before watching. */
    public static final String SAVED = "bsp_region_guard_watching";
    /** How far a watcher may drift from the camera before they are put back on it. */
    private static final double HOLD = 0.25;

    public static final class Watching {
        ResourceKey<Level> dimension;
        String arena;
        int camera;
        final CompoundTag saved;
        int lastSent = -1;

        Watching(ResourceKey<Level> dimension, String arena, int camera, CompoundTag saved) {
            this.dimension = dimension;
            this.arena = arena;
            this.camera = camera;
            this.saved = saved;
        }

        public String arena() {
            return arena;
        }

        public ResourceKey<Level> dimension() {
            return dimension;
        }

        public int camera() {
            return camera;
        }
    }

    private static final Map<UUID, Watching> WATCHING = new HashMap<>();
    /** The arena whose map each player has open, for the terrain tiles they may ask for (dimension and id). */
    private static final Map<UUID, Map.Entry<ResourceKey<Level>, String>> MAP_OPEN = new HashMap<>();

    private ArenaWatch() {
    }

    @Nullable
    public static Watching watching(ServerPlayer player) {
        return WATCHING.get(player.getUUID());
    }

    public static boolean isWatching(ServerPlayer player) {
        return WATCHING.containsKey(player.getUUID());
    }

    /** The players watching an arena (for the battle's titles and count, D300). */
    public static List<ServerPlayer> watchersOf(MinecraftServer server, Region r) {
        if (WATCHING.isEmpty()) {
            return List.of();
        }
        List<ServerPlayer> out = new ArrayList<>();
        for (Map.Entry<UUID, Watching> e : WATCHING.entrySet()) {
            if (e.getValue().dimension.equals(r.dimension()) && e.getValue().arena.equals(r.id())) {
                ServerPlayer p = Arenas.online(server, e.getKey());
                if (p != null) {
                    out.add(p);
                }
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ the map

    /** Sends the arena's map to the player (D285); their screen opens on it. */
    public static void openMap(ServerPlayer player, Region r) {
        MAP_OPEN.put(player.getUUID(), Map.entry(r.dimension(), r.id()));
        Watching w = watching(player);
        int at = w != null && w.dimension.equals(r.dimension()) && w.arena.equals(r.id()) ? w.camera : -1;
        RegionNetwork.sendTo(player, ArenaMapPacket.of(player.server, r, at));
    }

    /** The map was closed without watching: the player no longer needs its terrain tiles. */
    public static void mapClosed(ServerPlayer player) {
        if (!isWatching(player)) {
            MAP_OPEN.remove(player.getUUID());
        }
    }

    /** Whether a player who is no admin may ask for a terrain tile: only around the arena whose map they have open. */
    public static boolean mayMapChunk(ServerPlayer player, ResourceKey<Level> dimension, long chunk) {
        Map.Entry<ResourceKey<Level>, String> open = MAP_OPEN.get(player.getUUID());
        if (open == null || !open.getKey().equals(dimension)) {
            return false;
        }
        ServerLevel level = player.server.getLevel(dimension);
        Region r = level == null ? null : RegionStore.get(level).get(open.getValue());
        if (r == null || !r.hasCorners()) {
            return false;
        }
        ChunkPos c = new ChunkPos(chunk);
        int pad = ArenaCameras.REACH;
        var b = r.bounds();
        return c.getMaxBlockX() >= b.minX() - pad && c.getMinBlockX() <= b.maxX() + pad && c.getMaxBlockZ() >= b.minZ() - pad && c.getMinBlockZ() <= b.maxZ() + pad;
    }

    // ------------------------------------------------------------------ watching

    /** Why this player can't watch now, or null. A fighter still in a running battle never watches. */
    @Nullable
    public static String refusal(ServerPlayer player) {
        if (player.isDeadOrDying()) {
            return "You can't watch while dead.";
        }
        for (Arenas.Battle b : Arenas.battles()) {
            if (b.fighting(player.getUUID())) {
                return "You're fighting a battle. Watch when it's over.";
            }
        }
        return null;
    }

    /** Watches camera {@code index} of {@code r}; a player already watching moves to that camera. */
    public static RegionEdits.Result watch(ServerPlayer player, Region r, int index) {
        if (r.type() != RegionType.ARENA) {
            return new RegionEdits.Result(false, ArenaViewers.GONE);
        }
        List<ArenaCameras.Camera> cams = ArenaCameras.list(r);
        if (cams.isEmpty()) {
            return new RegionEdits.Result(false, r.name() + " has no cameras yet.");
        }
        if (index < 0 || index >= cams.size()) {
            return new RegionEdits.Result(false, r.name() + " has no camera " + (index + 1) + ".");
        }
        String why = refusal(player);
        if (why != null) {
            return new RegionEdits.Result(false, why);
        }
        ArenaCameras.Camera cam = cams.get(index);
        ServerLevel dest = player.server.getLevel(cam.spot().dimension());
        if (dest == null) {
            return new RegionEdits.Result(false, "That camera's world isn't on this server.");
        }
        Watching w = watching(player);
        if (w == null) {
            CompoundTag saved = save(player);
            player.getPersistentData().put(SAVED, saved); // D299: a crash puts them back on their next login
            w = new Watching(r.dimension(), r.id(), index, saved);
            WATCHING.put(player.getUUID(), w);
            player.stopRiding();
            player.setGameMode(GameType.SPECTATOR);
        }
        w.dimension = r.dimension(); // an admin's /rg arena watch may switch to an arena in another world
        w.arena = r.id();
        w.camera = index;
        FlagLocation s = cam.spot();
        player.teleportTo(dest, s.x(), s.y(), s.z(), s.yaw(), s.pitch());
        w.lastSent = -1;
        sendState(player, w, r);
        return new RegionEdits.Result(true, "");
    }

    /** Left and right click: the previous or next camera, round and round. */
    public static void step(ServerPlayer player, int by) {
        Watching w = watching(player);
        Region r = w == null ? null : arenaOf(player.server, w);
        if (r == null) {
            return;
        }
        int n = ArenaCameras.list(r).size();
        if (n > 0) {
            watch(player, r, Math.floorMod(w.camera + by, n));
        }
    }

    /** Sneak, Esc or LEAVE: back where they were, as they were. */
    public static void leave(ServerPlayer player) {
        Watching w = WATCHING.remove(player.getUUID());
        if (w != null) {
            restore(player, w.saved);
            RegionNetwork.sendTo(player, WatchStatePacket.NONE);
        }
    }

    @Nullable
    private static Region arenaOf(MinecraftServer server, Watching w) {
        ServerLevel level = server.getLevel(w.dimension);
        Region r = level == null ? null : RegionStore.get(level).get(w.arena);
        return r != null && r.type() == RegionType.ARENA ? r : null;
    }

    private static CompoundTag save(ServerPlayer p) {
        CompoundTag t = new CompoundTag();
        t.put("spot", FlagLocation.of(p.serverLevel(), p.getX(), p.getY(), p.getZ(), p.getYRot(), p.getXRot()).save());
        t.putString("mode", p.gameMode.getGameModeForPlayer().getName());
        t.putFloat("health", p.getHealth());
        t.putInt("food", p.getFoodData().getFoodLevel());
        t.putFloat("saturation", p.getFoodData().getSaturationLevel());
        t.putInt("air", p.getAirSupply());
        t.putInt("fire", p.getRemainingFireTicks());
        t.putFloat("fall", p.fallDistance); // audit: leaving doesn't wipe a fall in progress
        return t;
    }

    /** Puts back what a watcher had (spot, game mode, health, food, air, fire) and forgets it. */
    private static void restore(ServerPlayer p, CompoundTag t) {
        p.getPersistentData().remove(SAVED);
        try {
            FlagLocation spot = FlagLocation.load(t.getCompound("spot"));
            ServerLevel level = p.server.getLevel(spot.dimension());
            if (level == null) {
                level = p.server.overworld();
            }
            p.setGameMode(GameType.byName(t.getString("mode"), GameType.SURVIVAL));
            p.teleportTo(level, spot.x(), spot.y(), spot.z(), spot.yaw(), spot.pitch());
            p.setHealth(Math.max(1f, t.getFloat("health")));
            p.getFoodData().setFoodLevel(t.getInt("food"));
            p.getFoodData().setSaturation(t.getFloat("saturation"));
            p.setAirSupply(t.getInt("air"));
            p.setRemainingFireTicks(t.getInt("fire"));
            p.fallDistance = t.getFloat("fall");
        } catch (RuntimeException e) {
            BSPRegionGuard.LOGGER.warn("Could not put {} back after watching an arena: {}", p.getGameProfile().getName(), e.toString());
            p.setGameMode(GameType.SURVIVAL);
        }
        MovementTracker.resetTracking(p);
        Arenas.moveOutOfBusyArena(p); // audit: back at the spot, but never into a battle they don't fight in, or a regrowing arena
    }

    /**
     * Whether a WATCH from this player's client counts (audit): they have this arena's map open, or already watch it,
     * or they are an admin. Anything else is a modified client.
     */
    public static boolean mayWatch(ServerPlayer player, Region r) {
        Map.Entry<ResourceKey<Level>, String> open = MAP_OPEN.get(player.getUUID());
        Watching w = watching(player);
        return open != null && open.getKey().equals(r.dimension()) && open.getValue().equals(r.id())
                || w != null && w.dimension.equals(r.dimension()) && w.arena.equals(r.id())
                || com.mrgregles.bsp_region_guard.network.RegionSync.mayEdit(player);
    }

    /** Watchers do nothing to the world (audit): no hits, no entity or block use. A spectator teleport is undone by the next tick's pull back to the camera. */
    public static void onAttack(net.minecraftforge.event.entity.player.AttackEntityEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && isWatching(p)) {
            event.setCanceled(true);
        }
    }

    public static void onInteract(net.minecraftforge.event.entity.player.PlayerInteractEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && isWatching(p) && event.isCancelable()) {
            event.setCanceled(true);
        }
    }

    private static void sendState(ServerPlayer player, Watching w, Region r) {
        RegionNetwork.sendTo(player, WatchStatePacket.of(player.server, r, w.camera));
        w.lastSent = player.server.getTickCount();
    }

    /** A camera was deleted: its watchers move to the first camera, or leave when none is left. */
    public static void camerasChanged(MinecraftServer server, Region r, int deleted) {
        for (ServerPlayer p : watchersOf(server, r)) {
            Watching w = watching(p);
            int n = ArenaCameras.list(r).size();
            if (n == 0) {
                leave(p);
                p.displayClientMessage(Component.literal(r.name() + " has no cameras left."), true);
            } else if (w.camera == deleted) {
                watch(p, r, 0);
            } else if (w.camera > deleted) {
                w.camera--;
                sendState(p, w, r);
            }
        }
    }

    // ------------------------------------------------------------------ events

    /** Holds watchers on their camera, ends watching when the arena or camera is gone, and refreshes the line each second. */
    public static void tick(MinecraftServer server) {
        if (WATCHING.isEmpty()) {
            return;
        }
        for (Map.Entry<UUID, Watching> e : List.copyOf(WATCHING.entrySet())) {
            ServerPlayer p = Arenas.online(server, e.getKey());
            Watching w = e.getValue();
            if (p == null) {
                continue; // a logout puts them back
            }
            Region r = arenaOf(server, w);
            List<ArenaCameras.Camera> cams = r == null ? List.of() : ArenaCameras.list(r);
            if (r == null || cams.isEmpty() || w.camera >= cams.size() || p.isShiftKeyDown() || !p.isSpectator()) {
                boolean gone = r == null;
                leave(p);
                if (gone) {
                    p.displayClientMessage(Component.literal(ArenaViewers.GONE), true);
                }
                continue;
            }
            FlagLocation s = cams.get(w.camera).spot();
            if (!p.serverLevel().dimension().equals(s.dimension()) || p.distanceToSqr(s.x(), s.y(), s.z()) > HOLD * HOLD) {
                ServerLevel dest = server.getLevel(s.dimension());
                if (dest != null) {
                    p.teleportTo(dest, s.x(), s.y(), s.z(), p.getYRot(), p.getXRot()); // held on the camera; the head stays free
                }
            }
            if (server.getTickCount() - w.lastSent >= 20) {
                sendState(p, w, r);
            }
        }
    }

    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            tick(event.getServer());
        }
    }

    /** Logging out while watching puts the player back first, so that is what is saved (D299). */
    public static void onLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            MAP_OPEN.remove(p.getUUID());
            leave(p);
        }
    }

    /** After a crash: a player who logs in with a watch still saved is put back (D299). */
    public static void onLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && !isWatching(p) && p.getPersistentData().contains(SAVED)) {
            BSPRegionGuard.LOGGER.info("{} was watching an arena when the server went down; putting them back", p.getGameProfile().getName());
            restore(p, p.getPersistentData().getCompound(SAVED));
        }
    }

    /** A watcher killed by a command: they respawn as normal, in their own game mode. */
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            Watching w = WATCHING.remove(p.getUUID());
            if (w != null) {
                p.getPersistentData().remove(SAVED);
                p.setGameMode(GameType.byName(w.saved.getString("mode"), GameType.SURVIVAL));
                try { // audit: the death happens where they were, not at the camera (their drops never land in the arena)
                    FlagLocation spot = FlagLocation.load(w.saved.getCompound("spot"));
                    ServerLevel level = p.server.getLevel(spot.dimension());
                    if (level != null) {
                        p.teleportTo(level, spot.x(), spot.y(), spot.z(), spot.yaw(), spot.pitch());
                    }
                } catch (RuntimeException ignored) {
                    // they die at the camera
                }
                RegionNetwork.sendTo(p, WatchStatePacket.NONE);
            }
        }
    }

    /** A server stop puts every watcher back. */
    public static void onServerStopping(net.minecraftforge.event.server.ServerStoppingEvent event) {
        for (UUID id : List.copyOf(WATCHING.keySet())) {
            ServerPlayer p = Arenas.online(event.getServer(), id);
            if (p != null) {
                leave(p);
            }
        }
        WATCHING.clear();
        MAP_OPEN.clear();
    }

    /** For tests: forget everyone without putting anyone back. */
    public static void clearAll() {
        WATCHING.clear();
        MAP_OPEN.clear();
    }

    /** A renamed arena keeps its watchers. */
    public static void renamed(ResourceKey<Level> dimension, String oldId, String newId) {
        for (Watching w : WATCHING.values()) {
            if (w.dimension.equals(dimension) && w.arena.equals(oldId)) {
                w.arena = newId;
            }
        }
        MAP_OPEN.replaceAll((k, v) -> v.getKey().equals(dimension) && v.getValue().equals(oldId) ? Map.entry(dimension, newId) : v);
    }

    /** The world key from its name, or null. */
    @Nullable
    public static ResourceKey<Level> dimension(String name) {
        ResourceLocation id = ResourceLocation.tryParse(name);
        return id == null ? null : ResourceKey.create(Registries.DIMENSION, id);
    }
}
