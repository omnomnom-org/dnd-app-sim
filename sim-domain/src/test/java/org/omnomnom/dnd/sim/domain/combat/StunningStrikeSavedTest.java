package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.content.feature.StunningStrikeFeature;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTraits;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Advantage;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * Stunning Strike when the target makes its save. The seed: "On a successful save, the target's Speed is halved until the start of
 * your next turn, and the next attack roll made against the target before then has Advantage."
 */
class StunningStrikeSavedTest {

    private static final Grid OPEN = Grid.open(24, 12);
    private static final int SPEED = 30;
    private static final int SAVES = 1000;
    private static final int FAILS = -1000;
    private static final AttackProfile FIST = Skirmish.melee("Unarmed Strike", 5, 1);
    private static final AttackProfile CLUB = Skirmish.melee("Club", 5, 1);

    /** Notes the Advantage of every hit of its owner. */
    private static final class Watching implements Feature {
        private final List<Boolean> withAdvantage = new ArrayList<>();

        @Override
        public String id() {
            return "watching";
        }

        @Override
        public List<ExtraDamage> onHit(OnHitContext ctx) {
            withAdvantage.add(ctx.rollAdvantage() == Advantage.ADVANTAGE);
            return List.of();
        }
    }

    private final Watching monksHits = new Watching();
    private final Watching friendsHits = new Watching();

