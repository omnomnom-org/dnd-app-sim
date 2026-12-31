package org.omnomnom.dnd.sim.domain.grid;

import java.util.List;

/**
 * The shape of an area of effect and how a creature places it. The creature stands on the origin cell and picks an aim
 * cell: the direction of a cone or a line, the centre of a sphere, or the one creature a single-target effect lands on.
 *
 * <p>Distance is the grid's rule, {@link GridMath#distanceFt(Cell, Cell, int)}: every square counts the same, diagonals
 * included. A cell is in or out as a whole, judged at its centre. Direction is tested with whole numbers only (no angles,
 * no floating point), so a shape is the same on every machine and symmetric wherever the geometry is. With {@code a} the
 * offset from the origin to the aim and {@code v} the offset from the origin to the cell, {@code dot = v.x*a.x + v.y*a.y}
 * says how far along the aim the cell lies and {@code cross = a.x*v.y - a.y*v.x} how far to its side, both scaled by the
 * length of {@code a}. A cone and a line use only the direction of the aim, never how far away it is.
 *
 * <p>A cone or a line usually covers more cells off the axes than along them, because direction is exact while length
 * follows the grid's distance rule: a 60 ft cone covers 72 cells along an axis and 100 along a diagonal.
 *
 * <p>The products are taken in {@code long}. That is exact while the origin, the aim and the cell are within 25,000
 * squares of one another and a line is no wider than that, far beyond any grid the simulator can hold. Nothing guards
 * against overflow beyond it.
 */
public sealed interface Area permits Area.Cone, Area.Line, Area.Emanation, Area.Sphere, Area.Single {

    /** Whether {@code aim} is somewhere the creature standing on {@code origin} may aim this area. */
    boolean canAim(Cell origin, Cell aim, int cellFt);

    /**
     * Whether the area covers {@code cell} when the creature on {@code origin} aims it at {@code aim}; false when
     * {@link #canAim} is false.
     */
    boolean covers(Cell origin, Cell aim, Cell cell, int cellFt);

    /** The farthest a covered cell can be from the origin, in feet. */
    int reachFt();

    /**
     * The farthest a target may be for the area to cover it when it is aimed at the target's own cell, in feet. Only a
     * sphere reaches farther than this, by its radius, and only when it is aimed short of the target.
     */
    int aimedReachFt();

    /**
     * Every cell the area covers when the creature on {@code origin} aims it at {@code aim}, in row-major order (y
     * ascending, then x ascending). Empty when the aim is not allowed. The list cannot be modified. It asks
     * {@link #covers} about every cell within the reach, so it is for showing or listing a footprint; to learn about
     * one cell, ask {@code covers}.
     */
    static List<Cell> cells(Area area, Cell origin, Cell aim, int cellFt) {
        return GridMath.cellsWithin(origin, area.reachFt(), cellFt).stream()
                .filter(cell -> area.covers(origin, aim, cell, cellFt))
                .toList();
    }

    /**
     * A cone from the creature towards the aim: at any point as wide as that point is far from the creature.
     *
     * @param lengthFt how far the cone reaches
     */
    record Cone(int lengthFt) implements Area {

        public Cone {
            requirePositive("lengthFt", lengthFt);
        }

        @Override
        public boolean canAim(Cell origin, Cell aim, int cellFt) {
            return !aim.equals(origin);
        }

        /**
         * A cell that lies {@code d} along the aim is covered when it is less than {@code d / 2} to the side, the cone
         * being {@code d} wide there: {@code |cross| / |a| < dot / |a| / 2}, multiplied out. The test fails for the
         * creature's own cell ({@code v} is zero) and for an aim on the origin ({@code a} is zero).
         */
        @Override
        public boolean covers(Cell origin, Cell aim, Cell cell, int cellFt) {
            if (!GridMath.withinRange(origin, cell, lengthFt, cellFt)) {
                return false;
            }
            long dot = dot(origin, aim, cell);
            return dot > 0 && 2 * Math.abs(cross(origin, aim, cell)) < dot;
        }

        @Override
        public int reachFt() {
            return lengthFt;
        }

        @Override
        public int aimedReachFt() {
            return lengthFt;
        }
    }

    /**
     * A straight band from the creature towards the aim.
     *
     * @param lengthFt how far the line reaches
     * @param widthFt how wide the band is, rounded down to whole cells; less than one cell counts as one
     */
    record Line(int lengthFt, int widthFt) implements Area {

        public Line {
            requirePositive("lengthFt", lengthFt);
            requirePositive("widthFt", widthFt);
        }

        @Override
        public boolean canAim(Cell origin, Cell aim, int cellFt) {
            return !aim.equals(origin);
        }

