package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.melee;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent.ConditionChange;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.BuffSpec;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * How Haste ends: "the target is Incapacitated and has a Speed of 0 until the end of its next turn", on every way the spell
 * can end.
 */
class HasteEndsTest {

    private static final Grid OPEN = Grid.open(30, 12);
    private static final int SPEED = 30;
    private static final String BARD = "bard";
    private static final String FIGHTER = "fighter";

    private static Combatant bardOf(String id) {
        SpellcastingSpec casting = new SpellcastingSpec(Ability.CHA, List.of(new SpellcastingSpec.Slot(3, 4)), List.of(),
                List.of(SpellCatalog.HASTE, SpellCatalog.HYPNOTIC_PATTERN, SpellCatalog.BLESS), false);
        return new Combatant(Skirmish.spec(id, Side.PARTY, 40, at(2, 5)).saveBonuses(Map.of(Ability.CON, -1000)).spellcasting(casting).build());
    }

    private static Combatant aFighter() {
        return new Combatant(Skirmish.spec(FIGHTER, Side.PARTY, 40, at(4, 5)).attacks(List.of(melee("Sword", 5, 1))).build());
    }

    private static Combatant ogre() {
        return Skirmish.foe("ogre", at(20, 5), melee("Club", 5, 1));
    }

    /** {@code bard} has cast Haste on {@code target}. */
    private static Skirmish hasted(Combatant bard, Combatant target, Combatant... others) {
        List<Combatant> all = new ArrayList<>(List.of(bard));
        if (target != bard) {
            all.add(target);
        }
        all.addAll(List.of(others));
        Skirmish skirmish = Skirmish.on(OPEN, all.toArray(Combatant[]::new));
        assertThat(skirmish.turnOf(bard, SPEED).castSpell(SpellCatalog.HASTE, target)).isPresent();
        assertThat(target.hasBuff("haste")).isTrue();
        return skirmish;
    }

    private static void assertLethargic(Combatant c) {
        assertThat(c.hasBuff("haste")).isFalse();
        assertThat(c.hasCondition(Condition.INCAPACITATED)).isTrue();
        assertThat(Conditions.canAct(c)).isFalse();
        assertThat(Conditions.effectiveSpeedFt(c)).isZero();
    }

    /** From here to the end of the creature's next turn, and no longer. */
    private static void assertItLastsToTheEndOfTheNextTurn(Skirmish skirmish, Combatant c, Combatant other) {
        skirmish.effects().turnStarts(other);
        skirmish.effects().turnEnds(other);
        skirmish.effects().turnStarts(c);
        assertLethargic(c);
        skirmish.effects().turnEnds(c);
        assertThat(Conditions.canAct(c)).isTrue();
        assertThat(Conditions.effectiveSpeedFt(c)).isEqualTo(SPEED);
    }

    @Test
    void whenDamageBreaksTheCastersConcentration() {
        Combatant bard = bardOf(BARD);
        Combatant fighter = aFighter();
        Combatant ogre = ogre();
        Skirmish skirmish = hasted(bard, fighter, ogre);

        skirmish.applier().deal(ogre, bard, Damage.of(DamageType.FORCE, 1));

        assertLethargic(fighter);
        assertThat(skirmish.of(ConditionChange.class)).containsExactly(ConditionChange.gained(FIGHTER, Condition.INCAPACITATED, BARD, "Haste"));
        assertItLastsToTheEndOfTheNextTurn(skirmish, fighter, ogre);
        assertThat(bard.hasCondition(Condition.INCAPACITATED)).as("the caster itself").isFalse();
    }

    @Test
    void whenTheCasterDrops() {
        Combatant bard = bardOf(BARD);
        Combatant fighter = aFighter();
        Combatant ogre = ogre();
        Skirmish skirmish = hasted(bard, fighter, ogre);

        skirmish.applier().deal(ogre, bard, Damage.of(DamageType.FORCE, 40));

        assertThat(bard.isDying()).isTrue();
        assertLethargic(fighter);
    }

