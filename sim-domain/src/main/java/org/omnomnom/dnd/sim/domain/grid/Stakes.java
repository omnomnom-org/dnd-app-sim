package org.omnomnom.dnd.sim.domain.grid;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * What an area would win and lose by where it is placed: so much for each creature that it covers. It answers the two questions that
 * have nothing to do with a fight: what a placing is worth, and which one is worth the most when the creature may aim at any point and not
 * only at somebody.
 *
 * <p>For a sphere every point is tried: the whole grid holds a few hundred. A cone or a line can be pointed anywhere, and the ways it can
 * go are tried that lead through the cells of a square about the creature, {@value #ASIDE} steps off, 40 in all.
 */
public final class Stakes {

    /** How far off the cells are through which a cone or a line is pointed. */
    private static final int ASIDE = 5;

    private record Stake(Cell cell, double worth) {}

    private final List<Stake> gains = new ArrayList<>();
    private final List<Stake> losses = new ArrayList<>();
    private double own;

    /** So much is won if the area covers {@code cell}. */
    public void gain(Cell cell, double worth) {
        gains.add(new Stake(cell, worth));
    }

    /** So much is lost if the area covers {@code cell}. */
    public void lose(Cell cell, double worth) {
        losses.add(new Stake(cell, worth));
    }

    /** So much is lost if the area covers the creature that places it, wherever that then stands. */
    public void loseOneself(double worth) {
        own = worth;
    }

    /** What the area wins when the creature on {@code from} aims it at {@code aim}; 0 when it covers nobody or may not be aimed there. */
    public double won(Area area, Cell from, Cell aim, int cellFt) {
        return sum(gains, area, from, aim, cellFt);
    }

    /** What it loses then. */
    public double lost(Area area, Cell from, Cell aim, int cellFt) {
        return sum(losses, area, from, aim, cellFt) + (own > 0 && area.covers(from, aim, from, cellFt) ? own : 0);
    }

    private static double sum(List<Stake> stakes, Area area, Cell from, Cell aim, int cellFt) {
        double sum = 0;
        for (Stake stake : stakes) {
            if (area.covers(from, aim, stake.cell(), cellFt)) {
                sum += stake.worth();
            }
        }
        return sum;
    }

    /**
     * The point at which the creature on {@code from} aims the area best, if there is one at which it is worth anything: the first of equals,
     * row by row. Empty for an area that has no such choice, about the creature itself or about somebody.
     */
    public Optional<Cell> bestPoint(Area area, Cell from, Grid grid) {
        Cell best = null;
        double most = 0;
        for (Cell aim : points(area, from, grid)) {
            double worth = won(area, from, aim, grid.cellFt()) - lost(area, from, aim, grid.cellFt());
            if (worth > most) {
                best = aim;
                most = worth;
            }
        }
        return Optional.ofNullable(best);
    }

    private static List<Cell> points(Area area, Cell from, Grid grid) {
        return switch (area) {
            case Area.Sphere sphere -> ground(grid).stream().filter(aim -> sphere.canAim(from, aim, grid.cellFt())).toList();
            case Area.Cone cone -> ways(from);
            case Area.Line line -> ways(from);
            case Area.Emanation about -> List.of();
            case Area.Single one -> List.of();
        };
    }

    private static List<Cell> ground(Grid grid) {
        List<Cell> cells = new ArrayList<>();
        for (int y = 0; y < grid.height(); y++) {
            for (int x = 0; x < grid.width(); x++) {
                Cell cell = new Cell(x, y);
                if (!grid.isWall(cell)) {
                    cells.add(cell);
                }
            }
        }
        return cells;
    }

    private static List<Cell> ways(Cell from) {
        return GridMath.cellsWithin(from, ASIDE, 1).stream().filter(cell -> GridMath.stepDistance(from, cell) == ASIDE).toList();
    }
}
