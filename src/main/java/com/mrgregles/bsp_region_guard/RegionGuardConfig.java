package com.mrgregles.bsp_region_guard;

import net.minecraftforge.common.ForgeConfigSpec;

import java.util.List;

/**
 * Server config ({@code <world>/serverconfig/bsp_region_guard-server.toml}, synced to clients).
 *
 * <p>Only the general section exists yet. Sections for protection, claims, mines, storage and the mixin switches are
 * added with the features that use them.
 */
public final class RegionGuardConfig {
    public static final ForgeConfigSpec SPEC;

    public static final ForgeConfigSpec.BooleanValue DEBUG_LOGGING;

    public static final ForgeConfigSpec.IntValue TOTEM_EXEMPT_RADIUS;
    public static final ForgeConfigSpec.BooleanValue TOTEM_EXEMPT_BUILD;
    public static final ForgeConfigSpec.BooleanValue TOTEM_EXEMPT_PVP;
    public static final ForgeConfigSpec.BooleanValue CLAIMS_IN_PVP_WORLDS;
    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> PVP_WORLDS;
    public static final ForgeConfigSpec.IntValue CLAIM_MIN_SIZE, CLAIM_MAX_SIZE, CLAIM_MAX_PER_PLAYER, CLAIM_REFUND_PERCENT;
    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> CLAIM_LIMITS_BY_RANK, CLAIM_PLAYER_FLAGS;
    public static final ForgeConfigSpec.ConfigValue<String> CLAIM_CURRENCY, CLAIM_COIN_TIER;

    public static final ForgeConfigSpec.ConfigValue<String> STORAGE_MODE, STORAGE_SERVER_ID;
    public static final ForgeConfigSpec.IntValue STORAGE_POLL_SECONDS;
    /**
     * The connection now lives in {@link NetworkConfig} (D126, D127): these names stay and answer from there, so
     * nothing that reads them changes.
     */
    public static final ForgeConfigSpec.ConfigValue<String> STORAGE_HOST, STORAGE_DATABASE, STORAGE_USER, STORAGE_PASSWORD, STORAGE_TABLE_PREFIX;
    public static final ForgeConfigSpec.IntValue STORAGE_PORT;
    /** The old server-config keys, kept so Forge does not delete them before the one-time move reads them (D128). */
    public static final ForgeConfigSpec.ConfigValue<String> MOVED_STORAGE_HOST, MOVED_STORAGE_DATABASE, MOVED_STORAGE_USER, MOVED_STORAGE_PASSWORD,
            MOVED_STORAGE_TABLE_PREFIX, MOVED_REDIS_HOST, MOVED_REDIS_USERNAME, MOVED_REDIS_PASSWORD;
    public static final ForgeConfigSpec.IntValue MOVED_STORAGE_PORT, MOVED_REDIS_PORT;
    public static final ForgeConfigSpec.BooleanValue STORAGE_SYNC_MINE_RESETS;
    public static final ForgeConfigSpec.BooleanValue REDIS_ENABLED, BORDER_VANILLA_WALL;
    public static final ForgeConfigSpec.IntValue BORDER_WARN_DISTANCE;
    public static final ForgeConfigSpec.ConfigValue<String> REDIS_HOST, REDIS_USERNAME, REDIS_PASSWORD, REDIS_CHANNEL;
    public static final ForgeConfigSpec.IntValue REDIS_PORT, REDIS_SAFETY_POLL_SECONDS;

    public static final ForgeConfigSpec.IntValue MINE_BLOCKS_PER_TICK;
    public static final ForgeConfigSpec.ConfigValue<List<? extends Integer>> MINE_WARN_SECONDS;
    /** Arena schedules' time zone (D471). */
    public static final ForgeConfigSpec.ConfigValue<String> ARENA_TIME_ZONE;

    public static final ForgeConfigSpec.BooleanValue MIXIN_FIRE;
    public static final ForgeConfigSpec.BooleanValue MIXIN_FLUIDS;
    public static final ForgeConfigSpec.BooleanValue MIXIN_WEATHER;
    public static final ForgeConfigSpec.BooleanValue MIXIN_GROWTH;
    public static final ForgeConfigSpec.BooleanValue MIXIN_DISPENSERS;
    public static final ForgeConfigSpec.BooleanValue MIXIN_FALLING_BLOCKS;
    public static final ForgeConfigSpec.BooleanValue MIXIN_EGGS;
    public static final ForgeConfigSpec.BooleanValue MIXIN_HUNGER;
    public static final ForgeConfigSpec.BooleanValue MIXIN_CONTAINERS;
    public static final ForgeConfigSpec.BooleanValue MIXIN_PLAYER_BREAKS;
    public static final ForgeConfigSpec.BooleanValue MIXIN_BURNING_SHOTS;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();

        b.comment("General settings").push("general");
        DEBUG_LOGGING = b.comment("Log every protection decision. Noisy; for testing only.")
                .define("debugLogging", false);
        b.pop();

