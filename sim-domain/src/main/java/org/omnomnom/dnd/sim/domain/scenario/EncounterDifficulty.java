package org.omnomnom.dnd.sim.domain.scenario;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTemplate;
import org.omnomnom.dnd.sim.domain.core.Coded;

/**
 * How big a fight is for a party, measured as the 2024 rules measure it: the XP of the monsters against the
 * {@link XpBudget} of each character (SRD 5.2.1, page 202: "Multiply the number in the table by the number of
 * characters in the party to get your XP budget"). That a party of mixed levels has the sum of its members' own budgets,
 * and that the party's level is that of its lowest member, is the simulator's own reading.
 *
 * @param xp the XP of all the monsters
 * @param budget what the party may spend at each of the three difficulties
 * @param rating the lowest budget that holds the XP
 * @param crOfOneMonster the highest Challenge Rating whose XP is not above {@code xp}
 * @param warnings what the rules say to look out for in this fight
 */
public record EncounterDifficulty(int xp, Budget budget, Rating rating, double crOfOneMonster, List<Warning> warnings) {

    /** "If your encounter includes more than two creatures per character, include fragile creatures" (page 203). */
    private static final int CREATURES_PER_CHARACTER = 2;

    public EncounterDifficulty {
        warnings = List.copyOf(warnings);
    }

    /** The party's budget for each difficulty of the rules. */
    public record Budget(int low, int moderate, int high) {

        /** The budgets of a party with a member of each of these levels. */
        public static Budget of(List<Integer> levels) {
            return new Budget(total(levels, Difficulty.LOW), total(levels, Difficulty.MODERATE), total(levels, Difficulty.HIGH));
        }

        private static int total(List<Integer> levels, Difficulty difficulty) {
            return levels.stream().mapToInt(level -> XpBudget.perCharacter(level, difficulty)).sum();
        }

        /** The budget of one of the three difficulties of the rules. */
        public int at(Difficulty difficulty) {
            return switch (difficulty) {
                case LOW -> low;
                case MODERATE -> moderate;
                case HIGH -> high;
                case EASY, ABOVE_HIGH -> throw new IllegalArgumentException("the rules have no " + difficulty.code() + " budget");
            };
        }
    }

    /** Where a fight stands among the budgets. {@link #EASY}, at most half of Low, is the simulator's own step. */
    public enum Rating implements Coded {
        EASY("easy"),
        LOW("low"),
        MODERATE("moderate"),
        HIGH("high"),
        ABOVE_HIGH("above-high");

        private final String code;

        Rating(String code) {
            this.code = code;
        }

        @Override
        public String code() {
            return code;
        }

        private static Rating of(int xp, Budget budget) {
            if (2L * xp <= budget.low()) {
                return EASY;
            }
            if (xp <= budget.low()) {
                return LOW;
            }
            if (xp <= budget.moderate()) {
                return MODERATE;
            }
            return xp <= budget.high() ? HIGH : ABOVE_HIGH;
        }
    }

    /** Something the rules say to look out for, for a person to read. */
    public record Warning(String code, String text) {

        static final Warning MANY_CREATURES = new Warning("many-creatures",
                "There are more than two creatures for each character. Such a fight should use weak creatures that fall"
                        + " quickly, above all at levels 1 and 2.");

        static final Warning CREATURE_ABOVE_PARTY_LEVEL = new Warning("creature-above-party-level",
                "A creature has a Challenge Rating above the lowest level in the party. One action of it might take a"
                        + " character out.");
    }

    /**
     * The difficulty of a fight.
     *
     * @param levels the level of each character of the party
     * @param monsters every monster of the fight, one entry each
     * @param xpByCr XP by challenge rating value, from the content source
     */
    public static EncounterDifficulty of(List<Integer> levels, List<MonsterTemplate> monsters, Map<Double, Integer> xpByCr) {
        Budget budget = Budget.of(levels);
        int xp = xpOf(monsters, xpByCr);
        double crOfOne = xpByCr.entrySet().stream()
                .filter(rating -> rating.getValue() <= xp)
                .mapToDouble(Map.Entry::getKey)
                .max()
                .orElse(0);
        List<Warning> warnings = new ArrayList<>();
        if (monsters.size() > CREATURES_PER_CHARACTER * levels.size()) {
            warnings.add(Warning.MANY_CREATURES);
        }
        int partyLevel = levels.stream().mapToInt(Integer::intValue).min().orElseThrow();
        if (monsters.stream().anyMatch(monster -> monster.cr() > partyLevel)) {
            warnings.add(Warning.CREATURE_ABOVE_PARTY_LEVEL);
        }
        return new EncounterDifficulty(xp, budget, Rating.of(xp, budget), crOfOne, warnings);
    }

    /** The XP of these monsters together. */
    public static int xpOf(List<MonsterTemplate> monsters, Map<Double, Integer> xpByCr) {
        return monsters.stream().mapToInt(monster -> xpByCr.get(monster.cr())).sum();
    }
}
