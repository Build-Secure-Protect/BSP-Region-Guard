#!/usr/bin/env python3
"""Writes every generated asset of BSP Region Guard: the language file, item models and item textures. Edit this
script, never the output. Textures are 16 x 16 pixel maps drawn with a palette; the PNG encoder is pure Python so no
package needs installing.

  python3 tools/gen_assets.py
"""
import json
import struct
import zlib
from pathlib import Path

DATA = Path(__file__).resolve().parent.parent / "src/main/resources/data/bsp_region_guard"
ASSETS = Path(__file__).resolve().parent.parent / "src/main/resources/assets/bsp_region_guard"

LANG = {
    "item.bsp_region_guard.region_wand": "Region Wand",
    "item.bsp_region_guard.raid_key": "Raid Key",
    "bsp_region_guard.name": "BSP Region Guard",
    "key.categories.bsp_region_guard": "BSP Region Guard",
    "key.bsp_region_guard.show_regions": "Show regions",
    "key.bsp_region_guard.battle_panel": "Open battle panel",
    "block.bsp_region_guard.arena_viewer": "Arena Viewer",
    "key.bsp_region_guard.arena_map": "Arena map (while watching)",
    "block.bsp_region_guard.insurance_stand": "Insurance Stand",
    "block.bsp_region_guard.extraction_chest": "Extraction Chest",
    "block.bsp_region_guard.gateway_pad": "Main Gateway",
    "block.bsp_region_guard.vault_door": "Secret Door",
    "block.bsp_region_guard.raid_gate": "Raid Gate",
    "block.bsp_region_guard.stash": "Stash",
}