        b.comment("Shatter Totems (BSP Core). A region must never make a totem impossible to steal: near another player's placed totem,",
                "protection does not stop a raider.").push("totem");
        TOTEM_EXEMPT_RADIUS = b.comment("Blocks around a placed totem where regions do not stop raiders. -1 uses BSP Core's steal radius.")
                .defineInRange("exemptRadius", -1, -1, 64);
        TOTEM_EXEMPT_BUILD = b.comment("Also let raiders break and place blocks near the totem (otherwise only entry, interaction and PvP are exempt).")
                .define("exemptBuild", true);
        TOTEM_EXEMPT_PVP = b.comment("Never let a region switch PvP off near a placed totem.").define("exemptPvp", true);
        b.pop();

        b.comment("Land claims.").push("claims");
        CLAIMS_IN_PVP_WORLDS = b.comment("Allow claims in PvP worlds (where totems can be placed). The owner's rule is no.")
                .define("allowInPvpWorlds", false);
        PVP_WORLDS = b.comment("Which worlds count as PvP worlds, e.g. [\"minecraft:overworld\"]. Empty uses BSP Core's allowed totem dimensions.")
                .defineListAllowEmpty("pvpWorlds", List.of(), o -> o instanceof String);
        CLAIM_MIN_SIZE = b.comment("Smallest side of a plot a player outlines in an open area, in blocks.").defineInRange("minPlotSize", 5, 1, 512);
        CLAIM_MAX_SIZE = b.comment("Largest side of a plot a player outlines in an open area, in blocks.").defineInRange("maxPlotSize", 64, 1, 512);
        CLAIM_MAX_PER_PLAYER = b.comment("Claims a player may own per world, unless a rank below says more.").defineInRange("maxPerPlayer", 3, 0, 1000);
        CLAIM_LIMITS_BY_RANK = b.comment("Claims per world by LuckPerms group, as \"group:count\". The highest matching count wins.")
                .defineListAllowEmpty("limitsByRank", List.of("vip:5", "mvp:8"), o -> o instanceof String s && s.contains(":"));
        CLAIM_REFUND_PERCENT = b.comment("Share of the price paid back when a claim is abandoned.").defineInRange("abandonRefundPercent", 50, 0, 100);
        CLAIM_CURRENCY = b.comment("What plots are paid in: pieces (Shatter Pieces from the BSP Core bank) or coins (Shatter Coins from the",
                        "player's inventory, any tiers adding up to the price, change given back). With coins, a plot's price and an open",
                        "area's cost per block are numbers of coins of the plot's tier. Switching reads the same numbers in the new currency.")
                .define("currency", "pieces", o -> o instanceof String s && (s.equals("pieces") || s.equals("coins")));
        CLAIM_COIN_TIER = b.comment("With currency = coins: the coin tier for plots and open areas that do not set their own",
                        "(copper, gold, diamond, netherite or illyrium).")
                .define("coinTier", "copper");
        CLAIM_PLAYER_FLAGS = b.comment("Flags a claim's owner may set on their own claim.")
                .defineListAllowEmpty("playerFlags", List.of("entry", "chest-access", "use", "interact", "ride", "sleep", "greeting", "farewell",
                        "entry-deny-message", "mob-spawning", "pvp"), o -> o instanceof String);
        b.pop();

        b.comment("Shared storage for several servers (optional). Regions are mirrored to MySQL under this server's id and",
                "messages (mine resets, triggers) travel through a table polled every few seconds. No driver is bundled:",
                "BSP Core's full jar provides one on Forge servers; Mohist ships its own.").push("storage");
        STORAGE_MODE = b.comment("none or mysql. The connection (host, user, password ...) is in config/" + NetworkConfig.FILE + ".").define("mode", "none");
        String moved = "Moved to config/" + NetworkConfig.FILE + " (that file is not sent to players). Left here empty; an old value is moved there at the next start.";
        MOVED_STORAGE_HOST = b.comment(moved).define("host", "localhost");
        MOVED_STORAGE_PORT = b.comment(moved).defineInRange("port", 3306, 1, 65535);
        MOVED_STORAGE_DATABASE = b.comment(moved).define("database", "bsp");
        MOVED_STORAGE_USER = b.comment(moved).define("user", "bsp");
        MOVED_STORAGE_PASSWORD = b.comment(moved).define("password", "");
        MOVED_STORAGE_TABLE_PREFIX = b.comment(moved).define("tablePrefix", "bsp_rg_");
        STORAGE_HOST = NetworkConfig.DB_HOST;
        STORAGE_PORT = NetworkConfig.DB_PORT;
        STORAGE_DATABASE = NetworkConfig.DB_DATABASE;
        STORAGE_USER = NetworkConfig.DB_USER;
        STORAGE_PASSWORD = NetworkConfig.DB_PASSWORD;
        STORAGE_TABLE_PREFIX = NetworkConfig.DB_TABLE_PREFIX;
        STORAGE_SERVER_ID = b.comment("This server's name in the shared tables. Unique per server.").define("serverId", "server-1");
        STORAGE_POLL_SECONDS = b.comment("How often messages from other servers are fetched.").defineInRange("pollSeconds", 5, 1, 300);
        STORAGE_SYNC_MINE_RESETS = b.comment("When another server resets a mine, reset the mine with the same id in the same world here too.").define("syncMineResets", true);
        b.comment("Redis carries messages between servers within milliseconds (needs mode = mysql). Every message is also",
                "written to the MySQL table, which is then read only every safetyPollSeconds to catch anything Redis missed.",
                "Region Guard has its own small Redis client; nothing is bundled. Plain connection: keep Redis on the local network.").push("redis");
        REDIS_ENABLED = b.comment("The Redis connection is in config/" + NetworkConfig.FILE + ".").define("enabled", false);
        MOVED_REDIS_HOST = b.comment(moved).define("host", "localhost");
        MOVED_REDIS_PORT = b.comment(moved).defineInRange("port", 6379, 1, 65535);
        MOVED_REDIS_USERNAME = b.comment(moved).define("username", "");
        MOVED_REDIS_PASSWORD = b.comment(moved).define("password", "");
        REDIS_HOST = NetworkConfig.REDIS_HOST;
        REDIS_PORT = NetworkConfig.REDIS_PORT;
        REDIS_USERNAME = NetworkConfig.REDIS_USERNAME;
        REDIS_PASSWORD = NetworkConfig.REDIS_PASSWORD;
        REDIS_CHANNEL = b.comment("Servers that share messages use the same channel. Region Guard adds the prefix bsp_rg: to it.").define("channel", "messages");
        REDIS_SAFETY_POLL_SECONDS = b.comment("How often the MySQL message table is still read while Redis is connected.").defineInRange("safetyPollSeconds", 30, 5, 600);
        b.pop();
        b.pop();

