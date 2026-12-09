package com.mrgregles.bsp_region_guard.gametest;

import com.mrgregles.bsp_region_guard.BSPRegionGuard;
import com.mrgregles.bsp_region_guard.api.Cuboid;
import com.mrgregles.bsp_region_guard.command.RegionEdits;
import com.mrgregles.bsp_region_guard.compat.BspCore;
import com.mrgregles.bsp_region_guard.flag.Flags;
import com.mrgregles.bsp_region_guard.flag.State;
import com.mrgregles.bsp_region_guard.region.Region;
import com.mrgregles.bsp_region_guard.region.RegionQuery;
import com.mrgregles.bsp_region_guard.region.RegionShape;
import com.mrgregles.bsp_region_guard.region.RegionStore;
import com.mrgregles.bsp_region_guard.region.RegionType;
import com.mrgregles.bsp_region_guard.selection.Selection;
import com.mrgregles.bsp_region_guard.selection.Selections;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;

/** PvP arenas, step A (D209 to D213): circle and hexagon shapes, the wand's shape for admins, arena define and height. */
@GameTestHolder(BSPRegionGuard.MODID)
@PrefixGameTestTemplate(false)
public class ArenaGameTests {
    private static final String EMPTY = "empty";

    private static boolean in(RegionShape shape, Cuboid box, BlockPos centre, int dx, int dz) {
        return shape.contains(box, centre.getX() + dx, centre.getY(), centre.getZ() + dz);
    }

    @GameTest(template = EMPTY)
    public void circles_and_hexagons_hold_the_right_blocks(GameTestHelper h) {
        BlockPos c = new BlockPos(100, 70, -40);

        Cuboid circle = RegionShape.CIRCLE.wandBox(c, c.offset(3, 5, 4)); // 3-4-5: radius 5
        h.assertTrue(circle.equals(new Cuboid(95, 70, -45, 105, 133, -35)), "radius 5 around the centre, 64 high from the lower click: " + circle);
        h.assertTrue(in(RegionShape.CIRCLE, circle, c, 0, 0) && in(RegionShape.CIRCLE, circle, c, 5, 0) && in(RegionShape.CIRCLE, circle, c, 0, -5), "centre and the four tips");
        h.assertTrue(in(RegionShape.CIRCLE, circle, c, 3, 4), "on the rim (3, 4)");
        h.assertFalse(in(RegionShape.CIRCLE, circle, c, 4, 4), "(4, 4) is past a radius of 5");
        h.assertFalse(in(RegionShape.CIRCLE, circle, c, 5, 5), "the box's corner is outside the circle");
        h.assertFalse(RegionShape.CIRCLE.contains(circle, c.getX(), 69, c.getZ()), "below the bottom");
        h.assertTrue(RegionShape.CIRCLE.contains(circle, c.getX(), 133, c.getZ()) && !RegionShape.CIRCLE.contains(circle, c.getX(), 134, c.getZ()), "64 blocks high");

        Cuboid hex = RegionShape.HEXAGON.wandBox(c.above(3), c.offset(6, 0, 0)); // radius 6, lower click at y 70
        h.assertTrue(hex.equals(new Cuboid(94, 70, -45, 106, 133, -35)), "flat sides 5 blocks north and south (6 x 0.87): " + hex);
        h.assertTrue(in(RegionShape.HEXAGON, hex, c, 6, 0) && in(RegionShape.HEXAGON, hex, c, -6, 0), "the east and west corners");
        h.assertTrue(in(RegionShape.HEXAGON, hex, c, 0, 5) && in(RegionShape.HEXAGON, hex, c, 3, -5), "along the flat north and south sides");
        h.assertFalse(in(RegionShape.HEXAGON, hex, c, 5, 5) || in(RegionShape.HEXAGON, hex, c, 6, 1), "the slanted sides cut the box's corners");

        h.assertTrue(RegionShape.radius(c, c) == 1 && RegionShape.radius(c, c.offset(5000, 0, 0)) == RegionShape.MAX_RADIUS, "radius at least 1 and at most the cap");
        h.assertTrue(RegionShape.BOX.next(true) == RegionShape.CIRCLE && RegionShape.HEXAGON.next(true) == RegionShape.BOX
                && RegionShape.BOX.next(false) == RegionShape.HEXAGON, "Shift + scroll goes round both ways");
        h.assertTrue(RegionShape.CIRCLE.area(circle) == 97 && RegionShape.BOX.area(circle) == 121, "area counts the blocks: " + RegionShape.CIRCLE.area(circle));
        h.succeed();
    }

