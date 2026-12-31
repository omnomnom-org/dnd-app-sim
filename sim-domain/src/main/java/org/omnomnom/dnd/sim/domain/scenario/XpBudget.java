package org.omnomnom.dnd.sim.domain.scenario;

/**
 * The 2024 "XP Budget per Character": how much monster XP an encounter of a difficulty may hold for each character of
 * a level. An encounter's budget is the figure times the number of characters; a lone hero is one character.
 *
 * <p><b>This table is an assumption of the simulator, kept in this one place.</b> The seed declares the table
 * ({@code EncounterXpBudget}) and has no rows for it, so the figures were written from memory of the rules. Seven
 * cells were checked against public write-ups of the 2024 rules on 2026-12-23, and agree: level 3 Low 150 and Moderate
 * 225; level 5 Moderate 750 and High 1,100; level 11 High 4,100; level 17 High 11,700; level 20 High 22,000. Not checked against
 * any source: level 3 High, level 5 Low, levels 11 and 17 Low and Moderate, and every row of a level no library uses
 * (the libraries are built for levels 3, 5, 11 and 17). A test fails the day a synced seed has the rows: read them
 * through the content source then, compare, and delete this table.
 *
 * <p>{@link Difficulty#EASY} is not in the rules: it is half the Low figure, rounded down.
 */
public final class XpBudget {

    /** The lowest and the highest character level the table has. */
    public static final int MIN_LEVEL = 1;
    public static final int MAX_LEVEL = 20;

    /** Low, Moderate and High for each level from 1 to 20. */
    private static final int[][] PER_CHARACTER = {
        {50, 75, 100}, {100, 150, 200}, {150, 225, 400}, {250, 375, 500}, {500, 750, 1100},
        {600, 1000, 1400}, {750, 1300, 1700}, {1000, 1700, 2100}, {1300, 2000, 2600}, {1600, 2300, 3100},
        {1900, 2900, 4100}, {2200, 3700, 4700}, {2600, 4200, 5400}, {2900, 4900, 6200}, {3300, 5400, 7800},
        {3800, 6100, 9800}, {4500, 7200, 11700}, {5000, 8700, 14200}, {5500, 10700, 17200}, {6400, 13200, 22000}
    };

    private XpBudget() {}

    /** The budget of one character of this level for an encounter of this difficulty. */
    public static int perCharacter(int level, Difficulty difficulty) {
        if (level < MIN_LEVEL || level > MAX_LEVEL) {
            throw new IllegalArgumentException("no XP budget for level " + level + ": levels " + MIN_LEVEL + " to " + MAX_LEVEL + " only");
        }
        int[] row = PER_CHARACTER[level - 1];
        return switch (difficulty) {
            case EASY -> row[0] / 2;
            case LOW -> row[0];
            case MODERATE -> row[1];
            case HIGH -> row[2];
        };
    }

    /** The budget of an encounter for {@code partySize} characters of this level; a lone hero is a party of one. */
    public static int of(int level, Difficulty difficulty, int partySize) {
        if (partySize < 1) {
            throw new IllegalArgumentException("a party has at least one member, got " + partySize);
        }
        return perCharacter(level, difficulty) * partySize;
    }
}
