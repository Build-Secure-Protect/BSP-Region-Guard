package com.mrgregles.bsp_region_guard.arena;

import com.mrgregles.bsp_region_guard.BSPRegionGuard;
import com.mrgregles.bsp_region_guard.compat.Apotheosis;
import com.mrgregles.bsp_region_guard.region.Region;
import com.mrgregles.bsp_region_guard.region.RegionStore;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Arena guards (E6 part 2: D348 to D350, D359). A pin lists its guards: Apotheosis bosses (a kind, or random) and
 * vanilla or modded mobs, each with a count. When a battle starts they appear beside the pin's best chest, as the last
 * growth left it ({@code arenaGuardSpots}), scaled by the pin's loot tier (its guard scale multiplies health and
 * damage); they never despawn, are pulled back when they stray more than 12 blocks, and are removed when the battle
 * ends. Without Apotheosis a boss entry is its vanilla mob with Region Guard's gear. A guard found in the world with no
 * battle to belong to (a crash, a chunk loaded later) is removed as it loads.
 */
public final class ArenaGuards {
    /** Where each pin's guards stand, as the last growth left it: {@code {pin, x, y, z}}. */
    public static final String SPOTS = "arenaGuardSpots";
    /** A guard's mark in its persistent data: the arena's key. */
    public static final String TAG = "bsp_region_guard_guard";
    public static final int LEASH = 12, MAX_COUNT = 16;
    private static final UUID SCALE_HEALTH = UUID.fromString("0c4c3e7a-7b8e-4c1e-9d0a-5a2f0b1e6a11"),
            SCALE_DAMAGE = UUID.fromString("0c4c3e7a-7b8e-4c1e-9d0a-5a2f0b1e6a12");
    /** The vanilla mob a boss entry becomes without Apotheosis, and the bosses offered then. */
    public static final List<String> VANILLA_BOSSES = List.of("random", "minecraft:zombie", "minecraft:skeleton", "minecraft:husk", "minecraft:stray",
            "minecraft:vindicator", "minecraft:witch", "minecraft:piglin_brute", "minecraft:wither_skeleton", "minecraft:blaze", "minecraft:evoker");

    /** A guard on the field: its arena, its world and the spot it keeps to. */
    private record Live(String arena, ResourceKey<Level> dimension, BlockPos home) {
    }

    private static final Map<UUID, Live> LIVE = new LinkedHashMap<>();
    /** True while Region Guard adds a guard: its own spawn rules (mob-spawning, deny-spawn) let it through. */
    private static boolean spawning;
    private static int ticks;

    private ArenaGuards() {
    }

    static String key(Region r) {
        return r.dimension().location() + "|" + r.id();
    }

    public static boolean spawning() {
        return spawning;
    }

    // ------------------------------------------------------------------ editing a pin's guards (the planner)

    /** + BOSS and + MOB ({@code add "kind id"}), a count ({@code count "entry n"}) and × ({@code del entry}). */
    public static com.mrgregles.bsp_region_guard.command.RegionEdits.Result edit(ServerLevel level, RegionStore store, Region r, int pin, String what, String value) {
        List<ArenaStructures.Pin> pins = ArenaStructures.pins(r);
        if (pin < 0 || pin >= pins.size()) {
            return new com.mrgregles.bsp_region_guard.command.RegionEdits.Result(false, r.name() + " has no pin " + (pin + 1) + ".");
        }
        ArenaStructures.Pin p = pins.get(pin);
        List<ArenaStructures.Guard> guards = new ArrayList<>(p.guards());
        String[] v = value.trim().split("\\s+");
        switch (what) {
            case "add" -> {
                if (v.length < 2 || !(v[0].equals("boss") || v[0].equals("mob"))) {
                    return fail("A guard is a boss or a mob.");
                }
                if (guards.size() >= ArenaStructures.MAX_GUARDS) {
                    return fail("A pin has at most " + ArenaStructures.MAX_GUARDS + " kinds of guard.");
                }
                if (v[0].equals("mob") && !hostile(v[1])) {
                    return fail("No mob " + v[1] + " here.");
                }
                if (v[0].equals("boss") && !bosses().contains(v[1])) {
                    return fail("No boss " + v[1] + " here.");
                }
                guards.add(new ArenaStructures.Guard(v[0], v[1], 1));
            }
            case "count", "del" -> {
                int e = number(v[0]);
                if (e < 0 || e >= guards.size()) {
                    return fail("That pin has no guard " + (e + 1) + ".");
                }
                if (what.equals("del")) {
                    guards.remove(e);
                } else {
                    int n = v.length > 1 ? number(v[1]) : -1;
                    if (n < 1 || n > MAX_COUNT) {
                        return fail("From 1 to " + MAX_COUNT + " of one guard.");
                    }
                    ArenaStructures.Guard g = guards.get(e);
                    guards.set(e, new ArenaStructures.Guard(g.kind(), g.id(), n));
                }
            }
            default -> {
                return fail("Guards: add, count or del.");
            }
        }
        ArenaStructures.setGuards(store, r, pin, guards);
        return new com.mrgregles.bsp_region_guard.command.RegionEdits.Result(true, p.structure() + ": guards changed.");
    }

