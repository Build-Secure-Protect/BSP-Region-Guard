package com.mrgregles.bsp_region_guard.arena;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mrgregles.bsp_region_guard.BSPRegionGuard;
import com.mrgregles.bsp_region_guard.command.RegionEdits;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.TrappedChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The server's arena loot tiers (E6: D345, D346, D353, D357, D358): Common, Rare, Epic, Legendary and the top tier
 * (CHAMPION at first) for the arena-only items the owner adds later. One list for every arena, kept in
 * {@code config/bsp_region_guard/arena_loot_tiers.json} like the terrain profiles. Each tier has its loot tables (a
 * chest gets one of them at random), whether its chests are Lootr chests (each player their own loot) or shared (one
 * set of loot to fight over), and the scale its guards get (part 2).
 *
 * <p>Filling: a shared chest is filled at once, so no loot table is left for Lootr to turn it into a per-player chest
 * when its chunk loads; a Lootr tier's chest, barrel or trapped chest becomes Lootr's own block with the table set
 * (without Lootr, a vanilla container with the table, filled when first opened).
 */
public final class ArenaLoot {
    public static final String FILE = "arena_loot_tiers.json";
    public static final int MAX_TABLES = 8, MAX_NAME = 20;
    public static final double MIN_SCALE = 1, MAX_SCALE = 10;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    /** The tiers' keys in order, lowest first; keys never change, names may. */
    public static final List<String> KEYS = List.of("common", "rare", "epic", "legendary", "champion");

    /** A tier: its key, the name players and admins see, its colour, Lootr or shared, its loot tables and its guards' scale. */
    public record Tier(String key, String name, int colour, boolean lootr, List<String> tables, double guardScale) {
        JsonObject toJson() {
            JsonObject o = new JsonObject();
            o.addProperty("name", name);
            o.addProperty("colour", String.format(Locale.ROOT, "#%06X", colour & 0xFFFFFF));
            o.addProperty("chest", lootr ? "lootr" : "shared");
            JsonArray t = new JsonArray();
            tables.forEach(t::add);
            o.add("tables", t);
            o.addProperty("guardScale", guardScale);
            return o;
        }
    }

    @Nullable
    private static List<Tier> cache;

    private ArenaLoot() {
    }

    /** The tiers as they start (D358). */
    public static List<Tier> defaults() {
        return List.of(
                new Tier("common", "Common", 0x9AA3B5, true, List.of("minecraft:chests/simple_dungeon", "minecraft:chests/abandoned_mineshaft"), 1),
                new Tier("rare", "Rare", 0x19D3B0, true, List.of(apotheosis("chest_valuable", "minecraft:chests/desert_pyramid")), 1.5),
                new Tier("epic", "Epic", 0xB58CFF, false, List.of(apotheosis("spawner_brutal", "minecraft:chests/stronghold_corridor")), 2),
                new Tier("legendary", "Legendary", 0xFFD23A, false, List.of("bsp_region_guard:chests/arena_legendary"), 3),
                new Tier("champion", "Champion", 0xFF5A5A, false, List.of("bsp_region_guard:chests/arena_champion"), 4));
    }

    /** An Apotheosis chest table when Apotheosis is installed, else a vanilla one like it. */
    private static String apotheosis(String table, String otherwise) {
        return ModList.get() != null && ModList.get().isLoaded("apotheosis") ? "apotheosis:chests/" + table : otherwise;
    }

    public static Path file() {
        return FMLPaths.CONFIGDIR.get().resolve(BSPRegionGuard.MODID).resolve(FILE);
    }

    /** The five tiers, lowest first: from the file, any tier missing there as it starts. */
    public static synchronized List<Tier> tiers() {
        if (cache == null) {
            List<Tier> out = new ArrayList<>(defaults());
            Path f = file();
            if (Files.isRegularFile(f)) {
                try {
                    JsonObject o = GSON.fromJson(Files.readString(f, StandardCharsets.UTF_8), JsonObject.class);
                    for (int i = 0; i < out.size() && o != null; i++) {
                        Tier d = out.get(i);
                        try { // audit: one bad tier keeps its starting values, the others are read
                            if (o.has(d.key()) && o.get(d.key()).isJsonObject()) {
                                out.set(i, read(d, o.getAsJsonObject(d.key())));
                            }
                        } catch (RuntimeException e) {
                            readFailed = true;
                            BSPRegionGuard.LOGGER.warn("Arena loot tier {} in {} could not be read, using its starting values: {}", d.key(), f, e.toString());
                        }
                    }
                } catch (Exception e) {
                    readFailed = true;
                    BSPRegionGuard.LOGGER.warn("Arena loot tiers in {} could not be read, using the starting ones: {}", f, e.toString());
                }
            }
            cache = List.copyOf(out);
        }
        return cache;
    }

