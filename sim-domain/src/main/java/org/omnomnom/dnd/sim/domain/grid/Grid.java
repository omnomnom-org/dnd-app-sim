package org.omnomnom.dnd.sim.domain.grid;

import java.util.Collection;

/**
 * A rectangular terrain grid. Immutable once built, so one instance can be shared safely across concurrent runs
 * (the TypeScript grid was mutable and only treated as read-only by convention). Out-of-bounds cells read as
 * walls, so callers can treat the map edge as impassable without special-casing.
 */
public final class Grid {

    private static final TerrainCell OUT_OF_BOUNDS = new TerrainCell(true, false);

    private final int width;
    private final int height;
    private final int cellFt;
    private final TerrainCell[] terrain;

    /** For each cell, row by row: its terrain as a search sees it ({@link Patch#ground}), worked out once. */
    private final byte[] ground;

    private Grid(Builder b) {
        this(b.width, b.height, b.cellFt, b.terrain.clone());
    }

    private Grid(int width, int height, int cellFt, TerrainCell[] terrain) {
        this.width = width;
        this.height = height;
        this.cellFt = cellFt;
        this.terrain = terrain;
        this.ground = new byte[terrain.length];
        for (int i = 0; i < terrain.length; i++) {
            ground[i] = Patch.ground(terrain[i]);
        }
    }

    /** A grid with no terrain. */
    public static Grid open(int width, int height) {
        return builder(width, height).build();
    }

    public static Builder builder(int width, int height) {
        return new Builder(width, height, GridMath.DEFAULT_CELL_FT);
    }

    public static Builder builder(int width, int height, int cellFt) {
        return new Builder(width, height, cellFt);
    }

    /**
     * This map with Difficult Terrain on those cells as well. Walls and cells off the map stay as they are, and when
     * that leaves nothing to change the answer is this map itself.
     */
    public Grid withDifficult(Collection<Cell> cells) {
        TerrainCell[] changed = null;
        for (Cell c : cells) {
            if (isPassable(c) && !isDifficult(c)) {
                changed = changed == null ? terrain.clone() : changed;
                changed[c.y() * width + c.x()] = new TerrainCell(false, true);
            }
        }
        return changed == null ? this : new Grid(width, height, cellFt, changed);
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public int cellFt() {
        return cellFt;
    }

    public boolean inBounds(Cell c) {
        return c.x() >= 0 && c.y() >= 0 && c.x() < width && c.y() < height;
    }

    public TerrainCell at(Cell c) {
        return inBounds(c) ? terrain[c.y() * width + c.x()] : OUT_OF_BOUNDS;
    }

    /** As {@link #at(Cell)}, for a search that works on coordinates. */
    TerrainCell at(int x, int y) {
        return x >= 0 && y >= 0 && x < width && y < height ? terrain[y * width + x] : OUT_OF_BOUNDS;
    }

    /**
     * Copies the terrain of {@code count} cells of row {@code y}, from column {@code x} on, as a search sees it
     * ({@link Patch#ground}), into {@code into} from {@code at} on. The cells must be cells of the grid.
     */
    void groundOfRow(int x, int y, int count, byte[] into, int at) {
        System.arraycopy(ground, y * width + x, into, at, count);
    }

    public boolean isWall(Cell c) {
        return at(c).wall();
    }

    public boolean isDifficult(Cell c) {
        return at(c).difficult();
    }

    /** A cell a creature may stand in: in bounds and not a wall. */
    public boolean isPassable(Cell c) {
        return inBounds(c) && !at(c).wall();
    }

    public int distanceFt(Cell a, Cell b) {
        return GridMath.distanceFt(a, b, cellFt);
    }

    /** Builds a {@link Grid}. Terrain flags passed as {@code null} leave that flag unchanged. */
    public static final class Builder {

        private final int width;
        private final int height;
        private final int cellFt;
        private final TerrainCell[] terrain;

        private Builder(int width, int height, int cellFt) {
            if (width < 1 || height < 1) {
                throw new IllegalArgumentException("grid dimensions must be positive integers, got " + width + "x" + height);
            }
            if (cellFt < 1) {
                throw new IllegalArgumentException("cellFt must be positive, got " + cellFt);
            }
            this.width = width;
            this.height = height;
            this.cellFt = cellFt;
            this.terrain = new TerrainCell[width * height];
            java.util.Arrays.fill(terrain, TerrainCell.OPEN);
        }

        private boolean inBounds(Cell c) {
            return c.x() >= 0 && c.y() >= 0 && c.x() < width && c.y() < height;
        }

        /** Sets terrain flags on one cell; throws if the cell is out of bounds. */
        public Builder setTerrain(Cell c, Boolean wall, Boolean difficult) {
            if (!inBounds(c)) {
                throw new IllegalArgumentException("cell (" + c.x() + ", " + c.y() + ") is out of bounds");
            }
            int i = c.y() * width + c.x();
            TerrainCell prev = terrain[i];
            terrain[i] = new TerrainCell(wall != null ? wall : prev.wall(), difficult != null ? difficult : prev.difficult());
            return this;
        }

        public Builder wall(Cell c) {
            return setTerrain(c, true, null);
        }

        public Builder difficult(Cell c) {
            return setTerrain(c, null, true);
        }

        /** Fills a rectangle of cells with terrain flags, clipped to bounds. */
        public Builder fillRect(int x, int y, int w, int h, Boolean wall, Boolean difficult) {
            for (int yy = y; yy < y + h; yy++) {
                for (int xx = x; xx < x + w; xx++) {
                    Cell c = new Cell(xx, yy);
                    if (inBounds(c)) {
                        setTerrain(c, wall, difficult);
                    }
                }
            }
            return this;
        }

        public Grid build() {
            return new Grid(this);
        }
    }
}
