package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.build.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;

/**
 * One concentration at a time: a creature that starts a second spell that needs concentration loses the first, a
 * creature that can no longer act loses what it has, and "concentrating" means that something is still sustained.
 */
class ConcentrationTest {

    private static final Grid OPEN = Grid.open(30, 12);
    private static final int SPEED = 30;
    private static final int ALWAYS = 1000;
    private static final int NEVER = -1000;
    private static final String WIZARD = "wizard";
    private static final String HOLD = "hold-person";
    private static final String PATTERN = "hypnotic-pattern";

    private static Cell at(int x, int y) {
        return new Cell(x, y);
    }

    /** A caster of 60 Hit Points with plenty of slots of levels 1 to 3 and these spells. */
    private static Combatant casterOf(String id, Side side, Cell at, Spell... spells) {
        SpellcastingSpec casting = new SpellcastingSpec(Ability.INT,
                List.of(new SpellcastingSpec.Slot(1, 4), new SpellcastingSpec.Slot(2, 4), new SpellcastingSpec.Slot(3, 4)),
                List.of(SpellCatalog.FIRE_BOLT), List.of(spells), false);
        return new Combatant(Skirmish.spec(id, side, 60, at).spellcasting(casting).build());
    }

    /** A creature of 200 Hit Points that always fails, or always makes, its Wisdom and Constitution saves. */
    private static Combatant creature(String id, Side side, Cell at, int saveBonus) {
        return new Combatant(Skirmish.spec(id, side, 200, at)
                .saveBonuses(Map.of(Ability.WIS, saveBonus, Ability.CON, saveBonus))
                .build());
    }

    private static List<CombatEvent.ConcentrationBroken> broken(Skirmish skirmish) {
        return skirmish.of(CombatEvent.ConcentrationBroken.class);
    }

    // ---- what ends it --------------------------------------------------------------------------------

    @Test
    void anotherConcentrationSpellEndsTheFirstBeforeItsOwnEffectIsPlaced() {
        Combatant wizard = casterOf(WIZARD, Side.PARTY, at(2, 5), SpellCatalog.HOLD_PERSON, SpellCatalog.HYPNOTIC_PATTERN);
        Combatant held = creature("held", Side.ENEMY, at(8, 2), NEVER);
        Combatant first = creature("first", Side.ENEMY, at(8, 9), NEVER);
        Combatant second = creature("second", Side.ENEMY, at(9, 9), NEVER);
        Skirmish skirmish = Skirmish.on(OPEN, wizard, held, first, second);
        skirmish.turnOf(wizard, SPEED).castSpell(SpellCatalog.HOLD_PERSON, held);
        assertThat(held.hasCondition(Condition.PARALYZED)).isTrue();
        assertThat(wizard.concentratingOn()).isEqualTo(HOLD);

        skirmish.turnOf(wizard, SPEED).castSpell(SpellCatalog.HYPNOTIC_PATTERN, first);

        // The old effect is gone, once; the new one stands, on both it caught. Ended the other way round, the
        // pattern would have been swept away with the hold.
        assertThat(held.hasCondition(Condition.PARALYZED)).isFalse();
        assertThat(Conditions.canAct(held)).isTrue();
        assertThat(broken(skirmish)).containsExactly(new CombatEvent.ConcentrationBroken(WIZARD));
        assertThat(Conditions.canAct(first)).isFalse();
        assertThat(Conditions.canAct(second)).isFalse();
        assertThat(wizard.concentratingOn()).isEqualTo(PATTERN);
        // The hold ended before the pattern was cast: its end is in the log before the cast.
        assertThat(skirmish.events()).containsSubsequence(
                new CombatEvent.ConcentrationBroken(WIZARD), new CombatEvent.SpellCast(WIZARD, "Hypnotic Pattern", 3, 2, 0, 0));
    }

    @Test
    void aSecondBuffEndsTheFirstOnEverybodyItCovered() {
        Combatant bard = casterOf(WIZARD, Side.PARTY, at(5, 5), SpellCatalog.BLESS, SpellCatalog.HASTE);
        Combatant one = creature("one", Side.PARTY, at(6, 5), NEVER);
        Combatant two = creature("two", Side.PARTY, at(7, 5), NEVER);
        Skirmish skirmish = Skirmish.on(OPEN, bard, one, two, creature("foe", Side.ENEMY, at(20, 5), NEVER));
        skirmish.turnOf(bard, SPEED).castSpell(SpellCatalog.BLESS, one);
        assertThat(List.of(bard, one, two)).isNotEmpty().allMatch(c -> c.hasBuff("bless"));

        skirmish.turnOf(bard, SPEED).castSpell(SpellCatalog.HASTE, one);

        assertThat(List.of(bard, one, two)).isNotEmpty().noneMatch(c -> c.hasBuff("bless"));
        assertThat(one.hasBuff("haste")).isTrue();
        assertThat(bard.concentratingOn()).isEqualTo("haste");
        assertThat(broken(skirmish)).hasSize(1);
    }

