package com.mrgregles.bsp_region_guard.api;

import com.mrgregles.bsp_region_guard.api.RegionAdmin.Result;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/**
 * PvP arenas and extraction raids for Server Utilities' staff panel (API 12, X5, D401, D414): every arena's settings and
 * state, every control admins have in game (the ARENA tab, ARENA SETTINGS, the battle panel, the planner, the terrain
 * profile and loot tier screens), the raid stash tools, and the events in {@code event.ArenaEvent}.
 *
 * <p>The rules are {@link RegionAdmin}'s. Region Guard does not check who asks: the calling mod has decided the actor
 * may. <b>Call it on the server thread</b>; from another thread every call is refused. {@code actor} names who did it in
 * Region Guard's server log. Edits of an arena's settings take the {@code expectedVersion} last read
 * ({@link ArenaInfo#version()}) and are refused as {@linkplain Result#stale() stale} when it changed since; a successful
 * edit returns the new version. Actions that change no setting (START, STOP, REGROW, sign-ups, CRASHED) and edits of
 * things shared by every arena (profiles, loot tiers) take no version. Controls that use an admin's position in game
 * (SET HERE, ADD HERE) take a position instead; placing blocks (viewers, stands, gates, stashes, signs) stays in game.
 * Each call answers with the sentence the game would show.
 */
public interface ArenaService {
    // ------------------------------------------------------------------ reading

    /** The arenas of a world, by id. */
    List<ArenaInfo> all(ServerLevel level);

    /** One arena, or null when there is no arena with that id in the world. */
    @Nullable
    ArenaInfo get(ServerLevel level, String arenaId);

    /** Every terrain profile on this server, by name. */
    List<ArenaInfo.Profile> profiles();

    /** The loot tiers, Common to Champion (one list for every arena on the server). */
    List<ArenaInfo.LootTier> lootTiers();

    /** The structures a pin can grow, the ones that suit arenas first. */
    List<String> structures(ServerLevel level);

    /** What a pin's guards can be: Apotheosis bosses ({@code bosses} true, or vanilla stand-ins without Apotheosis), else mobs. */
    List<String> guardChoices(boolean bosses);

    // ------------------------------------------------------------------ BATTLE (version checked)

    /** Makes a region an arena (it keeps its corners). */
    Result make(ServerLevel level, String regionId, int expectedVersion, String actor);

    /** MODE (D381): {@code true} for extraction raids, {@code false} for PvP battles. Not while a battle or raid is on. */
    Result setMode(ServerLevel level, String arenaId, int expectedVersion, String actor, boolean extraction);

    Result setPvp(ServerLevel level, String arenaId, int expectedVersion, String actor, boolean on);

    /** {@code box}, {@code circle} or {@code hexagon}. */
    Result setShape(ServerLevel level, String arenaId, int expectedVersion, String actor, String shape);

    Result setHeight(ServerLevel level, String arenaId, int expectedVersion, String actor, int bottom, int top);

    /** The exit spot; null clears it. */
    Result setExit(ServerLevel level, String arenaId, int expectedVersion, String actor, @Nullable RegionView.Location spot);

    Result setCombatLog(ServerLevel level, String arenaId, int expectedVersion, String actor, boolean on);

    /** How long a fighter who logged out has to come back, in seconds (up to 24 hours). */
    Result setLoginTime(ServerLevel level, String arenaId, int expectedVersion, String actor, int seconds);

    // ------------------------------------------------------------------ PODIUM & SKY (version checked)

    /** Podium spot {@code place} (1 to 3); null clears it. */
    Result setPodium(ServerLevel level, String arenaId, int expectedVersion, String actor, int place, @Nullable RegionView.Location spot);

    /** The winners' line: {@code off}, {@code server} or {@code network}. */
    Result setAnnounce(ServerLevel level, String arenaId, int expectedVersion, String actor, String announce);

    /**
     * A sky timer setting as {@code /rg arena sky} takes it: {@code on}, {@code off}, {@code style <blocky|neon|scoreboard|minimal>},
     * {@code height <n>}, {@code offset <east> <south>} or {@code size <x>}.
     */
    Result sky(ServerLevel level, String arenaId, int expectedVersion, String actor, String setting);