    private static Tier read(Tier d, JsonObject o) {
        String name = o.has("name") ? o.get("name").getAsString().trim() : d.name();
        int colour = d.colour();
        if (o.has("colour")) {
            try {
                colour = Integer.parseInt(o.get("colour").getAsString().replace("#", ""), 16);
            } catch (NumberFormatException ignored) {
                // keep the starting colour
            }
        }
        List<String> tables = new ArrayList<>();
        if (o.has("tables") && o.get("tables").isJsonArray()) {
            for (JsonElement e : o.getAsJsonArray("tables")) {
                if (tables.size() < MAX_TABLES && ResourceLocation.tryParse(e.getAsString()) != null) {
                    tables.add(e.getAsString());
                }
            }
        }
        double scale = o.has("guardScale") ? Math.max(MIN_SCALE, Math.min(MAX_SCALE, o.get("guardScale").getAsDouble())) : d.guardScale();
        return new Tier(d.key(), name.isEmpty() || name.length() > MAX_NAME ? d.name() : name, colour,
                o.has("chest") ? "lootr".equals(o.get("chest").getAsString()) : d.lootr(), List.copyOf(tables), scale);
    }

    /** The file had a part that could not be read: the first save keeps a copy of it beside, as {@code .bak} (audit). */
    private static boolean readFailed;