    @GameTest(template = EMPTY)
    public void an_arena_protects_only_inside_its_circle_and_keeps_its_shape(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RegionStore store = RegionStore.get(level);
        BlockPos c = h.absolutePos(new BlockPos(8, 1, 8));
        Cuboid box = RegionShape.CIRCLE.wandBox(c, c.offset(6, 0, 0));
        RegionEdits.Result made = RegionEdits.create(level, "ar_circle", box, RegionShape.CIRCLE, 5, false);
        try {
            h.assertTrue(made.ok(), made.message());
            Region r = store.get("ar_circle");
            h.assertTrue(r.type() == RegionType.ARENA && r.shape() == RegionShape.CIRCLE, "a circle makes an arena (D227): " + r);
            h.assertTrue(r.flag(Flags.PVP) == State.DENY && r.flag(Flags.BLOCK_BREAK) == State.DENY && r.flag(Flags.BLOCK_PLACE) == State.DENY,
                    "between battles PvP, breaking and placing are off (D216)");
            h.assertTrue(RegionQuery.at(level, c).contains(r), "the centre is in the arena");
            h.assertTrue(RegionQuery.at(level, c.offset(6, 0, 0)).contains(r), "the edge is in the arena");
            BlockPos corner = c.offset(6, 0, 6);
            h.assertTrue(box.contains(corner) && !RegionQuery.at(level, corner).contains(r), "the box's corner is not in the circle");
            h.assertFalse(RegionQuery.allows(level, c, Flags.PVP, null), "no PvP inside");

            CompoundTag saved = r.save();
            h.assertTrue("circle".equals(saved.getString("shape")), "the shape is saved");
            h.assertTrue(Region.load(saved).shape() == RegionShape.CIRCLE, "and loaded");
            saved.remove("shape");
            h.assertTrue(Region.load(saved).shape() == RegionShape.BOX, "a save without a shape is a box");
            saved.putString("shape", "star");
            h.assertTrue(Region.load(saved).shape() == RegionShape.BOX, "an unknown shape reads as a box");

            // a circle can only be an arena; as a box it can be anything again
            RegionEdits.Result protect = RegionEdits.type(level, store, r, "protected");
            h.assertFalse(protect.ok(), "a circle can't become protected: " + protect.message());
            h.assertTrue(RegionEdits.arenaShape(store, r, "hexagon").ok() && r.shape() == RegionShape.HEXAGON, "circle to hexagon");
            h.assertFalse(RegionEdits.arenaShape(store, r, "star").ok(), "unknown shape refused");
            h.assertTrue(RegionEdits.arenaShape(store, r, "box").ok() && r.shape() == RegionShape.BOX, "back to a box");
            h.assertTrue(RegionQuery.at(level, corner).contains(r), "as a box it covers the corner");
            h.assertTrue(RegionEdits.type(level, store, r, "protected").ok() && r.type() == RegionType.PROTECTED, "a box can be protected again");
            h.assertFalse(RegionEdits.arenaShape(store, r, "circle").ok(), "circles are for arenas only (D209)");
            h.assertFalse(RegionEdits.redefine(level, store, r, box, RegionShape.CIRCLE).ok(), "nor through a redefine");
            h.assertTrue(RegionEdits.type(level, store, r, "arena").ok() && r.type() == RegionType.ARENA, "made an arena by type");
        } finally {
            store.remove("ar_circle");
        }
        h.succeed();
    }