# Screen text (client/Tr.java looks these up as gui.bsp_region_guard.<key>; %s marks a value filled in; keys ending
# in .one / .many are the singular and plural of a count). tools/check_lang.py checks the code against this table.
GUI = {
    "a_fixed_price_for_this_whole_region_the_buyer_be": "a fixed price for this whole region; the buyer becomes its owner",
    "add": "+ ADD",
    "add_a_player": "+ ADD A PLAYER",
    "add_member": "+ add",
    "all_flags": "ALL FLAGS",
    "any_rank_may_enter_entry_still_applies": "any rank may enter (entry still applies)",
    "arrive_16_in": "arrive 16 in",
    "blocks_around_the_mine_where_only_the_mine_can_b": "blocks around the mine where only the mine can be dug",
    "border_around": "around %s, %s",
    "border_hint": "width [centre x z] - off removes it",
    "border_wide": "BORDER %s wide",
    "bought_for_origin": "bought for %s, origin: %s",
    "bounds_from_to": "%s  to  %s",
    "bounds_size": "%s x %s x %s = %s blocks, %s on the ground",
    "buyer_may_set": "BUYER MAY SET: %s",
    "buying_happens_in_bsp_core_s_shop_screen_or_with": "Players buy at BSP Core's Land Office (block, or by finishing an outline with the wand).",
    "cancel": "CANCEL",
    "cause.enter": "ENTER",
    "cause.exit": "EXIT",
    "cause.shutdown": "SHUTDOWN",
    "cause.timer": "TIMER",
    "change": "CHANGE",
    "changes_save_at_once_esc_closes": "Changes save at once. Esc closes.",
    "claim_bought_for": " - bought for %s pieces",
    "claim_flag_command": "/claim flag %s %s <value>",
    "claim_in": "in %s - ",
    "claim_index": " - %s of %s",
    "claims_used": "%s of %s claims used here",
    "clear": "CLEAR",
    "config": "config",
    "cross_server_destinations_server_world_are_carri": "cross-server destinations (server/world) are carried out by BSP Teleport",
    "delete": "DELETE",
    "display_name_enter_to_save": "display name, Enter to save",
    "edge.arrive_at": "x %s, z %s.",
    "edge.arrive_in": "You arrive in %s near",
    "edge.beyond": "Beyond this edge is",
    "edge.east": "east",
    "edge.its_end": "its End",
    "edge.its_nether": "its Nether",
    "edge.its_overworld": "its Overworld",
    "edge.north": "north",
    "edge.south": "south",
    "edge.title": "THE EDGE OF THE WORLD",
    "edge.west": "west",
    "edge_leads_to": "THE %s EDGE LEADS TO",
    "edit": "edit",
    "empty_add_blocks_below_e_g_minecraft_stone_90_mi": "empty: EDIT FILL below picks the blocks and their shares",
    "enlarge": "ENLARGE",
    "enlarge_outline_a_bigger_plot_around_this_one_wi": "ENLARGE: outline a bigger plot around this one with the tool first",
    "esc_stay": "Esc = stay",
    "fill_table": "FILL TABLE",
    "filter.all": "ALL",
    "filter.claim": "CLAIM",
    "filter.mine": "MINE",
    "filter.prot": "PROT",
    "filter.sale": "SALE",
    "flags_from_parent": " - %s from parent",
    "flags_summary": "%s set - %s inherit",
    "for_sale_at": "for sale at %s",
    "for_sale_in_this_world": "FOR SALE IN THIS WORLD",
    "give_up_refund": "give up returns half of %s pieces to your bank",
    "give_up_this_claim": "GIVE UP THIS CLAIM",
    "go": "GO",
    "grey_follow_the_area_s_rule": "grey = follow the area's rule",
    "higher_wins_where_regions_overlap": "higher wins where regions overlap",
    "inherited_from_parent": "%s flags inherited from the parent: see FLAGS (violet hints)",
    "interval": "INTERVAL",
    "its_edge": "its %s edge",
    "largest_side_in_blocks_empty_uses_the_config": "largest side in blocks; empty uses the config",
    "link": "+ LINK",
    "links_need_shared_storage": "links need shared storage",
    "plots_here": "PLOTS HERE",
    "ranks_more": "%s more: scroll for them",
    "fill.edit": "EDIT FILL",
    "fill.title": "MINE FILL - %s",
    "fill.size": "%s x %s x %s = %s blocks",
    "fill.block": "BLOCK",
    "fill.rest": "REST",
    "fill.percent": "share in percent",
    "fill.total": "TOTAL OF THE MINE",
    "fill.save": "SAVE",
    "fill.more": "%s more: scroll",
    "fill.add_hint": "Click a block on the right to add it.",
    "fill.bad_number": "Shares are numbers like 8 or 0.5.",
    "fill.zero": "Every block needs a share above 0.",
    "fill.rest_empty": "The REST block has nothing left: lower the other shares.",
    "fill.left": "%s left to share out, or mark a block REST to fill it.",
    "fill.too_much": "%s too much.",
    "fill.rest_hint": "The REST block fills what is left and is the mine's base; the others grow as veins.",
    "fill.biggest_hint": "The biggest share is the mine's base; the others grow as veins.",
    "fill.already": "%s is in the mine already.",
    "fill.full": "A mine takes at most %s blocks.",
    "fill.first_is_rest": "Added. The first block fills the rest; add ores and give them shares.",
    "fill.type_share": "Added %s: type its share.",
    "look.button": "LOOK",
    "look.title": "PLOT LOOK - %s",
    "look.marker": "MARKER",
    "look_marker.outline": "OUTLINE ONLY",
    "look_marker.arrow": "ARROW",
    "look_marker.sphere": "SPHERE",
    "look_marker.beacon": "BEACON",
    "look_marker.sign": "SIGN",
    "look.colour": "COLOUR",
    "look.size": "MARKER SIZE",
    "look.name_size": "NAME SIZE",
    "look.height": "HEIGHT",
    "look.block": "1 block",
    "look.blocks": "%s blocks",
    "look.shows_while_for_sale": "Shows while for sale. Hidden once bought. Copies with the plot.",
    "look.turn_left": "< TURN",
    "look.turn_right": "TURN >",
    "look.drag_to_turn": "drag to turn; not to scale",
    "look.save": "SAVE",
    "look.for_sale": "FOR SALE",
    "look.price_example": "price",
    "bought.title": "You bought %s",
    "bought.question": "Teleport to the middle of your new plot?",
    "bought.teleport": "TELEPORT",
    "amount_pieces": "%s pieces",
    "amount_coin": "%s %s coin",
    "amount_coins": "%s %s coins",
    "worth_copper": "coins worth %s copper",
    "price_in_coins_0_takes_it_off_sale": "price in coins of the lit tier (none lit: the config's tier); 0 takes it off sale",
    "coins_per_block_of_ground_0_closes_the_area": "coins of the lit tier per block of ground; 0 closes the area",
    "coin_tier.copper": "COPPER",
    "coin_tier.gold": "GOLD",
    "coin_tier.diamond": "DIAMOND",
    "coin_tier.netherite": "NETHERITE",
    "coin_tier.illyrium": "ILLYRIUM",
    "plots_max": "MAX %s",
    "plots_max_config": "MAX: CONFIG",
    "plot_limit_world_hint": "plots one player may own in this world (ranks can raise it); empty uses the config",
    "plot_limit_none": "Plots per player inside: no limit",
    "plot_limit_is": "Plots per player inside: %s",
    "plot_limit_hint": "most plots one player may own inside this region; empty for no limit",
    "plots_allow": "ALLOW",
    "plots_refuse": "REFUSE",
    "plots_config": "CONFIG",
    "plots_rule.not_pvp": "allowed: not a PvP world",
    "plots_rule.pvp_denied": "allowed: pvp is denied",
    "plots_rule.world_allows": "allowed in this PvP world",
    "plots_rule.config_allows": "allowed (config)",
    "plots_rule.world_refuses": "refused: PvP world",
    "plots_rule.config_refuses": "refused: PvP world (config)",
    "loading": "loading",
    "lowest_world_default": "lowest (world default)",
    "luckperms_group_name_enter_to_add": "LuckPerms group name, Enter to add",
    "luckperms_was_not_found_on_this_server_so_no_ran": "LuckPerms was not found on this server, so no ranks are listed. You can still type one:",
    "made_on": "made on %s",
    "make_shell": "MAKE SHELL",
    "make_this_a_mine": "MAKE THIS A MINE",
    "mine_kept": "Mine settings kept. Blocks in the fill table: %s.",
    "mine_kept_back": "MAKE THIS A MINE brings them back. It does not refill until then.",
    "making_it_a_mine_allows_breaking_and_refuses_pla": "Making it a mine allows breaking and refuses placing inside.",
    "map_scale.many": "1 px = %s blocks - wheel zooms - click a region - double-click opens FLAGS",
    "map_scale.one": "1 px = %s block - wheel zooms - click a region - double-click opens FLAGS",
    "max_size": "MAX SIZE",
    "may_build_and_pass_entry_rules": "may build and pass entry rules",
    "may_edit_the_region_and_build": "may edit the region and build",
    "mem": "+MEM",
    "member_count.many": "%s members",
    "member_count.one": "%s member",
    "members": "MEMBERS",
    "message_enter_to_save_empty_clears": "message, Enter to save, empty clears",
    "messages": "MESSAGES",
    "meta_parent": " - parent %s",
    "meta_priority": " - priority %s",
    "min_size": "MIN SIZE",
    "more_border_link": "+ more: /rg border link %s <server> <world> <side>",
    "more_mine": "+ %s more (see /rg mine info)",
    "more_triggers": "+ more: /rg trigger list %s",
    "move_players_on_entering_leaving_a_timer_or_serv": "move players on entering, leaving, a timer, or server shutdown",
    "move_spawn": "MOVE SPAWN",
    "my_claim": "My claim",
    "my_claim_title": "MY CLAIM",
    "n_more": "+ %s more",
    "name": "NAME",
    "new": "+ NEW",
    "new_region_id_enter_to_create_from_the_wand_sele": "new region id, Enter: from the wand selection, or click its corners on the map",
    "no_automatic_reset": "no automatic reset",
    "no_border": "NO BORDER",
    "no_other_server_s_world_with_a_border_and_a_free": "No other server's world with a border and a free edge is known.",
    "no_regions_match": "no regions match",
    "no_storage": "no storage",
    "none": "none",
    "not_a_mine_a_mine_refills_itself_with_the_blocks": "Not a mine. A mine refills itself with the blocks you list, on a timer, and lets anyone inside dig.",
    "not_for_sale": "not for sale",
    "not_open": "not open",
    "not_set": "not set",
    "not_set_normal_respawn": "not set: normal respawn",
    "not_set_the_top_of_the_region_s_centre": "not set: the top of the region's centre",
    "nothing_for_sale_right_now": "nothing for sale right now",
    "ok": "OK",
    "only_these_ranks_may_enter_besides_members": "only these ranks may enter, besides members",
    "open_area": "OPEN AREA",
    "open_cost": "%s per block, plots %s to %s blocks a side",
    "or_with_claim_buy_open_areas_let_you_outline_you": "Land Office. Open areas let you outline your own plot with the plot tool.",
    "own": "+OWN",
    "owned_claim": "OWNED CLAIM",
    "owner_count.many": "%s owners",
    "owner_count.one": "%s owner",
    "owners": "OWNERS",
    "parent_label": "PARENT  ",
    "parent_region_id_enter_to_set_empty_for_none": "parent region id, Enter to set, empty for none",
    "pick_a_claim": "Pick a claim.",
    "pick_a_region_on_the_left_or_select_two_corners": "Pick a region on the left, or select two corners with the wand and press + NEW.",
    "picker_row": "%s - its %s edge - %s wide",
    "player_name_enter_to_add": "player name, Enter to add",
    "player_name_then_own_or_mem": "player name, then +OWN or +MEM",
    "players_inside_are_moved_to_the_spawn_or_above_t": "players inside are moved to the spawn (or above the mine) when it resets; warnings 60 s and 10 s before",
    "players_outline_their_own_plot_inside_and_pay_pe": "players outline their own plot inside and pay per block of ground",
    "plot_for_sale": "PLOT FOR SALE",
    "plot_tool": "PLOT TOOL",
    "plots_for_sale_are_the_gold_boxes_in_the_world_b": "Plots for sale are the gold boxes in the world; buy them at a",
    "price_in_shatter_pieces_0_takes_it_off_sale": "price in Shatter Pieces; 0 takes it off sale",
    "priority_label": "PRIORITY  ",
    "quoted": "\"%s\"",
    "ranks_that_may_enter": "RANKS THAT MAY ENTER",
    "really_give_up": "REALLY GIVE UP?",
    "region_count.many": "%s regions",
    "region_count.one": "%s region",
    "regions": "Regions",
    "regions_hidden": "Regions hidden.",
    "regions_in": "REGIONS - %s",
    "regions_shown": "Regions shown.",
    "reset": "RESET",
    "reset_every": "every %s s, next in %s s",
    "reset_now": "RESET NOW",
    "resize_shell": "RESIZE SHELL",
    "respawn_point": "RESPAWN POINT",
    "rules": "RULES",
    "sale_line_open": "  open area: outline your own plot",
    "sale_line_plot": "  plot",
    "search_regions": "search regions",
    "seconds_between_resets_empty_stops_them": "seconds between resets; empty stops them",
    "select": "SELECT",
    "set": "SET",
    "set_a_border": "set a border",
    "set_a_border_there_this_list_reads_the_shared_st": "Set a border there; this list reads the shared storage when the tab opens.",
    "set_cost": "SET COST",
    "set_here": "SET HERE",
    "set_only": "SET ONLY",
    "set_price": "SET PRICE",
    "set_small": "set",
    "set_spawn": "SET SPAWN",
    "shatter_pieces_per_block_of_ground_0_closes_the": "Shatter Pieces per block of ground; 0 closes the area",
    "side.east": "EAST",
    "side.north": "NORTH",
    "side.south": "SOUTH",
    "side.west": "WEST",
    "smallest_side_in_blocks_empty_uses_the_config": "smallest side in blocks; empty uses the config",
    "state.allow": "allow",
    "state.deny": "deny",
    "state.inh": "inh",
    "stay": "STAY",
    "sure": "SURE?",
    "tab.access": "ACCESS",
    "tab.arena": "ARENA",
    "tab.border": "BORDER",
    "tab.flags": "FLAGS",
    "tab.info": "INFO",
    "tab.map": "MAP",
    "tab.mine": "MINE",
    "tab.ranks": "RANKS",
    "tab.sale": "SALE",
    "tab.teleport": "TELEPORT",
    "teleport": "TELEPORT",
    "teleport_point": "TELEPORT POINT",
    "the_admin_has_not_allowed_any_rules_on_this_plot": "the admin has not allowed any rules on this plot",
    "the_config_list": "the config list",
    "the_heaviest_block_fills_the_mine_the_others_gro": "the REST (or biggest) block is the base, the others grow as veins",
    "the_owner_gives_it_up_with_claim_abandon_an_admi": "The owner gives it up with /claim abandon; an admin can too. An admin plot then goes back on sale.",
    "the_whole_world": "the whole world",
    "the_world_default_applies_everywhere_no_other_re": "The world default applies everywhere no other region decides.",
    "the_world_default_cannot_be_a_mine": "The world default cannot be a mine.",
    "the_world_default_cannot_be_sold": "The world default cannot be sold.",
    "this_server": "this server",
    "travel": "TRAVEL",
    "trigger_hint": "here | world x y z | server/world x y z [message]",
    "trigger_hint_timer": "seconds, then: here | world x y z | server/world x y z [message]",
    "triggers": "TRIGGERS",
    "type": "TYPE",
    "type.arena": "PvP arena",
    "type.claim": "claim",
    "type.global": "world default",
    "type.mine": "mine",
    "type.open_for_buying": "open",
    "type.plot_for_sale": "for sale",
    "type.protected": "protected",
    "type.remote": "other server",
    "type_a_rank": "+ TYPE A RANK",
    "unset_flags_take_the_parent_s_values": "unset flags take the parent's values",
    "version_changed": "version %s - changed %s min ago",
    "waiting_for_the_server": "waiting for the server",
    "wand": "WAND",
    "where": "%s - %s x %s x %s - %s - %s",
    "who_may_build_here": "WHO MAY BUILD HERE",
    "x": "[x] ",
    "you_have_no_claim_in_this_world_yet": "You have no claim in this world yet.",
    "your_plot_and_what_is_around_it_wheel_zooms": "your plot and what is around it - wheel zooms",
    "fire_spreads": "fire spreads",
    "items_may_be_dropped": "items may be dropped",
    "items_may_be_picked_up": "items may be picked up",
    "mobs_spawn_inside": "mobs spawn inside",
    "on_entering": "on entering",
    "on_leaving": "on leaving",
    "pvp_inside": "PvP inside",
    "strangers_may_break_blocks": "strangers may break blocks",
    "strangers_may_build": "strangers may build",
    "strangers_may_enter": "strangers may enter",
    "strangers_may_leave": "strangers may leave",
    "strangers_may_open_chests": "strangers may open chests",
    "strangers_may_place_blocks": "strangers may place blocks",
    "strangers_may_ride": "strangers may ride",
    "strangers_may_sleep_here": "strangers may sleep here",
    "strangers_may_use_doors_and_switches": "strangers may use doors and switches",
    "strangers_may_use_machines_and_animals": "strangers may use machines and animals",
    "tnt_explodes": "TNT explodes",
    "when_refused": "when refused",
    "inherits": "inherits %s",
    "search_label": "search",
    "value_label": "value",
    "server_label": "SERVER",
    "server_index": "%s of %s",
    "read_only": "READ-ONLY",
    "back_to": "BACK TO %s",
    "arena.alive": "%s of %s left",
    "arena.battle": "BATTLE",
    "arena.box": "BOX",
    "arena.circle": "CIRCLE",
    "arena.combat_log": "COMBAT LOG",
    "arena.crashed": "CRASHED",
    "arena.died": "died",
    "arena.esc_closes": "Esc closes",
    "arena.exit": "EXIT SPOT",
    "arena.exit_none": "none: normal respawn",
    "arena.fighters": "FIGHTERS",
    "arena.fighters_hint": "inside when it started",
    "arena.fighting": "in the fight",
    "arena.full_settings": "FULL SETTINGS",
    "arena.go_there": "GO THERE",
    "arena.height": "HEIGHT",
    "arena.height_range": "%s to %s",
    "arena.hexagon": "HEX",
    "arena.logged_out": "logged out",
    "arena.late": "logged out, %s to return",
    "arena.login_after": "to come back",
    "arena.marked_crashed": "crashed, no penalty",
    "arena.login_time": "LOGIN TIME",
    "arena.make": "MAKE ARENA",
    "arena.more": "%s more",
    "arena.next": "next:",
    "arena.no_arenas": "No arenas in this world.",
    "arena.no_battle": "Fighters show here during a battle.",
    "arena.no_fighters": "Nobody was inside at the start.",
    "arena.not": "Not an arena. An arena has battles on a timer, an exit spot and regrown terrain.",
    "arena.not_hint": "Making it an arena turns PvP, breaking and placing off between battles.",
    "arena.of": "of %s",
    "arena.off": "OFF",
    "arena.on": "ON",
    "arena.open_panel": "OPEN BATTLE PANEL",
    "arena.panel_title": "BATTLE",
    "arena.pvp": "PVP",
    "arena.pvp_off": "PVP OFF",
    "arena.pvp_on": "PVP ON",
    "arena.random": "RANDOM",
    "arena.ready": "no battle",
    "arena.regenerate": "REGENERATE",
    "arena.rotate": "ROTATE",
    "arena.running.many": "running, %s fighters",
    "arena.running.one": "running, %s fighter",
    "arena.set_here": "SET HERE",
    "arena.shape": "SHAPE",
    "arena.start": "START",
    "arena.stop": "STOP",
    "arena.terrain": "TERRAIN",
    "arena.never_grown": "never grown",
    "arena.grown_now": "last: %s, just now",
    "arena.grown_ago": "last: %s, %s min ago",
    "arena.regrowing": "Regrowing: %s",
    "arena.none_ticked": "No profile ticked: PROFILES, or /rg arena use",
    "arena.ticked": "in rotation: %s",
    "arena.time_hint": "battle time: 10:00, 10m or 90s; Enter starts it",
    "arena.world_default": "The world default can't be an arena.",
    "hills.canyons": "CANYONS",
    "hills.extreme": "EXTREME",
    "hills.flat": "FLAT",
    "hills.gentle": "GENTLE",
    "hills.hilly": "HILLY",
    "hills.plateaus": "PLATEAUS",
    "hills.rolling": "ROLLING",
    "profiles.add": "+ ADD",
    "profiles.add_hint": "any loaded biome, by mod",
    "profiles.air": "air: room to fight above",
    "profiles.biomes": "BIOMES",
    "profiles.caves": "CAVES",
    "profiles.caves_possible": "Terrain %s deep: caves possible.",
    "profiles.copy": "COPY",
    "profiles.deepslate": "DEEPSLATE",
    "profiles.deepslate_line": "DEEPSLATE %s: y %s",
    "profiles.delete": "DELETE",
    "profiles.depth": "DEPTH",
    "profiles.depth_line": "DEPTH %s: y %s",
    "profiles.empty": "No profiles yet: + NEW",
    "profiles.floor": "y %s floor",
    "profiles.for": "for %s (%s, y %s to %s)",
    "profiles.hills": "HILLS",
    "profiles.in_rotation": "IN ROTATION",
    "profiles.in_rotation_short": "in rotation",
    "profiles.layout": "LAYOUT",
    "profiles.name": "NAME",
    "profiles.new": "+ NEW",
    "profiles.new_name": "Profile",
    "profiles.next_random": "next: at random",
    "profiles.next_up": "next up: %s",
    "profiles.no_biomes": "No biome matches.",
    "profiles.none": "Pick a profile on the left, or make one with + NEW.",
    "profiles.not_used": "not used",
    "profiles.nothing_ticked": "nothing in rotation yet",
    "profiles.one_random": "ONE AT RANDOM",
    "profiles.patches": "PATCHES",
    "profiles.plants": "PLANTS",
    "profiles.search": "search biomes",
    "profiles.sure": "SURE?",
    "profiles.this_arena": "THIS ARENA",
    "profiles.title": "TERRAIN PROFILES",
    "profiles.too_shallow": "Terrain %s deep: too shallow for caves (needs %s).",
    "settings.announce": "ANNOUNCE",
    "settings.back": "BACK",
    "settings.glance": "AT A GLANCE",
    "settings.glance_exit": "exit spot %s",
    "settings.glance_log": "combat log on, %s to come back",
    "settings.glance_log_off": "combat log off",
    "settings.glance_no_exit": "no exit spot: normal respawn",
    "settings.glance_podium": "podium: %s of 3 spots set",
    "settings.glance_shape": "%s, y %s",
    "settings.go": "GO",
    "settings.network_off": "shared storage is off: this server only",
    "settings.not_set": "not set",
    "settings.open": "ARENA SETTINGS",
    "settings_page.battle": "BATTLE",
    "settings_page.cameras": "CAMERAS",
    "settings_page.insurance": "INSURANCE",
    "settings_page.podium": "PODIUM & SKY",
    "settings_page.terrain": "TERRAIN",
    "settings_place.1": "1st",
    "settings_place.2": "2nd",
    "settings_place.3": "3rd",
    "settings.podium": "PODIUM",
    "settings.podium_hint": "the top three go here when a battle ends with winners",
    "settings.profiles": "TERRAIN PROFILES",
    "settings.saves_at_once": "Changes save at once. Esc or BACK returns.",
    "settings.sky": "SKY TIMER",
    "settings.sky_east": "east",
    "settings.sky_everyone": "everyone in this world sees it",
    "settings.sky_height": "height",
    "settings.sky_hint": "blocks above the top and from the centre; Enter saves",
    "settings.sky_size": "size",
    "settings.sky_south": "south",
    "settings.style": "STYLE",
    "sky_style.blocky": "BLOCKY",
    "sky_style.minimal": "MINIMAL",
    "sky_style.neon": "NEON",
    "sky_style.scoreboard": "SCOREBOARD",
    "settings.terrain_hint": "Never regrows while anyone is inside or during a battle.",
    "settings.this_server": "THIS SERVER",
    "settings.time_hint": "battle and login times: 10:00, 10m or 90s; Enter saves",
    "settings.title": "ARENA SETTINGS",
    "settings.to": "to",
    "settings.whole_network": "WHOLE NETWORK",
    "back_warp": "BACK WARP",
    "back_warp_hint": "/back out of this mine leads to this warp; with none, to the reset spawn",
    "back_warp_input": "a BSP Teleport warp name; empty clears it",
    "back_warp_none": "none (reset spawn)",
    "read_only_hint": "another server's regions: nothing can be changed here",
    "this_server_overlay": "+ THIS SERVER",
    "wipe_all.one": "WIPE THE %s CLAIM",
    "wipe_all.many": "WIPE ALL %s CLAIMS",
    "wipe_title": "WIPE EVERY CLAIM IN %s",
    "wipe_summary.one": "This removes the %s claim (%s player) in this world.",
    "wipe_summary.many": "This removes all %s claims (%s players) in this world, bought plots included.",
    "wipe_none": "There are no claims in this world.",
    "wipe_note": "A backup is written first (RESTORE below puts it back). Admins online are told. Other worlds and servers are not touched.",
    "wipe_type": "Type",
    "wipe_then": "below, then WIPE",
    "wipe_left": "%s s left",
    "wipe_ask": "ASK FOR A CODE",
    "wipe_backups": "BACKUPS",
    "wipe_no_backups": "no backups yet",
    "wipe_code_hint": "the four-digit code above",
    "wipe_button": "WIPE",
    "wipe_footer": "the same steps as /rg claims wipe",
    # banned blocks editor (D56)
    "tab.banned": "BANNED",
    "banned_blocks": "Banned blocks",
    "banned_title": "%s - BANNED BLOCKS",
    "done": "DONE",
    "drop_with_rule": "DROP WITH RULE",
    "rule.place": "PLACE",
    "rule.use": "USE",
    "rule.break": "BREAK",
    "rule.carry": "CARRY",
    "ban_whole_mod": "BAN WHOLE MOD",
    "banned_hint_1": "Drop blocks on the left (shift-click works too). Right-click a slot to step through its rules.",
    "banned_hint_2": "Drag a banned block back here, or press x, to allow it again.",
    "search_blocks": "Search blocks",
    "search_blocks_hint": "search, or @mod",
    "search_results": "%s found",
    "nothing_banned_yet": "Nothing banned here. Drag blocks in.",
    "hover_a_banned_block": "Hover a banned block to see its rules.",
    "remove_entry": "x REMOVE",
    "whole_mod": "every block of %s",
    "tag_entry": "tag %s",
    "group_count": "%s items",
    "group_count_one": "1 item",
    "group_count_found": "%s of %s items",
    "tag_no_match": "No items in it match the search.",
    "mod_no_items": "This mod has no items on your game.",
    "tag_open": "OPEN",
    "tag_back": "< BACK",
    "tag_no_items": "No items are in this tag on your game.",
    "in_entry": "%s (in %s)",
    "member_of_tag": "Part of the tag: change it in its datapack, or remove the whole tag.",
    "member_of_mod": "Part of the whole-mod ban: removing it frees the whole mod.",
    "tag_field": "Ban a tag",
    "tag_field_hint": "#tag, Enter",
    "tag_bad_id": "%s is not a tag id.",
    "tag_not_loaded": "No tag %s is loaded. Is its datapack installed?",
    "banned_now": "%s: %s",
    "freed_now": "%s is allowed again.",
    "banned_popup_title": "YOU CAN'T BRING THESE INTO %s",
    "banned_popup_remove": "Remove them from your inventory to enter.",
    "banned_popup_chest": "A chest outside the region will keep them safe.",
    "banned_popup_more": "and %s more",
    # plot map (D57 to D66)
    "plot_map": "Plot map",
    "plot_map_button": "MAP",
    # B6, B7 (D71 to D80): sizes, vertical fill, regions without corners, corners on the plot map
    "size": "SIZE",
    "size_from": "FROM",
    "size_to": "TO",
    "size_hint": "click a number, type, Enter saves - Esc puts it back",
    "size_field_0": "from x",
    "size_field_1": "from y",
    "size_field_2": "from z",
    "size_field_3": "to x",
    "size_field_4": "to y",
    "size_field_5": "to z",
    "vertical_fill": "VERTICAL FILL",
    "vertical_fill_range": "VERTICAL FILL  %s to %s",
    "set_corners_on_map": "SET CORNERS ON MAP",
    "use_wand_selection": "USE WAND SELECTION",
    "no_corners_short": "NO CORNERS",
    "no_corners_yet": "NO CORNERS YET - it protects nothing until they are set",
    "no_corners_hint": "click them on the plot map, or use the wand selection",
    "no_corners_where": "no corners yet - %s - %s",
    "pm_copy_of": "COPY OF %s",
    "pm_moving": "MOVING %s",
    "pm_corners_for": "CORNERS FOR %s",
    "pm_click_first_corner": "click the first corner of %s (drag to pan) - under the cursor: x %s, z %s",
    "pm_click_second_corner": "first corner x %s, z %s - click the second corner (x %s, z %s)",
    "pm_heights_run": "the height runs from %s to %s, lower first",
    "pm_corners_size": "x %s, z %s to x %s, z %s: %s x %s, y %s to %s",
    "pm_to": "to",
    "pm_min_y": "lowest y",
    "pm_max_y": "highest y",
    "search_plots": "search regions",
    "plot_name": "Name of the copy",
    "unlocked": "UNLOCKED",
    "pm_open": "OPEN",
    "pm_no_plots": "No regions here.",
    "pm_regions": "REGIONS",
    # the region map's modes and tools (D82 to D91)
    "mode.region": "REGION",
    "mode.plot": "PLOT",
    "mode.mine": "MINE",
    "tool.pick": "PICK",
    "tool.draw": "DRAW",
    "tool.reshape": "RESHAPE",
    "pm_reset": "RESET",
    "pm_shell": "SHELL",
    "pm_space_pans": "SPACE or right-drag pans",
    "pm_draw_hint": "drag a box, or click two corners - SPACE or right-drag pans",
    "pm_draw_second": "first corner x %s, z %s - click the second corner (x %s, z %s)",
    "pm_new.region": "NEW REGION",
    "pm_new.plot": "NEW PLOT FOR SALE",
    "pm_new.mine": "NEW MINE",
    "pm_id": "ID",
    "pm_price": "PRICE",
    "pm_type_an_id": "type an id: letters, digits, _ or -",
    "pm_id_taken": "a region with that id is already here",
    "pm_needs_price": "a plot for sale needs a price above 0",
    "pm_create": "CREATE",
    "pm_reshape_of": "RESHAPE %s",
    "pm_reshape_hint": "drag a side or corner; Esc or CANCEL stops",
    "pm_pick_to_reshape": "click a region to reshape it",
    "pm_done": "DONE",
    "pm_reset_shape": "RESET",
    "pm_editable": "you are here - editable",
    "pm_undo": "UNDO (%s)",
    "pm_redo": "REDO (%s)",
    "pm_size": "%s x %s, y %s to %s, priority %s",
    "pm_owner": "owned by %s",
    "pm_copy": "COPY",
    "pm_unlock": "UNLOCK",
    "pm_lock": "LOCK",
    "pm_rotate": "ROTATE",
    "pm_snap": "SNAP",
    "pm_confirm": "CONFIRM",
    "pm_fits": "fits at x %s, z %s, y %s to %s - click the copy to drag it",
    "pm_overlaps": "partly overlaps %s",
    "pm_priority_above": "inside %s: priority must be above %s",
    "pm_move_anyway": "MOVE IT",
    "pm_move_blocks": "MOVE BLOCKS",
    "pm_copy_blocks": "COPY BLOCKS",
    "pm_backup": "BACKUP",
    "pm_backups": "BACKUPS",
    "pm_no_backups": "no backups yet",
    "pm_restore_sure": "SURE? RESTORE %s",
    "restore": "RESTORE",
    "close": "CLOSE",
    # BANNED HERE: what players see of a region's banned lists (D133 to D139)
    "banned_here": "BANNED HERE",
    "banned_here_sub": "%s: %s items",
    "banned_here_world": "this world",
    "banned_here_all": "ALL %s",
    "player_rule.place": "PLACE",
    "player_rule.use": "USE",
    "player_rule.break": "BREAK",
    "player_rule.carry": "BRING IN",
    "banned_here_nothing": "Nothing is banned here.",
    "banned_here_no_match": "Nothing banned matches the search.",
    "banned_here_hover": "Point at an item to see what you can't do with it here.",
    "banned_here_keep_hint": "You can still keep these in chests here.",
    "banned_here_carry_hint": "BRING IN items can't come into this region at all.",
    "banned_button": "BANNED",
    "banned_button_tip": "Blocks and items banned in %s. Click to see them.",
    "bought.banned.one": "%s block or item is banned here.",
    "bought.banned.many": "%s blocks and items are banned here.",
    # OFFICE PLOTS: which plots a Land Office lists (D140 to D148)
    "office_plots": "OFFICE PLOTS",
    "office_at": "Land Office at %s, %s, %s - %s",
    "office_lists": "LISTS",
    "office_every": "EVERY PLOT",
    "office_chosen": "CHOSEN",
    "office_listed": "%s of %s plots listed here",
    "office_tab_plots": "PLOTS",
    "office_tab_groups": "GROUPS",
    "office_search": "Search plots or groups",
    "office_no_plots": "No plots for sale in this world.",
    "office_open": "OPEN",
    "office_tick_shown": "TICK ALL SHOWN",
    "office_clear": "CLEAR",
    "office_group_of": "Group of %s:",
    "office_no_group": "no group",
    "office_in_group": "group %s",
    "office_no_groups": "No groups yet. Make one below.",
    "office_group_count.one": "%s plot",
    "office_group_count.many": "%s plots",
    "office_new_group": "New group name",
    "office_more_groups.one": "+ %s more group",
    "office_more_groups.many": "+ %s more groups",
    "office_add_group": "+ ADD GROUP",
    "office_map_hint": "Click a plot to tick it. Teal: ticked. Gold: in a ticked group.",
    "office_is_listed": "listed at this office",
    "office_not_listed": "not listed here",
    "office_hint_every": "This office lists every plot for sale in the world. Tick plots or groups to choose.",
    "office_hint_chosen": "Lists the ticked plots and every plot in the ticked groups. Copies of a ticked plot are ticked too.",
    "list.visitors": "VISITORS",
    "list.owners": "OWNERS",
    "list.members": "MEMBERS",
    "list_hint.owners": "What owners may do. Inherit: owners may build.",
    "list_hint.members": "Members' starting values. The owner changes them.",
    "list_locked": "denied for owners, so members too",
    "list_owner_set": "the owner set %s for members; that wins",
    "list_inherit.owners_may": "inherit: owners may (plot rule)",
    "list_inherit.as_visitors": "inherit: same as visitors",
    "list_inherit.as_owners": "inherit: same as owners",
    "buyer_chip": "BUYER",
    "buyer_chips_hint": "Chosen with the BUYER chips on FLAGS, VISITORS.",
    "buyer_nothing": "nothing",
    "members_may_build": "members may build",
    "members_may_break_blocks": "members may break blocks",
    "members_may_place_blocks": "members may place blocks",
    "members_may_open_chests": "members may open chests",
    "members_may_use_doors_and_switches": "members may use doors and switches",
    "members_may_use_machines_and_animals": "members may use machines and animals",
    "members_may_ride": "members may ride",
    "members_may_sleep_here": "members may sleep here",
    "members_may_use_lighters": "members may use lighters",
    "members_may_hurt_animals": "members may hurt animals",
    "members_may_drop_items": "members may drop items",
    "members_may_pick_up_items": "members may pick up items",
    "members_set_by_plot": "Faded: set by the plot. You can't change it for members.",
    # E3: the arena map (D316), the watch overlay (D317) and the CAMERAS page (D321)
    "watch_map.title": "WATCH: %s",
    "watch_map.battle": "BATTLE %s left",
    "watch_map.no_battle": "NO BATTLE NOW",
    "watch_map.fighters": "%s of %s fighters left",
    "watch_map.regrowing": "REGROWING %s",
    "watch_map.cameras": "CAMERAS",
    "watch_map.none": "No cameras yet.",
    "watch_map.none_long": "This arena has no cameras yet.",
    "watch_map.click": "Click an arrow or a name to watch.",
    "watch_map.switch": "Click another camera to switch to it.",
    "watch_map.close": "CLOSE",
    "watch_map.looking": "%s, looking %s",
    "facing.south": "south",
    "facing.south_west": "south-west",
    "facing.west": "west",
    "facing.north_west": "north-west",
    "facing.north": "north",
    "facing.north_east": "north-east",
    "facing.east": "east",
    "facing.south_east": "south-east",
    "facing.down": "down",
    "facing.up": "up",
    "watch.live": "LIVE",
    "watch.camera": "CAM %s of %s  %s",
    "watch.fighters": "%s of %s fighters left",
    "watch.no_battle": "No battle now",
    "watch.hint": "\u25c0 %s   %s \u25b6 camera  \u00b7  %s map  \u00b7  %s / Esc leave",
    "cameras.title": "CAMERAS",
    "cameras.count": "%s of %s",
    "cameras.none": "No cameras yet. Stand where a camera should be, look the way it should look, then ADD HERE.",
    "cameras.sure": "SURE?",
    "cameras.del": "DEL",
    "cameras.rename": "RENAME",
    "cameras.rename_hint": "New name for %s, then RENAME or Enter. Esc cancels.",
    "cameras.add_here": "ADD HERE",
    "cameras.full": "%s cameras already: delete one to add another.",
    "cameras.add_hint": "Where you stand, looking your way. No name: the next Camera N.",
    "cameras.name_hint": "name (optional)",
    "cameras.linked": "VIEWERS & SIGNS",
    "cameras.viewers.one": "1 Arena Viewer",
    "cameras.viewers.many": "%s Arena Viewers",
    "cameras.signs.one": "1 viewing sign",
    "cameras.signs.many": "%s viewing signs",
    "cameras.link_sign": "LINK SIGN",
    "cameras.sign_hint": "Look at a sign, then click.",
    "cameras.viewer_hint": "Viewers: right-click one with the Region Wand to link it.",
    "cameras.map": "MAP",
    "cameras.map_hint": "Click an arrow to go to that camera.",
    # E4: the Insurance Stand's shop (D332) and the INSURANCE page (D333)
    "shop.title": "INSURANCE",
    "shop.next_not_started": "NEXT BATTLE: not started",
    "shop.battle_running": "BATTLE RUNNING: %s left. Cover now is for the next one",
    "shop.not_covered": "You are not covered",
    "shop.covered": "Covered: %s, %s per stack",
    "shop.in_use": "Your %s cover is in use in this battle",
    "shop.none": "No cover sold here yet.",
    "shop.fighting": "You're fighting in this battle. Buy cover for the next one when it's over.",
    "shop.in_use_hint": "Your cover is in use in this battle.",
    "shop.all_back": "everything you had comes back",
    "shop.chance": "each stack's chance to come back",
    "shop.free": "free",
    "shop.pieces": "%s pieces",
    "shop.coins": "%s copper in coins",
    "shop.from_bank": "from your bank",
    "shop.from_coins": "paid with the Shatter Coins you carry",
    "shop.buy": "BUY",
    "shop.cancel": "CANCEL",
    "shop.in_use_button": "IN USE",
    "shop.how": "How it works",
    "shop.how_text": "If you die in the next battle here, everything drops as usual. Afterwards you get copies of what the cover keeps: only what you carry now and still carry when you die. Loot picked up in the arena is never covered. If you don't fight in that battle, your money comes back. CANCEL pays it back until the battle starts.",
    "shop.containers": "Shulker boxes and bundles come back empty: take them into the arena at your own risk.",
    "shop.you_have": "YOU HAVE  %s  ·  %s",
    "shop.close": "CLOSE",
    "insurance.add": "+ TIER",
    "insurance.chance": "per stack",
    "insurance.price": "PRICE",
    "insurance.pieces": "PIECES",
    "insurance.coins": "COINS",
    "insurance.delete": "DELETE",
    "insurance.enter_saves": "Enter saves the name and price",
    "insurance.stands_title": "STANDS AND COVER",
    "insurance.stands.one": "1 Insurance Stand linked",
    "insurance.stands.many": "%s Insurance Stands linked",
    "insurance.covered.one": "1 player covered",
    "insurance.covered.many": "%s players covered",
    "insurance.live": "(in battle)",
    "insurance.nobody": "Nobody is covered for the next battle yet.",
    "insurance.link_hint": "Link a stand: right-click it with the Region Wand. A tier changed or deleted leaves cover already bought as it was.",
    # E6 part 1: the arena planner (D352) and LOOT TIERS (D353)
    "plan.title": "PLANNER",
    "plan.planner": "PLANNER",
    "plan.reroll": "REROLL",
    "plan.next_growth": "the next growth, as it will grow",
    "plan.not_next": "not the next profile: GROW NOW grows it",
    "plan.no_profile": "no profile yet",
    "plan.pinned": "PINNED HERE",
    "plan.random": "RANDOM (THIS PROFILE)",
    "plan.no_pins": "No pins yet.",
    "plan.no_random": "None yet.",
    "plan.skipped.one": "1 random structure found no spot",
    "plan.skipped.many": "%s random structures found no spot",
    "plan.add_pin": "+ PIN",
    "plan.add_random": "+ RANDOM",
    "plan.turn": "TURN",
    "plan.rnd": "RND",
    "plan.loot": "LOOT",
    "plan.guards": "GUARDS",
    "plan.does_not_fit": "Skipped: %s",
    "plan.move": "MOVE",
    "plan.no_guards": "none",
    "plan.boss": "BOSS",
    "plan.add_boss": "+ BOSS",
    "plan.add_mob": "+ MOB",
    "plan.pick_boss": "ADD A BOSS",
    "plan.pick_mob": "ADD A MOB",
    "plan.random_boss": "random boss",
    "plan.no_apotheosis": "No Apotheosis here: bosses come as vanilla mobs with gear.",
    "plan.every_profile": "GROWS WITH EVERY PROFILE",
    "plan.only_profile": "ONLY WITH %s",
    "plan.unpin": "UNPIN",
    "plan.pick_pin": "PIN A STRUCTURE",
    "plan.pick_random": "ADD A RANDOM STRUCTURE",
    "plan.search": "search structures",
    "plan.fits_arenas": "fits arenas",
    "plan.may_be_big": "may be big",
    "plan.none_found": "No structure matches.",
    "plan.grow": "GROW NOW",
    "plan.grow_sure": "SURE?",
    "plan.click_to_pin": "Click the map where %s goes. Esc cancels.",
    "plan.click_to_move": "Click the map where the pin goes. Esc cancels.",
    "plan.hint": "Wheel zooms, drag pans, click a pin. Dashed: random spots of this seed. Red: doesn't fit.",
    "loot.title": "LOOT TIERS",
    "loot.every_arena": "one list for every arena on this server",
    "loot.chest": "CHEST",
    "loot.lootr": "LOOTR",
    "loot.shared": "SHARED",
    "loot.lootr_hint": "each player gets their own loot",
    "loot.shared_hint": "one set of loot, fought over",
    "loot.tables": "LOOT TABLES",
    "loot.no_tables": "No tables: chests stay empty.",
    "loot.champion_empty": "Empty until the arena-only items are added.",
    "loot.add_hint": "+ table id, Enter",
    "loot.guards": "GUARDS",
    "loot.hint": "Changes save at once. A chest gets one of its tier's tables at random.",
    # extraction screens (X4): the Raid Gate (18A), the Extraction Chest (11A), the Stash (12C), the compass (14B),
    # the EXTRACTION page (13C) and the planner's raid points (D433)
    "gate.title": "RAID GATE",
    "gate.open": "SIGN-UP OPEN",
    "gate.open_auto": "SIGN-UP OPEN · starts in %s",
    "gate.starting": "STARTING IN %s",
    "gate.running": "RAID ON · %s left",
    "gate.signed": "%s of %s signed up",
    "gate.length": "raid %s",
    "gate.your_kit": "YOUR KIT",
    "gate.no_kit": "No kit",
    "gate.no_kit_hint": "You go in empty-handed. Buy a raid kit at the Raid Kit Shop.",
    "gate.kit_hint": "Bought at the Raid Kit Shop. Handed out when the raid starts.",
    "gate.pack": "EXTRACTION PACK",
    "gate.no_pack": "No pack",
    "gate.slots": "slots",
    "gate.pack_hint": "You can get %s stacks out of this raid. Without a pack: %s.",
    "gate.no_pack_hint": "You can get %s stacks out of this raid. A pack from the Raid Kit Shop gives more.",
    "gate.sign_up": "SIGN UP",
    "gate.cancel": "CANCEL MY SIGN-UP",
    "gate.cancel_other": "SIGNED UP FOR %s · CANCEL",
    "gate.running_button": "A RAID IS ON · SIGN UP WHEN IT ENDS",
    "gate.starting_button": "STARTING · SIGN UP FOR THE NEXT ONE",
    "gate.full": "FULL",
    "gate.warning": "Don't leave this server before or during the raid. Before it, you're taken off the sign-up. During it, come back within 10 minutes or you lose what you carry, kit included.",
    "gate.empty_handed": "No kit? You can go in empty-handed. Your own gear waits in the locker.",
    "gate.stash.one": "Stash: %s stack",
    "gate.stash.many": "Stash: %s stacks",
    "gate.close": "CLOSE",
    "chest.title": "EXTRACTION CHEST",
    "chest.number": "chest %s",
    "chest.extract.one": "EXTRACT %s STACK",
    "chest.extract.many": "EXTRACT %s STACKS",
    "chest.put_in": "PUT STACKS IN, THEN EXTRACT",
    "chest.allowance": "%s of %s stacks",
    "chest.rule": "10 s. Stay within 4 blocks. If you die, these items spill out.",
    "chest.limit.one": "Up to %s stack this time.",
    "chest.limit.many": "Up to %s stacks this time.",
    "chest.inventory": "YOUR INVENTORY",
    "chest.extracted.one": "Extracted this raid: %s stack",
    "chest.extracted.many": "Extracted this raid: %s stacks",
    "chest.kit_note": "KIT items and keys can't go in",
    "stash.title": "YOUR STASH",
    "stash.search": "search",
    "stash.sort": "SORT: %s",
    "stash_sort.newest": "NEWEST",
    "stash_sort.oldest": "OLDEST",
    "stash_sort.name": "NAME",
    "stash.stacks.one": "%s stack",
    "stash.stacks.many": "%s stacks",
    "stash.empty": "Your stash is empty.",
    "stash.no_match": "Nothing matches.",
    "stash.take_all": "TAKE ALL",
    "stash.page": "%s / %s",
    "stash.inventory": "YOUR INVENTORY (hotbar shown)",
    "stash.record": "YOUR RAID RECORD",
    "stash.raids": "RAIDS",
    "stash.got_out": "GOT OUT WITH LOOT",
    "stash.extracted": "STACKS EXTRACTED",
    "stash.lost": "STACKS LOST",
    "stash.kills": "KILLS",
    "stash.last": "LAST RAID",
    "stash.never": "never",
    "stash.today": "today %s",
    "stash.yesterday": "yesterday %s",
    "stash.how": "Loot you extract in raids on this server waits here. It never expires.",
    "stash.hint": "Click a stack to take it.",
    "stash.close": "CLOSE",
    "compass.chest": "Chest %s · %sm",
    "compass.gateway": "Gateway %s · %sm",
    "compass.line": "Extracted %s of %s stacks · %s raiders left",
    "settings_page.extraction": "EXTRACTION",
    "extraction.no_insurance": "Insurance isn't used in extraction arenas.",
    "extraction.mode": "MODE",
    "extraction.mode_pvp": "PVP",
    "extraction.mode_extraction": "EXTRACT",
    "extraction.is_pvp": "This arena runs PvP battles. Switch MODE to EXTRACT for raids.",
    "extraction.raid": "RAID",
    "extraction.length": "LENGTH",
    "extraction.length_hint": "set with START",
    "extraction.players": "PLAYERS",
    "extraction.auto": "AUTO START",
    "extraction.every": "every",
    "extraction.regrow": "REGROW AFTER",
    "extraction.spread": "SPAWN SPREAD",
    "extraction.blocks": "%s blocks",
    "extraction.extraction": "EXTRACTION",
    "extraction.opens_after": "OPENS AFTER",
    "extraction.enter": "Enter",
    "extraction.open": "OPEN",
    "extraction.all_at_once": "ALL AT ONCE",
    "extraction.random": "AT RANDOM",
    "extraction.countdown": "COUNTDOWN",
    "extraction.countdown_value": "10 s, up to 9 stacks",
    "extraction.points": "POINTS",
    "extraction.points_bad": "%s, %s didn't fit",
    "extraction.kits": "KITS",
    "extraction.kits_hint": "Raid kits and extraction packs are made and sold at BSP-Core's Raid Kit Shop. Without a pack a raider gets 13 stacks out.",
    "extraction.live": "LIVE",
    "extraction.state_running": "raid on",
    "extraction.state_starting": "starting",
    "extraction.state_auto": "auto start in %s",
    "extraction.state_waiting": "waiting for START",
    "extraction.in_raid": "In the raid",
    "extraction.out_loot": "Got out",
    "extraction.died": "Died",
    "extraction.missing": "Missing or stopped",
    "extraction.stacks_out": "Stacks extracted",
    "extraction.now": "Extracting now",
    "extraction.nobody": "nobody",
    "extraction.at_chest": "%s at chest %s",
    "extraction.at_gateway": "%s leaving by gateway %s",
    "extraction.signed_up": "Signed up: %s of %s",
    "extraction.nobody_signed": "Nobody yet. Players sign up at a Raid Gate.",
    "extraction.watch": "WATCH",
    "server_rule": "SERVER RULE",
    "no_totem_server": "No Shatter Totem placement anywhere on this server",
    "no_totem_server_source": "BSP Core config: restrictions.noTotemServers",
    "settings_page.schedule": "SCHEDULE",
    "schedule.week": "THIS WEEK",
    "schedule.no_next": "no start in the next 8 days",
    "schedule.next": "next start in %s",
    "schedule.mon": "Mon",
    "schedule.tue": "Tue",
    "schedule.wed": "Wed",
    "schedule.thu": "Thu",
    "schedule.fri": "Fri",
    "schedule.sat": "Sat",
    "schedule.sun": "Sun",
    "schedule.picked": "%s %s · length",
    "schedule.remove": "REMOVE",
    "schedule.hint": "Click a cell to add or remove a start. Right-click one to set its length. Wheel scrolls the day.",
    "schedule.arenas_length": "arena's",
    "schedule.warnings": "WARNINGS",
    "schedule.now": "STARTING",
    "schedule.min": "min",
    "schedule.reach": "REACH",
    "schedule.minimum": "MINIMUM",
    "schedule.players.one": "%s player",
    "schedule.players.many": "%s players",
    "schedule.min_hint": "fewer at a scheduled start: skipped and announced",
    "extraction.raid_return": "Raids ignore this: a raider who logs out has 10 minutes to come back.",
    "plan.raid_points": "RAID POINTS",
    "plan.no_points": "No raid points yet.",
    "plan.point_bad": "didn't fit",
    "plan_point.chest": "CHEST %s",
    "plan_point.gateway": "GATEWAY %s",
    "plan_point.door": "DOOR %s",
    "plan_place.any": "ANY",
    "plan_place.cave": "CAVE",
    "plan_place.structure": "STRUCTURE",
    "plan_place.hill": "HILL",
    "plan.add_extract": "+ EXTRACT",
    "plan.add_gateway": "+ GATEWAY",
    "plan.add_door": "+ SECRET DOOR",
    "plan.place": "PLACE",
    "plan.place_hint": "ANY tries a structure, then a cave, then a hill.",
    "plan.point_not_grown": "Not grown yet: it is placed at the next growth.",
    "plan.point_grown": "Placed at the last growth.",
    "plan.point_did_not_fit": "Didn't fit at the last growth: %s",
    "plan.delete": "DELETE",
    "plan_click.chest": "Click a spot for the new Extraction Chest. Right-click or Esc stops.",
    "plan_click.gateway": "Click a spot for the new gateway. Right-click or Esc stops.",
    "plan_click.door": "Click near where the secret door should go. Right-click or Esc stops.",
}
LANG.update({"gui.bsp_region_guard." + k: v for k, v in GUI.items()})

