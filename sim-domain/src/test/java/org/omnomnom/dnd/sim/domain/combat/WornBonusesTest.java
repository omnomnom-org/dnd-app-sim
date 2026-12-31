package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.feature.AlertFeature;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * What worn magic adds to the rolls of a creature, and that the form of a Beast has none of it. Each number is held against
 * the same creature without it.
 */
class WornBonusesTest {

    private static final long SEED = Skirmish.SEED;
    private static final int LEVEL = 5;
    private static final int PROFICIENCY = 3;
    private static final Grid OPEN = Grid.open(24, 12);
    /** One apart, so that a bonus counted twice or in the wrong place shows. */
    private static final WornBonuses ONE_EACH = new WornBonuses(1, 1, 1);

    private static CombatantSpec.Builder spec(String id, WornBonuses worn) {
        return spec(id, AbilityScores.of(14, 14, 14, 10, 16, 8), worn);
    }

    private static CombatantSpec.Builder spec(String id, AbilityScores abilities, WornBonuses worn) {
        return CombatantSpec.builder(id, id, Side.PARTY, LEVEL, abilities, 15, 40)
                .saveProficiencies(Set.of(Ability.WIS))
                .spellcasting(new SpellcastingSpec(Ability.WIS, List.of(), List.of(), List.of(), false))
                .wornBonuses(worn);
    }

    private static Combatant creature(WornBonuses worn) {
        return new Combatant(spec("hero", worn).build());
    }

    @ParameterizedTest
    @EnumSource(Ability.class)
    void wornMagicAddsItsBonusToEverySaveOnce(Ability ability) {
        Combatant plain = creature(WornBonuses.NONE);
        Combatant worn = creature(new WornBonuses(1, 0, 0));

        assertThat(worn.saveBonus(ability)).isEqualTo(plain.saveBonus(ability) + 1);
        assertThat(chanceToFail(worn, ability)).isCloseTo(chanceToFail(plain, ability) - 0.05, within(1e-12));
    }

    private static double chanceToFail(Combatant saver, Ability ability) {
        Skirmish skirmish = Skirmish.on(OPEN, saver, Skirmish.foe("foe", at(20, 5)));
        return new Rolls(skirmish.ctx()).chanceToFail(saver, SavingThrow.against(ability, 15));
    }

    @Test
    void theBonusComesOnTopOfAWrittenSaveBonus() {
        Combatant monster = new Combatant(
                spec("monster", new WornBonuses(1, 0, 0)).saveBonuses(Map.of(Ability.STR, 9)).build());

        assertThat(monster.saveBonus(Ability.STR)).isEqualTo(10);
    }

    /** A death save is a saving throw: it takes the bonus, and takes it once. A 9 fails without it and passes with it. */
    @ParameterizedTest
    @ValueSource(ints = {0, 1})
    void theBonusCountsOnDeathSaves(int saves) {
        long seed = seedOfADeathRoll(9);
        Combatant down = creature(new WornBonuses(saves, 0, 0));
        down.setHp(0);

        EventLog log = new EventLog();
        Encounter fight = Encounter
                .builder(OPEN, List.of(down, Skirmish.hero("up", 50, at(1, 1)), Skirmish.foe("foe", at(20, 5))), new LabeledRandom(seed))
                .policyFor(c -> TurnPolicy.IDLE).sink(log).build();
        fight.rollInitiative();
        fight.runRound();

        CombatEvent.DeathSave save = log.of(CombatEvent.DeathSave.class).getFirst();
        assertThat(save.d20()).isEqualTo(9);
        assertThat(save.success()).isEqualTo(saves == 1);
        assertThat(save.bonus() == null ? 0 : save.bonus()).isEqualTo(saves);
    }

    private static long seedOfADeathRoll(int face) {
        return LongStream.range(0, 1000)
                .filter(seed -> Dice.rollD20(new LabeledRandom(seed).stream("death:hero")) == face)
                .findFirst().orElseThrow();
    }

