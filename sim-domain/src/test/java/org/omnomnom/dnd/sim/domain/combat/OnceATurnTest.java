package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.melee;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.content.feature.ColossusSlayerFeature;
import org.omnomnom.dnd.sim.domain.content.feature.SneakAttackFeature;
import org.omnomnom.dnd.sim.domain.content.feature.StunningStrikeFeature;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * What may be done once a turn: once on each turn of the fight, whoever's it is. So a hero that has done it on its own turn may do
 * it again with a Reaction on somebody else's, and never twice on one.
 */
class OnceATurnTest {

    private static final String HERO = "hero";
    /** What a blow deals without the feature; the dice of the feature come on top. */
    private static final int BLOW = 1;

    private static final AttackProfile RAPIER = AttackProfile.builder("Rapier", AttackKind.MELEE, 20, Dice.of(0, 1, BLOW), DamageType.PIERCING)
            .reachFt(5).finesse(true).build();

    /** The hero is the first to act and makes two attacks a turn. A friend stands beside each of the foes, and makes none. */
    private static CombatantSpec.Builder hero(FeatureFactory feature) {
        return quick(at(5, 5)).attacks(List.of(RAPIER)).extraAttacks(1).features(List.of(feature));
    }

    private static CombatantSpec.Builder quick(Cell at) {
        return CombatantSpec.builder(HERO, HERO, Side.PARTY, 5, AbilityScores.of(10, 60, 10, 10, 10, 10), 16, 90).position(at);
    }

    private static Combatant friend() {
        return Skirmish.hero("friend", 100, at(6, 5));
    }

    /** A foe that is hurt already, so that Colossus Slayer finds something to wear down. */
    private static Combatant foe(String id, int y) {
        Combatant foe = Skirmish.foe(id, at(5, y), melee("Club", 5, 1));
        foe.takeDamage(1);
        return foe;
    }

    /** Two rounds in which each creature does on its turn what {@code policy} says. */
    private static EventLog fight(Function<Combatant, TurnPolicy> policy, Combatant... all) {
        EventLog log = new EventLog();
        Encounter e = Encounter.builder(Grid.open(24, 12), List.of(all), new LabeledRandom(3)).policyFor(policy).sink(log).build();
        e.rollInitiative();
        e.runRound();
        e.runRound();
        return log;
    }

    /** Whoever attacks its owner has Advantage. */
    private static final class Exposed implements Feature {
        @Override
        public String id() {
            return "exposed";
        }

        @Override
        public boolean grantsAttackersAdvantage(Combatant self) {
            return true;
        }
    }

    /** What each hit of the hero dealt, a list for each turn of the fight on which it made any. */
    private static List<List<Integer>> hitsByTurn(EventLog log) {
        List<List<Integer>> turns = new ArrayList<>();
        List<Integer> now = new ArrayList<>();
        for (CombatEvent event : log.events()) {
            if (event instanceof CombatEvent.Turn) {
                now = new ArrayList<>();
                turns.add(now);
            } else if (event instanceof CombatEvent.Attack a && a.attacker().equals(HERO) && a.hit()) {
                now.add(a.damage());
            } else if (event instanceof CombatEvent.Opportunity o && o.attacker().equals(HERO) && o.hit()) {
                now.add(o.damage());
            }
        }
        return turns.stream().filter(t -> !t.isEmpty()).toList();
    }

    private static List<Arguments> features() {
        FeatureFactory sneakAttack = () -> new SneakAttackFeature(2);
        FeatureFactory colossusSlayer = ColossusSlayerFeature::new;
        return List.of(Arguments.of(sneakAttack), Arguments.of(colossusSlayer));
    }

    /**
     * The hero strikes one foe twice on its own turn. On its own turn the other foe walks away from it, and is struck as it
     * goes. The first blow of the hero's turn has the dice and the second has none; the blow on the foe's turn has them again.
     */
    @ParameterizedTest
    @MethodSource("features")
    void whatWasDoneOnItsOwnTurnIsDoneAgainWithAReactionOnAnothers(FeatureFactory feature) {
        List<List<Integer>> turns = hitsByTurn(twiceAndThenAsOneGoes(new Combatant(hero(feature).build())));

        assertThat(turns).hasSize(3);
        assertThat(turns).allSatisfy(hits -> {
            assertThat(hits.get(0)).as("the first hit of a turn").isGreaterThan(BLOW);
            assertThat(hits.subList(1, hits.size())).as("the other hits of the turn").allMatch(dealt -> dealt == BLOW);
        });
        assertThat(turns.stream().map(List::size)).as("its own turn, the foe's, and its own again").containsExactly(2, 1, 2);
    }

    /** The hero strikes one foe twice on each of its turns; on its first turn the other foe walks away from the hero. */
    private static EventLog twiceAndThenAsOneGoes(Combatant hero) {
        Combatant stays = foe("stays", 4);
        Combatant goes = foe("goes", 6);
        return fight(c -> api -> {
            if (c == hero) {
                api.attack(stays, RAPIER);
                api.attack(stays, RAPIER);
            } else if (c == goes && c.position().equals(at(5, 6))) {
                api.move(Skirmish.route(at(5, 6), at(5, 7), at(5, 8)));
            }
        }, hero, friend(), stays, goes);
    }

    /** Two turns of its own and one strike on a foe's: a Focus Point each. */
    @Test
    void aMonkSpendsAFocusPointOnAnothersTurnToo() {
        Combatant monk = new Combatant(hero(StunningStrikeFeature::new).resources(List.of(ResourceSpec.longRest(ResourceIds.FOCUS, 9))).build());

        EventLog log = twiceAndThenAsOneGoes(monk);

        assertThat(hitsByTurn(log).stream().map(List::size)).containsExactly(2, 1, 2);
        assertThat(monk.resourceCount(ResourceIds.FOCUS)).isEqualTo(9 - 3);
    }

    /**
     * A boss that has been struck on the hero's turn pounces on the friend when that turn is over, and is struck as it goes. That is
     * nobody's turn, and counts as the one before: the blow has no dice.
     */
    @ParameterizedTest
    @MethodSource("features")
    void aStrikeAtABossThatMovesBetweenTwoTurnsBelongsToTheTurnBefore(FeatureFactory feature) {
        AttackProfile whip = AttackProfile.builder("Whip", AttackKind.MELEE, 20, Dice.of(0, 1, BLOW), DamageType.SLASHING)
                .reachFt(20).finesse(true).build();
        AttackProfile claw = melee("Claw", 5, 1);
        Combatant boss = new Combatant(Skirmish.spec("boss", Side.ENEMY, 100, at(5, 5)).attacks(List.of(claw)).legendaryActions(1)
                .features(List.of(FeatureFactory.shared(new Exposed())))
                .legendaryOptions(List.of(new LegendaryOption("Pounce", List.of(claw), 20, true))).build());
        boss.takeDamage(1);
        Combatant hero = new Combatant(quick(at(2, 5)).attacks(List.of(whip)).features(List.of(feature)).build());

        EventLog log = fight(c -> api -> {
            if (c == hero) {
                api.attack(boss, whip);
            }
        }, Skirmish.hero("friend", 100, at(8, 5)), hero, boss);

        assertThat(log.of(CombatEvent.Opportunity.class)).isNotEmpty();
        List<Integer> firstTurn = hitsByTurn(log).get(0);
        assertThat(firstTurn).hasSize(2);
        assertThat(firstTurn.get(0)).isGreaterThan(BLOW);
        assertThat(firstTurn.get(1)).isEqualTo(BLOW);
    }
}
