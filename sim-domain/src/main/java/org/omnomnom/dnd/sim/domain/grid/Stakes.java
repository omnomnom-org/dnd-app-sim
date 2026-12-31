package org.omnomnom.dnd.sim.domain.grid;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * What an area would win and lose by where it is placed: so much for each creature that it covers. It answers the two questions that
 * have nothing to do with a fight: what a placing is worth, from wherever the creature then stands, and which one is worth the most
 * from where it is, when it may aim at any point and not only at somebody ({@link Placings}).
 */
public final class Stakes {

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

    /** What it is worth aimed so, if that is more than {@code than}, and no more than {@code than} if it is not. */
    public double worthIfMore(Area area, Cell from, Cell aim, int cellFt, double than) {
        double won = won(area, from, aim, cellFt);
        // What is lost only lessens it, so it does not have to be known of an aim that wins too little as it is.
        return won > than ? won - lost(area, from, aim, cellFt) : won;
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
        List<Stake> lost = new ArrayList<>(losses);
        if (own > 0) {
            lost.add(new Stake(from, own));
        }
        return Placings.of(area, from, grid, gains.stream().map(Stake::cell).toList(), lost.stream().map(Stake::cell).toList())
                .best(Stream.concat(gains.stream(), lost.stream()).mapToDouble(Stake::worth).toArray());
    }
}