    private static com.mrgregles.bsp_region_guard.command.RegionEdits.Result fail(String m) {
        return new com.mrgregles.bsp_region_guard.command.RegionEdits.Result(false, m);
    }

    private static int number(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** The bosses an admin may pick: Apotheosis's (with "random"), else the vanilla stand-ins. */
    public static List<String> bosses() {
        if (Apotheosis.present()) {
            List<String> out = new ArrayList<>();
            out.add("random");
            out.addAll(Apotheosis.bosses());
            return out;
        }
        return VANILLA_BOSSES;
    }

    /** Every monster on the server (vanilla and modded), sorted, for + MOB. */
    public static List<String> mobs() {
        List<String> out = new ArrayList<>();
        for (EntityType<?> t : BuiltInRegistries.ENTITY_TYPE) {
            if (t.getCategory() == MobCategory.MONSTER) {
                out.add(BuiltInRegistries.ENTITY_TYPE.getKey(t).toString());
            }
        }
        out.sort(null);
        return out;
    }

    static boolean hostile(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        return rl != null && BuiltInRegistries.ENTITY_TYPE.containsKey(rl) && BuiltInRegistries.ENTITY_TYPE.get(rl).getCategory() == MobCategory.MONSTER;
    }

    // ------------------------------------------------------------------ where they stand (set by a growth)

    /** A growth starts: the old spots go (an empty list, so pins that don't grow this time get no guards). */
    static void clearSpots(Region r) {
        r.typeData().put(SPOTS, new ListTag());
    }

    /** Pin {@code index} was removed: its spot goes and the later pins' spots move down one (audit). */
    static void pinRemoved(Region r, int index) {
        if (!r.typeData().contains(SPOTS)) {
            return;
        }
        ListTag out = new ListTag();
        for (Tag t : r.typeData().getList(SPOTS, Tag.TAG_COMPOUND)) {
            CompoundTag c = ((CompoundTag) t).copy();
            int pin = c.getInt("pin");
            if (pin == index) {
                continue;
            }
            if (pin > index) {
                c.putInt("pin", pin - 1);
            }
            out.add(c);
        }
        r.typeData().put(SPOTS, out);
    }

    /** Pin {@code index} moved: until the next growth its guards stand at its new column. */
    static void dropSpot(Region r, int index) {
        if (r.typeData().contains(SPOTS)) {
            r.typeData().getList(SPOTS, Tag.TAG_COMPOUND).removeIf(t -> ((CompoundTag) t).getInt("pin") == index);
        }
    }

    /** A growth built pin {@code pin}: its guards stand at {@code at} (its best chest, or its middle). */
    public static void setSpot(Region r, int pin, BlockPos at) {
        ListTag list = r.typeData().getList(SPOTS, Tag.TAG_COMPOUND);
        CompoundTag t = new CompoundTag();
        t.putInt("pin", pin);
        t.putInt("x", at.getX());
        t.putInt("y", at.getY());
        t.putInt("z", at.getZ());
        list.add(t);
        r.typeData().put(SPOTS, list);
    }

    /**
     * Where pin {@code pin}'s guards stand: the growth's spot; before any growth, the pin's column on the ground (D368);
     * null when the last growth didn't build this pin (another profile, or it didn't fit): no guards then (audit).
     */
    @Nullable
    static BlockPos spot(ServerLevel level, Region r, int pin, ArenaStructures.Pin p) {
        for (Tag t : r.typeData().getList(SPOTS, Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) t;
            if (c.getInt("pin") == pin) {
                return new BlockPos(c.getInt("x"), c.getInt("y"), c.getInt("z"));
            }
        }
        if (r.typeData().contains(SPOTS)) {
            return null; // the arena has grown since pins came in, and this pin didn't grow (another profile, or it didn't fit)
        }
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, p.x(), p.z());
        return new BlockPos(p.x(), Math.max(r.bounds().minY(), Math.min(r.bounds().maxY() - 2, y)), p.z());
    }

