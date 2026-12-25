package org.omnomnom.dnd.sim.domain.content.build;

import java.util.Comparator;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.AttackRoutine;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.content.ContentSource;
import org.omnomnom.dnd.sim.domain.content.MonsterSource;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCompiler;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTemplate;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;

/**
 * The Beast whose form a druid takes. A druid knows several forms, "chosen from among Beast stat blocks that have a maximum
 * Challenge Rating of 1/4 and that lack a Fly Speed", with a higher Challenge Rating from level 4 and 8 and a Fly Speed from
 * level 8. Here it has one, chosen by a rule: the Beast it may take whose Attack action deals the most damage if every attack
 * hits, which is how the policy weighs attacks; between equals the one with the higher attack bonus, then with the higher
 * Armor Class, then the first by slug. At levels 3 and 5 that is the giant venomous snake, at 11 and 17 the lion.
 */
final class BeastForms {

    /** The feature whose text has the table of what a druid may take the form of. */
    static final String WILD_SHAPE = "druid-wild-shape";

    private static final String TABLE_HEADER = "Druid Level / Known Forms / Max CR / Fly Speed\n";
    private static final Pattern ROW = Pattern.compile("(\\d+) / \\d+ / (\\d+)(?:/([1-9]\\d*))? / (Yes|No)");
    private static final String BEAST = "Beast";
    private static final String FLY = "fly";

    /** The best first. */
    private static final Comparator<MonsterTemplate> BY_WORTH = Comparator.comparingDouble(BeastForms::damageOfItsAction)
            .thenComparingInt(BeastForms::attackBonus)
            .thenComparingInt(MonsterTemplate::ac)
            .reversed()
            .thenComparing(MonsterTemplate::slug);

    private BeastForms() {}

    /** What a druid may take the form of: Beasts up to a Challenge Rating, with a Fly Speed or only without one. */
    record Limits(double maxChallengeRating, boolean flySpeed) {

        boolean allow(MonsterSource kind) {
            return BEAST.equals(kind.monster().creatureType())
                    && kind.monster().crValue() <= maxChallengeRating
                    && (flySpeed || kind.speeds().stream().noneMatch(speed -> FLY.equals(speed.speedMode())));
        }
    }

    /**
     * What a druid of this level may take the form of, by the table in the feature's text: a header, then one line a level up
     * to an empty one, "4 / 6 / 1/2 / No". The last line whose level the druid has reached counts. Text in any other form is
     * refused rather than guessed at.
     */
    static Limits limitsAt(String featureText, int level) {
        int header = featureText.indexOf(TABLE_HEADER);
        if (header < 0) {
            throw new IllegalStateException("no table of Beast Shapes in: " + featureText);
        }
        Limits limits = null;
        for (String line : featureText.substring(header + TABLE_HEADER.length()).split("\n\n", 2)[0].split("\n")) {
            Matcher row = ROW.matcher(line.strip());
            if (!row.matches()) {
                throw new IllegalStateException("not a row of the table of Beast Shapes: '" + line + "'");
            }
            if (Integer.parseInt(row.group(1)) <= level) {
                double divisor = row.group(3) == null ? 1 : Integer.parseInt(row.group(3));
                limits = new Limits(Integer.parseInt(row.group(2)) / divisor, "Yes".equals(row.group(4)));
            }
        }
        if (limits == null) {
            throw new IllegalStateException("the table of Beast Shapes has nothing for a druid of level " + level);
        }
        return limits;
    }

    /** The stat block of the Beast a druid of this level takes the form of. */
    static CombatantSpec bestFor(ContentSource source, int level) {
        Limits limits = limitsAt(source.featureText(WILD_SHAPE), level);
        MonsterTemplate beast = best(source.monsterSources().stream().filter(limits::allow).map(MonsterCompiler::compile))
                .orElseThrow(() -> new IllegalStateException("no Beast for a druid of level " + level + " to take the form of"));
        // Whose side it is on and where it stands are the druid's.
        return MonsterCompiler.statBlock(beast, new MonsterCompiler.Placement(beast.slug(), Side.PARTY, new Cell(0, 0)));
    }

    /** The best of these by the rule; empty when there are none. */
    static Optional<MonsterTemplate> best(Stream<MonsterTemplate> beasts) {
        return beasts.min(BY_WORTH);
    }

    /** The average damage of its strongest attack routine if every attack hits; 0 for a Beast without an attack. */
    private static double damageOfItsAction(MonsterTemplate beast) {
        return beast.routines().stream().mapToDouble(BeastForms::damageOf).max().orElse(0);
    }

    private static double damageOf(AttackRoutine routine) {
        return routine.slots().stream()
                .mapToDouble(slot -> slot.options().stream().mapToDouble(AttackProfile::averageDamage).max().orElse(0))
                .sum();
    }

    private static int attackBonus(MonsterTemplate beast) {
        return beast.attacks().stream().mapToInt(AttackProfile::attackBonus).max().orElse(0);
    }
}