# ---------------------------------------------------------------- textures

PALETTE = {
    ".": (0, 0, 0, 0),
    "w": (92, 66, 40, 255),      # wood, dark
    "W": (130, 96, 58, 255),     # wood, light
    "s": (42, 47, 58, 255),      # steel band
    "S": (154, 163, 181, 255),   # steel band, lit
    "t": (25, 211, 176, 255),    # turquoise crystal
    "T": (168, 244, 228, 255),   # crystal highlight
    "g": (255, 210, 58, 255),    # gold tip
    # the Arena Viewer (D315, D319): polished blackstone and a glowing cyan lens
    "k": (28, 25, 32, 255),      # blackstone, dark
    "K": (48, 43, 54, 255),      # blackstone
    "m": (70, 64, 78, 255),      # blackstone, lit edge
    "c": (10, 150, 190, 255),    # lens, deep cyan
    "C": (40, 205, 235, 255),    # lens, cyan
    "L": (150, 245, 255, 255),   # lens, bright
    "H": (235, 255, 255, 255),   # lens, highlight
    # the Raid Key (17A, D420): an old brass key
    "o": (58, 42, 16, 255),      # outline
    "y": (240, 192, 64, 255),    # brass
    "Y": (184, 134, 42, 255),    # brass, shade
    "h": (255, 240, 160, 255),   # brass, highlight
}