    // ------------------------------------------------------------------ the battle

    /** A battle starts in {@code r}: every pin's guards appear at its spot. Returns how many. */
    public static int spawn(ServerLevel level, Region r) {
        List<ArenaStructures.Pin> pins = ArenaStructures.pins(r);
        RandomSource random = level.getRandom();
        int n = 0;
        for (int i = 0; i < pins.size(); i++) {
            ArenaStructures.Pin p = pins.get(i);
            if (p.guards().isEmpty()) {
                continue;
            }
            BlockPos home = spot(level, r, i, p);
            if (home == null) {
                continue;
            }
            double scale = ArenaLoot.tier(p.tier()).guardScale();
            for (ArenaStructures.Guard g : p.guards()) {
                for (int k = 0; k < g.count(); k++) {
                    BlockPos at = standable(level, r, home, random);
                    Mob mob = make(level, g, at, random, p.tier());
                    if (mob == null) {
                        continue;
                    }
                    Entity root = mob.getRootVehicle(); // an Apotheosis boss may ride a mount: they come and go together
                    List<Entity> all = root.getSelfAndPassengers().toList();
                    for (Entity e : all) {
                        if (e instanceof Mob m) {
                            scale(m, scale); // audit: the boss, whichever of them createBoss handed back
                        }
                        e.getPersistentData().putString(TAG, key(r));
                        if (e instanceof Mob m) {
                            m.setPersistenceRequired();
                            m.restrictTo(home, LEASH);
                        }
                        LIVE.put(e.getUUID(), new Live(key(r), level.dimension(), home));
                    }
                    spawning = true;
                    try {
                        level.addFreshEntityWithPassengers(root);
                    } finally {
                        spawning = false;
                    }
                    if (mob.isAddedToWorld() || level.getEntity(mob.getUUID()) != null) {
                        n++;
                    } else {
                        all.forEach(e -> LIVE.remove(e.getUUID()));
                    }
                }
            }
        }
        if (n > 0) {
            BSPRegionGuard.LOGGER.info("Arena {}: {} guards on duty", r.id(), n);
        }
        return n;
    }

    /** The guard's mob, placed at {@code at}, not yet in the world. */
    @Nullable
    static Mob make(ServerLevel level, ArenaStructures.Guard g, BlockPos at, RandomSource random, String tier) {
        Mob mob = null;
        if (g.kind().equals("boss")) {
            spawning = true;
            try {
                mob = Apotheosis.create(level, g.id(), at, random);
            } finally {
                spawning = false;
            }
            if (mob == null) { // no Apotheosis: its vanilla mob with gear
                mob = vanilla(level, standIn(g.id(), random), at);
                if (mob != null) {
                    gear(mob, tier, random);
                }
            }
        } else {
            mob = vanilla(level, g.id(), at);
        }
        return mob;
    }

