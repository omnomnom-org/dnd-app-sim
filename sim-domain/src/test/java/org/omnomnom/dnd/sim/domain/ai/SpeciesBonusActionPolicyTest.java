package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.CombatantTestAccess;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.FeatureFactory;
import org.omnomnom.dnd.sim.domain.combat.Recharge;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.combat.ResourceSpec;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.SpecialMove;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.content.feature.AdrenalineRushFeature;
import org.omnomnom.dnd.sim.domain.content.feature.RageFeature;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * When the policy takes a species' Bonus Action: an orc's Adrenaline Rush and a goliath's Cloud's Jaunt. Everybody but the hero
 * stands still; the hero has a Speed of 30 ft and a sword that reaches 5 ft.
 */
class SpeciesBonusActionPolicyTest {

    private static final int AC = 15;
    private static final String HERO = "hero";
    private static final String BRUTE = "brute";
    private static final String RUSH = "Adrenaline Rush";
    private static final String JAUNT_NAME = "Cloud's Jaunt";
    private static final String DASH = "Dash bonus-action";
    private static final String SWORD_NAME = "Sword";
    private static final Cell HERE = new Cell(10, 10);
    private static final AttackProfile SWORD =
            SureBlow.even(AC, SWORD_NAME, AttackKind.MELEE, 10, DamageType.SLASHING).reachFt(5).build();
    private static final SpecialMove.Teleport JAUNT = new SpecialMove.Teleport(JAUNT_NAME, SaveAction.Cost.BONUS_ACTION, 30,
            new SaveAction.Usage.Pool(ResourceIds.GIANT_ANCESTRY), 0, true);

    private static CombatantSpec.Builder spec(String id, Side side, Cell at) {
        return CombatantSpec.builder(id, id, side, 5, AbilityScores.allTens(), AC, 500).position(at).attacks(List.of(SWORD));
    }

    private static Combatant creature(String id, Side side, Cell at) {
        return new Combatant(spec(id, side, at).build());
    }

    private static Combatant brute(int cellsAway) {
        return creature(BRUTE, Side.ENEMY, new Cell(HERE.x() + cellsAway, HERE.y()));
    }

    private static Combatant friend() {
        return creature("friend", Side.PARTY, new Cell(9, 9));
    }

    private static Combatant orc(FeatureFactory... before) {
        List<FeatureFactory> features = new ArrayList<>(List.of(before));
        features.add(FeatureFactory.shared(new AdrenalineRushFeature(3)));
        return new Combatant(spec(HERO, Side.PARTY, HERE)
                .features(features)
                .resources(List.of(new ResourceSpec(ResourceIds.ADRENALINE_RUSH, 3, Recharge.FULL, Recharge.FULL),
                        ResourceSpec.longRest(ResourceIds.RAGE, 1)))
                .build());
    }

