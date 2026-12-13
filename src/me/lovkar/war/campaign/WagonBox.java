package me.lovkar.war.campaign;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * The box of a caravan wagon and the two questions the wagon asks of the world with it (W10): does a block stand in its way where it
 * is about to be drawn, and is there solid ground under its front and its back. The wagon is an item display with no collision of its
 * own; this is how it keeps off walls, beams and corners without any.
 *
 * <p>The box is the wagon's body without its shafts (they stand among the animals): across it reaches as far as the model on both
 * sides, along it from the model's tail to {@code CaravanWagon.FRONT_Z}, up to the model's top; the numbers are {@code CaravanWagon.BOX},
 * written from the models by {@code tools/make_wagons.py}. The test shrinks it a little, so a wagon that only touches a wall is not
 * stopped by it, and ignores what stands lower than a curb, so a wagon rolls over a slab, a stair or a carpet.</p>
 */
final class WagonBox {
    private WagonBox() {
    }

    /** The box is shrunk by this on its sides and its ends (blocks): a wagon that only touches a wall is not in the way. */
    static final double SHRINK = 0.1;
    /** What stands lower than this above the wheels' foot is no obstacle (blocks): half blocks, stairs and carpets are rolled over. */
    static final double CURB = 0.6;
    /** The air a wagon wants above its roof (blocks): a roof that reaches to a beam is touching it, so it does not pass. */
    static final double HEAD = 0.1;

    /** The wagon's box, blocks from the display's centre: to the left, to the right, forward, back, and the height above the wheels' foot. */
    record Box(double left, double right, double front, double back, double height) {
    }

    /** The box of a wagon of this look and post level. */
    static Box of(final int style, final int level) {
        final int s = style >= 0 && style < CaravanWagon.BOX.length ? style : 0;
        final int l = Math.max(2, Math.min(5, level));
        final double[] row = CaravanWagon.BOX[s][l];
        final double front = CaravanWagon.FRONT_Z[s][l];
        return new Box((row[1] - 8.0) / 16.0, (8.0 - row[0]) / 16.0, (front - 8.0) / 16.0, (8.0 - row[2]) / 16.0, row[3] / 16.0);
    }

