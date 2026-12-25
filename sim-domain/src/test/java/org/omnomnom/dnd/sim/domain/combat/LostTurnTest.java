package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.content.feature.MartialArtsFeature;
import org.omnomnom.dnd.sim.domain.content.feature.RecklessAttackFeature;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/** "Until the start of your next turn" is over when that turn comes, whether or not the creature can do anything on it. */
class LostTurnTest {

    private static final Grid OPEN = Grid.open(24, 12);
    private static final AttackProfile AXE =
            AttackProfile.builder("Axe", AttackKind.MELEE, 20, Dice.of(0, 1, 5), DamageType.SLASHING).reachFt(5).build();

    /** How the hero loses the turn, or does not. */
    private enum Turn {
        TAKEN(hero -> { }),
        LOST_TO_A_STUN(hero -> hero.applyEffect(EffectSpec.of("ogre", "Slam", Ending.OPEN, Condition.STUNNED))),
        SPENT_ON_A_DEATH_SAVE(hero -> hero.takeDamage(hero.hp(), false));

        private final Consumer<Combatant> begins;

        Turn(Consumer<Combatant> begins) {
            this.begins = begins;
        }
    }

    private final Combatant ogre = Skirmish.foe("ogre", at(5, 5), Skirmish.melee("Club", 5, 1));

    /** One round in which nobody does anything. A friend stands by, so that the fight goes on when the hero is down. */
    private EventLog anIdleRound(Combatant hero) {
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(OPEN, List.of(hero, Skirmish.hero("friend", 40, at(12, 5)), ogre), new LabeledRandom(Skirmish.SEED)).policyFor(c -> TurnPolicy.IDLE).sink(log).build();
        fight.rollInitiative();
        fight.runRound();
        return log;
    }

    @ParameterizedTest
    @EnumSource(Turn.class)
    void theWindowOfARecklessAttackCloses(Turn turn) {
        RecklessAttackFeature reckless = new RecklessAttackFeature();
        Combatant barbarian = new Combatant(Skirmish.spec("barbarian", Side.PARTY, 40, at(6, 5)).attacks(List.of(AXE)).features(List.of(() -> reckless)).build());
        Skirmish.on(OPEN, barbarian, ogre).turnOf(barbarian, 30).attack(ogre, AXE);
        assertThat(reckless.grantsAttackersAdvantage(barbarian)).isTrue();

        turn.begins.accept(barbarian);
        EventLog log = anIdleRound(barbarian);

        assertThat(reckless.grantsAttackersAdvantage(barbarian)).isFalse();
        assertThat(log.of(CombatEvent.Turn.class)).extracting(CombatEvent.Turn::id).filteredOn("barbarian"::equals).hasSize(turn == Turn.TAKEN ? 1 : 0);
    }

    /** The five points of a Shield last no longer either. */
    @ParameterizedTest
    @EnumSource(Turn.class)
    void theWardComesDown(Turn turn) {
        Combatant mage = new Combatant(Skirmish.spec("mage", Side.PARTY, 40, at(6, 5)).build());
        mage.applyEffect(EffectSpec.of("mage", "Shield", Ending.startOfTurnOf("mage")).limiting(Limits.NONE.withAcBonus(5)));
        int ac = mage.effectiveAc();
        turn.begins.accept(mage);
        anIdleRound(mage);
        assertThat(mage.effectiveAc()).isEqualTo(ac - 5);
    }

    /** A monk counts its strikes after what the start of its turn has cost it: with one Focus Point left it plans no Flurry. */
    @Test
    void whatTheStartOfATurnCostsIsPaidBeforeAMonkCountsItsPoints() {
        Combatant monk = new Combatant(Skirmish.spec("monk", Side.PARTY, 40, at(6, 5)).attacks(List.of(AXE))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.FOCUS, 2))).saveBonuses(Map.of(Ability.CON, -100))
                .features(List.of(() -> new MartialArtsFeature(2), PaysForAnything::new)).build());
        monk.applyEffect(EffectSpec.of("ogre", "Spores", Ending.OPEN).limiting(Limits.NONE.withOngoing(new Limits.Ongoing(Dice.of(0, 1, 1), DamageType.POISON, null))));
        int[] strikes = {-1};
        Encounter fight = Encounter.builder(OPEN, List.of(monk, ogre), new LabeledRandom(Skirmish.SEED))
                .policyFor(c -> c == monk ? turn -> strikes[0] = turn.resources().bonusStrikes : TurnPolicy.IDLE).sink(new EventLog()).build();
        fight.rollInitiative();
        fight.runRound();
        assertThat(monk.resourceCount(ResourceIds.FOCUS)).isEqualTo(1);
        assertThat(strikes[0]).isEqualTo(1);
    }

    /** Spends a Focus Point on any damage it takes. */
    private static final class PaysForAnything implements Feature {
        @Override
        public String id() {
            return "pays";
        }

        @Override
        public void onDamageTaken(Combatant self, DamageType type, int amount) {
            self.spendResource(ResourceIds.FOCUS, 1);
        }
    }
}