RAID_KEY = [
    "..........oooo..",
    ".........ohhyyo.",
    "........ohyooYyo",
    "........oyo..oyo",
    "........oyo..oyo",
    "........oYyooYyo",
    ".........oYYYYo.",
    "........oyyYo...",
    ".......oyYo.....",
    "......oyYo......",
    ".....oyYo.......",
    "....oyYoo.......",
    "...oyYoyYo......",
    "..oyYo.oo.......",
    "..oYo...........",
    "...o............",
]

REGION_WAND = [
    "..............T.",
    ".............Tt.",
    "............Ttt.",
    "...........tttg.",
    "..........Sstt..",
    ".........sSs....",
    "........WwS.....",
    ".......Www......",
    "......Www.......",
    ".....Www........",
    "....Www.........",
    "...Www..........",
    "..Www...........",
    ".Www............",
    "ww..............",
    "w...............",
]

# the lens, seen from above: the model shows its middle 6 x 6 on the lens and all of it nowhere else
ARENA_VIEWER_LENS = [
    "cccccccccccccccc",
    "cccccccccccccccc",
    "ccccCCCCCCCCcccc",
    "cccCCCCCCCCCCccc",
    "ccCCCLLLLLLCCCcc",
    "ccCCLLLLLLLLCCcc",
    "ccCCLLHHLLLLCCcc",
    "ccCCLLHHHLLLCCcc",
    "ccCCLLLHLLLLCCcc",
    "ccCCLLLLLLLLCCcc",
    "ccCCCLLLLLLCCCcc",
    "cccCCLLLLLCCCccc",
    "ccccCCCCCCCCcccc",
    "ccccccCCCCcccccc",
    "cccccccccccccccc",
    "cccccccccccccccc",
]