    // ------------------------------------------------------------------ CAMERAS (version checked)

    /** A camera at {@code spot}, looking along its yaw and pitch (ADD HERE); a blank name numbers it. Up to 8. */
    Result addCamera(ServerLevel level, String arenaId, int expectedVersion, String actor, RegionView.Location spot, @Nullable String name);

    Result deleteCamera(ServerLevel level, String arenaId, int expectedVersion, String actor, int number);

    Result renameCamera(ServerLevel level, String arenaId, int expectedVersion, String actor, int number, String name);

    // ------------------------------------------------------------------ INSURANCE (version checked)

    /** + TIER: a new tier with the next defaults. */
    Result addInsuranceTier(ServerLevel level, String arenaId, int expectedVersion, String actor);

    /** Tier {@code number}'s {@code name}, {@code percent} (1 to 100), {@code price} (0 and up) or {@code currency} ({@code pieces} or {@code coins}). */
    Result setInsuranceTier(ServerLevel level, String arenaId, int expectedVersion, String actor, int number, String field, String value);

    /** Deletes a tier; cover bought in it is paid back. */
    Result deleteInsuranceTier(ServerLevel level, String arenaId, int expectedVersion, String actor, int number);

    // ------------------------------------------------------------------ TERRAIN and the planner (version checked)

    /** Ticks a profile on or off for the arena. */
    Result useProfile(ServerLevel level, String arenaId, int expectedVersion, String actor, String profile, boolean on);

    /** ROTATE ({@code false}) or RANDOM ({@code true}). */
    Result setRandomProfiles(ServerLevel level, String arenaId, int expectedVersion, String actor, boolean random);

    /** REROLL: a new seed for the next growth. */
    Result reroll(ServerLevel level, String arenaId, int expectedVersion, String actor);

    /** + PIN: a structure pinned at a column inside the arena. */
    Result pin(ServerLevel level, String arenaId, int expectedVersion, String actor, String structure, int x, int z);

    /**
     * A pin's card ({@code index} from 0): {@code move} "x z", {@code turn} -1 to 3, {@code tier} key, {@code only}
     * profile id (blank: every profile), {@code del}.
     */
    Result editPin(ServerLevel level, String arenaId, int expectedVersion, String actor, int index, String what, String value);

    /** A pin's guards: {@code add} "boss|mob id", {@code count} "entry count", {@code del} entry (entries from 0). */
    Result editGuards(ServerLevel level, String arenaId, int expectedVersion, String actor, int pin, String what, String value);

    // ------------------------------------------------------------------ EXTRACTION (version checked)

    /**
     * A raid setting as {@code /rg arena raid <arena> set} takes it: {@code min}, {@code max}, {@code auto} (on/off),
     * {@code every} (time), {@code regrow} (on/off), {@code spread} (blocks), {@code open-after} (time), {@code open-mode}
     * ({@code all} or {@code random}).
     */
    Result raidSetting(ServerLevel level, String arenaId, int expectedVersion, String actor, String setting, String value);

    /** + EXTRACT, + GATEWAY, + SECRET DOOR: {@code kind} {@code chest}, {@code gateway} or {@code door}, a door's {@code place} (blank: any). */
    Result addRaidPoint(ServerLevel level, String arenaId, int expectedVersion, String actor, String kind, int x, int z, @Nullable String place);

    Result moveRaidPoint(ServerLevel level, String arenaId, int expectedVersion, String actor, int number, int x, int z);

    /** A door's place: {@code any}, {@code cave}, {@code structure} or {@code hill}. */
    Result setRaidPointPlace(ServerLevel level, String arenaId, int expectedVersion, String actor, int number, String place);

    Result deleteRaidPoint(ServerLevel level, String arenaId, int expectedVersion, String actor, int number);

    // ------------------------------------------------------------------ SCHEDULE (API 13, D470 to D479; version checked)

    /**
     * + TIME: a weekly start at {@code time} ({@code HH:MM}, 24-hour, in the network's zone) on {@code days} ({@code mon}
     * to {@code sun}; empty for every day), lasting {@code lengthSeconds} (0: the arena's own). Up to 200 (D480).
     */
    Result addScheduleTime(ServerLevel level, String arenaId, int expectedVersion, String actor, String time, List<String> days, int lengthSeconds);