    @Test
    void aCasterThatDropsToZeroHitPointsStopsConcentratingAtOnceAndRollsNothing() {
        Combatant wizard = casterOf(WIZARD, Side.PARTY, at(2, 5), SpellCatalog.HOLD_PERSON);
        Combatant held = creature("held", Side.ENEMY, at(8, 5), NEVER);
        Combatant striker = creature("striker", Side.ENEMY, at(12, 5), NEVER);
        Skirmish skirmish = Skirmish.on(OPEN, wizard, held, striker);
        skirmish.turnOf(wizard, SPEED).castSpell(SpellCatalog.HOLD_PERSON, held);

        new DamageApplier(skirmish.ctx(), skirmish.resolvers().concentration()).applySpellDamage(striker, wizard, 60);

        assertThat(wizard.isDying()).isTrue();
        assertThat(wizard.concentratingOn()).isNull();
        assertThat(Conditions.canAct(held)).isTrue();
        assertThat(broken(skirmish)).containsExactly(new CombatEvent.ConcentrationBroken(WIZARD));
        // No Constitution save was rolled for the creature that dropped: the counter of those saves has not moved.
        assertThat(skirmish.ctx().nextConcentrationSeq()).isZero();
    }

    @Test
    void aCasterThatStillStandsRollsItsSaveAndKeepsOrLosesWhatItHolds() {
        Combatant sturdy = new Combatant(Skirmish.spec(WIZARD, Side.PARTY, 60, at(2, 5))
                .saveBonuses(Map.of(Ability.CON, ALWAYS))
                .spellcasting(new SpellcastingSpec(Ability.INT, List.of(new SpellcastingSpec.Slot(2, 4)), List.of(), List.of(SpellCatalog.HOLD_PERSON), false))
                .build());
        Combatant held = creature("held", Side.ENEMY, at(8, 5), NEVER);
        Skirmish skirmish = Skirmish.on(OPEN, sturdy, held);
        skirmish.turnOf(sturdy, SPEED).castSpell(SpellCatalog.HOLD_PERSON, held);

        new DamageApplier(skirmish.ctx(), skirmish.resolvers().concentration()).applySpellDamage(held, sturdy, 10);

        assertThat(sturdy.concentratingOn()).isEqualTo(HOLD);
        assertThat(Conditions.canAct(held)).isFalse();
        assertThat(broken(skirmish)).isEmpty();
        assertThat(skirmish.ctx().nextConcentrationSeq()).isEqualTo(1);
    }

    @Test
    void aCasterThatIsStunnedLosesItsConcentration() {
        Combatant wizard = casterOf(WIZARD, Side.PARTY, at(2, 5), SpellCatalog.HOLD_PERSON);
        Combatant held = creature("held", Side.ENEMY, at(8, 5), NEVER);
        Skirmish skirmish = Skirmish.on(OPEN, wizard, held);
        skirmish.turnOf(wizard, SPEED).castSpell(SpellCatalog.HOLD_PERSON, held);
        // Nothing in the libraries stuns a concentrating creature yet; the condition is put on it by hand, and the
        // engine is told as it tells itself wherever it applies a condition.
        wizard.applyTimedCondition(new TimedConditionSpec(Condition.STUNNED, "held", 2, null, null));

        skirmish.resolvers().concentration().afterItCannotAct(wizard);

        assertThat(wizard.concentratingOn()).isNull();
        assertThat(Conditions.canAct(held)).isTrue();
        assertThat(broken(skirmish)).containsExactly(new CombatEvent.ConcentrationBroken(WIZARD));
    }

    @Test
    void aControlSpellThatTakesHoldOfAConcentratingCasterEndsWhatItHeld() {
        Combatant wizard = new Combatant(Skirmish.spec(WIZARD, Side.PARTY, 60, at(2, 5))
                .saveBonuses(Map.of(Ability.WIS, NEVER))
                .spellcasting(new SpellcastingSpec(Ability.INT, List.of(new SpellcastingSpec.Slot(2, 4)), List.of(), List.of(SpellCatalog.HOLD_PERSON), false))
                .build());
        Combatant held = creature("held", Side.ENEMY, at(8, 5), NEVER);
        Combatant rival = casterOf("rival", Side.ENEMY, at(10, 5), SpellCatalog.HOLD_PERSON);
        Skirmish skirmish = Skirmish.on(OPEN, wizard, held, rival);
        skirmish.turnOf(wizard, SPEED).castSpell(SpellCatalog.HOLD_PERSON, held);

        skirmish.turnOf(rival, SPEED).castSpell(SpellCatalog.HOLD_PERSON, wizard);

        assertThat(wizard.hasCondition(Condition.PARALYZED)).isTrue();
        assertThat(wizard.concentratingOn()).isNull();
        assertThat(Conditions.canAct(held)).isTrue();
        assertThat(rival.concentratingOn()).isEqualTo(HOLD);
        assertThat(broken(skirmish)).containsExactly(new CombatEvent.ConcentrationBroken(WIZARD));
    }