# the plate's top: blackstone with a cyan ring round the lens (the plate runs 3 to 13, the lens 5 to 11)
ARENA_VIEWER_TOP = [
    "KKKKKKKKKKKKKKKK",
    "KKKKKKKKKKKKKKKK",
    "KKKKKKKKKKKKKKKK",
    "KKKmmmmmmmmmmKKK",
    "KKKmCCCCCCCCmKKK",
    "KKKmCkkkkkkCmKKK",
    "KKKmCkkkkkkCmKKK",
    "KKKmCkkkkkkCmKKK",
    "KKKmCkkkkkkCmKKK",
    "KKKmCkkkkkkCmKKK",
    "KKKmCkkkkkkCmKKK",
    "KKKmCCCCCCCCmKKK",
    "KKKmmmmmmmmmmKKK",
    "KKKKKKKKKKKKKKKK",
    "KKKKKKKKKKKKKKKK",
    "KKKKKKKKKKKKKKKK",
]


def arena_viewer_model():
    """Look 1A, the scrying pedestal (D315): a base, a slim column, a plate and a lens that glows (D319). The block's
    VoxelShape in ArenaViewerBlock follows these boxes."""
    stone = "minecraft:block/polished_blackstone"

    def box(frm, to, tex, top=None, light=False):
        faces = {d: {"texture": "#" + tex} for d in ("north", "east", "south", "west", "down")}
        faces["up"] = {"texture": "#" + (top or tex)}
        el = {"from": frm, "to": to, "faces": faces}
        if light:
            el["forge_data"] = {"block_light": 15, "sky_light": 15}
            el["shade"] = False
        return el

    return {
        "parent": "minecraft:block/block",
        "textures": {"particle": stone, "stone": stone, "top": "bsp_region_guard:block/arena_viewer_top",
                     "lens": "bsp_region_guard:block/arena_viewer_lens"},
        "elements": [
            box([2, 0, 2], [14, 3, 14], "stone"),
            box([5, 3, 5], [11, 11, 11], "stone"),
            box([3, 11, 3], [13, 13, 13], "stone", top="top"),
            box([5, 13, 5], [11, 14, 11], "lens", light=True),
        ],
    }