        b.comment("The world border: set per world with /rg border; it belongs to the world's global region.").push("border");
        BORDER_WARN_DISTANCE = b.comment("Players are warned this many blocks before the edge.").defineInRange("warnDistance", 10, 0, 1000);
        BORDER_VANILLA_WALL = b.comment("Also set Minecraft's own border in the Overworld so the wall shows (the other worlds' Minecraft border is then",
                "lifted, since Minecraft would copy the Overworld's size into them). Off: Region Guard leaves Minecraft's border alone.").define("vanillaWall", true);
        b.pop();

        b.comment("Automated mines.").push("mines");
        MINE_BLOCKS_PER_TICK = b.comment("Blocks written per tick while a mine refills. Lower it if resets cause lag.").defineInRange("blocksPerTick", 20000, 100, 1000000);
        MINE_WARN_SECONDS = b.comment("Seconds before a reset at which players near the mine are warned.")
                .defineListAllowEmpty("warnSeconds", List.of(60, 10), o -> o instanceof Integer i && i > 0);
        b.pop();

        b.comment("PvP arenas and extraction raids.").push("arenas");
        ARENA_TIME_ZONE = b.comment("The time zone arena schedules are set and shown in, the same on every server of the network,",
                "e.g. Europe/London, America/New_York or UTC.").define("timeZone", "Europe/London");
        b.pop();

        b.comment("The flags that need patches into Minecraft's own code (mixins), in groups.",
                "Turn a group off if another mod conflicts with it; its flags then do nothing.").push("mixins");
        MIXIN_FIRE = b.comment("fire-spread, fire-burn, lava-fire").define("fire", true);
        MIXIN_FLUIDS = b.comment("water-flow, lava-flow").define("fluids", true);
        MIXIN_WEATHER = b.comment("snow-fall, snow-melt, ice-form, ice-melt, frosted-ice-form, frosted-ice-melt").define("weather", true);
        MIXIN_GROWTH = b.comment("grass-growth, mycelium-spread, vine-growth, mushroom-growth, sculk-growth, leaf-decay, rock-growth, soil-dry, coral-fade, copper-fade").define("growth", true);
        MIXIN_DISPENSERS = b.comment("dispenser-use").define("dispensers", true);
        MIXIN_FALLING_BLOCKS = b.comment("falling-blocks").define("fallingBlocks", true);
        MIXIN_EGGS = b.comment("block-trampling for turtle eggs").define("eggs", true);
        MIXIN_HUNGER = b.comment("natural-hunger-drain, natural-health-regen").define("hunger", true);
        MIXIN_CONTAINERS = b.comment("deny-carry: inside the region, banned items cannot be taken out of any container, the ender chest included").define("containers", true);
        MIXIN_PLAYER_BREAKS = b.comment("block-break and the world border for blocks other mods break for a player without Forge's break event (Just Hammers' extra blocks)").define("playerBreaks", true);
        MIXIN_BURNING_SHOTS = b.comment("lighter for burning arrows and other projectiles that hit TNT, a campfire or a candle").define("burningShots", true);
        b.pop();

        SPEC = b.build();
    }

    private RegionGuardConfig() {
    }

    /** Reads a config value, or the fallback when the config is not loaded yet (for example during startup). */
    public static <T> T getOr(ForgeConfigSpec.ConfigValue<T> value, T fallback) {
        try {
            return value.get();
        } catch (IllegalStateException | NullPointerException e) {
            return fallback;
        }
    }
}