    @Test
    void aCastThatIsRefusedEndsNothing() {
        Combatant wizard = casterOf(WIZARD, Side.PARTY, at(2, 5), SpellCatalog.HOLD_PERSON);
        Combatant held = creature("held", Side.ENEMY, at(8, 5), NEVER);
        Combatant far = creature("far", Side.ENEMY, at(28, 5), NEVER);
        Skirmish skirmish = Skirmish.on(OPEN, wizard, held, far);
        skirmish.turnOf(wizard, SPEED).castSpell(SpellCatalog.HOLD_PERSON, held);

        // 130 ft off, and Hold Person carries 60.
        assertThat(skirmish.turnOf(wizard, SPEED).castSpell(SpellCatalog.HOLD_PERSON, far)).isEmpty();

        assertThat(Conditions.canAct(held)).isFalse();
        assertThat(wizard.concentratingOn()).isEqualTo(HOLD);
        assertThat(broken(skirmish)).isEmpty();
    }

    // ---- "concentrating" means sustaining -----------------------------------------------------------

    @Test
    void aSpellEverybodySavedAgainstLeavesItsCasterNotConcentrating() {
        Combatant wizard = casterOf(WIZARD, Side.PARTY, at(2, 5), SpellCatalog.HOLD_PERSON, SpellCatalog.MIND_SPIKE);
        Combatant sturdy = creature("sturdy", Side.ENEMY, at(8, 5), ALWAYS);
        Skirmish skirmish = Skirmish.on(OPEN, wizard, sturdy);

        assertThat(skirmish.turnOf(wizard, SPEED).castSpell(SpellCatalog.HOLD_PERSON, sturdy)).isPresent();
        assertThat(wizard.concentratingOn()).isNull();
        // Mind Spike needs concentration and leaves nothing on anybody as it is modelled here.
        assertThat(skirmish.turnOf(wizard, SPEED).castSpell(SpellCatalog.MIND_SPIKE, sturdy)).isPresent();

        assertThat(wizard.concentratingOn()).isNull();
        assertThat(broken(skirmish)).isEmpty();
    }

    @Test
    void theCasterConcentratesUntilTheLastCreatureItHoldsIsFreeAndNoEventSaysSo() {
        Combatant wizard = casterOf(WIZARD, Side.PARTY, at(2, 5), SpellCatalog.HYPNOTIC_PATTERN);
        Combatant first = creature("first", Side.ENEMY, at(8, 9), NEVER);
        Combatant second = creature("second", Side.ENEMY, at(9, 9), NEVER);
        Skirmish skirmish = Skirmish.on(OPEN, wizard, first, second);
        skirmish.turnOf(wizard, SPEED).castSpell(SpellCatalog.HYPNOTIC_PATTERN, first);
        Concentration concentration = skirmish.resolvers().concentration();

        first.endConcentrationConditions(WIZARD);
        concentration.settle();
        assertThat(wizard.concentratingOn()).isEqualTo(PATTERN);

        second.endConcentrationConditions(WIZARD);
        concentration.settle();
        assertThat(wizard.concentratingOn()).isNull();
        assertThat(broken(skirmish)).isEmpty();
    }

    @Test
    void theCasterStopsConcentratingWhenTheOnlyCreatureItHoldsDies() {
        Combatant wizard = casterOf(WIZARD, Side.PARTY, at(2, 5), SpellCatalog.HOLD_PERSON);
        Combatant held = creature("held", Side.ENEMY, at(8, 5), NEVER);
        Skirmish skirmish = Skirmish.on(OPEN, wizard, held);
        skirmish.turnOf(wizard, SPEED).castSpell(SpellCatalog.HOLD_PERSON, held);

        new DamageApplier(skirmish.ctx(), skirmish.resolvers().concentration()).applySpellDamage(wizard, held, 1000);

        assertThat(held.dead()).isTrue();
        assertThat(wizard.concentratingOn()).isNull();
        assertThat(broken(skirmish)).isEmpty();
    }

    @Test
    void twoCastersHoldingOneCreatureEachKeepTheirOwnHold() {
        Combatant wizard = casterOf(WIZARD, Side.PARTY, at(2, 5), SpellCatalog.HOLD_PERSON);
        Combatant other = casterOf("other", Side.PARTY, at(2, 7), SpellCatalog.HOLD_PERSON);
        Combatant held = creature("held", Side.ENEMY, at(8, 5), NEVER);
        Skirmish skirmish = Skirmish.on(OPEN, wizard, other, held);
        skirmish.turnOf(wizard, SPEED).castSpell(SpellCatalog.HOLD_PERSON, held);
        skirmish.turnOf(other, SPEED).castSpell(SpellCatalog.HOLD_PERSON, held);

        skirmish.resolvers().concentration().end(wizard);

        assertThat(Conditions.canAct(held)).isFalse();
        assertThat(other.concentratingOn()).isEqualTo(HOLD);
        assertThat(wizard.concentratingOn()).isNull();
    }
}