# ---------------------------------------------------------------- the Insurance Stand (look 4A, D331)
# Two by two in BSP-Core's steel, like BSP-Teleport's Access Shop: it uses BSP-Core's 64 x 64 machine atlas (a hard
# dependency) with the same tile spots. The lower block on the right as you face it is the controller and carries the
# whole model (x 0 to 32, y 0 to 32; the second column is the controller's clockwise neighbour, so +x here); the other
# three parts have an empty model. Front faces north (z = 0). InsuranceStandRenderer draws on the screen recess.
ATLAS = "bsp_core:block/machine_atlas"
UVU = 16 / 64
MATS = {"hull": (0, 0), "hull2": (16, 0), "mid": (48, 0), "trim": (0, 16), "turq": (32, 16), "steel": (0, 32), "amber": (16, 32), "screen": (48, 32)}
GLOW = {"turq", "amber"}
STAND_SCREEN = (4, 17, 28, 29)   # keep in step with InsuranceStandRenderer
STAND_SCREEN_FRONT = 10


def mbox(frm, to, mat):
    ox, oy = MATS[mat]
    w, h, d = to[0] - frm[0], to[1] - frm[1], to[2] - frm[2]
    dims = {"north": (w, h), "south": (w, h), "east": (d, h), "west": (d, h), "up": (w, d), "down": (w, d)}
    el = {"from": [round(v, 3) for v in frm], "to": [round(v, 3) for v in to], "faces": {}}
    for face, (fw, fh) in dims.items():
        fw, fh = min(fw, 16), min(fh, 16)
        el["faces"][face] = {"uv": [ox * UVU, oy * UVU, (ox + fw) * UVU, (oy + fh) * UVU], "texture": "#atlas"}
    if mat in GLOW:
        el["shade"] = False
        el["forge_data"] = {"block_light": 15, "sky_light": 15}
    return el