        /**
         * A cell ahead of the creature is covered when its centre is within half the width of the line through the
         * origin and the aim: {@code |cross| / |a| < w / 2}, squared and multiplied out. A band an even number of cells
         * wide cannot be centred on a row of cells, so it also takes the cells exactly half the width away on the side
         * where {@code cross} is positive (the +y side of a line along +x). Along an axis that makes it exactly
         * {@code w} cells wide. As for a cone, the creature's own cell and an aim on the origin fail the test.
         */
        @Override
        public boolean covers(Cell origin, Cell aim, Cell cell, int cellFt) {
            if (!GridMath.withinRange(origin, cell, lengthFt, cellFt) || dot(origin, aim, cell) <= 0) {
                return false;
            }
            long w = Math.max(1, widthFt / cellFt);
            long cross = cross(origin, aim, cell);
            long aside = 4 * cross * cross;
            long band = w * w * dot(origin, aim, aim);
            return w % 2 == 0 && cross > 0 ? aside <= band : aside < band;
        }

        @Override
        public int reachFt() {
            return lengthFt;
        }

        @Override
        public int aimedReachFt() {
            return lengthFt;
        }
    }

    /**
     * Everything within a distance of the creature itself, except its own cell. The aim is ignored.
     *
     * @param radiusFt how far from the creature the emanation extends
     */
    record Emanation(int radiusFt) implements Area {

        public Emanation {
            requirePositive("radiusFt", radiusFt);
        }

        @Override
        public boolean canAim(Cell origin, Cell aim, int cellFt) {
            return true;
        }

        @Override
        public boolean covers(Cell origin, Cell aim, Cell cell, int cellFt) {
            return GridMath.withinReach(origin, cell, radiusFt, cellFt);
        }

        @Override
        public int reachFt() {
            return radiusFt;
        }

        @Override
        public int aimedReachFt() {
            return radiusFt;
        }
    }

    /**
     * Everything within a distance of a point the creature picks, the point included. A cylinder is a sphere here: the
     * grid has no height.
     *
     * @param radiusFt how far from the point the sphere extends
     * @param rangeFt how far from the creature the point may be
     */
    record Sphere(int radiusFt, int rangeFt) implements Area {

        public Sphere {
            requirePositive("radiusFt", radiusFt);
            requirePositive("rangeFt", rangeFt);
        }

        @Override
        public boolean canAim(Cell origin, Cell aim, int cellFt) {
            return GridMath.withinRange(origin, aim, rangeFt, cellFt);
        }

        @Override
        public boolean covers(Cell origin, Cell aim, Cell cell, int cellFt) {
            return canAim(origin, aim, cellFt) && GridMath.withinRange(aim, cell, radiusFt, cellFt);
        }

        /** The range plus the radius, held at the largest {@code int} rather than wrapping past it. */
        @Override
        public int reachFt() {
            return (int) Math.min(Integer.MAX_VALUE, (long) rangeFt + radiusFt);
        }

        @Override
        public int aimedReachFt() {
            return rangeFt;
        }
    }

    /**
     * One creature other than the user: the cell aimed at and nothing else. The shape says where the effect lands,
     * and it lands on exactly one creature. Creatures can share a cell, so whoever resolves the effect picks one of
     * those on the aimed cell (the engine takes the first conscious opponent in roster order that is not immune);
     * every other shape catches everyone on a cell it covers.
     *
     * @param rangeFt how far away the creature may be
     * @param creatures how many creatures one use may be aimed at, each by an aim of its own ("you can affect one additional
     *     creature for each spell slot level above 1"); the area is that of one aim. More than one only for a spell
     */
    record Single(int rangeFt, int creatures) implements Area {

        public Single {
            requirePositive("rangeFt", rangeFt);
            if (creatures < 1) {
                throw new IllegalArgumentException("what is aimed at single creatures is aimed at one or more, got " + creatures);
            }
        }

        /** One creature within the range. */
        public Single(int rangeFt) {
            this(rangeFt, 1);
        }

        @Override
        public boolean canAim(Cell origin, Cell aim, int cellFt) {
            return GridMath.withinReach(origin, aim, rangeFt, cellFt);
        }

        @Override
        public boolean covers(Cell origin, Cell aim, Cell cell, int cellFt) {
            return canAim(origin, aim, cellFt) && cell.equals(aim);
        }

        @Override
        public int reachFt() {
            return rangeFt;
        }

        @Override
        public int aimedReachFt() {
            return rangeFt;
        }
    }

    /** The dot product of the offsets from {@code origin} to {@code p} and to {@code q}. */
    private static long dot(Cell origin, Cell p, Cell q) {
        return dx(origin, p) * dx(origin, q) + dy(origin, p) * dy(origin, q);
    }

    /** The cross product of the offset from {@code origin} to {@code aim} with the offset to {@code cell}. */
    private static long cross(Cell origin, Cell aim, Cell cell) {
        return dx(origin, aim) * dy(origin, cell) - dy(origin, aim) * dx(origin, cell);
    }

    private static long dx(Cell from, Cell to) {
        return (long) to.x() - from.x();
    }

    private static long dy(Cell from, Cell to) {
        return (long) to.y() - from.y();
    }

    private static void requirePositive(String name, int feet) {
        if (feet < 1) {
            throw new IllegalArgumentException(name + " must be positive, got " + feet);
        }
    }
}