    private static Combatant goliath(int uses) {
        return new Combatant(spec(HERO, Side.PARTY, HERE)
                .specialMoves(List.of(JAUNT))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.GIANT_ANCESTRY, uses)))
                .build());
    }

    /** One round in which the hero is played by the policy. */
    private static List<String> turn(Combatant hero, Combatant... others) {
        return turnOn(Grid.open(40, 30), hero, others);
    }

    private static List<String> turnOn(Grid grid, Combatant hero, Combatant... others) {
        List<Combatant> all = new ArrayList<>(List.of(hero));
        all.addAll(List.of(others));
        EventLog log = new EventLog();
        Encounter.builder(grid, all, new LabeledRandom(7))
                .policyFor(c -> c == hero ? TacticalPolicy.DEFAULT : TurnPolicy.IDLE)
                .sink(log)
                .build()
                .runRound();
        return log.events().stream().flatMap(SpeciesBonusActionPolicyTest::deed).filter(Objects::nonNull).toList();
    }

    private static Stream<String> deed(CombatEvent event) {
        return switch (event) {
            case CombatEvent.AbilityUse use when use.source().equals(HERO) -> Stream.of(use.ability());
            case CombatEvent.Attack attack when attack.attacker().equals(HERO) -> Stream.of(attack.weapon());
            case CombatEvent.Dash dash when dash.id().equals(HERO) -> Stream.of("Dash " + dash.cost());
            default -> Stream.empty();
        };
    }

    @Test
    void aTurnWhoseBonusActionIsFreeEndsWithARushForItsTemporaryHitPoints() {
        Combatant orc = orc();

        assertThat(turn(orc, brute(1))).containsExactly(SWORD_NAME, DASH, RUSH);
        assertThat(orc.tempHp()).isEqualTo(3);
        assertThat(orc.resourceCount(ResourceIds.ADRENALINE_RUSH)).isEqualTo(2);
    }

    @Test
    void noRushIsTakenWhileTemporaryHitPointsAreLeft() {
        Combatant orc = orc();
        orc.grantTempHp(1);

        assertThat(turn(orc, brute(1))).containsExactly(SWORD_NAME);
    }

    @Test
    void noRushIsTakenWhereNoEnemyStands() {
        Combatant fallen = brute(1);
        CombatantTestAccess.setHp(fallen, 0);

        assertThat(turn(orc(), fallen)).doesNotContain(RUSH).isEmpty();
    }

    @Test
    void noRushIsTakenAfterTheAttackThatFellsTheLastEnemy() {
        Combatant orc = new Combatant(spec(HERO, Side.PARTY, HERE)
                .attacks(List.of(AttackProfile.builder(SWORD_NAME, AttackKind.MELEE, 100, Dice.of(0, 1, 10), DamageType.SLASHING)
                        .reachFt(5).build()))
                .features(List.of(FeatureFactory.shared(new AdrenalineRushFeature(3))))
                .resources(List.of(new ResourceSpec(ResourceIds.ADRENALINE_RUSH, 3, Recharge.FULL, Recharge.FULL)))
                .build());
        Combatant last = brute(1);
        CombatantTestAccess.setHp(last, 1);

        assertThat(turn(orc, last)).containsExactly(SWORD_NAME);
    }

    @Test
    void theBonusActionThatARageTookLeavesNoRush() {
        assertThat(turn(orc(() -> new RageFeature(2, false)), brute(1))).isNotEmpty().doesNotContain(RUSH, DASH);
    }

    /** 50 ft off: a walk of 30 and a reach of 5 do not get there, a Dash does. */
    @Test
    void anOrcAloneRushesToSomebodyItCouldNotReachAndAttacksInTheSameTurn() {
        Combatant orc = orc();

        assertThat(turn(orc, brute(10))).containsExactly(DASH, RUSH, SWORD_NAME);
        assertThat(orc.tempHp()).isEqualTo(3);
    }

    @Test
    void anOrcWithAFriendStandingDoesNotRushAheadOfIt() {
        assertThat(turn(orc(), friend(), brute(10))).doesNotContain(SWORD_NAME).endsWith(DASH, RUSH);
    }

    @Test
    void aGoliathJumpsToAnEnemyThatItCouldNotReachByWalkingAndAttacks() {
        Combatant goliath = goliath(2);

        assertThat(turn(goliath, brute(10))).containsExactly(JAUNT_NAME, SWORD_NAME);
        assertThat(goliath.resourceCount(ResourceIds.GIANT_ANCESTRY)).isEqualTo(1);
    }

    /** 60 ft off: the walk and the reach make 35 and the jump 30, so it takes both. */
    @Test
    void aGoliathJumpsNoFartherThanItsWalkThenNeeds() {
        Combatant goliath = goliath(2);

        assertThat(turn(goliath, brute(12))).containsExactly(JAUNT_NAME, SWORD_NAME);
        assertThat(turn(goliath(2), brute(15))).doesNotContain(JAUNT_NAME, SWORD_NAME);
    }

    @Test
    void itKeepsTheJauntWhereAWalkGetsThere() {
        assertThat(turn(goliath(2), brute(7))).containsExactly(SWORD_NAME);
    }

    @Test
    void itKeepsTheJauntWhereEveryCellBesideTheEnemyIsTaken() {
        Combatant goliath = goliath(2);
        List<Combatant> others = new ArrayList<>(List.of(brute(10)));
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                if (dx != 0 || dy != 0) {
                    others.add(creature("friend" + dx + "," + dy, Side.PARTY, new Cell(20 + dx, 10 + dy)));
                }
            }
        }

        assertThat(turn(goliath, others.toArray(Combatant[]::new))).doesNotContain(JAUNT_NAME, SWORD_NAME);
        assertThat(goliath.resourceCount(ResourceIds.GIANT_ANCESTRY)).isEqualTo(2);
    }

    /** Past where it would jump to, ground that halves its walk. */
    @Test
    void itKeepsTheJauntWhereTheWalkAfterItWouldNotGetThere() {
        Grid rough = Grid.builder(40, 30).fillRect(17, 0, 5, 30, false, true).build();
        Combatant goliath = goliath(2);

        assertThat(turnOn(rough, goliath, brute(12))).doesNotContain(JAUNT_NAME, SWORD_NAME);
        assertThat(goliath.resourceCount(ResourceIds.GIANT_ANCESTRY)).isEqualTo(2);
    }

    /** The friend stands beside the enemy, or a square farther off. */
    @ParameterizedTest
    @CsvSource({"1, 1", "2, 2"})
    void withFriendsStandingAGoliathWaitsForOneToBeBesideAnEnemy(int squaresOff, int usesLeft) {
        Combatant goliath = goliath(2);
        Combatant friend = creature("friend", Side.PARTY, new Cell(HERE.x() + 10, HERE.y() + squaresOff));

        turn(goliath, friend, brute(10));

        assertThat(goliath.resourceCount(ResourceIds.GIANT_ANCESTRY)).isEqualTo(usesLeft);
    }

    @Test
    void aGoliathDoesNotJumpAheadOfFriendsThatAreAtNobody() {
        Combatant goliath = goliath(2);

        turn(goliath, friend(), brute(10));

        assertThat(goliath.resourceCount(ResourceIds.GIANT_ANCESTRY)).isEqualTo(2);
    }

    @Test
    void aJauntWithoutAUseLeftIsNotMade() {
        assertThat(turn(goliath(0), brute(10))).doesNotContain(JAUNT_NAME);
    }
}
