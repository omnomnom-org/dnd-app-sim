package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.EnumSet;
import java.util.List;
import java.util.stream.LongStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.BuffSpec;
import org.omnomnom.dnd.sim.domain.content.feature.AuraOfProtectionFeature;
import org.omnomnom.dnd.sim.domain.content.feature.DangerSenseFeature;
import org.omnomnom.dnd.sim.domain.content.feature.DisciplinedSurvivorFeature;
import org.omnomnom.dnd.sim.domain.content.feature.IndomitableFeature;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * A death save is a saving throw that no ability belongs to: what counts on every save counts on it, and nothing that counts on the
 * saves of one ability. The fights are run by the engine, and each roll is compared with the stream it has to come from.
 */
class DeathSaveBonusTest {

    private static final String DOWN = "down";
    private static final Cell LIES = at(5, 5);
    private static final Dice D4 = Dice.of(1, 4);
    private static final int CHARISMA = 3;
    /** Of level 14. */
    private static final int PROFICIENCY = 5;
    private static final int USES = 2;

    private static Combatant dying(int failures, Feature... features) {
        Combatant c = new Combatant(CombatantSpec.builder(DOWN, DOWN, Side.PARTY, 14, AbilityScores.of(20, 20, 20, 20, 20, 20), 1, 50).position(LIES)
                .saveProficiencies(EnumSet.allOf(Ability.class))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.INDOMITABLE, USES), ResourceSpec.longRest(ResourceIds.FOCUS, 0)))
                .features(Stream.of(features).map(FeatureFactory::shared).toList()).build());
        c.setHp(0);
        c.setDeathFailures(failures);
        return c;
    }

    private static Combatant paladin(Side side, Cell where) {
        return new Combatant(CombatantSpec.builder("paladin", "paladin", side, 14, AbilityScores.of(10, 10, 10, 10, 10, 10 + 2 * CHARISMA), 1, 50)
                .position(where).features(List.of(AuraOfProtectionFeature::new)).build());
    }

    private static void bless(Combatant c) {
        c.applyBuff(new BuffSpec("bless", "priest", 10, null, D4, 0, false, null, false));
    }

    /** The one death save of {@code down} in a round in which nobody does anything; a friend that is up and far off keeps the fight going. */
    private static CombatEvent.DeathSave saveOf(Combatant down, long seed, Combatant... others) {
        EventLog log = new EventLog();
        List<Combatant> all = Stream.concat(Stream.of(down, Skirmish.hero("up", 50, at(1, 1)), Skirmish.foe("foe", at(20, 5))), Stream.of(others)).toList();
        Encounter fight = Encounter.builder(Grid.open(24, 12), all, new LabeledRandom(seed)).policyFor(c -> TurnPolicy.IDLE).sink(log).build();
        fight.rollInitiative();
        fight.runRound();
        return log.events().stream().filter(CombatEvent.DeathSave.class::isInstance).map(CombatEvent.DeathSave.class::cast)
                .filter(e -> e.id().equals(DOWN)).findFirst().orElseThrow();
    }

    private static int d20(long seed) {
        return Dice.rollD20(new LabeledRandom(seed).stream("death:" + DOWN));
    }

    private static int blessing(long seed) {
        return D4.roll(new LabeledRandom(seed).stream(DOWN + ":buff-save:bless:death"));
    }

    private static long seedWith(int roll) {
        return LongStream.range(0, 400).filter(seed -> d20(seed) == roll).findFirst().orElseThrow();
    }

    /** What {@code roll} with that much added comes to: the number on the d20 decides when it is a 1 or a 20. */
    private static CombatEvent.DeathSave expected(int roll, int bonus) {
        return CombatEvent.DeathSave.rolled(DOWN, roll, bonus, roll != 1 && roll + bonus >= 10);
    }

    /** Bless: "the target adds 1d4 to the attack roll or save". */
    @Test
    void aBlessAddsItsDieToTheDeathSave() {
        int savedByIt = 0;
        for (long seed = 0; seed < 200; seed++) {
            Combatant down = dying(0);
            bless(down);
            CombatEvent.DeathSave save = saveOf(down, seed);
            assertThat(save).isEqualTo(expected(d20(seed), blessing(seed)));
            savedByIt += save.success() && save.d20() < 10 ? 1 : 0;
        }
        assertThat(savedByIt).isPositive();
    }

    /** The d20 is the one it would have rolled without: whoever has no Bless falls and lives as before. */
    @Test
    void withoutOneTheRollIsPlain() {
        for (long seed = 0; seed < 50; seed++) {
            assertThat(saveOf(dying(0), seed)).isEqualTo(CombatEvent.DeathSave.rolled(DOWN, d20(seed), d20(seed) >= 10));
        }
    }

    /** Exactly 10 is enough, 9 is not; and a 1 stays a 1 and a 20 a 20. */
    @ParameterizedTest
    @CsvSource({"7, true, false", "6, false, false", "1, false, false", "20, true, true"})
    void thePaladinsAuraReachesTheFallen(int roll, boolean success, boolean up) {
        Combatant down = dying(0);
        CombatEvent.DeathSave save = saveOf(down, seedWith(roll), paladin(Side.PARTY, at(6, 5)));
        assertThat(save).isEqualTo(CombatEvent.DeathSave.rolled(DOWN, roll, CHARISMA, success));
        assertThat(down.isConscious()).isEqualTo(up);
    }

    @Test
    void aRolledOneIsTwoFailuresWhateverIsAdded() {
        Combatant down = dying(1);
        bless(down);
        saveOf(down, seedWith(1), paladin(Side.PARTY, at(6, 5)));
        assertThat(down.dead()).isTrue();
    }

    /** "The aura is inactive while you have the Incapacitated condition", it reaches 10 feet, and it is for friends. */
    @Test
    void anAuraThatIsOutOrFarOrTheEnemysDoesNothing() {
        long seed = seedWith(7);
        CombatEvent.DeathSave plain = CombatEvent.DeathSave.rolled(DOWN, 7, false);
        Combatant fallen = paladin(Side.PARTY, at(6, 5));
        fallen.setHp(0);
        assertThat(saveOf(dying(0), seed, fallen)).as("a paladin that is down").isEqualTo(plain);
        assertThat(saveOf(dying(0), seed, paladin(Side.PARTY, at(8, 5)))).as("one 15 feet away").isEqualTo(plain);
        assertThat(saveOf(dying(0), seed, paladin(Side.ENEMY, at(6, 5)))).as("an enemy").isEqualTo(plain);
    }

    /** A paladin that lies there itself is Incapacitated. */
    @Test
    void aFallenPaladinHasNothingOfItsOwnAura() {
        assertThat(saveOf(dying(0, new AuraOfProtectionFeature()), seedWith(7))).isEqualTo(CombatEvent.DeathSave.rolled(DOWN, 7, false));
    }

    /** "proficiency in all saving throws" is proficiency in this one; to be proficient in each ability's is not. */
    @Test
    void aDisciplinedSurvivorIsProficientInIt() {
        assertThat(saveOf(dying(0, new DisciplinedSurvivorFeature()), seedWith(5)))
                .isEqualTo(CombatEvent.DeathSave.rolled(DOWN, 5, PROFICIENCY, true));
        assertThat(saveOf(dying(0, new DangerSenseFeature()), seedWith(5))).isEqualTo(CombatEvent.DeathSave.rolled(DOWN, 5, false));
    }

    @Test
    void theyAllAddUp() {
        long seed = seedWith(2);
        Combatant down = dying(0, new DisciplinedSurvivorFeature());
        bless(down);
        assertThat(saveOf(down, seed, paladin(Side.PARTY, at(6, 5)))).isEqualTo(expected(2, PROFICIENCY + CHARISMA + blessing(seed)));
    }

    /** A 7 that the aura makes a 10 is no failure and costs nothing, neither the last use when it would kill nor any other; a 6 is one. */
    @ParameterizedTest
    @CsvSource({"1, 2, 7, 0", "2, 0, 7, 0", "1, 2, 6, 1", "2, 0, 6, 1"})
    void aUseIsSpentOnlyOnWhatFailsWithAllThatIsAdded(int uses, int failures, int roll, int spent) {
        Combatant down = dying(failures, new IndomitableFeature(9));
        down.spendResource(ResourceIds.INDOMITABLE, USES - uses);
        saveOf(down, seedWith(roll), paladin(Side.PARTY, at(6, 5)));
        assertThat(uses - down.resourceCount(ResourceIds.INDOMITABLE)).isEqualTo(spent);
    }

    /** "You must use the new roll": the same Bless and the same aura count on it, and the fighter's level besides. */
    @Test
    void theNewRollHasAllThatTheFirstHad() {
        long seed = LongStream.range(0, 400).filter(s -> d20(s) + blessing(s) + CHARISMA < 10).findFirst().orElseThrow();
        Combatant down = dying(2, new IndomitableFeature(9));
        bless(down);
        int again = Dice.rollD20(new LabeledRandom(seed).stream("death:" + DOWN + ":reroll"));
        assertThat(saveOf(down, seed, paladin(Side.PARTY, at(6, 5)))).isEqualTo(expected(again, blessing(seed) + CHARISMA + 9));
        assertThat(down.resourceCount(ResourceIds.INDOMITABLE)).isEqualTo(USES - 1);
    }
}