    @GameTest(template = EMPTY)
    public void only_admins_pick_a_wand_shape_and_it_makes_arenas(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RegionStore store = RegionStore.get(level);
        ServerPlayer player = TestPlayers.mockServerPlayer(h);
        List<? extends String> previousAdmins = BspCore.setAdminNames(List.of());
        try {
            Selection sel = Selections.of(player);
            Selections.cycleShape(player, true);
            h.assertTrue(sel.shape() == RegionShape.BOX, "a player using the plot tool keeps boxes (D210)");

            BspCore.setAdminNames(List.of(player.getGameProfile().getName()));
            Selections.cycleShape(player, true);
            h.assertTrue(sel.shape() == RegionShape.CIRCLE, "an admin goes to CIRCLE");
            Selections.cycleShape(player, true);
            h.assertTrue(sel.shape() == RegionShape.HEXAGON, "then HEXAGON");
            Selections.cycleShape(player, false);
            h.assertTrue(sel.shape() == RegionShape.CIRCLE, "and back");

            BlockPos c = h.absolutePos(new BlockPos(5, 1, 5));
            sel.setPos1(level.dimension(), c);
            sel.setPos2(level.dimension(), c.offset(0, 2, 4));
            Cuboid box = RegionEdits.selectionIn(player);
            h.assertTrue(box != null && box.equals(new Cuboid(c.getX() - 4, c.getY(), c.getZ() - 4, c.getX() + 4, c.getY() + 63, c.getZ() + 4)),
                    "centre and edge give radius 4, 64 high: " + box);

            RegionEdits.Result plain = RegionEdits.create(player, "ar_wand", 0, false);
            h.assertTrue(plain.ok() && store.get("ar_wand").type() == RegionType.ARENA && store.get("ar_wand").shape() == RegionShape.CIRCLE,
                    "/rg define with a circle selection makes an arena: " + plain.message());

            // a plain region can't take a circle selection; an arena can
            sel.setShape(RegionShape.BOX);
            h.assertTrue(RegionEdits.create(player, "ar_wand_box", 0, false).ok(), "a box region");
            Region boxRegion = store.get("ar_wand_box");
            h.assertTrue(boxRegion.type() == RegionType.PROTECTED, "a box selection makes a protected region");
            sel.setShape(RegionShape.HEXAGON);
            h.assertFalse(RegionEdits.redefine(player, boxRegion).ok(), "a protected region refuses a hexagon selection");
            h.assertTrue(RegionEdits.redefine(player, store.get("ar_wand")).ok() && store.get("ar_wand").shape() == RegionShape.HEXAGON, "an arena takes it");

            // /rg arena define makes an arena of a box selection too
            sel.setShape(RegionShape.BOX);
            h.assertTrue(RegionEdits.create(player, "ar_wand_arena", 0, true).ok(), "arena define");
            h.assertTrue(store.get("ar_wand_arena").type() == RegionType.ARENA && store.get("ar_wand_arena").shape() == RegionShape.BOX, "a box arena");

            // select keeps a region's shape and exact box; a new click goes back to the wand's reading
            h.assertTrue(RegionEdits.selectBounds(player, store.get("ar_wand")).ok(), "select the hexagon arena");
            h.assertTrue(sel.shape() == RegionShape.HEXAGON && store.get("ar_wand").bounds().equals(sel.cuboid()), "the selection is the arena itself");

            // a copied circle carries on from its centre: a new edge click keeps the centre (audit)
            h.assertTrue(RegionEdits.selectBounds(player, store.get("ar_wand")).ok(), "select the arena again");
            Cuboid copied = store.get("ar_wand").bounds();
            BlockPos centre = new BlockPos((copied.minX() + copied.maxX()) / 2, copied.minY(), (copied.minZ() + copied.maxZ()) / 2);
            h.assertTrue(centre.equals(sel.pos1()), "the first click is the centre: " + sel.pos1());
            sel.setPos2(level.dimension(), centre.offset(7, 0, 0));
            Cuboid redrawn = sel.cuboid();
            h.assertTrue(redrawn.minX() == centre.getX() - 7 && redrawn.maxX() == centre.getX() + 7, "radius 7 around the same centre: " + redrawn);

            // claims always read the clicks as corners (audit)
            sel.setShape(RegionShape.CIRCLE);
            Cuboid claim = Selections.boxForClaims(player);
            h.assertTrue(sel.shape() == RegionShape.BOX && claim.equals(Cuboid.of(sel.pos1(), sel.pos2())), "claims put the wand back on boxes: " + claim);

            // losing admin rights puts the wand back on boxes at the next click
            sel.setShape(RegionShape.CIRCLE);
            BspCore.setAdminNames(List.of());
            Selections.keepShapeAllowed(player);
            h.assertTrue(sel.shape() == RegionShape.BOX, "no longer an admin: boxes");
        } finally {
            BspCore.setAdminNames(new ArrayList<>(previousAdmins));
            store.remove("ar_wand");
            store.remove("ar_wand_box");
            store.remove("ar_wand_arena");
            Selections.forget(player.getUUID());
            player.discard();
        }
        h.succeed();
    }

    @GameTest(template = EMPTY)
    public void an_arena_s_height_changes_and_keeps_its_sides(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        RegionStore store = RegionStore.get(level);
        BlockPos c = h.absolutePos(new BlockPos(5, 1, 5));
        Cuboid box = RegionShape.HEXAGON.wandBox(c, c.offset(4, 0, 0));
        RegionEdits.create(level, "ar_height", box, RegionShape.HEXAGON, 0, true);
        try {
            Region r = store.get("ar_height");
            RegionEdits.Result raised = RegionEdits.height(level, store, r, c.getY() + 20, c.getY() - 2);
            h.assertTrue(raised.ok(), raised.message());
            Cuboid now = r.bounds();
            h.assertTrue(now.minY() == c.getY() - 2 && now.maxY() == c.getY() + 20, "bottom and top in either order: " + now);
            h.assertTrue(now.minX() == box.minX() && now.maxZ() == box.maxZ() && r.shape() == RegionShape.HEXAGON, "sides and shape kept");
            h.assertFalse(RegionEdits.height(level, store, r, level.getMinBuildHeight() - 1, c.getY()).ok(), "below the world refused");
            h.assertTrue(r.bounds().equals(now), "nothing changed by a refusal");
            h.assertTrue(RegionEdits.resize(level, store, r, now.minX() + " " + now.minY() + " " + now.minZ() + " " + now.maxX() + " " + (now.maxY() + 5) + " " + now.maxZ()).ok()
                    && r.shape() == RegionShape.HEXAGON, "typed corners keep the shape");
        } finally {
            store.remove("ar_height");
        }
        h.succeed();
    }
}
