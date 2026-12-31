package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.feature.AlertFeature;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * Alert: the Proficiency Bonus on Initiative, and the swap after the rolls. The Dexterity scores are spread so far apart
 * (modifiers 30 apart) that the order before any swap is theirs, whatever the dice show.
 */
class InitiativeSwapTest {

    private static final long SEED = 11;
    private static final int LEVEL = 5;
    private static final int PROFICIENCY = 3;

    /** The four places of the order by Dexterity, fastest first. */
    private static final int FIRST = 190;
    private static final int SECOND = 130;
    private static final int THIRD = 70;
    private static final int LAST = 10;

    private enum Kind {
        /** Has a spell that stops enemies. */
        CONTROLLER(List.of(SpellCatalog.HOLD_PERSON)),
        /** Has a spell that damages an area, and none that stops enemies. */
        BLASTER(List.of(SpellCatalog.FIREBALL)),
        /** Has a spell whose ground damages an area. */
        SOWER(List.of(SpellCatalog.SPIKE_GROWTH)),
        /** Has no spells. */
        FIGHTER(List.of()),
        /** Has a spell that neither stops enemies nor damages an area. */
        HEALER(List.of(SpellCatalog.CURE_WOUNDS)),
        /** As a paladin: weapons and spells for friends. */
        PALADIN(List.of(SpellCatalog.HEALING_WORD));

        private final List<Spell> spells;

        Kind(List<Spell> spells) {
            this.spells = spells;
        }
    }

    private static Combatant member(String id, Side side, Kind kind, int dex, FeatureFactory... features) {
        CombatantSpec.Builder spec = CombatantSpec.builder(id, id, side, LEVEL, AbilityScores.of(10, dex, 10, 10, 10, 10), 16, 50)
                                .features(List.of(features));
        if (!kind.spells.isEmpty()) {
            spec.spellcasting(new SpellcastingSpec(Ability.INT, List.of(), List.of(), kind.spells, false));
        }
        return new Combatant(spec.build());
    }

    private static Combatant hero(String id, Kind kind, int dex, FeatureFactory... features) {
        return member(id, Side.PARTY, kind, dex, features);
    }

    private static FeatureFactory alert() {
        return () -> new AlertFeature(true);
    }

    private static List<CombatEvent.Initiative.Entry> roll(Combatant... all) {
        EventLog log = new EventLog();
        List<Combatant> combatants = new ArrayList<>(List.of(all));
        combatants.add(member("foe", Side.ENEMY, Kind.FIGHTER, LAST - 1));
        for (int i = 0; i < combatants.size(); i++) {
            combatants.get(i).setPosition(at(1, 1 + i));
        }
        Encounter.builder(Grid.open(24, 12), combatants, new LabeledRandom(SEED)).policyFor(c -> TurnPolicy.IDLE).sink(log).build()
                .rollInitiative();
        return ((CombatEvent.Initiative) log.events().getFirst()).order().stream().filter(e -> !e.id().equals("foe")).toList();
    }

    private static List<String> ids(List<CombatEvent.Initiative.Entry> order) {
        return order.stream().map(CombatEvent.Initiative.Entry::id).toList();
    }

    /** The total of a creature of this Dexterity: its own d20, its modifier and what comes on top. */
    private static int total(String id, int dex, int onTop) {
        return Dice.rollD20(new LabeledRandom(SEED).stream("initiative:" + id)) + (dex - 10) / 2 + onTop;
    }

    @ParameterizedTest
    @CsvSource({"4, 2", "5, 3", "9, 4"})
    void theProficiencyBonusCountsForInitiative(int level, int bonus) {
        Combatant alert = new Combatant(CombatantSpec.builder("alert", "alert", Side.PARTY, level, AbilityScores.of(10, 14, 10, 10, 10, 10), 16, 50)
                .position(at(1, 1)).features(List.of(alert())).build());

        assertThat(roll(alert, hero("plain", Kind.FIGHTER, 14)))
                .extracting(CombatEvent.Initiative.Entry::id, CombatEvent.Initiative.Entry::total)
                .containsExactlyInAnyOrder(
                        tuple("alert", total("alert", 14, bonus)),
                        tuple("plain", total("plain", 14, 0)));
    }

    /** The fighter rolled best and the wizard worst: they exchange places and totals, and the healer stays where it was. */
    @Test
    void theOwnerGivesItsPlaceToTheAllyWithTheBetterOpening() {
        assertThat(roll(
                hero("fighter", Kind.FIGHTER, FIRST, alert()), hero("healer", Kind.HEALER, SECOND), hero("wizard", Kind.CONTROLLER, THIRD)))
                .containsExactly(
                        entry("wizard", total("fighter", FIRST, PROFICIENCY)),
                        entry("healer", total("healer", SECOND, 0)),
                        entry("fighter", total("wizard", THIRD, 0)));
    }

    /** The other direction: the one with the better opening has the feat, and takes the place of the one before it. */
    @Test
    void theOwnerWithTheBetterOpeningTakesTheEarlierPlace() {
        assertThat(roll(hero("fighter", Kind.FIGHTER, FIRST), hero("wizard", Kind.CONTROLLER, SECOND, alert())))
                .containsExactly(
                        entry("wizard", total("fighter", FIRST, 0)),
                        entry("fighter", total("wizard", SECOND, PROFICIENCY)));
    }