    /**
     * Whether a block stands in the way of this box, its display at (cx, foot + 0.5, cz) turned to this yaw: any block whose collision
     * shape reaches into the shrunk box between a curb above the foot and the roof (and a hand of air). Blocks in a chunk that is
     * not loaded count as air. Only the blocks the box can touch are looked at. {@code ignore} is a block that is no obstacle (the
     * hut block of the post the wagon leaves, which stands in the very yard it is made in), or null.
     */
    static boolean hits(final Level level, final Box b, final double cx, final double foot, final double cz, final float yaw,
                        final BlockPos ignore) {
        final double r = Math.toRadians(yaw);
        final double fx = -Math.sin(r);
        final double fz = Math.cos(r);
        final double lx = Math.cos(r);
        final double lz = Math.sin(r);
        // the shrunk box in its own axes: u across (left positive), v along (front positive)
        final double u0 = -b.right + SHRINK;
        final double u1 = b.left - SHRINK;
        final double v0 = -b.back + SHRINK;
        final double v1 = b.front - SHRINK;
        if (u1 <= u0 || v1 <= v0) {
            return false;
        }
        final double y0 = foot + CURB;
        final double y1 = foot + b.height + HEAD;
        double minX = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE;
        double minZ = Double.MAX_VALUE;
        double maxZ = -Double.MAX_VALUE;
        for (int i = 0; i < 4; i++) {
            final double u = (i & 1) == 0 ? u0 : u1;
            final double v = (i & 2) == 0 ? v0 : v1;
            final double x = cx + lx * u + fx * v;
            final double z = cz + lz * u + fz * v;
            minX = Math.min(minX, x);
            maxX = Math.max(maxX, x);
            minZ = Math.min(minZ, z);
            maxZ = Math.max(maxZ, z);
        }
        final BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        final int bx0 = (int) Math.floor(minX);
        final int bx1 = (int) Math.floor(maxX);
        final int bz0 = (int) Math.floor(minZ);
        final int bz1 = (int) Math.floor(maxZ);
        final int by0 = (int) Math.floor(y0);
        final int by1 = (int) Math.floor(y1);
        for (int x = bx0; x <= bx1; x++) {
            for (int z = bz0; z <= bz1; z++) {
                for (int y = by0; y <= by1; y++) {
                    p.set(x, y, z);
                    if (!level.hasChunkAt(p) || p.equals(ignore)) {
                        continue;
                    }
                    final BlockState state = level.getBlockState(p);
                    if (state.isAir()) {
                        continue;
                    }
                    final VoxelShape shape = state.getCollisionShape(level, p);
                    if (shape.isEmpty()) {
                        continue;
                    }
                    for (final AABB part : shape.toAabbs()) {
                        if (overlaps(part.move(x, y, z), cx, cz, lx, lz, fx, fz, u0, u1, v0, v1, y0, y1)) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    /** Whether one block's box and the wagon's turned box overlap (they must overlap in height, and on the four axes of the two rectangles). */
    private static boolean overlaps(final AABB a, final double cx, final double cz, final double lx, final double lz, final double fx,
                                    final double fz, final double u0, final double u1, final double v0, final double v1, final double y0,
                                    final double y1) {
        if (a.maxY <= y0 || a.minY >= y1) {
            return false;
        }
        // the block's corners in the wagon's axes
        double umin = Double.MAX_VALUE;
        double umax = -Double.MAX_VALUE;
        double vmin = Double.MAX_VALUE;
        double vmax = -Double.MAX_VALUE;
        for (int i = 0; i < 4; i++) {
            final double dx = ((i & 1) == 0 ? a.minX : a.maxX) - cx;
            final double dz = ((i & 2) == 0 ? a.minZ : a.maxZ) - cz;
            final double u = dx * lx + dz * lz;
            final double v = dx * fx + dz * fz;
            umin = Math.min(umin, u);
            umax = Math.max(umax, u);
            vmin = Math.min(vmin, v);
            vmax = Math.max(vmax, v);
        }
        if (umax <= u0 || umin >= u1 || vmax <= v0 || vmin >= v1) {
            return false;
        }
        // and the wagon's corners on the world's axes
        double wxmin = Double.MAX_VALUE;
        double wxmax = -Double.MAX_VALUE;
        double wzmin = Double.MAX_VALUE;
        double wzmax = -Double.MAX_VALUE;
        for (int i = 0; i < 4; i++) {
            final double u = (i & 1) == 0 ? u0 : u1;
            final double v = (i & 2) == 0 ? v0 : v1;
            final double x = cx + lx * u + fx * v;
            final double z = cz + lz * u + fz * v;
            wxmin = Math.min(wxmin, x);
            wxmax = Math.max(wxmax, x);
            wzmin = Math.min(wzmin, z);
            wzmax = Math.max(wzmax, z);
        }
        return wxmax > a.minX && wxmin < a.maxX && wzmax > a.minZ && wzmin < a.maxZ;
    }

    /**
     * The height the wagon's wheels rest at: the highest ground in any block column its (shrunk) box stands over, each looked for from
     * a little over a block above {@code near} (its height a tick ago) down to two below it, so it climbs a one-block step as soon as
     * any part of it is over it and comes down only once all of it has left the higher ground. Ground is the top of a block with a
     * collision shape, or the surface of water, with nothing solid on it; the post's hut block and a block with something solid on top
     * (a wall two high or more) are not ground, so a wall is never climbed. NaN when there is no ground under it at all.
     */
    static double rest(final Level level, final Box b, final double cx, final double near, final double cz, final float yaw,
                       final BlockPos ignore) {
        final double r = Math.toRadians(yaw);
        final double fx = -Math.sin(r);
        final double fz = Math.cos(r);
        final double lx = Math.cos(r);
        final double lz = Math.sin(r);
        final double u0 = -b.right + SHRINK;
        final double u1 = b.left - SHRINK;
        final double v0 = -b.back + SHRINK;
        final double v1 = b.front - SHRINK;
        if (u1 <= u0 || v1 <= v0) {
            return floorAt(level, cx, near, cz, ignore);
        }
        double minX = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE;
        double minZ = Double.MAX_VALUE;
        double maxZ = -Double.MAX_VALUE;
        for (int i = 0; i < 4; i++) {
            final double u = (i & 1) == 0 ? u0 : u1;
            final double v = (i & 2) == 0 ? v0 : v1;
            minX = Math.min(minX, cx + lx * u + fx * v);
            maxX = Math.max(maxX, cx + lx * u + fx * v);
            minZ = Math.min(minZ, cz + lz * u + fz * v);
            maxZ = Math.max(maxZ, cz + lz * u + fz * v);
        }
        double best = Double.NaN;
        for (int x = (int) Math.floor(minX); x <= (int) Math.floor(maxX); x++) {
            for (int z = (int) Math.floor(minZ); z <= (int) Math.floor(maxZ); z++) {
                // only the columns the turned box really stands over
                if (!overlaps(new AABB(x, 0.0, z, x + 1.0, 1.0, z + 1.0), cx, cz, lx, lz, fx, fz, u0, u1, v0, v1, 0.0, 1.0)) {
                    continue;
                }
                final double top = floorAt(level, x + 0.5, near, z + 0.5, ignore);
                if (!Double.isNaN(top) && (Double.isNaN(best) || top > best)) {
                    best = top;
                }
            }
        }
        return best;
    }

    /** The highest step up a wagon climbs (blocks): a block from a path or farmland, or a block topped with a carpet or snow. */
    private static final double CLIMB = 1.3;

    /** The ground in the column at (x, z) between two blocks below {@code near} and a little over a block above it, or NaN. */
    private static double floorAt(final Level level, final double x, final double near, final double z, final BlockPos ignore) {
        final BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        final BlockPos.MutableBlockPos above = new BlockPos.MutableBlockPos();
        final int bx = (int) Math.floor(x);
        final int bz = (int) Math.floor(z);
        final int top = (int) Math.floor(near + CLIMB);
        for (int y = top; y >= top - 4; y--) {
            p.set(bx, y, bz);
            if (!level.hasChunkAt(p) || p.equals(ignore)) {
                continue;
            }
            final BlockState state = level.getBlockState(p);
            if (state.isAir()) {
                continue;
            }
            final VoxelShape shape = state.getCollisionShape(level, p);
            final double surface;
            if (!shape.isEmpty()) {
                surface = y + shape.max(Direction.Axis.Y);
            } else if (!state.getFluidState().isEmpty()) {
                surface = y + state.getFluidState().getHeight(level, p);
            } else {
                continue;
            }
            if (surface > near + CLIMB || surface < near - 2.05) {
                continue;
            }
            above.set(bx, y + 1, bz);
            final BlockState over = level.getBlockState(above);
            if (above.equals(ignore) || !over.getCollisionShape(level, above).isEmpty() || !over.getFluidState().isEmpty()) {
                continue;
            }
            return surface;
        }
        return Double.NaN;
    }

    /**
     * Whether the ground under the box is solid: a sturdy top face under the middle of its front end and of its back end (a block
     * lower the wheels' foot, or the one under it, so a slab and a step count as ground). Unloaded ground is not solid.
     */
    static boolean grounded(final Level level, final Box b, final double cx, final double foot, final double cz, final float yaw) {
        final double r = Math.toRadians(yaw);
        final double fx = -Math.sin(r);
        final double fz = Math.cos(r);
        return solidUnder(level, cx + fx * (b.front - 0.3), foot, cz + fz * (b.front - 0.3))
                && solidUnder(level, cx - fx * (b.back - 0.3), foot, cz - fz * (b.back - 0.3));
    }

    private static boolean solidUnder(final Level level, final double x, final double foot, final double z) {
        final BlockPos at = BlockPos.containing(x, foot - 0.05, z);
        if (!level.hasChunkAt(at)) {
            return false;
        }
        return level.getBlockState(at).isFaceSturdy(level, at, Direction.UP)
                || level.getBlockState(at.below()).isFaceSturdy(level, at.below(), Direction.UP);
    }
}