    @Test
    void whenTheCasterTurnsToAnotherSpell() {
        Combatant bard = bardOf(BARD);
        Combatant fighter = aFighter();
        Combatant ogre = ogre();
        Skirmish skirmish = hasted(bard, fighter, ogre);

        assertThat(skirmish.turnOf(bard, SPEED).castSpell(SpellCatalog.HYPNOTIC_PATTERN, ogre)).isPresent();

        assertLethargic(fighter);
    }

    /**
     * Its rounds run out at the end of one of the bearer's own turns: it is the turn after that which it loses. The log says
     * that it lost it by its own condition, and lays the turn at nobody's door.
     */
    @Test
    void whenItsRoundsRunOut() {
        Combatant bard = bardOf(BARD);
        Combatant fighter = aFighter();
        BuffSpec lastRound = new BuffSpec("haste", BARD, 1, null, null, 2, true, BARD, true);
        fighter.applyBuff(lastRound);
        bard.setConcentratingOn("haste");
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(OPEN, List.of(bard, fighter, ogre()), new LabeledRandom(7)).sink(log).build();
        fight.rollInitiative();

        fight.runRound();
        assertLethargic(fighter);
        assertThat(turnsOf(FIGHTER, log)).isEqualTo(1);
        assertThat(bard.concentratingOn()).isNull();
        assertThat(log.of(CombatEvent.ConcentrationBroken.class)).isEmpty();

        fight.runRound();
        assertThat(turnsOf(FIGHTER, log)).as("the turn it lost").isEqualTo(1);
        assertThat(Conditions.canAct(fighter)).isTrue();
        assertThat(log.of(CombatEvent.ControlDenied.class)).isEmpty();

        fight.runRound();
        assertThat(turnsOf(FIGHTER, log)).isEqualTo(2);
    }

    private static long turnsOf(String id, EventLog log) {
        return log.of(CombatEvent.Turn.class).stream().filter(t -> t.id().equals(id)).count();
    }

    /** It ends on a turn of the bearer's own: "its next turn" is the one after. */
    @Test
    void onTheBearersOwnTurnItIsTheNextOneThatIsLost() {
        Combatant bard = bardOf(BARD);
        Combatant fighter = aFighter();
        Combatant ogre = ogre();
        Skirmish skirmish = hasted(bard, fighter, ogre);
        skirmish.effects().turnStarts(fighter);

        skirmish.resolvers().concentration().end(bard);

        assertLethargic(fighter);
        skirmish.effects().turnEnds(fighter);
        assertItLastsToTheEndOfTheNextTurn(skirmish, fighter, ogre);
    }

    /** What the bearer sustained itself ends with its Haste: it is Incapacitated. */
    @Test
    void theBearerLosesItsOwnConcentration() {
        Combatant bard = bardOf(BARD);
        Combatant ranger = new Combatant(Skirmish.spec("ranger", Side.PARTY, 40, at(4, 5))
                .spellcasting(new SpellcastingSpec(Ability.WIS, List.of(), List.of(), List.of(SpellCatalog.HUNTERS_MARK), false)).build());
        ranger.setConcentratingOn(SpellCatalog.HUNTERS_MARK.id());
        ranger.setMarkedTarget("ogre");
        Skirmish skirmish = hasted(bard, ranger, ogre());

        skirmish.resolvers().concentration().end(bard);

        assertThat(ranger.concentratingOn()).isNull();
        assertThat(ranger.markedTarget()).isNull();
        assertThat(skirmish.of(CombatEvent.ConcentrationBroken.class)).extracting(CombatEvent.ConcentrationBroken::id)
                .containsExactly(BARD, "ranger");
    }

