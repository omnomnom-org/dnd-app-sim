package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.route;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.content.feature.StudiedAttacksFeature;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Advantage;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * Studied Attacks. The seed: "If you make an attack roll against a creature and miss, you have Advantage on your next attack roll against
 * that creature before the end of your next turn."
 */
class StudiedAttacksTest {

    private static final Grid OPEN = Grid.open(24, 12);
    private static final int SPEED = 30;
    private static final AttackProfile HITS = Skirmish.melee("Sword", 5, 1);
    private static final AttackProfile MISSES = hopeless("Wild Swing");
    private static final AttackProfile FRIENDS = Skirmish.melee("Club", 5, 1);
    private static final AttackProfile FRIENDS_MISS = hopeless("Wild Blow");

    /** An attack that only a natural 20 would make a hit; with the seed of the tests none comes up. */
    private static AttackProfile hopeless(String name) {
        return AttackProfile.builder(name, AttackKind.MELEE, -100, Dice.of(0, 1, 1), DamageType.SLASHING).reachFt(5).build();
    }

    /** Notes with what each hit of its owner was rolled. */
    private static final class Watching implements Feature {
        private final List<Advantage> hits = new ArrayList<>();

        @Override
        public String id() {
            return "watching";
        }

        @Override
        public List<ExtraDamage> onHit(OnHitContext ctx) {
            hits.add(ctx.rollAdvantage());
            return List.of();
        }
    }

    private final Watching watching = new Watching();
    private final Combatant fighter = new Combatant(Skirmish.spec("fighter", Side.PARTY, 60, at(5, 5)).attacks(List.of(HITS, MISSES))
            .features(List.of(StudiedAttacksFeature::new, () -> watching)).build());
    private final Combatant friend = new Combatant(Skirmish.spec("friend", Side.PARTY, 60, at(6, 6)).attacks(List.of(FRIENDS, FRIENDS_MISS))
            .features(List.of(() -> watching)).build());
    private final Combatant ogre = Skirmish.foe("ogre", at(6, 5), HITS);
    private final Combatant troll = Skirmish.foe("troll", at(5, 6), HITS);
    private final Skirmish skirmish = Skirmish.on(OPEN, fighter, friend, ogre, troll);

    private void attack(Combatant by, Combatant target, AttackProfile weapon) {
        skirmish.turnOf(by, SPEED).attack(target, weapon);
        CombatEvent.Attack made = skirmish.of(CombatEvent.Attack.class).getLast();
        assertThat(made.hit()).as("%s at %s", weapon.name(), target.id()).isEqualTo(weapon == HITS || weapon == FRIENDS);
    }

    @Test
    void theNextAttackAtWhomItMissedHasAdvantageAndTheOneAfterThatHasNot() {
        attack(fighter, ogre, MISSES);
        attack(fighter, ogre, HITS);
        attack(fighter, ogre, HITS);
        assertThat(watching.hits).containsExactly(Advantage.ADVANTAGE, Advantage.NORMAL);
    }

    /** A roll with the Advantage that misses again is a miss like another. */
    @Test
    void itLearnsFromEveryMiss() {
        attack(fighter, ogre, MISSES);
        attack(fighter, ogre, MISSES);
        assertThat(ogre.effects().active()).hasSize(1);
        attack(fighter, ogre, HITS);
        assertThat(watching.hits).containsExactly(Advantage.ADVANTAGE);
        assertThat(ogre.effects().active()).isEmpty();
    }

    @Test
    void itIsForThatCreatureAlone() {
        attack(fighter, ogre, MISSES);
        attack(fighter, troll, HITS);
        attack(fighter, ogre, HITS);
        assertThat(watching.hits).containsExactly(Advantage.NORMAL, Advantage.ADVANTAGE);
    }

    /** Nobody else has it, and nobody else's roll uses it up. */
    @Test
    void itIsTheFightersAlone() {
        attack(fighter, ogre, MISSES);
        attack(friend, ogre, FRIENDS);
        attack(fighter, ogre, HITS);
        assertThat(watching.hits).containsExactly(Advantage.NORMAL, Advantage.ADVANTAGE);
    }

    @Test
    void whoeverHasNotTheFeatureLearnsNothing() {
        attack(friend, ogre, FRIENDS_MISS);
        assertThat(ogre.effects().active()).isEmpty();
    }

    /** An attack that the target parries has missed. */
    @Test
    void aHitThatIsParriedIsAMiss() {
        Feature parries = new Feature() {
            @Override
            public String id() {
                return "parry";
            }

            @Override
            public Optional<Parry> parry() {
                return Optional.of(new Parry("Parry", 100, null));
            }
        };
        Combatant duke = new Combatant(Skirmish.spec("duke", Side.ENEMY, 60, at(6, 5)).attacks(List.of(HITS)).features(List.of(() -> parries)).build());
        Skirmish duel = Skirmish.on(OPEN, fighter, duke);
        duel.turnOf(fighter, SPEED).attack(duke, HITS);
        assertThat(duel.of(CombatEvent.AbilityUse.class)).isNotEmpty();
        assertThat(watching.hits).isEmpty();
        duel.turnOf(fighter, SPEED).attack(duke, HITS);
        assertThat(watching.hits).containsExactly(Advantage.ADVANTAGE);
    }

    /** "before the end of your next turn": one missed on its own turn is good for the whole of the next, and no longer. */
    @Test
    void itLastsToTheEndOfItsNextTurn() {
        List<Integer> known = new ArrayList<>();
        int[] turn = {0};
        TurnPolicy fights = api -> {
            known.add(ogre.effects().active().size());
            if (turn[0]++ == 0) {
                api.attack(ogre, MISSES);
            }
        };
        Encounter fight = Encounter.builder(OPEN, List.of(fighter, ogre), new LabeledRandom(Skirmish.SEED))
                .policyFor(c -> c == fighter ? fights : TurnPolicy.IDLE).build();
        fight.rollInitiative();
        for (int round = 0; round < 3; round++) {
            fight.runRound();
        }
        assertThat(known).as("effects on the ogre as each turn of the fighter begins").containsExactly(0, 1, 0);
    }

    /** An opportunity attack is made on another's turn: the turn of the fighter that comes next is the one it lasts to. */
    @Test
    void aMissedOpportunityAttackHelpsOnTheTurnThatFollows() {
        Combatant guard = new Combatant(Skirmish.spec("guard", Side.PARTY, 60, at(5, 5)).attacks(List.of(MISSES))
                .features(List.of(StudiedAttacksFeature::new)).build());
        Combatant runner = Skirmish.foe("runner", at(6, 5), HITS);
        List<Integer> known = new ArrayList<>();
        Encounter fight = Encounter.builder(OPEN, List.of(guard, runner), new LabeledRandom(Skirmish.SEED))
                .policyFor(c -> c == guard
                        ? api -> known.add(runner.effects().active().size())
                        : api -> api.move(route(runner.position(), at(runner.position().x() + 1, 5), at(runner.position().x() + 2, 5)))).build();
        fight.rollInitiative();
        for (int round = 0; round < 3; round++) {
            fight.runRound();
        }
        // Whoever begins, the runner leaves the guard's reach once, and the guard's next turn is the only one that knows of it.
        assertThat(known).containsOnlyOnce(1);
        assertThat(known.getLast()).isZero();
    }
}
