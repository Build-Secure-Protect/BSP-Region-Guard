package com.mrgregles.bsp_region_guard.region;

import com.mrgregles.bsp_region_guard.api.Cuboid;
import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;

/**
 * The outline of a region seen from above (D209 to D213). Circles and hexagons are for arenas only.
 *
 * <p>The shape never carries its own numbers: it is worked out from the region's box, so the index, saving, the
 * corner fields and resizing keep working on the box. A circle is the ellipse that fits the box (a true circle for a
 * box made by the wand); a hexagon has its corners at the middle of the east and west sides and flat sides along the
 * north and south sides (D212). Block centres are tested, so a radius 1 circle is a plus of 5 blocks.
 */
public enum RegionShape {
    BOX,
    CIRCLE,
    HEXAGON;

    /** Height of a new circle or hexagon from the wand, counted from the lower click (D213). */
    public static final int WAND_HEIGHT = 64;
    /** The largest radius the wand makes. */
    public static final int MAX_RADIUS = 1024;
    private static final double HALF_ROOT_3 = Math.sqrt(3) / 2;

    public String key() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }

    @Nullable
    public static RegionShape byKey(@Nullable String key) {
        if (key == null || key.isEmpty()) {
            return null;
        }
        for (RegionShape s : values()) {
            if (s.key().equalsIgnoreCase(key)) {
                return s;
            }
        }
        return null;
    }

    /** The next shape for Shift + scroll (D210): {@code up} goes BOX, CIRCLE, HEXAGON and round again. */
    public RegionShape next(boolean up) {
        int n = values().length;
        return values()[(ordinal() + (up ? 1 : n - 1)) % n];
    }

    /** Whether the column (x, z) is inside this shape drawn in the box. The height is the box's business. */
    public boolean containsColumn(Cuboid box, int x, int z) {
        if (this == BOX) {
            return x >= box.minX() && x <= box.maxX() && z >= box.minZ() && z <= box.maxZ();
        }
        double rx = box.sizeX() / 2.0, rz = box.sizeZ() / 2.0;
        double dx = Math.abs(x + 0.5 - (box.minX() + rx)), dz = Math.abs(z + 0.5 - (box.minZ() + rz));
        if (dx > rx || dz > rz) {
            return false;
        }
        if (this == CIRCLE) {
            double a = dx / rx, b = dz / rz;
            return a * a + b * b <= 1 + 1e-9;
        }
        // hexagon: corners at (±rx, 0), flat sides from (-rx/2, ±rz) to (rx/2, ±rz)
        return dx / rx + dz / (2 * rz) <= 1 + 1e-9;
    }

    public boolean contains(Cuboid box, int x, int y, int z) {
        return y >= box.minY() && y <= box.maxY() && containsColumn(box, x, z);
    }

    /**
     * The box the wand makes for a circle or hexagon (D211 to D213): {@code centre} is the first click, {@code edge}
     * the second; the radius is the flat distance between them rounded to a whole block (at least 1); the height runs
     * from the lower click up {@link #WAND_HEIGHT} blocks. For a box, the two clicks are its corners.
     */
    public Cuboid wandBox(BlockPos centre, BlockPos edge) {
        if (this == BOX) {
            return Cuboid.of(centre, edge);
        }
        int r = radius(centre, edge);
        int rz = this == HEXAGON ? (int) Math.round(r * HALF_ROOT_3) : r;
        int bottom = Math.min(centre.getY(), edge.getY());
        return new Cuboid(centre.getX() - r, bottom, centre.getZ() - rz, centre.getX() + r, bottom + WAND_HEIGHT - 1, centre.getZ() + rz);
    }

    /** The flat distance between two clicks, rounded, at least 1 and at most {@link #MAX_RADIUS}. */
    public static int radius(BlockPos centre, BlockPos edge) {
        double d = Math.hypot(edge.getX() - centre.getX(), edge.getZ() - centre.getZ());
        return (int) Math.max(1, Math.min(MAX_RADIUS, Math.round(d)));
    }

    /** The radius of a circle or hexagon drawn in this box (east to west), for messages. */
    public static int radiusOf(Cuboid box) {
        return (box.sizeX() - 1) / 2;
    }

    /** Blocks in one layer of the shape, counted (boxes multiply). */
    public long area(Cuboid box) {
        if (this == BOX) {
            return box.area();
        }
        long n = 0;
        for (int x = box.minX(); x <= box.maxX(); x++) {
            for (int z = box.minZ(); z <= box.maxZ(); z++) {
                if (containsColumn(box, x, z)) {
                    n++;
                }
            }
        }
        return n;
    }

    /**
     * The outline's corners seen from above, in world units (block edges), going round once; for a circle 48 points.
     * The renderers draw lines between them.
     */
    public double[][] outline(Cuboid box) {
        double minX = box.minX(), maxX = box.maxX() + 1.0, minZ = box.minZ(), maxZ = box.maxZ() + 1.0;
        double cx = (minX + maxX) / 2, cz = (minZ + maxZ) / 2, rx = (maxX - minX) / 2, rz = (maxZ - minZ) / 2;
        return switch (this) {
            case BOX -> new double[][] {{minX, minZ}, {maxX, minZ}, {maxX, maxZ}, {minX, maxZ}};
            case HEXAGON -> new double[][] {{cx + rx, cz}, {cx + rx / 2, cz + rz}, {cx - rx / 2, cz + rz}, {cx - rx, cz}, {cx - rx / 2, cz - rz}, {cx + rx / 2, cz - rz}};
            case CIRCLE -> {
                double[][] out = new double[48][];
                for (int i = 0; i < out.length; i++) {
                    double a = Math.PI * 2 * i / out.length;
                    out[i] = new double[] {cx + Math.cos(a) * rx, cz + Math.sin(a) * rz};
                }
                yield out;
            }
        };
    }
}