def stand_counter():
    e = [mbox([0, 0, 1], [32, 2, 15], "hull2")]
    # the kick plate's turquoise lights (the Access Shop has amber stripes)
    for i in range(4):
        x = 2 + i * 8
        e.append(mbox([x, 0.5, 0.85], [x + 4, 1.5, 1], "turq"))
    # the counter, its front panel with a raised shield badge, and its top with the amber coin slot
    e += [mbox([1, 2, 2], [31, 10, 14], "steel"), mbox([3, 3, 1.5], [29, 9, 2], "hull2")]
    e += [mbox([14, 4, 1.2], [18, 8.5, 1.5], "amber"), mbox([15, 3.4, 1.2], [17, 4, 1.5], "amber")]
    for x0, x1 in ((5, 12), (20, 27)):
        for i in range(3):
            y = 4 + i * 1.6
            e.append(mbox([x0, y, 1.3], [x1, y + 0.4, 1.5], "mid"))
    e += [mbox([0, 10, 1], [32, 11, 15], "hull2"), mbox([22, 11, 3], [28, 11.4, 6], "hull"), mbox([23, 11.4, 4], [27, 11.5, 5], "amber")]
    return e


def stand_monitor():
    e = [mbox([12, 11, 10], [20, 15, 14], "hull2")]
    for i in range(3):
        y = 11.6 + i * 1.2
        e.append(mbox([11.6, y, 9.8], [20.4, y + 0.5, 14.2], "trim"))
    x0, y0, x1, y1 = STAND_SCREEN
    e += [mbox([2, 15, 12], [30, 31, 15], "steel"),
          mbox([2, 15, 8], [30, y0, 12], "steel"), mbox([2, y1, 8], [30, 31, 12], "steel"),
          mbox([2, y0, 8], [x0, y1, 12], "steel"), mbox([x1, y0, 8], [30, y1, 12], "steel")]
    e.append(mbox([x0, y0, STAND_SCREEN_FRONT], [x1, y1, 12], "screen"))
    for x, y in ((3, 16), (29, 16), (3, 30), (29, 30)):
        e.append(mbox([x - 0.35, y - 0.35, 7.75], [x + 0.35, y + 0.35, 8], "trim"))
    # the hood, with the turquoise light strip under its edge (D331)
    e += [mbox([1.6, 30.6, 6], [30.4, 31.6, 15.4], "hull2"), mbox([4, 30.4, 6.4], [28, 30.6, 7], "turq")]
    for i in range(5):
        y = 18 + i * 2
        e += [mbox([1.9, y, 12.6], [2, y + 0.8, 14.6], "hull"), mbox([30, y, 12.6], [30.1, y + 0.8, 14.6], "hull")]
    return e


def stand_model(elements, item=False):
    m = {"parent": "minecraft:block/block", "render_type": "minecraft:cutout", "ambientocclusion": False,
         "textures": {"atlas": ATLAS, "particle": ATLAS}, "elements": elements}
    if item:
        m["display"] = {"gui": {"rotation": [30, 200, 0], "translation": [-2.2, -2.8, 0], "scale": [0.3, 0.3, 0.3]},
                        "ground": {"scale": [0.2, 0.2, 0.2]}, "fixed": {"translation": [-4, -4, 0], "scale": [0.45, 0.45, 0.45]},
                        "thirdperson_righthand": {"rotation": [75, 45, 0], "translation": [0, 2.5, 0], "scale": [0.15, 0.15, 0.15]},
                        "firstperson_righthand": {"rotation": [0, 45, 0], "translation": [0, -1, 0], "scale": [0.2, 0.2, 0.2]}}
    return m


def stand_blockstate():
    variants = {}
    for half in ("lower", "upper"):
        for wing in ("false", "true"):
            for facing, y in (("north", 0), ("east", 90), ("south", 180), ("west", 270)):
                main = half == "lower" and wing == "false"
                v = {"model": "bsp_region_guard:block/insurance_stand" if main else "bsp_region_guard:block/insurance_stand_part"}
                if y:
                    v["y"] = y
                variants[f"facing={facing},half={half},wing={wing}"] = v
    return {"variants": variants}


def png(rows):
    width, height = len(rows[0]), len(rows)
    raw = b""
    for row in rows:
        raw += b"\x00" + b"".join(bytes(PALETTE[c]) for c in row)

    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data) & 0xFFFFFFFF)

    return (b"\x89PNG\r\n\x1a\n"
            + chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(raw, 9))
            + chunk(b"IEND", b""))