    private Combatant monk(int focus) {
        return new Combatant(Skirmish.spec("monk", Side.PARTY, 60, at(5, 5)).attacks(List.of(FIST))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.FOCUS, focus)))
                .features(List.of(StunningStrikeFeature::new, () -> monksHits)).build());
    }

    private Combatant friend() {
        return new Combatant(Skirmish.spec("friend", Side.PARTY, 60, at(6, 6)).attacks(List.of(CLUB)).features(List.of(() -> friendsHits)).build());
    }

    private static Combatant ogre(int save, Feature... features) {
        return new Combatant(Skirmish.spec("ogre", Side.ENEMY, 500, at(6, 5)).saveBonuses(Map.of(Ability.CON, save))
                .features(List.of(features).stream().map(FeatureFactory::shared).toList()).build());
    }

    @Test
    void itsSpeedIsHalvedAndTheNextAttackRollAtItHasAdvantageWhoeverMakesIt() {
        Combatant monk = monk(1);
        Combatant friend = friend();
        Combatant ogre = ogre(SAVES);
        Skirmish skirmish = Skirmish.on(OPEN, monk, friend, ogre);

        skirmish.turnOf(monk, SPEED).attack(ogre, FIST);
        assertThat(ogre.hasCondition(Condition.STUNNED)).isFalse();
        assertThat(Conditions.canAct(ogre)).isTrue();
        assertThat(Conditions.effectiveSpeedFt(ogre)).isEqualTo(15);
        assertThat(skirmish.of(CombatEvent.ConditionChange.class)).as("no condition comes of it").isEmpty();

        assertThat(skirmish.turnOf(friend, SPEED).attack(ogre, CLUB)).hasValue(1);
        assertThat(skirmish.turnOf(friend, SPEED).attack(ogre, CLUB)).hasValue(1);
        assertThat(monksHits.withAdvantage).containsExactly(false);
        assertThat(friendsHits.withAdvantage).as("the first roll uses it up").containsExactly(true, false);
        assertThat(Conditions.effectiveSpeedFt(ogre)).as("the roll uses up nothing of the Speed").isEqualTo(15);
    }

    /** The monk's own next strike is the next attack roll as well. */
    @Test
    void theMonksNextStrikeHasIt() {
        Combatant monk = monk(1);
        Combatant ogre = ogre(SAVES);
        Skirmish skirmish = Skirmish.on(OPEN, monk, ogre);
        for (int strike = 0; strike < 3; strike++) {
            skirmish.turnOf(monk, SPEED).attack(ogre, FIST);
        }
        assertThat(monksHits.withAdvantage).containsExactly(false, true, false);
    }

    /** A creature that fails is Stunned and nothing else: it keeps its Speed, and the Advantage against it is that of its condition. */
    @Test
    void aFailedSaveBringsNothingOfThis() {
        Combatant monk = monk(1);
        Combatant ogre = ogre(FAILS);
        Skirmish skirmish = Skirmish.on(OPEN, monk, ogre);
        skirmish.turnOf(monk, SPEED).attack(ogre, FIST);
        assertThat(ogre.hasCondition(Condition.STUNNED)).isTrue();
        assertThat(Conditions.effectiveSpeedFt(ogre)).isEqualTo(SPEED);
        assertThat(ogre.effects().active()).hasSize(1);
    }

    /** One that chooses to succeed (Legendary Resistance) has succeeded. */
    @Test
    void aSaveTurnedIntoASuccessIsOne() {
        Combatant monk = monk(1);
        Combatant boss = ogre(FAILS, new MonsterTraits.LegendaryResistance(1));
        Skirmish skirmish = Skirmish.on(OPEN, monk, boss);
        skirmish.turnOf(monk, SPEED).attack(boss, FIST);
        assertThat(boss.hasCondition(Condition.STUNNED)).isFalse();
        assertThat(Conditions.effectiveSpeedFt(boss)).isEqualTo(15);
    }

    /** What the monk does not try leaves nothing: a creature that cannot be Stunned costs it no Focus Point. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void withoutTheStrikeThereIsNothing(boolean immune) {
        Combatant monk = monk(immune ? 1 : 0);
        Combatant golem = new Combatant(Skirmish.spec("golem", Side.ENEMY, 500, at(6, 5)).saveBonuses(Map.of(Ability.CON, SAVES))
                .conditionImmunities(immune ? Set.of(Condition.STUNNED) : Set.of()).build());
        Skirmish skirmish = Skirmish.on(OPEN, monk, golem);
        skirmish.turnOf(monk, SPEED).attack(golem, FIST);
        assertThat(golem.effects().active()).isEmpty();
        assertThat(monk.resourceCount(ResourceIds.FOCUS)).isEqualTo(immune ? 1 : 0);
    }

    /**
     * Both last to the start of the monk's next turn: over a turn of the ogre, and over the monk's death. In the rounds after it the ogre
     * has its whole Speed again.
     */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void itIsOverAtTheStartOfTheMonksNextTurn(boolean monkDies) {
        Combatant monk = monk(1);
        Combatant ogre = ogre(SAVES);
        List<Integer> speeds = new ArrayList<>();
        List<Integer> effects = new ArrayList<>();
        TurnPolicy strikes = api -> {
            speeds.add(Conditions.effectiveSpeedFt(ogre));
            effects.add(ogre.effects().active().size());
            api.attack(ogre, FIST);
        };
        TurnPolicy looks = api -> {
            speeds.add(Conditions.effectiveSpeedFt(ogre));
            effects.add(ogre.effects().active().size());
            if (monkDies) {
                monk.setHp(0);
                monk.setDead(true);
            }
        };
        Combatant other = Skirmish.hero("other", 60, at(20, 9));
        Encounter fight = Encounter.builder(OPEN, List.of(monk, ogre, other), new LabeledRandom(seedThatLetsTheMonkBegin()))
                .policyFor(c -> c == monk ? strikes : c == ogre ? looks : TurnPolicy.IDLE).build();
        fight.rollInitiative();
        fight.runRound();
        fight.runRound();
        assertThat(speeds).startsWith(SPEED, 15, SPEED);
        assertThat(effects).startsWith(0, 2, 0);
    }

    private long seedThatLetsTheMonkBegin() {
        for (long seed = 0; seed < 100; seed++) {
            Combatant monk = monk(1);
            Encounter fight = Encounter.builder(OPEN, List.of(monk, ogre(SAVES)), new LabeledRandom(seed)).policyFor(c -> TurnPolicy.IDLE).build();
            if (fight.rollInitiative().get(0) == monk) {
                return seed;
            }
        }
        throw new IllegalStateException("the monk never begins");
    }
}