    /** Changes start time {@code number} (from 1). */
    Result editScheduleTime(ServerLevel level, String arenaId, int expectedVersion, String actor, int number, String time, List<String> days, int lengthSeconds);

    Result deleteScheduleTime(ServerLevel level, String arenaId, int expectedVersion, String actor, int number);

    /** The warnings: any of 30, 10, 5 and 1 (minutes before), and whether "starting now" is announced. */
    Result setWarnings(ServerLevel level, String arenaId, int expectedVersion, String actor, List<Integer> minutes, boolean atStart);

    /** Who hears the announcements: {@code off}, {@code server} or {@code network}. */
    Result setReach(ServerLevel level, String arenaId, int expectedVersion, String actor, String reach);

    /** The fewest players a scheduled start needs (D472); an extraction arena's is its raid minimum. */
    Result setMinPlayers(ServerLevel level, String arenaId, int expectedVersion, String actor, int players);

    /**
     * The events coming up on the network in the next 7 days, earliest first: this server's, and what the other servers
     * last told it (they tell every 5 minutes and when a schedule changes; arenas with reach {@code off} are left out).
     */
    List<ArenaInfo.Upcoming> upcoming(MinecraftServer server);

    // ------------------------------------------------------------------ actions (no version)

    /** START: a battle (or a raid's 10-second warning) of {@code seconds}, or null for the arena's last time. */
    Result start(ServerLevel level, String arenaId, String actor, @Nullable Integer seconds);

    /** STOP: ends the battle or raid (found loot goes to the raiders' stashes), or cancels a raid that is starting. */
    Result stop(ServerLevel level, String arenaId, String actor);

    /** REGENERATE: regrows the terrain from {@code profile}, or null for the next. */
    Result regrow(ServerLevel level, String arenaId, String actor, @Nullable String profile);

    /** CRASHED: a fighter or raider who logged out is not penalised (fighters) or keeps their found loot (raiders). */
    Result markCrashed(ServerLevel level, String actor, String playerName);

    /** Signs an online player up for the next raid, as {@code /rg arena raid <arena> signup}. */
    Result signUp(ServerLevel level, String arenaId, String actor, UUID player);

    /** Takes a player off whatever raid sign-up they are on. */
    Result cancelSignUp(ServerLevel level, String actor, UUID player);

    // ------------------------------------------------------------------ profiles and loot tiers (shared, no version)

    Result createProfile(ServerLevel level, String actor, String name);

    Result copyProfile(ServerLevel level, String actor, String from, String name);

    Result deleteProfile(ServerLevel level, String actor, String profile);

    /** A profile setting as {@code /rg arena profile set} takes it, e.g. {@code hills rolling} or {@code biome add minecraft:savanna}. */
    Result setProfile(ServerLevel level, String actor, String profile, String setting);

    /** A profile's random structures: {@code add} (value: structure), {@code count}, {@code tier}, {@code del} ({@code index} from 0). */
    Result editRandomStructures(ServerLevel level, String actor, String profile, String what, int index, String value);

    /**
     * A loot tier's setting, as the LOOT TIERS screen: {@code name} text, {@code chest} {@code lootr} or {@code shared},
     * {@code add} table, {@code remove} table, {@code scale} number (the guards' scale).
     */
    Result editLootTier(ServerLevel level, String actor, String tier, String what, String value);

    // ------------------------------------------------------------------ the raid stash (D414: see, give back, clear)

    /** Copies of a player's stash on this server, oldest first. */
    List<ItemStack> stash(MinecraftServer server, UUID player);

    /** Their raid record on this server. */
    ArenaInfo.RaidRecord record(MinecraftServer server, UUID player);

    /** Gives stacks back into a player's stash (online or not), e.g. loot lost to a bug. */
    Result addToStash(MinecraftServer server, String actor, UUID player, List<ItemStack> stacks);

    /** Removes stack {@code index} (from 0) of a player's stash, if it is still {@code expected} (item and count). */
    Result removeFromStash(MinecraftServer server, String actor, UUID player, int index, ItemStack expected);

    /** Empties a player's stash. */
    Result clearStash(MinecraftServer server, String actor, UUID player);
}