    @ParameterizedTest
    @CsvSource({
        "CONTROLLER, BLASTER", "CONTROLLER, FIGHTER", "CONTROLLER, PALADIN", "BLASTER, FIGHTER", "BLASTER, HEALER",
        "CONTROLLER, SOWER", "SOWER, FIGHTER", "SOWER, HEALER"})
    void whoeverRanksHigherGoesBeforeWhoeverRanksLower(Kind higher, Kind lower) {
        assertThat(ids(roll(hero("first", lower, FIRST, alert()), hero("second", higher, SECOND))))
                .containsExactly("second", "first");
        assertThat(ids(roll(hero("first", higher, FIRST, alert()), hero("second", lower, SECOND))))
                .containsExactly("first", "second");
    }

    /** Neither stops enemies nor damages an area: whoever of the two has the feat, the one who rolled better stays ahead. */
    @ParameterizedTest
    @CsvSource({"FIGHTER, HEALER", "HEALER, FIGHTER", "FIGHTER, PALADIN", "PALADIN, FIGHTER", "HEALER, PALADIN"})
    void twoWithoutAnOpeningNeverTrade(Kind faster, Kind slower) {
        assertThat(ids(roll(hero("first", faster, FIRST, alert()), hero("second", slower, SECOND, alert()))))
                .containsExactly("first", "second");
    }

    /** Equal ranks, a swap that was turned off, and only enemies ahead: the order stays. */
    @Test
    void nothingIsSwappedWhereNothingIsGained() {
        assertThat(ids(roll(hero("first", Kind.FIGHTER, FIRST), hero("second", Kind.FIGHTER, SECOND, alert()))))
                .containsExactly("first", "second");
        assertThat(ids(roll(hero("first", Kind.FIGHTER, FIRST, () -> new AlertFeature(false)), hero("second", Kind.CONTROLLER, SECOND))))
                .containsExactly("first", "second");
        assertThat(ids(roll(
                member("caster", Side.ENEMY, Kind.CONTROLLER, FIRST), hero("wizard", Kind.CONTROLLER, SECOND, alert()))))
                .containsExactly("caster", "wizard");
        assertThat(ids(roll(
                hero("fighter", Kind.FIGHTER, FIRST, alert()), member("caster", Side.ENEMY, Kind.CONTROLLER, SECOND))))
                .containsExactly("fighter", "caster");
    }

    @Test
    void theAllyThatGainsMostIsTaken() {
        assertThat(ids(roll(
                hero("fighter", Kind.FIGHTER, FIRST, alert()), hero("near", Kind.CONTROLLER, SECOND), hero("far", Kind.CONTROLLER, THIRD))))
                .containsExactly("far", "near", "fighter");
        // One place for two ranks gains as much as two places for one rank: the one who stands first is taken.
        assertThat(ids(roll(
                hero("fighter", Kind.FIGHTER, FIRST, alert()), hero("wizard", Kind.CONTROLLER, SECOND), hero("sorcerer", Kind.BLASTER, THIRD))))
                .containsExactly("wizard", "fighter", "sorcerer");
    }

    /**
     * Two owners swap one after the other, in the order in which they rolled: the other way round would end as sorcerer,
     * wizard, two, one. Nobody here is as slow as the foe, so that its place cannot come in between.
     */
    @Test
    void everyOwnerSwapsInItsTurn() {
        assertThat(ids(roll(
                hero("one", Kind.FIGHTER, FIRST + 60, alert()), hero("two", Kind.FIGHTER, FIRST, alert()),
                hero("wizard", Kind.CONTROLLER, SECOND), hero("sorcerer", Kind.BLASTER, THIRD))))
                .containsExactly("wizard", "sorcerer", "one", "two");
    }

    @ParameterizedTest
    @CsvSource({"INCAPACITATED", "STUNNED"})
    void anIncapacitatedOwnerDoesNotSwap(Condition condition) {
        Combatant fighter = hero("fighter", Kind.FIGHTER, FIRST, alert());
        fighter.addCondition(condition);

        assertThat(ids(roll(fighter, hero("wizard", Kind.CONTROLLER, SECOND)))).containsExactly("fighter", "wizard");
    }

    @Test
    void anIncapacitatedOrDeadAllyIsPassedOver() {
        Combatant stunned = hero("stunned", Kind.CONTROLLER, THIRD);
        stunned.addCondition(Condition.STUNNED);
        Combatant dead = hero("dead", Kind.CONTROLLER, LAST);
        dead.takeDamage(1000);
        assertThat(dead.dead()).isTrue();

        assertThat(ids(roll(hero("fighter", Kind.FIGHTER, FIRST, alert()), hero("sorcerer", Kind.BLASTER, SECOND), stunned, dead)))
                .startsWith("sorcerer", "fighter");
    }

    private static CombatEvent.Initiative.Entry entry(String id, int total) {
        return new CombatEvent.Initiative.Entry(id, total);
    }
}
