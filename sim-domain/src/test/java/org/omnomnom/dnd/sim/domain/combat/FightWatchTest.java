package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.event.FightWatch;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/** What a {@link FightWatch} is told, at every place that tells it. */
class FightWatchTest {

    private static final Grid OPEN = Grid.open(20, 10);
    private static final int SPEED = 30;

    /** Every call, as one line of words. */
    private static final class Recording implements FightWatch {

        private final List<String> calls = new ArrayList<>();
        private final EventLog log = new EventLog();

        @Override
        public void accept(CombatEvent event) {
            log.accept(event);
        }

        @Override
        public void turnCame(String who, TurnFate fate) {
            calls.add("came " + who + " " + fate);
        }

        @Override
        public void turnEnded(String who) {
            calls.add("ended " + who);
        }

        @Override
        public void aimed(String by, String at) {
            calls.add("aimed " + by + " " + at);
        }

        @Override
        public void aimedAtFoes(String by) {
            calls.add("foes " + by);
        }

        @Override
        public void hurt(String source, String target, int lost, boolean toZero, boolean died) {
            calls.add("hurt " + source + " " + target + " " + lost + " " + toZero + " " + died);
        }

        @Override
        public void healed(String healer, String target, int amount, boolean wasDown) {
            calls.add("healed " + healer + " " + target + " " + amount + " " + wasDown);
        }
    }

    private static Combatant caster(String id, Cell at, Spell... spells) {
        return new Combatant(CombatantSpec.builder(id, id, Side.PARTY, 5, AbilityScores.allTens(), 15, 40)
                .position(at)
                .spellcasting(new SpellcastingSpec(Ability.WIS, List.of(new SpellcastingSpec.Slot(1, 4), new SpellcastingSpec.Slot(3, 2)),
                        List.of(spells), List.of(spells), false))
                .build());
    }

    @Test
    void aHitNamesWhomItWasAimedAtAndWhatWasReallyLost() {
        Combatant hero = Skirmish.hero("hero", 40, at(1, 1));
        Combatant foe = Skirmish.foe("foe", at(2, 1));
        foe.grantTempHp(3);
        Recording watch = new Recording();
        Skirmish skirmish = Skirmish.heardBy(watch, OPEN, hero, foe);
        skirmish.turnOf(hero, SPEED).attack(foe, Skirmish.melee("Sword", 5, 10));
        assertThat(watch.calls).containsExactly("aimed hero foe", "hurt hero foe 7 false false");
    }

    @Test
    void theHitThatBringsAConsciousCreatureToZeroSaysSoAndSoDoesTheDeath() {
        Combatant hero = Skirmish.hero("hero", 5, at(1, 1));
        Combatant foe = Skirmish.foe("foe", at(2, 1), Skirmish.melee("Claw", 5, 8));
        Recording watch = new Recording();
        Skirmish skirmish = Skirmish.heardBy(watch, OPEN, hero, foe);
        skirmish.turnOf(foe, SPEED).attack(hero, foe.attacks().getFirst());
        skirmish.applier().kill(hero, foe);
        assertThat(watch.calls).containsExactly(
                "aimed foe hero", "hurt foe hero 5 true false", "hurt hero foe 100 true true");
    }