    /** The vanilla mob a boss id stands for: its last word as a vanilla entity ("apotheosis:overworld/husk" is a husk), else at random. */
    public static String standIn(String bossId, RandomSource random) {
        if (bossId.startsWith("minecraft:")) {
            return bossId;
        }
        String last = bossId.substring(Math.max(bossId.lastIndexOf('/'), bossId.indexOf(':')) + 1);
        if (!bossId.equals("random") && hostile("minecraft:" + last)) {
            return "minecraft:" + last;
        }
        return VANILLA_BOSSES.get(1 + random.nextInt(VANILLA_BOSSES.size() - 1));
    }

    @Nullable
    private static Mob vanilla(ServerLevel level, String id, BlockPos at) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        EntityType<?> type = rl == null ? null : BuiltInRegistries.ENTITY_TYPE.getOptional(rl).orElse(null);
        Entity e = type == null ? null : type.create(level);
        if (!(e instanceof Mob mob)) {
            return null;
        }
        mob.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, level.getRandom().nextFloat() * 360, 0);
        spawning = true;
        try {
            mob.finalizeSpawn(level, level.getCurrentDifficultyAt(at), MobSpawnType.EVENT, null, null);
        } finally {
            spawning = false;
        }
        Entity mount = mob.getVehicle();
        if (mount != null) { // a zombie's chicken or a spider's jockey: a guard comes on foot
            mob.stopRiding();
            mount.discard();
        }
        return mob;
    }

    /** Region Guard's gear for a stand-in boss: diamond and an enchanted blade from Epic up, iron below. */
    private static void gear(Mob mob, String tier, RandomSource random) {
        boolean high = ArenaLoot.KEYS.indexOf(tier) >= 2;
        ItemStack[] armour = high ? new ItemStack[]{new ItemStack(Items.DIAMOND_HELMET), new ItemStack(Items.DIAMOND_CHESTPLATE), new ItemStack(Items.DIAMOND_LEGGINGS),
                new ItemStack(Items.DIAMOND_BOOTS)} : new ItemStack[]{new ItemStack(Items.IRON_HELMET), new ItemStack(Items.IRON_CHESTPLATE),
                new ItemStack(Items.IRON_LEGGINGS), new ItemStack(Items.IRON_BOOTS)};
        EquipmentSlot[] slots = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
        for (int i = 0; i < 4; i++) {
            mob.setItemSlot(slots[i], high ? EnchantmentHelper.enchantItem(random, armour[i], 20, false) : armour[i]);
        }
        if (mob.getMainHandItem().isEmpty() || !mob.getMainHandItem().is(Items.BOW) && !mob.getMainHandItem().is(Items.CROSSBOW)) {
            ItemStack blade = new ItemStack(high ? Items.DIAMOND_SWORD : Items.IRON_SWORD);
            mob.setItemSlot(EquipmentSlot.MAINHAND, high ? EnchantmentHelper.enchantItem(random, blade, 25, false) : blade);
        }
    }

    /** The tier's guard scale multiplies health and attack damage (D359). */
    static void scale(Mob mob, double scale) {
        if (scale > 1) {
            AttributeInstance health = mob.getAttribute(Attributes.MAX_HEALTH);
            if (health != null && health.getModifier(SCALE_HEALTH) == null) {
                health.addPermanentModifier(new AttributeModifier(SCALE_HEALTH, "Arena guard", scale - 1, AttributeModifier.Operation.MULTIPLY_TOTAL));
            }
            AttributeInstance damage = mob.getAttribute(Attributes.ATTACK_DAMAGE);
            if (damage != null && damage.getModifier(SCALE_DAMAGE) == null) {
                damage.addPermanentModifier(new AttributeModifier(SCALE_DAMAGE, "Arena guard", scale - 1, AttributeModifier.Operation.MULTIPLY_TOTAL));
            }
        }
        mob.setHealth(mob.getMaxHealth());
    }

    /** A spot near {@code home} with room to stand, inside the arena; {@code home} itself when none. */
    private static BlockPos standable(ServerLevel level, Region r, BlockPos home, RandomSource random) {
        for (int t = 0; t < 16; t++) {
            int dx = random.nextInt(7) - 3, dz = random.nextInt(7) - 3;
            for (int dy = -2; dy <= 2; dy++) {
                BlockPos p = home.offset(dx, dy, dz);
                if (r.contains(p) && r.contains(p.above()) && level.getBlockState(p).getCollisionShape(level, p).isEmpty()
                        && level.getBlockState(p.above()).getCollisionShape(level, p.above()).isEmpty()
                        && !level.getBlockState(p.below()).getCollisionShape(level, p.below()).isEmpty()) {
                    return p;
                }
            }
        }
        return home;
    }

    /** The battle in {@code r} ended (or the arena went): its guards go. */
    public static void remove(MinecraftServer server, String arenaKey) {
        for (var it = LIVE.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            if (e.getValue().arena().equals(arenaKey)) {
                ServerLevel level = server.getLevel(e.getValue().dimension());
                Entity mob = level == null ? null : level.getEntity(e.getKey());
                if (mob != null) {
                    mob.discard();
                }
                it.remove();
            }
        }
    }

    public static void remove(ServerLevel level, Region r) {
        remove(level.getServer(), key(r));
    }

    /** The guards of a running battle, as UUIDs, for tests and the info line. */
    public static List<UUID> of(Region r) {
        List<UUID> out = new ArrayList<>();
        String k = key(r);
        LIVE.forEach((id, l) -> {
            if (l.arena().equals(k)) {
                out.add(id);
            }
        });
        return out;
    }

    /** Once a second: a guard that strayed past its leash is brought back; dead ones are forgotten. */
    public static void tick(MinecraftServer server) {
        for (var it = LIVE.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            ServerLevel level = server.getLevel(e.getValue().dimension());
            Entity mob = level == null ? null : level.getEntity(e.getKey());
            if (mob == null) {
                continue; // in an unloaded chunk: it waits there
            }
            if (!mob.isAlive()) {
                it.remove();
                continue;
            }
            BlockPos home = e.getValue().home();
            if (mob.distanceToSqr(home.getX() + 0.5, home.getY(), home.getZ() + 0.5) > (double) LEASH * LEASH) {
                mob.teleportTo(home.getX() + 0.5, home.getY(), home.getZ() + 0.5);
                if (mob instanceof Mob m) {
                    m.getNavigation().stop();
                }
            }
        }
    }

    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END && !LIVE.isEmpty() && ++ticks % 20 == 0) {
            tick(event.getServer());
        }
    }

    /** A guard loading with no battle to belong to (left by a crash, or its chunk was unloaded when the battle ended) goes. */
    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (!spawning && !event.getLevel().isClientSide() && event.getEntity().getPersistentData().contains(TAG) && !LIVE.containsKey(event.getEntity().getUUID())) {
            event.setCanceled(true);
        }
    }

    public static void clearAll() {
        LIVE.clear();
    }

    /** A guard never turns into another mob (audit: a zombified piglin or a drowned would lose the guard's mark and stay). */
    public static void onConversion(net.minecraftforge.event.entity.living.LivingConversionEvent.Pre event) {
        if (event.getEntity().getPersistentData().contains(TAG)) {
            event.setCanceled(true);
            event.setConversionTimer(1200);
        }
    }

    /** A renamed arena keeps its guards (B16 renames change the id). */
    public static void renamed(String oldKey, String newKey) {
        LIVE.replaceAll((id, l) -> l.arena().equals(oldKey) ? new Live(newKey, l.dimension(), l.home()) : l);
    }

    /** Each pin's guard spot from the last growth, by pin index. */
    public static Map<Integer, BlockPos> spots(Region r) {
        Map<Integer, BlockPos> out = new HashMap<>();
        for (Tag t : r.typeData().getList(SPOTS, Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) t;
            out.put(c.getInt("pin"), new BlockPos(c.getInt("x"), c.getInt("y"), c.getInt("z")));
        }
        return out;
    }
}
