package org.omnomnom.dnd.sim.domain.grid;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * A battlefield made up from a seed, for the tests that compare {@link Reachable} with {@link WalkOracle}: random
 * walls and difficult ground, in one scene in three a wall across the grid with a doorway that an opponent may stand
 * in, marks of every kind (some cells marked twice), zones of several reaches (some centred
 * off the grid, some listed twice), a start that is now and then on a wall, on a marked cell or just off the grid,
 * and a budget that is not always a whole number of cells. {@link #symmetric} makes scenes whose walks tie.
 *
 * @param aims the targets and ranges to plan an approach for
 */
record RandomScene(Passage passage, Cell start, int budgetFt, List<Zone> zones, List<Aim> aims) {

    /** A target and the range to act on it from. */
    record Aim(Cell target, int rangeFt) {}

    /**
     * How large a scene may be.
     *
     * @param minSide the fewest cells a side of the grid has
     * @param maxSide the most cells a side of the grid has
     * @param minSteps the fewest cells' worth of movement the budget holds
     * @param maxSteps the most cells' worth of movement the budget holds
     * @param maxZones the most zones there are
     */
    record Size(int minSide, int maxSide, int minSteps, int maxSteps, int maxZones) {}

    static RandomScene of(long seed, Size size) {
        Random random = new Random(seed);
        int cellFt = random.nextInt(5) == 0 ? 10 : 5;
        int width = between(random, size.minSide(), size.maxSide());
        int height = between(random, size.minSide(), size.maxSide());
        Grid.Builder terrain = Grid.builder(width, height, cellFt);
        scatter(random, terrain, width, height);
        Cell doorway = random.nextInt(3) == 0 ? wallWithADoorway(random, terrain, width, height) : null;
        Grid grid = terrain.build();
        Passage passage = marks(random, grid, doorway);
        Cell start = near(random, grid, random.nextInt(12) == 0 ? 1 : 0);
        int steps = Math.max(between(random, size.minSteps(), size.maxSteps()), between(random, size.minSteps(), size.maxSteps()));
        int budgetFt = steps * cellFt + random.nextInt(cellFt);
        return new RandomScene(passage, start, budgetFt, zones(random, grid, size.maxZones()), aims(random, grid));
    }

    /** Walls on about one cell in twelve and difficult ground on about one in eight. */
    private static void scatter(Random random, Grid.Builder terrain, int width, int height) {
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int roll = random.nextInt(100);
                if (roll < 8) {
                    terrain.wall(Cell.of(x, y));
                } else if (roll < 20) {
                    terrain.difficult(Cell.of(x, y));
                }
            }
        }
    }

    /**
     * Marks on up to a third of the cells, and half the time an opponent in the doorway. A mark drawn for a wall or
     * for a cell off the grid is not made, since a passage refuses it; it is still drawn, so that a seed gives the
     * scene it always gave.
     */
    private static Passage marks(Random random, Grid grid, Cell doorway) {
        Passage.Builder marks = Passage.builder(grid);
        if (doorway != null && random.nextBoolean()) {
            marks.blocked(doorway);
        }
        int marked = random.nextInt(grid.width() * grid.height() / 3 + 2);
        for (int i = 0; i < marked; i++) {
            int kind = random.nextInt(6);
            Cell cell = near(random, grid, random.nextInt(8) == 0 ? 1 : 0);
            if (grid.isPassable(cell)) {
                mark(marks, kind, cell);
            }
        }
        return marks.build();
    }

    /**
     * A square scene that looks the same mirrored in either axis or either diagonal, with the start in the middle.
     * Every walk then has mirror images that are exactly as good, so which of them is the route is decided by the
     * order in which ties are broken, for every pair of directions.
     */
    static RandomScene symmetric(long seed) {
        Random random = new Random(seed);
        int half = 2 + random.nextInt(2);
        int side = 2 * half + 1;
        Grid.Builder terrain = Grid.builder(side, side);
        List<Cell> shared = new ArrayList<>();
        List<Cell> slow = new ArrayList<>();
        List<Cell> blocked = new ArrayList<>();
        List<Cell> centres = new ArrayList<>();
        for (int dy = 0; dy <= half; dy++) {
            for (int dx = Math.max(dy, 1); dx <= half; dx++) {
                List<Cell> images = images(half, dx, dy);
                int roll = random.nextInt(100);
                if (roll < 22) {
                    images.forEach(terrain::wall);
                } else if (roll < 34) {
                    images.forEach(terrain::difficult);
                } else if (roll < 40) {
                    shared.addAll(images);
                } else if (roll < 44) {
                    slow.addAll(images);
                } else if (roll < 50) {
                    blocked.addAll(images);
                } else if (roll < 58) {
                    centres.addAll(images);
                }
            }
        }
        Grid grid = terrain.build();
        Passage.Builder marks = Passage.builder(grid);
        shared.forEach(marks::shared);
        slow.forEach(marks::sharedSlow);
        blocked.forEach(marks::blocked);
        int reachFt = random.nextInt(3) == 0 ? 2 * grid.cellFt() : grid.cellFt();
        List<Zone> zones = centres.stream().map(centre -> new Zone(centre, reachFt)).toList();
        int budgetFt = between(random, 3, 6) * grid.cellFt();
        return new RandomScene(marks.build(), Cell.of(half, half), budgetFt, zones, aims(random, grid));
    }

    /** The cell {@code dx}, {@code dy} from the middle and its mirror images: eight, or four on an axis or a diagonal. */
    private static List<Cell> images(int half, int dx, int dy) {
        List<Cell> images = new ArrayList<>();
        for (int[] offset : new int[][] {{dx, dy}, {dy, dx}}) {
            for (int signX = -1; signX <= 1; signX += 2) {
                for (int signY = -1; signY <= 1; signY += 2) {
                    Cell image = Cell.of(half + signX * offset[0], half + signY * offset[1]);
                    if (!images.contains(image)) {
                        images.add(image);
                    }
                }
            }
        }
        return images;
    }

    /** A wall along one column, open in one cell: the doorway, which is returned. */
    private static Cell wallWithADoorway(Random random, Grid.Builder terrain, int width, int height) {
        int column = random.nextInt(width);
        int door = random.nextInt(height);
        for (int y = 0; y < height; y++) {
            terrain.setTerrain(Cell.of(column, y), y != door, false);
        }
        return Cell.of(column, door);
    }

    private static List<Zone> zones(Random random, Grid grid, int maxZones) {
        int cellFt = grid.cellFt();
        int[] reaches = {cellFt, cellFt, cellFt, cellFt, 2 * cellFt, 2 * cellFt, 3 * cellFt, cellFt + 2, cellFt - 1, 0};
        List<Zone> zones = new ArrayList<>();
        int count = random.nextInt(maxZones + 1);
        for (int i = 0; i < count; i++) {
            zones.add(new Zone(near(random, grid, random.nextInt(6) == 0 ? 1 : 0), reaches[random.nextInt(reaches.length)]));
        }
        if (count > 1 && random.nextInt(4) == 0) {
            zones.add(zones.get(0));
        }
        return zones;
    }

    private static List<Aim> aims(Random random, Grid grid) {
        int cellFt = grid.cellFt();
        int[] ranges = {cellFt, cellFt, cellFt, cellFt, 2 * cellFt, 0, cellFt + 3, 3 * cellFt};
        List<Aim> aims = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            aims.add(new Aim(near(random, grid, random.nextInt(6) == 0 ? 2 : 0), ranges[random.nextInt(ranges.length)]));
        }
        return aims;
    }

    /** Opponents are the commonest mark, as on a battlefield where one side walks at a time. */
    private static void mark(Passage.Builder marks, int kind, Cell cell) {
        switch (kind) {
            case 0, 1 -> marks.shared(cell);
            case 2 -> marks.sharedSlow(cell);
            default -> marks.blocked(cell);
        }
    }

    private static int between(Random random, int least, int most) {
        return least + random.nextInt(most - least + 1);
    }

    /** A cell of the grid, or of the band {@code margin} cells wide round it. */
    private static Cell near(Random random, Grid grid, int margin) {
        return Cell.of(
                random.nextInt(grid.width() + 2 * margin) - margin, random.nextInt(grid.height() + 2 * margin) - margin);
    }

    /** The scene in a line, for the message of a failed assertion. */
    String describe(long seed) {
        Grid grid = passage.grid();
        return "seed " + seed + ": " + grid.width() + " x " + grid.height() + " grid of " + grid.cellFt()
                + " ft cells, start " + start + ", budget " + budgetFt + " ft, " + zones.size() + " zone(s)";
    }
}
