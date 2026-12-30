package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.content.feature.DisciplinedSurvivorFeature;
import org.omnomnom.dnd.sim.domain.content.feature.IndomitableFeature;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * A death save is a saving throw: a fighter with Indomitable and a monk with Disciplined Survivor roll one that failed again, with the
 * last use only the one that would kill them or is a natural 1. The fights are run by the engine, and each roll is compared with the
 * stream it has to come from.
 */
class DeathSaveRerollTest {

    private static final String DOWN = "down";
    private static final int LEVEL = 9;
    private static final int USES = 2;
    /** Of the level that the creatures of the tests have. */
    private static final int PROFICIENCY = 3;
    private static final int SEEDS = 400;
    private static final CombatEvent.AbilityUse INDOMITABLE = CombatEvent.AbilityUse.harmless(DOWN, "Indomitable", "none");
    private static final CombatEvent.AbilityUse SURVIVED = CombatEvent.AbilityUse.harmless(DOWN, "Disciplined Survivor", "none");

    private static Combatant dying(int failures, Feature... features) {
        Combatant c = new Combatant(Skirmish.spec(DOWN, Side.PARTY, 50, at(5, 5))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.INDOMITABLE, USES), ResourceSpec.longRest(ResourceIds.FOCUS, USES)))
                .features(List.of(features).stream().map(FeatureFactory::shared).toList()).build());
        c.setHp(0);
        c.setDeathFailures(failures);
        return c;
    }

    /** One round of a fight in which nobody does anything but {@code down}, which makes its death save; what the log says of that. */
    private static List<CombatEvent> aRoundOf(Combatant down, long seed) {
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(Grid.open(24, 12), List.of(down, Skirmish.hero("up", 50, at(1, 1)), Skirmish.foe("foe", at(20, 5))),
                new LabeledRandom(seed)).policyFor(c -> TurnPolicy.IDLE).sink(log).build();
        fight.rollInitiative();
        fight.runRound();
        return log.events().stream()
                .filter(e -> e instanceof CombatEvent.DeathSave || e instanceof CombatEvent.AbilityUse || e instanceof CombatEvent.Death).toList();
    }

    private static int d20(String stream, long seed) {
        return Dice.rollD20(new LabeledRandom(seed).stream(stream));
    }

    private static int first(long seed) {
        return d20("death:" + DOWN, seed);
    }

    private static int second(long seed) {
        return d20("death:" + DOWN + ":reroll", seed);
    }

    private enum End {
        DEAD,
        ON_ITS_FEET,
        STILL_DOWN
    }

    private static End endOf(Combatant c) {
        if (c.dead()) {
            return End.DEAD;
        }
        return c.isConscious() ? End.ON_ITS_FEET : End.STILL_DOWN;
    }

    /**
     * "you can reroll it with a bonus equal to your Fighter level": 9 more, so that a 2 is 11 and saves it. A 1 is two failures whatever
     * is added and kills it, and a 20 brings it back to 1 Hit Point.
     */
    @Test
    void aFighterRollsTheDeathSaveAgainOfWhichItWouldDie() {
        Set<End> seen = EnumSet.noneOf(End.class);
        for (long seed = 0; seed < SEEDS; seed++) {
            Combatant fighter = dying(2, new IndomitableFeature(LEVEL));
            List<CombatEvent> events = aRoundOf(fighter, seed);
            if (first(seed) >= 10) {
                assertThat(events).containsExactly(CombatEvent.DeathSave.rolled(DOWN, first(seed), true));
                assertThat(fighter.resourceCount(ResourceIds.INDOMITABLE)).isEqualTo(USES);
                continue;
            }
            int again = second(seed);
            assertThat(events).startsWith(INDOMITABLE, CombatEvent.DeathSave.rolled(DOWN, again, LEVEL, again != 1))
                    .hasSize(again == 1 ? 3 : 2);
            assertThat(fighter.resourceCount(ResourceIds.INDOMITABLE)).isEqualTo(USES - 1);
            End end = endOf(fighter);
            assertThat(end).isEqualTo(Map.of(1, End.DEAD, 20, End.ON_ITS_FEET).getOrDefault(again, End.STILL_DOWN));
            seen.add(end);
        }
        assertThat(seen).containsExactlyInAnyOrder(End.values());
    }

    /** The monk's reroll adds nothing to what every save of its has, its proficiency: it needs a 7 once more. */
    @Test
    void aMonkRollsItAgainForAFocusPointAndAddsNothing() {
        int needed = 10 - PROFICIENCY;
        int saved = 0;
        int died = 0;
        for (long seed = 0; seed < SEEDS; seed++) {
            if (first(seed) >= needed) {
                continue;
            }
            Combatant monk = dying(2, new DisciplinedSurvivorFeature());
            List<CombatEvent> events = aRoundOf(monk, seed);
            boolean success = second(seed) >= needed;
            assertThat(events).startsWith(SURVIVED, CombatEvent.DeathSave.rolled(DOWN, second(seed), PROFICIENCY, success));
            assertThat(monk.dead()).isNotEqualTo(success);
            assertThat(monk.resourceCount(ResourceIds.FOCUS)).isEqualTo(USES - 1);
            saved += success ? 1 : 0;
            died += success ? 0 : 1;
        }
        assertThat(saved).isPositive();
        assertThat(died).isPositive();
    }

    /** The last use waits for the failure that kills or for a natural 1, which is two; any other goes to the first failure there is. */
    @ParameterizedTest
    @CsvSource({"1, 0, 5, false", "1, 1, 9, false", "1, 0, 1, true", "1, 1, 1, true", "1, 2, 2, true", "1, 2, 9, true", "1, 2, 10, false",
            "2, 0, 5, true", "2, 1, 9, true", "2, 0, 1, true", "2, 0, 10, false", "2, 2, 20, false"})
    void theLastUseWaitsForTheWorst(int uses, int failures, int roll, boolean again) {
        long seed = seedWithFirst(roll);
        Combatant fighter = dying(failures, new IndomitableFeature(LEVEL));
        fighter.spendResource(ResourceIds.INDOMITABLE, USES - uses);
        List<CombatEvent> events = aRoundOf(fighter, seed);
        assertThat(events.contains(INDOMITABLE)).isEqualTo(again);
        assertThat(fighter.resourceCount(ResourceIds.INDOMITABLE)).isEqualTo(again ? uses - 1 : uses);
        if (!again) {
            assertThat(events).containsExactly(CombatEvent.DeathSave.rolled(DOWN, roll, roll >= 10));
        }
    }

    private static long seedWithFirst(int roll) {
        for (long seed = 0; seed < SEEDS; seed++) {
            if (first(seed) == roll) {
                return seed;
            }
        }
        throw new IllegalStateException("no seed rolls " + roll);
    }

    /** Neither a creature without a way to roll again nor one whose uses are gone is spared. */
    @ParameterizedTest
    @CsvSource({"true", "false"})
    void withoutAUseLeftItDies(boolean indomitable) {
        Combatant down = indomitable ? dying(2, new IndomitableFeature(LEVEL)) : dying(2);
        down.spendResource(ResourceIds.INDOMITABLE, USES);
        int roll = 5;
        assertThat(aRoundOf(down, seedWithFirst(roll)))
                .containsExactly(CombatEvent.DeathSave.rolled(DOWN, roll, false), new CombatEvent.Death(DOWN));
    }

    /** Stable, it makes no death save and so has none to roll again. */
    @Test
    void aStableFighterSpendsNothing() {
        Combatant fighter = dying(2, new IndomitableFeature(LEVEL));
        fighter.stabilize();
        assertThat(fighter.diesOf(1, 0)).isFalse();
        assertThat(aRoundOf(fighter, seedWithFirst(1))).isEmpty();
        assertThat(fighter.dead()).isFalse();
    }
}
