package org.omnomnom.dnd.sim.domain.scenario;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTemplate;

/**
 * The library of solo-hero encounters a build is tested against at a level: one monster, a pack, a swarm and a mixed
 * group, each at several difficulties, on two maps. Running every build across the same varied set keeps the
 * optimizer honest (a build that only beats two goblins should not win overall).
 *
 * <p>No scenario is written by hand. {@link EncounterRule} sizes each from the XP budget of one character of the level
 * asked ({@link XpBudget}) and takes its monsters from the {@link MonsterRoster}; the library is built for that level and no
 * other, so no level is ever sent to another level's encounters.
 */
public final class ScenarioLibrary {

    private ScenarioLibrary() {}

    private static final List<Difficulty> USUAL = List.of(Difficulty.EASY, Difficulty.LOW, Difficulty.MODERATE);
    private static final List<Difficulty> WITH_HIGH = List.of(Difficulty.EASY, Difficulty.LOW, Difficulty.MODERATE, Difficulty.HIGH);
    private static final List<Difficulty> WITHOUT_EASY = List.of(Difficulty.LOW, Difficulty.MODERATE, Difficulty.HIGH);

    /**
     * The difficulties of a lone hero's library at a level: Easy, Low and Moderate; at levels 3, 5 and 11 High as well; at
     * level 17 Low, Moderate and High. A lone hero is one character with one turn a round: at High many fights are lost, and
     * without Easy some builds never win one at the high levels. Where the hero is strong for the book's budgets the library
     * reaches further up, or the builds win so much of it that it stops telling them apart.
     *
     * <p>This is a correction by level, never by shape or by monster, and by whole difficulties. The set of a level is
     * the one knob when a library stops telling builds apart; see docs/scenarios.md.
     */
    public static List<Difficulty> difficulties(int level) {
        return switch (level) {
            case 3, 5, 11 -> WITH_HIGH;
            case 17 -> WITHOUT_EASY;
            default -> USUAL;
        };
    }

    /**
     * Build the scenarios for a hero level, resolving monsters and checking each fits its map.
     *
     * @param xpByCr XP by challenge rating value, from the content source
     */
    public static List<Scenario> load(MonsterCatalog monsters, Map<Double, Integer> xpByCr, int level) {
        return load(monsters, xpByCr, level, difficulties(level));
    }

    private static List<Scenario> load(MonsterCatalog monsters, Map<Double, Integer> xpByCr, int level, List<Difficulty> difficulties) {
        MonsterRoster roster = MonsterRoster.load(monsters, xpByCr);
        List<Scenario> out = new ArrayList<>();
        for (EncounterRule.Plan plan : EncounterRule.soloLibrary(roster, level, difficulties)) {
            MapLayout layout = Maps.byId(plan.mapId());
            List<MonsterTemplate> enemies = plan.monsters();
            if (enemies.size() > layout.enemyStarts().size()) {
                throw new IllegalArgumentException("scenario " + plan.id() + ": " + enemies.size()
                        + " enemies but only " + layout.enemyStarts().size() + " start cells");
            }
            out.add(new Scenario(plan.id(), level, plan.difficulty(), plan.shape(), layout.id(), plan.xp(), plan.budget(), layout.grid(),
                    layout.heroStart(), enemies, layout.enemyStarts().subList(0, enemies.size())));
        }
        return List.copyOf(out);
    }

    /**
     * The fights of an adventuring day at a level: one of each shape, in the order one monster, pack, swarm, mixed, each
     * at Easy, or at the lowest difficulty above it at which the rule can make that shape. A day does not go by the set
     * of the level's library: where that starts above Easy, the day keeps its Easy fights, which the library has not.
     * The whole library in a row is no day: nobody clears twelve to fourteen fights on short rests.
     */
    public static List<Scenario> day(MonsterCatalog monsters, Map<Double, Integer> xpByCr, int level) {
        return lowestOfEachShape(load(monsters, xpByCr, level, USUAL));
    }

    /** One scenario of each shape that there is one of, the one of the lowest difficulty. */
    static List<Scenario> lowestOfEachShape(List<Scenario> scenarios) {
        List<Scenario> out = new ArrayList<>();
        for (Shape shape : EncounterRule.SOLO_SHAPES) {
            scenarios.stream().filter(s -> s.shape() == shape).min(Comparator.comparing(Scenario::difficulty)).ifPresent(out::add);
        }
        return List.copyOf(out);
    }
}