    @Test
    void layOnHandsNamesTheHealerAndThatTheOtherWasDown() {
        Combatant hero = Skirmish.hero("hero", 40, at(1, 1));
        Combatant paladin = new Combatant(Skirmish.spec("paladin", Side.PARTY, 40, at(2, 1))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.LAY_ON_HANDS, 10))).build());
        Recording watch = new Recording();
        Skirmish skirmish = Skirmish.heardBy(watch, OPEN, hero, paladin);
        hero.takeDamage(40);
        assertThat(skirmish.turnOf(paladin, SPEED).layOnHands(hero)).hasValue(10);
        assertThat(watch.calls).containsExactly("aimed paladin hero", "healed paladin hero 10 true");
    }

    @Test
    void aHealingSpellNamesItsCasterAndIsNoDeedAgainstFoes() {
        Combatant cleric = caster("cleric", at(1, 1), SpellCatalog.HEALING_WORD);
        Combatant hero = Skirmish.hero("hero", 40, at(2, 1));
        Combatant foe = Skirmish.foe("foe", at(9, 1));
        hero.setHp(1);
        Recording watch = new Recording();
        Skirmish skirmish = Skirmish.heardBy(watch, OPEN, cleric, hero, foe);
        assertThat(skirmish.turnOf(cleric, SPEED).castSpell(SpellCatalog.HEALING_WORD, hero)).isPresent();
        int got = hero.hp() - 1;
        assertThat(watch.calls).containsExactly("aimed cleric hero", "healed cleric hero " + got + " false");
    }

    @Test
    void aSpellThatHelpsIsAimedAtEachItIsPlacedOn() {
        Combatant cleric = caster("cleric", at(1, 1), SpellCatalog.BLESS);
        Combatant hero = Skirmish.hero("hero", 40, at(2, 1));
        Combatant foe = Skirmish.foe("foe", at(9, 1));
        Recording watch = new Recording();
        Skirmish skirmish = Skirmish.heardBy(watch, OPEN, cleric, hero, foe);
        assertThat(skirmish.turnOf(cleric, SPEED).castSpell(SpellCatalog.BLESS, hero)).isPresent();
        assertThat(watch.calls).containsExactly("aimed cleric hero", "aimed cleric cleric");
    }

    @Test
    void aSpellThatIsNoHelpIsADeedAgainstFoes() {
        Combatant cleric = caster("cleric", at(1, 1), SpellCatalog.SACRED_FLAME);
        Combatant foe = Skirmish.foe("foe", at(5, 1));
        Recording watch = new Recording();
        Skirmish skirmish = Skirmish.heardBy(watch, OPEN, cleric, foe);
        assertThat(skirmish.turnOf(cleric, SPEED).castSpell(SpellCatalog.SACRED_FLAME, foe)).isPresent();
        assertThat(watch.calls).first().isEqualTo("foes cleric");
    }

    @Test
    void wakingIsAimedAtTheOneWoken() {
        Combatant hero = Skirmish.hero("hero", 40, at(1, 1));
        Combatant sleeper = Skirmish.hero("sleeper", 40, at(2, 1));
        Recording watch = new Recording();
        Skirmish skirmish = Skirmish.heardBy(watch, OPEN, hero, sleeper);
        skirmish.effects().apply(sleeper, EffectSpec.of("foe", "Sleep", Ending.OPEN, Condition.UNCONSCIOUS)
                .limiting(Limits.NONE.endingOn(Limits.EndedBy.WAKING)));
        assertThat(skirmish.turnOf(hero, SPEED).wake(sleeper)).isTrue();
        assertThat(watch.calls).containsExactly("aimed hero sleeper");
    }

    @Test
    void anOpportunityAttackHurtsAndIsAimedAtNobody() {
        Combatant runner = Skirmish.hero("runner", 40, at(2, 1));
        Combatant foe = Skirmish.foe("foe", at(3, 1), Skirmish.melee("Claw", 5, 8));
        Recording watch = new Recording();
        Skirmish skirmish = Skirmish.heardBy(watch, OPEN, runner, foe);
        skirmish.turnOf(runner, SPEED).move(Skirmish.route(at(2, 1), at(1, 1), at(0, 1)));
        assertThat(watch.calls).containsExactly("hurt foe runner 8 false false");
    }

    /** Dead, dying, held, dropped as its turn starts and free to act: one call each, and the end of each that was not dead. */
    @Test
    void everyTurnThatComesIsToldOnceWithWhatBecameOfIt() {
        Combatant dead = Skirmish.hero("dead", 40, at(1, 1));
        dead.setDead(true);
        Combatant dying = Skirmish.hero("dying", 40, at(2, 1));
        dying.takeDamage(40);
        Combatant held = Skirmish.hero("held", 40, at(3, 1));
        held.addCondition(Condition.PARALYZED);
        Combatant free = Skirmish.hero("free", 40, at(4, 1));
        Combatant foe = Skirmish.foe("foe", at(9, 1));
        Recording watch = new Recording();
        Encounter.builder(OPEN, List.of(dead, dying, held, free, foe), new LabeledRandom(1))
                .sink(watch)
                .build()
                .runRound();
        assertThat(watch.calls).containsExactlyInAnyOrder(
                "came dead DEAD",
                "came dying DOWN", "ended dying",
                "came held LOST", "ended held",
                "came free ACTS", "ended free",
                "came foe ACTS", "ended foe");
    }

    /** The first death save of the hero is a natural 20 with this seed; the test says so. */
    @Test
    void aNaturalTwentyOnADeathSaveIsAHealingOfOneselfFromZero() {
        Combatant hero = Skirmish.hero("hero", 40, at(1, 1));
        hero.takeDamage(40);
        Combatant friend = Skirmish.hero("friend", 40, at(2, 1));
        Combatant foe = Skirmish.foe("foe", at(9, 1));
        Recording watch = new Recording();
        Encounter.builder(OPEN, List.of(hero, friend, foe), new LabeledRandom(28))
                .sink(watch)
                .build()
                .runRound();
        assertThat(watch.log.of(CombatEvent.DeathSave.class)).first().extracting(CombatEvent.DeathSave::d20).isEqualTo(20);
        assertThat(watch.calls).contains("came hero DOWN", "healed hero hero 1 true");
    }
}
