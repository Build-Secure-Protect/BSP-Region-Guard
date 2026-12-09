package com.mrgregles.bsp_region_guard.arena;

import com.mrgregles.bsp_region_guard.command.RegionEdits;
import com.mrgregles.bsp_region_guard.region.Region;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Every change to a terrain profile, shared by {@code /rg arena profile ...} and the profile screen: one sentence back,
 * like {@link RegionEdits}.
 */
public final class ArenaProfileEdits {
    private ArenaProfileEdits() {
    }

    private static RegionEdits.Result ok(String m) {
        return new RegionEdits.Result(true, m);
    }

    private static RegionEdits.Result fail(String m) {
        return new RegionEdits.Result(false, m);
    }

    private static RegionEdits.Result saved(ArenaProfile p, String oldId, String m) {
        return ArenaProfiles.save(p, oldId) ? ok(m) : fail("The profile file could not be written; see the server log.");
    }

    /** Why a profile can't have this name (letters or digits needed, at most {@link ArenaProfile#MAX_NAME}), or null. */
    private static String nameProblem(String name) {
        String n = name.trim();
        if (Region.idFor(n).isEmpty()) {
            return "A profile name needs letters or digits.";
        }
        return n.length() > ArenaProfile.MAX_NAME ? "A profile name is at most " + ArenaProfile.MAX_NAME + " characters." : null;
    }

    public static RegionEdits.Result create(String name) {
        String n = name.trim();
        String bad = nameProblem(n);
        if (bad != null) {
            return fail(bad);
        }
        if (ArenaProfiles.get(n) != null) {
            return fail("A profile called " + n + " already exists.");
        }
        ArenaProfile p = ArenaProfile.fresh(n);
        return saved(p, null, "Profile " + n + " made: " + p.describe() + ".");
    }

    public static RegionEdits.Result copy(String from, String name) {
        ArenaProfile p = ArenaProfiles.get(from);
        if (p == null) {
            return fail("No profile called " + from + ".");
        }
        String bad = nameProblem(name);
        if (bad != null) {
            return fail(bad);
        }
        if (ArenaProfiles.get(name) != null) {
            return fail("Pick a new name for the copy.");
        }
        ArenaProfile c = p.withName(name);
        return saved(c, null, "Profile " + c.name() + " made as a copy of " + p.name() + ".");
    }

    public static RegionEdits.Result delete(String name) {
        ArenaProfile p = ArenaProfiles.get(name);
        if (p == null) {
            return fail("No profile called " + name + ".");
        }
        return ArenaProfiles.delete(p.id()) ? ok("Profile " + p.name() + " deleted. Arenas that ticked it skip it.") : fail("The file could not be deleted.");
    }

    /**
     * One setting: {@code name <new name>}, {@code biome add|remove <id>}, {@code layout patches|one}, {@code hills
     * <preset>}, {@code depth <n>}, {@code deepslate <n>}, {@code caves on|off}, {@code plants on|off}.
     */
    public static RegionEdits.Result set(MinecraftServer server, String profile, String setting) {
        ArenaProfile p = ArenaProfiles.get(profile);
        if (p == null) {
            return fail("No profile called " + profile + ".");
        }
        String[] parts = setting.trim().split("\\s+", 2);
        String key = parts[0].toLowerCase(Locale.ROOT), value = parts.length > 1 ? parts[1].trim() : "";
        switch (key) {
            case "name" -> {
                String bad = nameProblem(value);
                if (bad != null) {
                    return fail(bad);
                }
                ArenaProfile other = ArenaProfiles.get(value);
                if (other != null && !other.id().equals(p.id())) {
                    return fail("A profile called " + value + " already exists.");
                }
                ArenaProfile renamed = p.withName(value);
                RegionEdits.Result done = saved(renamed, p.id(), "Profile renamed to " + renamed.name() + ".");
                if (done.ok() && !renamed.id().equals(p.id())) {
                    ArenaUse.renamed(server, p.id(), renamed.id()); // arenas that ticked it keep it
                }
                return done;
            }
            case "biome" -> {
                String[] b = value.split("\\s+");
                if (b.length != 2 || !(b[0].equals("add") || b[0].equals("remove"))) {
                    return fail("biome add <id> or biome remove <id>.");
                }
                ResourceLocation id = ResourceLocation.tryParse(b[1].contains(":") ? b[1] : "minecraft:" + b[1]);
                if (id == null) {
                    return fail(b[1] + " isn't a biome id.");
                }
                List<String> now = new ArrayList<>(p.biomes());
                if (b[0].equals("add")) {
                    boolean loaded = server.registryAccess().registryOrThrow(Registries.BIOME).containsKey(ResourceKey.create(Registries.BIOME, id));
                    if (!loaded) {
                        return fail("No biome " + id + " is loaded on this server.");
                    }
                    if (now.contains(id.toString())) {
                        return ok(p.name() + " already has " + id + ".");
                    }
                    now.add(id.toString());
                } else {
                    if (!now.remove(id.toString())) {
                        return fail(p.name() + " has no " + id + ".");
                    }
                    if (now.isEmpty()) {
                        return fail("A profile keeps at least one biome.");
                    }
                }
                return saved(p.withBiomes(now), p.id(), p.name() + " biomes: " + String.join(", ", now) + ".");
            }
            case "layout" -> {
                boolean patches = value.equalsIgnoreCase("patches");
                if (!patches && !value.equalsIgnoreCase("one")) {
                    return fail("layout patches or layout one.");
                }
                return saved(p.withPatches(patches), p.id(), p.name() + (patches ? " lays its biomes out as patches." : " grows one of its biomes at random each time."));
            }
            case "hills" -> {
                ArenaProfile.Hills h = ArenaProfile.Hills.byKey(value);
                if (h == null) {
                    return fail("Hills: flat, gentle, rolling, hilly, extreme, plateaus, canyons.");
                }
                return saved(p.withHills(h), p.id(), p.name() + " hills: " + h.key() + ".");
            }
            case "depth", "deepslate" -> {
                int n;
                try {
                    n = Integer.parseInt(value);
                } catch (NumberFormatException e) {
                    return fail(key + " is a whole number of blocks.");
                }
                if (key.equals("depth")) {
                    if (n < 1 || n > ArenaProfile.MAX_DEPTH) {
                        return fail("Depth is 1 to " + ArenaProfile.MAX_DEPTH + " blocks.");
                    }
                    return saved(p.withDepth(n), p.id(), p.name() + " ground: " + n + " blocks. " + ArenaProfile.caveTip(n)); // D234
                }
                if (n < 0 || n > p.depth()) {
                    return fail("Deepslate is 0 to the depth (" + p.depth() + ").");
                }
                return saved(p.withDeepslate(n), p.id(), p.name() + " deepslate: " + n + (n == 1 ? " block." : " blocks."));
            }
            case "caves", "plants" -> {
                var s = com.mrgregles.bsp_region_guard.flag.State.parse(value);
                if (s == null) {
                    return fail(key + " on or off.");
                }
                boolean on = s == com.mrgregles.bsp_region_guard.flag.State.ALLOW;
                ArenaProfile q = key.equals("caves") ? p.withCaves(on) : p.withPlants(on);
                String extra = key.equals("caves") && on && p.depth() < ArenaProfile.CAVE_DEPTH ? " " + ArenaProfile.caveTip(p.depth()) : "";
                return saved(q, p.id(), p.name() + " " + key + ": " + (on ? "on." : "off.") + extra);
            }
            default -> {
                return fail("Settings: name, biome, layout, hills, depth, deepslate, caves, plants.");
            }
        }
    }
}