    private static synchronized boolean save(List<Tier> tiers) {
        JsonObject o = new JsonObject();
        tiers.forEach(t -> o.add(t.key(), t.toJson()));
        try {
            Files.createDirectories(file().getParent());
            if (readFailed && Files.isRegularFile(file())) {
                Files.copy(file(), file().resolveSibling(FILE + ".bak"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                BSPRegionGuard.LOGGER.warn("Arena loot tiers: the unreadable file was kept as {}.bak", FILE);
                readFailed = false;
            }
            Files.writeString(file(), GSON.toJson(o), StandardCharsets.UTF_8);
            cache = List.copyOf(tiers);
            return true;
        } catch (IOException e) {
            BSPRegionGuard.LOGGER.warn("Arena loot tiers could not be saved: {}", e.toString());
            return false;
        }
    }

    /** For tests and {@code /rg reload}: read the file again next time. */
    public static synchronized void reload() {
        cache = null;
        readFailed = false;
    }

    /** A tier by key (any capitals) or name; the lowest when unknown. */
    public static Tier tier(@Nullable String keyOrName) {
        List<Tier> all = tiers();
        if (keyOrName != null) {
            for (Tier t : all) {
                if (t.key().equalsIgnoreCase(keyOrName.trim()) || t.name().equalsIgnoreCase(keyOrName.trim())) {
                    return t;
                }
            }
        }
        return all.get(0);
    }

    // ------------------------------------------------------------------ edits (LOOT TIERS, 8B)

    private static RegionEdits.Result change(String key, java.util.function.UnaryOperator<Tier> how, String done) {
        List<Tier> all = new ArrayList<>(tiers());
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).key().equals(key)) {
                Tier t = how.apply(all.get(i));
                all.set(i, t);
                return save(all) ? new RegionEdits.Result(true, t.name() + ": " + done)
                        : new RegionEdits.Result(false, "The loot tiers could not be saved; see the server log.");
            }
        }
        return new RegionEdits.Result(false, "No loot tier " + key + ".");
    }

    /**
     * An edit from the LOOT TIERS page: {@code name <text>}, {@code chest lootr|shared}, {@code add <table>},
     * {@code remove <table>}, {@code scale <number>}.
     */
    public static RegionEdits.Result edit(String key, String what, String value) {
        String v = value.trim();
        switch (what) {
            case "name" -> {
                if (v.isEmpty() || v.length() > MAX_NAME || !v.chars().allMatch(c -> Character.isLetterOrDigit(c) || c == ' ' || c == '-' || c == '\'')) {
                    return new RegionEdits.Result(false, "A tier's name has 1 to " + MAX_NAME + " letters, digits, spaces or -.");
                }
                return change(key, t -> new Tier(t.key(), v, t.colour(), t.lootr(), t.tables(), t.guardScale()), "renamed.");
            }
            case "chest" -> {
                boolean lootr = v.equals("lootr");
                return change(key, t -> new Tier(t.key(), t.name(), t.colour(), lootr, t.tables(), t.guardScale()),
                        lootr ? "Lootr chests (each player their own loot)." : "shared chests (fought over).");
            }
            case "add" -> {
                ResourceLocation id = ResourceLocation.tryParse(v);
                if (id == null || !v.contains(":")) {
                    return new RegionEdits.Result(false, "A loot table id looks like minecraft:chests/simple_dungeon.");
                }
                Tier now = tier(key);
                if (now.tables().size() >= MAX_TABLES) {
                    return new RegionEdits.Result(false, "A tier has at most " + MAX_TABLES + " loot tables.");
                }
                if (now.tables().contains(v)) {
                    return new RegionEdits.Result(false, now.name() + " has " + v + " already.");
                }
                return change(key, t -> {
                    List<String> l = new ArrayList<>(t.tables());
                    l.add(v);
                    return new Tier(t.key(), t.name(), t.colour(), t.lootr(), List.copyOf(l), t.guardScale());
                }, v + " added.");
            }
            case "remove" -> {
                return change(key, t -> new Tier(t.key(), t.name(), t.colour(), t.lootr(), t.tables().stream().filter(x -> !x.equals(v)).toList(), t.guardScale()),
                        v + " removed.");
            }
            case "scale" -> {
                double s;
                try {
                    s = Double.parseDouble(v);
                } catch (NumberFormatException e) {
                    return new RegionEdits.Result(false, "The guard scale is a number from 1 to 10.");
                }
                if (s < MIN_SCALE || s > MAX_SCALE) {
                    return new RegionEdits.Result(false, "The guard scale is from 1 to 10.");
                }
                return change(key, t -> new Tier(t.key(), t.name(), t.colour(), t.lootr(), t.tables(), s), "guards ×" + trim(s) + ".");
            }
            default -> {
                return new RegionEdits.Result(false, "Loot tiers: name, chest, add, remove or scale.");
            }
        }
    }

    public static String trim(double d) {
        return d == Math.rint(d) ? String.valueOf((long) d) : String.valueOf(d);
    }

    // ------------------------------------------------------------------ filling a structure's chests (D346, D357)

    /** Whether Lootr's chest blocks are here. */
    public static boolean lootrPresent() {
        return ForgeRegistries.BLOCKS.containsKey(ResourceLocation.fromNamespaceAndPath("lootr", "lootr_chest"));
    }

    /**
     * Gives the container at {@code pos} the tier's loot. Shared: filled now from one of the tier's tables. Lootr: a
     * chest, trapped chest or barrel becomes Lootr's own block with the table; anything else keeps its block with the
     * table. Returns whether a container was there.
     */
    public static boolean fill(ServerLevel level, BlockPos pos, Tier tier, RandomSource random) {
        if (!(level.getBlockEntity(pos) instanceof RandomizableContainerBlockEntity)) {
            return false;
        }
        String tableId = tier.tables().isEmpty() ? null : tier.tables().get(random.nextInt(tier.tables().size()));
        ResourceLocation table = tableId == null ? null : ResourceLocation.tryParse(tableId);
        if (tier.lootr() && table != null) {
            BlockState lootr = lootrBlock(level.getBlockState(pos));
            if (lootr != null) {
                level.removeBlockEntity(pos); // the old contents go with the old block
                level.setBlock(pos, lootr, 2);
            }
            if (level.getBlockEntity(pos) instanceof RandomizableContainerBlockEntity c) {
                for (int i = 0; i < c.getContainerSize(); i++) {
                    c.setItem(i, net.minecraft.world.item.ItemStack.EMPTY);
                }
                c.setLootTable(table, random.nextLong());
                c.setChanged();
            }
            return true;
        }
        RandomizableContainerBlockEntity c = (RandomizableContainerBlockEntity) level.getBlockEntity(pos);
        c.setLootTable(null, 0);
        for (int i = 0; i < c.getContainerSize(); i++) {
            c.setItem(i, net.minecraft.world.item.ItemStack.EMPTY);
        }
        if (table != null) {
            LootTable loot = level.getServer().getLootData().getLootTable(table);
            LootParams params = new LootParams.Builder(level).withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(pos)).create(LootContextParamSets.CHEST);
            loot.fill(c, params, random.nextLong());
        }
        c.setChanged();
        return true;
    }

    /** Lootr's block for a vanilla chest, trapped chest or barrel, turned the same way; null without Lootr or for another block. */
    @Nullable
    static BlockState lootrBlock(BlockState from) {
        String id = from.getBlock() instanceof TrappedChestBlock ? "lootr_trapped_chest" : from.getBlock() instanceof ChestBlock ? "lootr_chest"
                : from.getBlock() instanceof BarrelBlock ? "lootr_barrel" : null;
        if (id == null) {
            return null;
        }
        Block b = ForgeRegistries.BLOCKS.getValue(ResourceLocation.fromNamespaceAndPath("lootr", id));
        if (b == null || b == net.minecraft.world.level.block.Blocks.AIR) {
            return null;
        }
        BlockState to = b.defaultBlockState();
        for (Property<?> prop : from.getProperties()) {
            if (to.hasProperty(prop) && !prop.getName().equals("type")) { // a double chest's halves become two single chests
                to = copy(from, to, prop);
            }
        }
        return to;
    }

    private static <T extends Comparable<T>> BlockState copy(BlockState from, BlockState to, Property<T> prop) {
        return to.setValue(prop, from.getValue(prop));
    }
}
