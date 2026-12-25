package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.route;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/** A monster dies the instant it drops to 0 Hit Points; a hero lies there and makes death saves. */
class DyingTest {

    private static final Grid OPEN = Grid.open(24, 12);
    private static final int SPEED = 30;
    private static final String ORC = "orc";
    private static final AttackProfile SWORD = Skirmish.melee("Sword", 5, 20);

    private static Combatant orc(int hp, Cell at) {
        return new Combatant(Skirmish.spec(ORC, Side.ENEMY, hp, at).diesAtZero(true).build());
    }

    private static Combatant hero(Cell at) {
        return new Combatant(Skirmish.spec("hero", Side.PARTY, 100, at).attacks(List.of(SWORD)).build());
    }

    @Test
    void aMonsterReducedToExactlyZeroIsDeadAndAHeroIsNot() {
        Combatant orc = orc(20, at(6, 5));
        DamageOutcome out = orc.takeDamage(20);
        assertThat(out).isEqualTo(new DamageOutcome(20, 0, true, true, 0));
        assertThat(orc.dead()).isTrue();
        assertThat(orc.isDying()).isFalse();
        assertThat(orc.heal(10)).isZero();

        Combatant spared = orc(20, at(6, 5));
        assertThat(spared.takeDamage(19).died()).isFalse();
        assertThat(spared.isConscious()).isTrue();

        Combatant hero = hero(at(5, 5));
        assertThat(hero.takeDamage(100).died()).isFalse();
        assertThat(hero.isDying()).isTrue();
    }

    @Test
    void itsDeathIsLoggedWithItsFallAndTheKillerHearsOfTheKill() {
        List<String> killed = new ArrayList<>();
        Feature grim = new Feature() {
            @Override
            public String id() {
                return "grim";
            }

            @Override
            public void onKill(Combatant self, Combatant victim) {
                killed.add(victim.id());
            }
        };
        Combatant hero = new Combatant(Skirmish.spec("hero", Side.PARTY, 100, at(5, 5)).attacks(List.of(SWORD)).features(List.of(() -> grim)).build());
        Combatant orc = orc(20, at(6, 5));
        Skirmish skirmish = Skirmish.on(OPEN, hero, orc);
        skirmish.turnOf(hero, SPEED).attack(orc, SWORD);
        assertThat(skirmish.events().subList(1, 3)).containsExactly(new CombatEvent.Down(ORC), new CombatEvent.Death(ORC));
        assertThat(killed).containsExactly(ORC);
    }

    /** The next creature to move, in the same round, can stop where the monster stood. */
    @Test
    void itsCellIsFreeAtOnce() {
        Combatant hero = hero(at(5, 5));
        Combatant friend = Skirmish.hero("friend", 100, at(8, 5));
        Combatant orc = orc(20, at(6, 5));
        Skirmish skirmish = Skirmish.on(OPEN, hero, friend, orc);
        assertThat(skirmish.turnOf(friend, SPEED).passage().canStop(at(6, 5))).isFalse();
        skirmish.turnOf(hero, SPEED).attack(orc, SWORD);
        assertThat(skirmish.turnOf(friend, SPEED).move(route(at(8, 5), at(7, 5), at(6, 5)))).isEqualTo(MoveOutcome.ARRIVED);
        assertThat(friend.position()).isEqualTo(at(6, 5));
    }

    /** Nobody rolls for it, not that round and not later: the stream its death saves would come from is untouched. */
    @Test
    void noDeathSaveIsRolledForAMonster() {
        for (boolean dies : new boolean[] {true, false}) {
            Combatant orc = new Combatant(Skirmish.spec(ORC, Side.ENEMY, 20, at(6, 5)).diesAtZero(dies).build());
            Combatant other = Skirmish.foe("other", at(20, 5));
            LabeledRandom rng = new LabeledRandom(3);
            EventLog log = new EventLog();
            Encounter fight = Encounter.builder(OPEN, List.of(hero(at(5, 5)), orc, other), rng)
                    .policyFor(c -> c.id().equals("hero") ? api -> api.attack(orc, SWORD) : TurnPolicy.IDLE).sink(log).build();
            fight.rollInitiative();
            for (int round = 0; round < 6; round++) {
                fight.runRound();
            }
            assertThat(log.of(CombatEvent.DeathSave.class).isEmpty()).as("dies at 0: %s", dies).isEqualTo(dies);
            if (dies) {
                assertThat(rng.next("death:orc")).isEqualTo(new LabeledRandom(3).next("death:orc"));
            }
        }
    }

    /** Hero-play ruling 24: until monsters died at 0 Hit Points one that lay there held still counted as held. */
    @Test
    void whoHeldItConcentratesOnNothingFromThatMoment() {
        Combatant hero = hero(at(5, 5));
        Combatant wizard = Skirmish.hero("wizard", 100, at(2, 5));
        Combatant orc = orc(20, at(6, 5));
        orc.applyEffect(EffectSpec.of("wizard", "Hold Person", new Ending.Rounds(10), Condition.PARALYZED).heldBy("wizard"));
        wizard.setConcentratingOn("hold-person");
        Skirmish skirmish = Skirmish.on(OPEN, hero, wizard, orc);
        skirmish.turnOf(hero, SPEED).attack(orc, SWORD);
        assertThat(wizard.concentratingOn()).isNull();
        assertThat(skirmish.of(CombatEvent.ConcentrationBroken.class)).as("the spell is over, not broken").isEmpty();
    }

    @Test
    void aMonsterSetTo0HitPointsBeforeAFightIsDead() {
        Combatant orc = orc(20, at(6, 5));
        orc.setHp(0);
        assertThat(orc.dead()).isTrue();
        Combatant hero = hero(at(5, 5));
        hero.setHp(0);
        assertThat(hero.dead()).isFalse();
    }
}