def write(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(data if isinstance(data, bytes) else data.encode("utf-8"))
    print(path.relative_to(ASSETS.parent.parent.parent.parent))


def main():
    write(ASSETS / "lang/en_us.json", json.dumps(LANG, indent=2, ensure_ascii=False) + "\n")
    write(ASSETS / "models/item/region_wand.json", json.dumps({
        "parent": "item/handheld",
        "textures": {"layer0": "bsp_region_guard:item/region_wand"},
    }, indent=2) + "\n")
    write(ASSETS / "textures/item/region_wand.png", png(REGION_WAND))
    # E3: the Arena Viewer's look (D315, D319); the same model whichever way it faces
    write(ASSETS / "blockstates/arena_viewer.json", json.dumps({
        "variants": {f"facing={f}": {"model": "bsp_region_guard:block/arena_viewer", **({"y": y} if y else {})}
                     for f, y in (("north", 0), ("east", 90), ("south", 180), ("west", 270))},
    }, indent=2) + "\n")
    write(ASSETS / "models/block/arena_viewer.json", json.dumps(arena_viewer_model(), indent=2) + "\n")
    write(ASSETS / "models/item/arena_viewer.json", json.dumps({"parent": "bsp_region_guard:block/arena_viewer"}, indent=2) + "\n")
    write(ASSETS / "textures/block/arena_viewer_lens.png", png(ARENA_VIEWER_LENS))
    write(ASSETS / "textures/block/arena_viewer_top.png", png(ARENA_VIEWER_TOP))
    # E6: the arena loot tiers' own tables (D358): Legendary with strong vanilla loot, Champion empty for the owner's items
    def item(name, weight, lo=1, hi=1, enchant=0):
        e = {"type": "minecraft:item", "name": name, "weight": weight}
        functions = []
        if hi > 1:
            functions.append({"function": "minecraft:set_count", "count": {"type": "minecraft:uniform", "min": lo, "max": hi}})
        if enchant:
            functions.append({"function": "minecraft:enchant_with_levels", "levels": {"type": "minecraft:uniform", "min": enchant, "max": enchant + 9},
                              "treasure": True})
        if functions:
            e["functions"] = functions
        return e
    write(DATA / "loot_tables/chests/arena_legendary.json", json.dumps({
        "type": "minecraft:chest",
        "pools": [{"rolls": {"type": "minecraft:uniform", "min": 4, "max": 7}, "entries": [
            item("minecraft:diamond_sword", 4, enchant=30), item("minecraft:diamond_axe", 3, enchant=30),
            item("minecraft:diamond_helmet", 3, enchant=30), item("minecraft:diamond_chestplate", 3, enchant=30),
            item("minecraft:diamond_leggings", 3, enchant=30), item("minecraft:diamond_boots", 3, enchant=30),
            item("minecraft:bow", 3, enchant=30), item("minecraft:netherite_scrap", 6, 1, 3), item("minecraft:netherite_ingot", 2),
            item("minecraft:golden_apple", 8, 2, 4), item("minecraft:enchanted_golden_apple", 1), item("minecraft:totem_of_undying", 2),
            item("minecraft:diamond", 8, 3, 8), item("minecraft:experience_bottle", 6, 8, 16), item("minecraft:ender_pearl", 6, 4, 8),
        ]}],
    }, indent=2) + "\n")
    write(DATA / "loot_tables/chests/arena_champion.json", json.dumps({"type": "minecraft:chest", "pools": []}, indent=2) + "\n")
    # E4: the Insurance Stand (D331): drops itself (one stand for its four parts), no recipe
    whole = stand_counter() + stand_monitor()
    assert all(-16 <= v <= 32 for el in whole for v in el["from"] + el["to"]), "an element runs outside -16..32"
    write(ASSETS / "blockstates/insurance_stand.json", json.dumps(stand_blockstate(), indent=2) + "\n")
    write(ASSETS / "models/block/insurance_stand.json", json.dumps(stand_model(whole), indent=1) + "\n")
    write(ASSETS / "models/block/insurance_stand_part.json", json.dumps(stand_model([]), indent=1) + "\n")
    write(ASSETS / "models/item/insurance_stand.json", json.dumps(stand_model(whole, True), indent=1) + "\n")
    write(DATA / "loot_tables/blocks/insurance_stand.json", json.dumps({  # only the controller drops: one stand for four parts (audit)
        "type": "minecraft:block",
        "pools": [{"rolls": 1, "entries": [{"type": "minecraft:item", "name": "bsp_region_guard:insurance_stand"}],
                   "conditions": [{"condition": "minecraft:survives_explosion"},
                                  {"condition": "minecraft:block_state_property", "block": "bsp_region_guard:insurance_stand",
                                   "properties": {"half": "lower", "wing": "false"}}]}],
    }, indent=2) + "\n")
    # E3: the Arena Viewer drops itself when an admin breaks it (D304); no recipe
    write(DATA / "loot_tables/blocks/arena_viewer.json", json.dumps({
        "type": "minecraft:block",
        "pools": [{"rolls": 1, "entries": [{"type": "minecraft:item", "name": "bsp_region_guard:arena_viewer"}],
                   "conditions": [{"condition": "minecraft:survives_explosion"}]}],
    }, indent=2) + "\n")
    write_raid_blocks()  # extraction mode, X2


# ---------------------------------------------------------------- extraction mode, X2 (looks 9C, 15B, 16C; D418, D419)
# Each design is boxes (from, to, material) in pixels over the whole block, front facing north (z 0), +x the facing's
# clockwise side (east), as GridBlock lays its parts out. cut() splits it into one-block parts, each part's boxes moved
# into 0..16; the blockstate turns them with y 90 per step, like the Insurance Stand.
RING = {0: "hull", 1: "turq", 2: "amber"}


def cut(boxes, w, h, d):
    parts = {}
    for px in range(w):
        for py in range(h):
            for pz in range(d):
                i = px + w * (py + h * pz)
                lo = (px * 16, py * 16, pz * 16)
                out = []
                for frm, to, mat in boxes:
                    a = [max(frm[k], lo[k]) for k in range(3)]
                    b = [min(to[k], lo[k] + 16) for k in range(3)]
                    if all(b[k] - a[k] > 1e-6 for k in range(3)):
                        out.append(mbox([a[k] - lo[k] for k in range(3)], [b[k] - lo[k] for k in range(3)], mat))
                parts[i] = out
    return parts


def raid_model(elements):
    return {"parent": "minecraft:block/block", "render_type": "minecraft:cutout", "ambientocclusion": False,
            "textures": {"atlas": ATLAS, "particle": ATLAS}, "elements": elements}


def chest_boxes(phase):
    b = [([1, 0, 1], [15, 2, 15], "hull2"), ([2, 2, 2], [14, 10, 14], "steel"), ([1.8, 5, 1.8], [14.2, 6.5, 14.2], RING[phase]),
         ([2.5, 10, 2.5], [13.5, 12, 13.5], "hull2"), ([5, 12, 5], [11, 12.5, 11], "screen")]
    for x, z in ((1, 1), (13, 1), (1, 13), (13, 13)):
        b.append(([x, 2, z], [x + 2, 9, z + 2], "trim"))
    return b


def pad_boxes(phase):
    import math
    b = [([0, 0, 0], [80, 2.5, 80], "hull2"), ([3, 2.5, 3], [77, 2.8, 77], "steel"), ([32, 2.8, 32], [48, 3.1, 48], "screen")]
    for i in range(40):
        a = i / 40 * 2 * math.pi
        x, z = 40 + math.cos(a) * 28, 40 + math.sin(a) * 28
        b.append(([round(x - 1.4, 2), 2.8, round(z - 1.4, 2)], [round(x + 1.4, 2), 3.2, round(z + 1.4, 2)], RING[phase]))
    for x, z in ((2, 2), (72, 2), (2, 72), (72, 72)):
        b += [([x, 2.5, z], [x + 6, 14, z + 6], "hull"), ([x, 14, z], [x + 6, 15, z + 6], "amber"), ([x + 1, 6, z - 0.2], [x + 5, 7, z], RING[phase])]
    return b


def vault_boxes(open_):
    import math
    cells = {}
    for cx in range(0, 48, 2):
        for cy in range(0, 48, 2):
            d = math.hypot(cx + 1 - 24, cy + 1 - 24)
            if d >= 23:
                m = ("hull2", 0)
            elif open_:
                m = None
            elif 19.5 < d < 21.5:
                m = ("turq", 0.5)
            elif d < 7:
                m = ("hull", 0.5)
            elif (abs(cx + 1 - 24) < 1.5 or abs(cy + 1 - 24) < 1.5) and 8 < d < 19:
                m = ("mid", 0.5)
            else:
                m = ("steel", 1)
            if m:
                cells[(cx, cy)] = m
    b = []
    for cy in range(0, 48, 2):  # each row's runs of one material as one box
        run = None
        for cx in range(0, 50, 2):
            m = cells.get((cx, cy)) if cx < 48 else None
            if run and m != run[0]:
                b.append(([run[1], cy, run[0][1]], [cx, cy + 2, 6], run[0][0]))
                run = None
            if m and not run:
                run = (m, cx)
    b.append(([0, 0, 6], [48, 48, 16], "hull"))  # the wall behind
    if open_:
        b.append(([2, 2, 5.5], [46, 46, 6], "screen"))  # the dark way out behind the open door
    else:
        b.append(([23, 18, 0], [25, 30, 0.5], "screen"))  # the key slot
    return b


def gate_boxes():
    return [([0, 0, 1], [32, 2, 15], "hull2"), ([1, 2, 3], [31, 30, 14], "steel"), ([4, 0.5, 0.8], [28, 1.5, 1], "amber"),
            ([3, 13, 2.4], [29, 28.5, 3], "hull"), ([4, 14, 2], [28, 28, 2.4], "screen"), ([10, 5, 2.5], [22, 11, 3], "trim"),
            ([12, 6.5, 2.2], [20, 9.5, 2.5], "turq"), ([0, 30, 1], [32, 32, 15], "hull2"), ([1, 29.5, 2.4], [31, 30, 3], "turq")]


def stash_boxes():
    b = [([1, 0, 2], [15, 31, 15], "steel"), ([0.5, 31, 1.5], [15.5, 32, 15.5], "hull")]
    for y in (1, 9, 17, 24):
        b += [([2, y, 1.5], [14, y + 7, 2], "hull2"), ([6, y + 5, 1.2], [10, y + 5.8, 1.5], "turq")]
    return b


def grid_blockstate(name, w, h, d, extra):
    """extra: list of (property=value string, model suffix) pairs; '' for none."""
    variants = {}
    for i in range(w * h * d):
        for facing, y in (("north", 0), ("east", 90), ("south", 180), ("west", 270)):
            for prop, suffix in extra:
                key = f"facing={facing},part={i}" + ("," + prop if prop else "")
                v = {"model": f"bsp_region_guard:block/{name}{suffix}_{i}"}
                if y:
                    v["y"] = y
                variants[key] = v
    return {"variants": variants}


def write_raid_blocks():
    # the Extraction Chest: one block, three phases
    write(ASSETS / "blockstates/extraction_chest.json", json.dumps({"variants": {
        f"facing={f},phase={p}": {"model": f"bsp_region_guard:block/extraction_chest_{p}", **({"y": y} if y else {})}
        for f, y in (("north", 0), ("east", 90), ("south", 180), ("west", 270)) for p in range(3)}}, indent=1) + "\n")
    for p in range(3):
        write(ASSETS / f"models/block/extraction_chest_{p}.json", json.dumps(raid_model([mbox(f, t, m) for f, t, m in chest_boxes(p)]), indent=1) + "\n")
    # the main gateway: 25 parts, three phases
    write(ASSETS / "blockstates/gateway_pad.json", json.dumps(grid_blockstate("gateway_pad", 5, 1, 5, [(f"phase={p}", f"_{p}") for p in range(3)]), indent=1) + "\n")
    for p in range(3):
        for i, els in cut(pad_boxes(p), 5, 1, 5).items():
            write(ASSETS / f"models/block/gateway_pad_{p}_{i}.json", json.dumps(raid_model(els), indent=1) + "\n")
    # the secret door: 9 parts, shut or open
    write(ASSETS / "blockstates/vault_door.json", json.dumps(grid_blockstate("vault_door", 3, 3, 1, [("open=false", "_shut"), ("open=true", "_open")]), indent=1) + "\n")
    for open_ in (False, True):
        for i, els in cut(vault_boxes(open_), 3, 3, 1).items():
            write(ASSETS / f"models/block/vault_door_{'open' if open_ else 'shut'}_{i}.json", json.dumps(raid_model(els), indent=1) + "\n")
    # the Raid Gate and the Stash: placed by admins, the controller drops one
    for name, boxes, w, h in (("raid_gate", gate_boxes(), 2, 2), ("stash", stash_boxes(), 1, 2)):
        write(ASSETS / f"blockstates/{name}.json", json.dumps(grid_blockstate(name, w, h, 1, [("", "")]), indent=1) + "\n")
        for i, els in cut(boxes, w, h, 1).items():
            write(ASSETS / f"models/block/{name}_{i}.json", json.dumps(raid_model(els), indent=1) + "\n")
        whole = [mbox(f, t, m) for f, t, m in boxes]
        scale = 0.3 if w == 2 else 0.45
        item = raid_model(whole)
        item["display"] = {"gui": {"rotation": [30, 200, 0], "translation": [-2 if w == 2 else 0, -2.8, 0], "scale": [scale, scale, scale]},
                           "ground": {"scale": [0.2, 0.2, 0.2]}, "fixed": {"scale": [0.45, 0.45, 0.45]},
                           "thirdperson_righthand": {"rotation": [75, 45, 0], "translation": [0, 2.5, 0], "scale": [0.15, 0.15, 0.15]},
                           "firstperson_righthand": {"rotation": [0, 45, 0], "translation": [0, -1, 0], "scale": [0.2, 0.2, 0.2]}}
        write(ASSETS / f"models/item/{name}.json", json.dumps(item, indent=1) + "\n")
        write(DATA / f"loot_tables/blocks/{name}.json", json.dumps({
            "type": "minecraft:block",
            "pools": [{"rolls": 1, "entries": [{"type": "minecraft:item", "name": f"bsp_region_guard:{name}"}],
                       "conditions": [{"condition": "minecraft:survives_explosion"},
                                      {"condition": "minecraft:block_state_property", "block": f"bsp_region_guard:{name}", "properties": {"part": "0"}}]}],
        }, indent=2) + "\n")
    # the Raid Key (17A)
    write(ASSETS / "models/item/raid_key.json", json.dumps({"parent": "item/generated", "textures": {"layer0": "bsp_region_guard:item/raid_key"}}, indent=2) + "\n")
    write(ASSETS / "textures/item/raid_key.png", png(RAID_KEY))


if __name__ == "__main__":
    main()
