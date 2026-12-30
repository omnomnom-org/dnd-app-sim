package org.omnomnom.dnd.sim.domain.grid;

import java.util.List;
import java.util.function.Predicate;

/**
 * Which creatures one placing of an area can cover together. That is known from where they stand, without a look at any placing. So whoever
 * has an aim that is good already can tell that no other one is better, and leave the search for it be ({@link Placings}).
 *
 * <p>What it answers errs on one side only: it takes walls, the range of a sphere and what is lost with a placing to be in nobody's way, so a
 * placing it allows for may not exist, but none wins more than it allows for. What is won is added up in the order the creatures are given
 * in, as every search adds it up, so that rounding cannot turn this round.
 */
public final class AtOnce {

    private AtOnce() {}

    /**
     * Whether some placing of the area from {@code from} may win more than {@code than}. When the answer is no, none does. Less than nothing
     * is beaten by a placing that covers nobody.
     *
     * @param gains where those stand that the area is to cover
     * @param won what is won with each of them
     */
    public static boolean mayWinMore(Area area, Cell from, int cellFt, List<Cell> gains, double[] won, double than) {
        // No placing wins more than there is, and with no more than that to be had there is no need to see who stands where.
        return than < 0 || isMore(gains, won, than, cell -> true) && switch (area) {
            case Area.Sphere sphere -> aSquareWinsMore(2 * (sphere.radiusFt() / cellFt), gains, won, than);
            case Area.Cone(int lengthFt) -> aSectorWinsMore(from, lengthFt / cellFt, gains, won, than);
            case Area.Line line -> isMore(gains, won, than, cell -> GridMath.stepDistance(from, cell) <= line.lengthFt() / cellFt);
            case Area.Emanation about -> isMore(gains, won, than, cell -> about.covers(from, from, cell, cellFt));
            case Area.Single one -> isOneMore(gains, won, than, cell -> one.covers(from, cell, cell, cellFt));
        };
    }

    /**
     * A sphere covers a square of the grid. Those it covers together are all in a square {@code side} steps wide and high whose left edge
     * goes through one of them and whose top edge goes through one of them.
     */
    private static boolean aSquareWinsMore(int side, List<Cell> gains, double[] won, double most) {
        for (Cell left : gains) {
            for (Cell top : gains) {
                if (isBetween(left.x(), top.x(), side)
                        && isMore(gains, won, most, cell -> isBetween(left.x(), cell.x(), side) && isBetween(top.y(), cell.y(), side))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isBetween(int edge, int at, int side) {
        return at >= edge && at - edge <= side;
    }

    /**
     * A cone covers what is less than half as far to the side as along its aim. Two that it covers together are therefore less than twice
     * that angle apart, the one whose cosine is 3/5. Of all it covers one is the first as the aim turns, and the others follow it within
     * that angle.
     */
    private static boolean aSectorWinsMore(Cell from, int steps, List<Cell> gains, double[] won, double most) {
        for (Cell first : gains) {
            if (GridMath.stepDistance(from, first) <= steps
                    && isMore(gains, won, most, cell -> GridMath.stepDistance(from, cell) <= steps && follows(from, first, cell))) {
                return true;
            }
        }
        return false;
    }

    /** Whether {@code cell} is as far round as {@code first} or farther, and by less than the angle with the cosine 3/5. */
    private static boolean follows(Cell from, Cell first, Cell cell) {
        long ux = (long) first.x() - from.x();
        long uy = (long) first.y() - from.y();
        long vx = (long) cell.x() - from.x();
        long vy = (long) cell.y() - from.y();
        long dot = ux * vx + uy * vy;
        return dot > 0 && ux * vy - uy * vx >= 0 && 25 * dot * dot > 9 * (ux * ux + uy * uy) * (vx * vx + vy * vy);
    }

    /** Whether one of those that can be reached wins more than {@code most}. */
    private static boolean isOneMore(List<Cell> gains, double[] won, double most, Predicate<Cell> isIn) {
        for (int i = 0; i < won.length; i++) {
            if (won[i] > most && isIn.test(gains.get(i))) {
                return true;
            }
        }
        return false;
    }

    /** Whether those that are in it win more than {@code most}; what would be lost by one of them is left out. */
    private static boolean isMore(List<Cell> gains, double[] won, double most, Predicate<Cell> isIn) {
        double sum = 0;
        for (int i = 0; i < won.length; i++) {
            if (won[i] > 0 && isIn.test(gains.get(i))) {
                sum += won[i];
            }
        }
        return sum > most;
    }
}
