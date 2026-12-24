package org.omnomnom.dnd.sim.domain.grid;

import java.util.List;

/**
 * Which zones cover each cell of a {@link Patch}: a bit for every zone, in as many machine words as the zones need,
 * so that a search can count the zones a step leaves for any number of zones. It never changes once made, so the
 * searches of one patch share it.
 */
final class ZoneBits {

    private final Patch patch;
    private final int size;
    private final int count;

    /** How many machine words it takes to give every zone a bit. */
    private final int words;

    /** For each index, in {@link #words} words: a bit for every zone that covers the cell. Null while none does. */
    private long[] inside;

    /** For each index: whether any zone covers the cell, so that a step from it can leave one. Null while none does. */
    private boolean[] zoned;

    /**
     * @param zones the zones whose exits count, each as often as it is listed
     * @param grid the grid the zones lie on
     */
    ZoneBits(Patch patch, List<Zone> zones, Grid grid) {
        this.patch = patch;
        this.size = patch.size();
        this.count = zones.size();
        this.words = (zones.size() + Long.SIZE - 1) / Long.SIZE;
        for (int z = 0; z < zones.size(); z++) {
            cover(zones.get(z), grid, z);
        }
    }

    /**
     * Gives the cells of the patch that a zone covers the zone's bit. A zone that reaches one cell is asked about the
     * eight cells round its centre; a longer one works its cover out once.
     */
    private void cover(Zone zone, Grid grid, int bit) {
        int reach = zone.reachFt() / grid.cellFt();
        Cell center = zone.center();
        long columns = Math.min(patch.right(), (long) center.x() + reach) - Math.max(patch.left(), (long) center.x() - reach);
        long rows = Math.min(patch.bottom(), (long) center.y() + reach) - Math.max(patch.top(), (long) center.y() - reach);
        if (reach < 1 || columns < 0 || rows < 0) {
            return;
        }
        if (reach == 1) {
            coverBeside(zone, grid, bit);
        } else {
            coverAll(Zone.Cover.of(zone, grid), bit);
        }
    }

    private void coverBeside(Zone zone, Grid grid, int bit) {
        for (int d = 0; d < Patch.NEIGHBOURS; d++) {
            long x = (long) zone.center().x() + Patch.dx(d);
            long y = (long) zone.center().y() + Patch.dy(d);
            // one step from the centre the zone covers every cell that is not a wall: no way round is to be found
            if (patch.holds(x, y) && !grid.at((int) x, (int) y).wall()) {
                cover(patch.index((int) x, (int) y), bit);
            }
        }
    }

    private void coverAll(Zone.Cover cover, int bit) {
        for (int row = 0; row < cover.height(); row++) {
            for (int column = 0; column < cover.width(); column++) {
                int cell = patch.index(cover.left() + column, cover.top() + row);
                if (cell >= 0 && cover.covers(cover.left() + column, cover.top() + row)) {
                    cover(cell, bit);
                }
            }
        }
    }

    private void cover(int cell, int bit) {
        if (zoned == null) {
            zoned = new boolean[size];
            inside = new long[Math.multiplyExact(size, words)];
        }
        inside[cell * words + bit / Long.SIZE] |= 1L << bit;
        zoned[cell] = true;
    }

    /** How many zones there are, each counted as often as it was listed. */
    int count() {
        return count;
    }

    /** Whether any zone covers the cell, so that a step from it can leave one. */
    boolean covers(int cell) {
        return zoned != null && zoned[cell];
    }

    /** How many zones cover {@code from} and not {@code to}: the zones a step from the one to the other leaves. */
    long left(int from, int to) {
        if (inside == null) {
            return 0;
        }
        long exits = 0;
        for (int w = 0; w < words; w++) {
            exits += Long.bitCount(inside[from * words + w] & ~inside[to * words + w]);
        }
        return exits;
    }
}