    /**
     * Whether the creature breaks free against an escape DC that its own modifier misses by one: it is exactly the bonus to
     * checks that makes the difference.
     */
    private static boolean escapesByOne(Combatant creature, boolean strengthOnly) {
        Skirmish skirmish = Skirmish.on(OPEN, creature, Skirmish.foe("foe", at(20, 5)));
        int d20 = Dice.rollD20(new LabeledRandom(SEED).stream("hero:escape"));
        // Strength 14 and Dexterity 14: +2 either way
        return new Rolls(skirmish.ctx()).escapes(creature, d20 + 3, false, strengthOnly, !strengthOnly);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void theBonusToChecksCountsOnBreakingFree(boolean strengthOnly) {
        assertThat(escapesByOne(creature(WornBonuses.NONE), strengthOnly)).isFalse();
        assertThat(escapesByOne(creature(new WornBonuses(0, 1, 0)), strengthOnly)).isTrue();
    }

    /** Strength 10 is three short with the bonus too, so only the Dexterity of 14 can break this grip. */
    @Test
    void theBonusToChecksCountsOnBreakingFreeByDexterity() {
        AbilityScores nimble = AbilityScores.of(10, 14, 14, 10, 16, 8);

        assertThat(escapesByOne(new Combatant(spec("hero", nimble, WornBonuses.NONE).build()), false)).isFalse();
        assertThat(escapesByOne(new Combatant(spec("hero", nimble, new WornBonuses(0, 1, 0)).build()), false)).isTrue();
    }

    private static int initiativeOf(Combatant creature) {
        return Initiative.roll(List.of(creature), new LabeledRandom(SEED)).event().order().getFirst().total();
    }

    @Test
    void theBonusToChecksCountsOnInitiativeBesideAlert() {
        Combatant plain = new Combatant(spec("hero", WornBonuses.NONE).features(List.of(() -> new AlertFeature(false))).build());
        Combatant worn = new Combatant(spec("hero", new WornBonuses(0, 1, 0)).features(List.of(() -> new AlertFeature(false))).build());
        int d20 = Dice.rollD20(new LabeledRandom(SEED).stream("initiative:hero"));

        assertThat(initiativeOf(plain)).isEqualTo(d20 + 2 + PROFICIENCY);
        assertThat(initiativeOf(worn)).isEqualTo(d20 + 2 + PROFICIENCY + 1);
    }

    @Test
    void theBonusToSpellAttacksDoesNotMoveTheSaveDc() {
        Combatant plain = creature(WornBonuses.NONE);
        Combatant worn = creature(new WornBonuses(0, 0, 2));

        assertThat(worn.spellAttackBonus()).isEqualTo(plain.spellAttackBonus() + 2);
        assertThat(worn.spellSaveDc()).isEqualTo(plain.spellSaveDc());
    }

    @Test
    void aCreatureThatCastsNothingHasNoSpellAttackToAddTo() {
        Combatant fighter = TestCombatants.make(b -> b.wornBonuses(new WornBonuses(0, 0, 2)));

        assertThat(fighter.spellAttackBonus()).isZero();
    }

    @Test
    void inTheFormOfABeastNoneOfItCountsAndBackInItsOwnAllOfItDoes() {
        CombatantSpec beast = CombatantSpec.builder("lion", "Lion", Side.PARTY, 1, AbilityScores.of(14, 14, 14, 3, 12, 8), 12, 22)
                .position(new Cell(0, 0))
                .build();
        Combatant plain = creature(WornBonuses.NONE);
        Combatant worn = creature(ONE_EACH);

        plain.enterForm(beast);
        worn.enterForm(beast);
        assertThat(List.of(Ability.values())).isNotEmpty()
                .allSatisfy(ability -> assertThat(worn.saveBonus(ability)).isEqualTo(plain.saveBonus(ability)));
        assertThat(worn.spellAttackBonus()).isEqualTo(plain.spellAttackBonus());
        assertThat(initiativeOf(worn)).isEqualTo(initiativeOf(plain));
        assertThat(escapesByOne(worn, false)).isFalse();

        worn.clearForm();
        plain.clearForm();
        assertThat(worn.saveBonus(Ability.STR)).isEqualTo(plain.saveBonus(Ability.STR) + 1);
        assertThat(worn.spellAttackBonus()).isEqualTo(plain.spellAttackBonus() + 1);
        assertThat(initiativeOf(worn)).isEqualTo(initiativeOf(plain) + 1);
        assertThat(escapesByOne(worn, false)).isTrue();
    }
}