    /**
     * A caster that sustains Haste on itself and begins another spell that needs concentration is Incapacitated as it begins:
     * the spell is spent and does nothing, and the caster concentrates on nothing.
     */
    @Test
    void aCasterThatHastedItselfCannotTurnToAnotherSpell() {
        Combatant bard = bardOf(BARD);
        Combatant ogre = new Combatant(Skirmish.spec("ogre", Side.ENEMY, 40, at(20, 5)).saveBonuses(Map.of(Ability.WIS, -1000)).build());
        Skirmish skirmish = hasted(bard, bard, ogre);
        TurnApi turn = skirmish.turnOf(bard, SPEED);

        assertThat(turn.castSpell(SpellCatalog.HYPNOTIC_PATTERN, ogre)).hasValue(0);

        assertLethargic(bard);
        assertThat(Conditions.canAct(ogre)).isTrue();
        assertThat(bard.concentratingOn()).isNull();
        assertThat(turn.resources().action()).isFalse();
        assertThat(bard.slotCount(3)).isEqualTo(2);
    }

    /** The bearer is hasted all the while: the first caster stops concentrating and nobody is lethargic. */
    @Test
    void aHasteThatAnotherCasterTakesOverHasNotEnded() {
        Combatant bard = bardOf(BARD);
        Combatant second = bardOf("second");
        second.setPosition(at(2, 6));
        Combatant fighter = aFighter();
        Skirmish skirmish = hasted(bard, fighter, second, ogre());

        assertThat(skirmish.turnOf(second, SPEED).castSpell(SpellCatalog.HASTE, fighter)).isPresent();

        assertThat(bard.concentratingOn()).isNull();
        assertThat(fighter.hasBuff("haste")).isTrue();
        assertThat(Conditions.canAct(fighter)).isTrue();
        skirmish.resolvers().concentration().end(second);
        assertLethargic(fighter);
    }

    @Test
    void neitherTheDeadNorTheBlessedAreLethargic() {
        Combatant bard = bardOf(BARD);
        Combatant fighter = aFighter();
        Combatant ogre = ogre();
        Skirmish skirmish = hasted(bard, fighter, ogre);
        skirmish.applier().deal(ogre, fighter, Damage.of(DamageType.FORCE, 1000));
        assertThat(fighter.dead()).isTrue();
        skirmish.resolvers().concentration().end(bard);
        assertThat(skirmish.of(ConditionChange.class)).isEmpty();

        Combatant blesser = bardOf(BARD);
        Combatant blessed = aFighter();
        Skirmish blessing = Skirmish.on(OPEN, blesser, blessed, ogre());
        assertThat(blessing.turnOf(blesser, SPEED).castSpell(SpellCatalog.BLESS, blessed, 3, false)).isPresent();
        blessing.resolvers().concentration().end(blesser);
        assertThat(blessed.hasBuff("bless")).isFalse();
        assertThat(Conditions.canAct(blessed)).isTrue();
    }

    /** A creature healed off the floor before its next turn is still under it. */
    @Test
    void itComesUponABearerAtNoHitPoints() {
        Combatant bard = bardOf(BARD);
        Combatant fighter = aFighter();
        Combatant ogre = ogre();
        Skirmish skirmish = hasted(bard, fighter, ogre);
        skirmish.applier().deal(ogre, fighter, Damage.of(DamageType.FORCE, 40));
        skirmish.resolvers().concentration().end(bard);
        skirmish.effects().heal(fighter, fighter, 5);
        assertThat(fighter.isConscious()).isTrue();
        assertLethargic(fighter);
    }

    /** The fight is over: what the hero sustained on itself ends, and it goes into the next one able to act. */
    @Test
    void theEndOfTheFightImposesNothing() {
        Combatant bard = bardOf(BARD);
        hasted(bard, bard, ogre());

        bard.leaveTheFight();

        assertThat(bard.hasBuff("haste")).isFalse();
        assertThat(Conditions.canAct(bard)).isTrue();
    }
}
